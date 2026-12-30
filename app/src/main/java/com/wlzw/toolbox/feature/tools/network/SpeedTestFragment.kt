package com.wlzw.toolbox.feature.tools.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.async.Async
import com.wlzw.toolbox.core.net.NetworkProbe
import com.wlzw.toolbox.core.net.PublicIpInfo
import com.wlzw.toolbox.core.net.WifiSnapshot
import com.wlzw.toolbox.core.ui.Fmt
import com.wlzw.toolbox.core.ui.ResultPanel
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.dp
import com.wlzw.toolbox.core.ui.numberOrNull
import com.wlzw.toolbox.core.ui.onChanged
import com.wlzw.toolbox.core.ui.value
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

/**
 * 宽带测速：测「手机 ↔ 测速节点」的端到端可用带宽。
 *
 * 测量口径：
 * - 多条并发 HTTP 连接打流（模拟真实下载/上传），避免单连接跑不满高带宽；
 * - 统一以 Mbps（兆比特每秒）显示，1 Mbps = 0.125 MB/s，与运营商"XX 兆"口径一致；
 * - 同时给出平均、稳态（剔除前 2 秒慢启动）与峰值，避免 TCP 慢启动导致低估；
 * - 与签约带宽、WiFi 协商速率对比，并给出瓶颈提示。
 */
class SpeedTestFragment : ToolFragment() {

    @Volatile
    private var running = false

    private data class Outcome(
        val mbps: Double,
        val steadyMbps: Double,
        val peakMbps: Double,
        val bytes: Long,
        val elapsedMs: Long,
        val node: String,
        val error: String? = null
    )

    private var down: Outcome? = null
    private var up: Outcome? = null

    private var publicIpCache: PublicIpInfo? = null
    private var publicLoading = false
    private var refreshConnectionHook: (() -> Unit)? = null

    /** 公网出口决定"这条宽带是谁家的"，查询放后台，避免阻塞界面。 */
    private fun loadPublicIp() {
        if (publicLoading) return
        publicLoading = true
        refreshConnectionHook?.invoke()
        Async.io {
            val info = env.net.publicIp()
            Async.ui {
                publicLoading = false
                if (!isAdded) return@ui
                publicIpCache = info
                refreshConnectionHook?.invoke()
            }
        }
    }

    // ---------- 流量消耗（泡流量） ----------
    private var burning = false
    private val burnBytes = AtomicLong(0)
    private var burnStartAt = 0L
    private var burnSwitch: SwitchCompat? = null
    private var burnValue: TextView? = null
    private var burnDetail: TextView? = null
    private val burnHandler = Handler(Looper.getMainLooper())
    private val burnTicker = object : Runnable {
        override fun run() {
            if (!burning) return
            updateBurnUi()
            burnHandler.postDelayed(this, 1000)
        }
    }

    /** 开耗流量前先确认在 WiFi 上，避免用掉流量卡。 */
    private fun startBurn(ctx: Context) {
        val snap = env.wifi.snapshot()
        if (snap.transport != "WiFi") {
            toast("只在 WiFi 下生效：当前是${snap.transport}，已阻止以免消耗流量卡")
            burnSwitch?.isChecked = false
            return
        }
        if (burning) return

        burning = true
        burnBytes.set(0)
        burnStartAt = System.currentTimeMillis()
        burnHandler.removeCallbacks(burnTicker)
        burnHandler.post(burnTicker)
        updateBurnUi()

        // 多条连接循环拉大文件，直到关闭开关或离开 WiFi
        repeat(BURN_STREAMS) {
            Async.io {
                while (burning) {
                    var last = 0L
                    val result = runCatching {
                        env.net.download(
                            url = BURN_URL,
                            maxBytes = 900L * 1024 * 1024,
                            maxMillis = 60_000,
                            onSample = { sample ->
                                val delta = sample.bytes - last
                                last = sample.bytes
                                if (delta > 0) burnBytes.addAndGet(delta)
                            },
                            shouldStop = { !burning }
                        )
                    }
                    if (!burning) break
                    if (result.getOrNull()?.ok != true) Thread.sleep(800)
                }
            }
        }
    }

    private fun stopBurn(reason: String? = null) {
        val wasBurning = burning
        burning = false
        burnHandler.removeCallbacks(burnTicker)
        if (burnSwitch?.isChecked == true) burnSwitch?.isChecked = false
        reason?.let { toast(it) }
        if (wasBurning) {
            burnDetail?.text = "已停止 · 本次共消耗 ${formatData(burnBytes.get())}"
            burnValue?.text = formatData(burnBytes.get())
        }
    }

    private fun updateBurnUi() {
        val valueView = burnValue ?: return
        val detailView = burnDetail ?: return
        if (!burning) {
            valueView.text = formatData(burnBytes.get())
            return
        }
        val snap = env.wifi.snapshot()
        if (snap.transport != "WiFi") {
            stopBurn("已切到${snap.transport}，自动停止以免消耗流量卡")
            return
        }
        val bytes = burnBytes.get()
        val seconds = ((System.currentTimeMillis() - burnStartAt) / 1000).coerceAtLeast(1)
        val mbPerSec = bytes / 1024.0 / 1024.0 / seconds
        val mbps = bytes * 8.0 / seconds / 1_000_000
        val perHour = bytes * 3600L / seconds
        valueView.text = formatData(bytes)
        detailView.text = String.format(
            Locale.US,
            "%.1f MB/s · %.0f Mbps · 已运行 %d 秒 · 折合 %s/小时",
            mbPerSec, mbps, seconds, formatData(perHour)
        )
    }

    /** 流量显示：小于 1G 用 MB，超过后自动换算成 GB。 */
    private fun formatData(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024 / 1024)
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val probe: NetworkProbe = env.net

        // ---------- ① 当前连接 ----------
        val connPanel = ResultPanel(ctx)
        fun refreshConnection() {
            val snap = env.wifi.snapshot()
            connPanel.clear()
            connPanel.put("网络类型", snap.transport)
            if (snap.ssid != null) {
                connPanel.put("WiFi 名称", snap.ssid)
            } else if (snap.ssidRestricted) {
                connPanel.put("WiFi 名称", "未授权读取", R.color.muted)
            }
            snap.rssi?.let { connPanel.put("信号强度", "$it dBm") }
            snap.linkSpeedMbps?.let {
                connPanel.put(
                    "WiFi 协商速率", "$it Mbps",
                    if (it >= 400) R.color.ok else R.color.warn
                )
            }
            snap.frequencyMhz?.let {
                connPanel.put("频段", if (it < 3000) "2.4 GHz（上限低）" else "5 GHz", if (it < 3000) R.color.warn else R.color.ok)
            }
            snap.gateway?.let { connPanel.put("网关", it) }

            val pub = publicIpCache
            when {
                pub == null -> connPanel.put(
                    "公网出口", if (publicLoading) "查询中…" else "待查询", R.color.muted
                )
                pub.error != null -> connPanel.put("公网出口", pub.error, R.color.warn)
                else -> connPanel.put(
                    "宽带出口 · 运营商",
                    "${pub.carrier ?: "未识别"} · ${pub.ip}",
                    if (pub.carrier != null) R.color.ok else R.color.muted
                )
            }
        }
        refreshConnectionHook = { refreshConnection() }
        refreshConnection()
        loadPublicIp()

        root.add(
            Ui.section(
                ctx, "当前连接", Ui.column(ctx).apply {
                    add(connPanel, bottomDp = 8)
                    add(Ui.secondaryButton(ctx, "刷新连接信息") { refreshConnection(); loadPublicIp() })
                }
            ), bottomDp = 12
        )

        // ---------- ② 测速节点 ----------
        var node = NODES.first()

        val customDown = Ui.field(ctx, "自定义下行地址", hint = "http(s) 大文件直链")
        val customUp = Ui.field(ctx, "自定义上行地址（可留空）", hint = "接受 POST 的地址")
        val customBox = Ui.column(ctx).apply {
            add(customDown)
            add(customUp)
            visibility = View.GONE
        }

        val nodeCaption = Ui.caption(ctx, "")
        fun refreshNode() {
            val downUrl = if (node.custom) customDown.value.ifBlank { "（未填写）" } else node.downUrl
            val upUrl = when {
                node.custom -> customUp.value.ifBlank { "未填写（不做上行）" }
                node.upUrl != null -> node.upUrl
                else -> "该节点不支持上行"
            }
            nodeCaption.text = "下行源：$downUrl\n上行源：$upUrl"
        }

        val nodeChips = Ui.chipRow(ctx, singleLine = false)
        NODES.filterNot { it.custom }.forEachIndexed { index, item ->
            nodeChips.addView(
                Ui.chip(ctx, item.name, checked = index == 0) { checked ->
                    if (!checked) return@chip
                    node = item
                    customBox.visibility = View.GONE
                    refreshNode()
                }
            )
        }
        nodeChips.addView(
            Ui.chip(ctx, "自定义") { checked ->
                if (!checked) return@chip
                node = NODES.last()
                customBox.visibility = View.VISIBLE
                refreshNode()
            }
        )
        customDown.onChanged { refreshNode() }
        customUp.onChanged { refreshNode() }
        refreshNode()

        val planField = Ui.numberField(ctx, "签约带宽", "Mbps", "1000", decimal = false)
        val streamField = Ui.numberField(ctx, "并发连接数", "条", "4", decimal = false)

        root.add(
            Ui.section(
                ctx, "测速节点", Ui.column(ctx).apply {
                    add(nodeChips, bottomDp = 8)
                    add(customBox, bottomDp = 4)
                    add(nodeCaption, bottomDp = 10)
                    add(planField)
                    add(streamField)
                    add(
                        Ui.caption(
                            ctx,
                            "国内宽带优先选「清华镜像/阿里云」测下行（回源更快）；" +
                                "上行只有 Cloudflare 或自定义地址支持。并发默认 4 条。"
                        )
                    )
                }
            ), bottomDp = 12
        )

        // ---------- ③ 实时结果 ----------
        val bigValue = Ui.bigValue(ctx, "—", "Mbps")
        val progressText = Ui.caption(ctx, "点击下方按钮开始测速")
        val panel = ResultPanel(ctx)
        val hintBox = Ui.column(ctx)

        fun planMbps(): Int = (planField.numberOrNull()?.toInt() ?: 0).coerceAtLeast(0)

        fun fillResult(label: String, result: Outcome) {
            if (result.error != null) {
                panel.put(label, "失败：${result.error}", R.color.bad)
                return
            }
            panel.put(
                "$label 速率",
                String.format(Locale.US, "%.1f Mbps ≈ %.1f MB/s", result.mbps, result.mbps / 8),
                R.color.ok
            )
            if (result.steadyMbps > 0) {
                panel.put("$label 稳态", Fmt.mbps(result.steadyMbps))
            }
            panel.put("$label 峰值", Fmt.mbps(result.peakMbps))
            panel.put("$label 流量", byteText(result.bytes))
            panel.put("$label 耗时", String.format(Locale.US, "%.1f s", result.elapsedMs / 1000.0))
        }

        fun refreshPanel() {
            panel.clear()
            down?.let { result -> fillResult("下行", result) }
            up?.let { result -> fillResult("上行", result) }
            (down ?: up)?.let { panel.put("测速节点", it.node) }

            val best = max(down?.mbps ?: 0.0, up?.mbps ?: 0.0)
            val plan = planMbps()
            if (plan > 0 && best > 0) {
                val ratio = best / plan * 100
                panel.put(
                    "占签约带宽",
                    String.format(Locale.US, "%.0f%%（签约 %d Mbps）", ratio, plan),
                    if (ratio >= 70) R.color.ok else R.color.warn
                )
            }
            val snap = env.wifi.snapshot()
            val linkSpeed = snap.linkSpeedMbps
            if (linkSpeed != null && best > 0) {
                panel.put(
                    "占协商速率",
                    String.format(Locale.US, "%.0f%%（协商 %d Mbps）", best / linkSpeed * 100, linkSpeed),
                    if (best / linkSpeed >= 0.3) R.color.ok else R.color.warn
                )
            }
            rebuildHints(ctx, hintBox, snap, best, plan)
        }

        // ---------- ④ 执行 ----------
        fun start(direction: String, upload: Boolean) {
            if (running) {
                toast("测速进行中，请稍候")
                return
            }
            val streams = (streamField.numberOrNull()?.toInt() ?: 4).coerceIn(1, 8)
            val downUrl = if (node.custom) customDown.value else node.downUrl
            val upUrl = if (node.custom) customUp.value else node.upUrl
            if (upload && upUrl.isNullOrBlank()) {
                toast("当前节点不支持上行，请切到 Cloudflare 或自定义")
                return
            }
            if (!upload && downUrl.isBlank()) {
                toast("请先填写下行测速地址")
                return
            }

            running = true
            bigValue.text = "— Mbps"
            progressText.text = "$direction 测速中（$streams 条连接，最多 10 秒）…"
            val nodeName = if (node.custom) "自定义" else node.name
            val url = if (upload) upUrl!! else downUrl

            val startNanos = System.nanoTime()
            val counters = Array(streams) { AtomicLong(0) }
            val done = AtomicBoolean(false)
            val peak = AtomicReference(0.0)
            val samples: MutableList<Pair<Long, Long>> = Collections.synchronizedList(mutableListOf())
            val perStreamBytes = max(48L * 1024 * 1024, 400L * 1024 * 1024 / streams)

            // 采样线程：每 200ms 汇总进度，同时记录 (耗时, 累计字节) 供稳态计算
            Async.io {
                while (!done.get()) {
                    val total = counters.sumOf { it.get() }
                    val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000
                    val mbps = mbpsOf(total, elapsedMs)
                    peak.accumulateAndGet(mbps) { a, b -> max(a, b) }
                    samples.add(elapsedMs to total)
                    Async.ui {
                        if (!isAdded) return@ui
                        bigValue.text = String.format(Locale.US, "%.1f Mbps", mbps)
                        progressText.text = buildString {
                            append("$direction 已传输 ${byteText(total)}")
                            append(" · ").append(String.format(Locale.US, "%.1f s", elapsedMs / 1000.0))
                            append(" · ").append(streams).append(" 连接")
                            append(" · 约 ").append(String.format(Locale.US, "%.1f MB/s", mbps / 8))
                        }
                    }
                    Thread.sleep(200)
                }
            }

            // 工作线程：并行打流，等待全部结束后收敛
            Async.io {
                val latch = CountDownLatch(streams)
                repeat(streams) { index ->
                    Async.io {
                        runCatching {
                            if (upload) {
                                probe.upload(
                                    url = url,
                                    payloadBytes = perStreamBytes,
                                    maxMillis = 10_000,
                                    onSample = { sample -> counters[index].set(sample.bytes) },
                                    shouldStop = { !running }
                                )
                            } else {
                                probe.download(
                                    url = url,
                                    maxBytes = perStreamBytes,
                                    maxMillis = 10_000,
                                    onSample = { sample -> counters[index].set(sample.bytes) },
                                    shouldStop = { !running }
                                )
                            }
                        }
                        latch.countDown()
                    }
                }
                latch.await()
                done.set(true)

                val total = counters.sumOf { it.get() }
                val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000
                val outcome = Outcome(
                    mbps = mbpsOf(total, elapsedMs),
                    steadyMbps = steadyRate(samples),
                    peakMbps = peak.get(),
                    bytes = total,
                    elapsedMs = elapsedMs,
                    node = nodeName,
                    error = if (total <= 0) "无数据，节点不可达或被限速" else null
                )

                Async.ui {
                    running = false
                    if (!isAdded) return@ui
                    if (upload) up = outcome else down = outcome
                    bigValue.text = if (outcome.error == null) Fmt.mbps(outcome.mbps) else "失败"
                    progressText.text = if (outcome.error == null) {
                        "$direction 完成：平均 ${Fmt.mbps(outcome.mbps)}，稳态 ${Fmt.mbps(outcome.steadyMbps)}，" +
                            "峰值 ${Fmt.mbps(outcome.peakMbps)}"
                    } else {
                        "$direction 失败：${outcome.error}"
                    }
                    refreshPanel()
                }
            }
        }

        val downButton = Ui.primaryButton(ctx, "下行测速") { start("下行", upload = false) }
        val upButton = Ui.primaryButton(ctx, "上行测速") { start("上行", upload = true) }

        root.add(
            Ui.section(
                ctx, "实时结果", Ui.column(ctx).apply {
                    add(bigValue, bottomDp = 4)
                    add(progressText)
                }
            ), bottomDp = 12
        )

        val buttonRow = Ui.row(ctx)
        buttonRow.addView(downButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        buttonRow.addView(
            upButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = ctx.dp(8)
            }
        )
        root.add(buttonRow, bottomDp = 10)
        root.add(Ui.secondaryButton(ctx, "停止测速") { running = false }, bottomDp = 12)
        root.add(panel, bottomDp = 12)
        root.add(hintBox, bottomDp = 12)

        // ---------- ⑤ 流量消耗（泡流量） ----------
        val burnSwitchView = SwitchCompat(ctx).apply {
            text = "开始消耗流量（仅 WiFi）"
            isChecked = false
            setPadding(0, ctx.dp(4), 0, ctx.dp(4))
        }
        val burnValueView = Ui.bigValue(ctx, "0 MB", "")
        val burnDetailView = Ui.caption(ctx, "未开启：开启后持续下载大文件消耗流量，仅在 WiFi 下生效")
        burnSwitch = burnSwitchView
        burnValue = burnValueView
        burnDetail = burnDetailView
        burnSwitchView.setOnCheckedChangeListener { _, checked ->
            if (checked) startBurn(ctx) else stopBurn()
        }

        root.add(
            Ui.section(
                ctx, "流量消耗（泡流量 · 仅 WiFi）", Ui.column(ctx).apply {
                    add(burnSwitchView, bottomDp = 6)
                    add(burnValueView, bottomDp = 4)
                    add(burnDetailView, bottomDp = 8)
                    add(
                        Ui.caption(
                            ctx,
                            "开启后 4 条连接循环下载国内大文件，持续消耗 WiFi 流量；关闭开关、离开本页或切到移动网络都会立即停止。" +
                                "与测速同时开启会拉低测速成绩，属正常现象。"
                        )
                    )
                }
            ), bottomDp = 12
        )

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "单位：1 Mbps = 0.125 MB/s，所以「2000 兆宽带」= 2000 Mbps = 250 MB/s。" +
                        "本工具显示的就是 Mbps，与运营商口径一致。\n" +
                        "测速结果 = 手机 ↔ 测速节点 的端到端带宽，包含 WiFi 链路与宽带线路：" +
                        "WiFi 协商速率只是物理层上限（实际吞吐约 40%~60%）；" +
                        "手机 WiFi 芯片通常也跑不满 2000M，验收 2000M 建议用有线千兆/2.5G 口设备复测。"
                )
            )
        )

        refreshPanel()
    }

    /** 稳态速率：剔除前 2 秒 TCP 慢启动窗口，用其后采样区间算速率。 */
    private fun steadyRate(samples: List<Pair<Long, Long>>): Double {
        val snapshot = synchronized(samples) { samples.toList() }
        if (snapshot.size < 4) return 0.0
        val warmupEnd = 2000L
        val after = snapshot.filter { it.first >= warmupEnd }
        if (after.size < 2) return 0.0
        val first = after.first()
        val last = after.last()
        val deltaBytes = last.second - first.second
        val deltaMs = last.first - first.first
        if (deltaMs <= 0 || deltaBytes <= 0) return 0.0
        return deltaBytes * 8.0 / deltaMs / 1000.0
    }

    /** 根据链路上限与实测结果给出瓶颈提示，避免"宽带 2000M 只测出 80M"式的困惑。 */
    private fun rebuildHints(ctx: Context, box: LinearLayout, snap: WifiSnapshot, best: Double, plan: Int) {
        box.removeAllViews()
        val hints = mutableListOf<String>()

        if (snap.transport != "WiFi" && snap.transport != "有线以太网") {
            hints.add("当前不是 WiFi/有线连接（${snap.transport}），测速结果不代表宽带能力。")
        }
        if (snap.frequencyMhz != null && snap.frequencyMhz!! < 3000) {
            hints.add("当前是 2.4 GHz 频段，实际吞吐通常只有 50~150 Mbps，测 1000M 以上宽带必须用 5 GHz/6 GHz。")
        }
        snap.linkSpeedMbps?.let { link ->
            if (link <= 300) {
                hints.add("WiFi 协商速率仅 $link Mbps，按 60% 折算上限约 ${(link * 0.6).toInt()} Mbps，测不到签约带宽属正常。先排查：是否 2.4G、路由器是否百兆口、网线是否只接了 4 芯。")
            }
        }
        if (plan > 0 && best > 0 && best / plan < 0.7) {
            hints.add("实测不足签约带宽 70%：检查光猫/路由器的 LAN·WAN 口是否为千兆或 2.5G、网线是否超五类以上 8 芯，并换一个国内节点复测。")
        }
        if (best > 0 && snap.transport == "WiFi" && (snap.linkSpeedMbps ?: 0) >= 400 && plan > 0 && best / plan < 0.5) {
            hints.add("WiFi 协商速率不低但实测偏低，多为测速节点链路（跨境/拥塞）导致，建议改用清华镜像节点复测。")
        }
        if (hints.isEmpty() && best > 0) {
            hints.add("链路表现正常。若要验收 2000M 级别宽带，请用支持 2.5G 网口的有线设备测试。")
        }

        box.add(
            Ui.section(
                ctx, "诊断提示", Ui.column(ctx).apply {
                    hints.forEach { line -> add(Ui.body(ctx, "·  $line"), bottomDp = 6) }
                }
            )
        )
    }

    override fun onToolStop() {
        running = false
        stopBurn()
    }

    private fun mbpsOf(bytes: Long, elapsedMs: Long): Double =
        if (elapsedMs <= 0) 0.0 else bytes * 8.0 / elapsedMs / 1000.0

    private fun byteText(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024 / 1024)
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private data class SpeedNode(
        val name: String,
        val downUrl: String,
        val upUrl: String?,
        val custom: Boolean = false
    )

    private companion object {
        const val TUNA_ISO =
            "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-releases/24.04/ubuntu-24.04.3-live-server-amd64.iso"

        /** 泡流量用的下载源与并发数。 */
        const val BURN_URL = TUNA_ISO
        const val BURN_STREAMS = 4

        val NODES = listOf(
            SpeedNode(
                name = "自动推荐",
                downUrl = TUNA_ISO,
                upUrl = "https://speed.cloudflare.com/__up"
            ),
            SpeedNode(
                name = "清华镜像",
                downUrl = TUNA_ISO,
                upUrl = null
            ),
            SpeedNode(
                name = "阿里云镜像",
                downUrl = "https://mirrors.aliyun.com/ubuntu/ls-lR.gz",
                upUrl = null
            ),
            SpeedNode(
                name = "Cloudflare",
                downUrl = "https://speed.cloudflare.com/__down?bytes=1000000000",
                upUrl = "https://speed.cloudflare.com/__up"
            ),
            SpeedNode(name = "自定义", downUrl = "", upUrl = null, custom = true)
        )
    }
}
