package com.wlzw.toolbox.feature.tools.network

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.async.Async
import com.wlzw.toolbox.core.net.NetworkProbe
import com.wlzw.toolbox.core.net.Stats
import com.wlzw.toolbox.core.ui.Fmt
import com.wlzw.toolbox.core.ui.ResultPanel
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.numberOrNull
import com.wlzw.toolbox.core.ui.value
import java.util.Locale

/**
 * 延迟 / 抖动 / 丢包测试。
 * 采用 TCP 建连 RTT（免 root、不需要 ICMP 权限），对 host:port 连续探测。
 */
class LatencyFragment : ToolFragment() {

    @Volatile
    private var running = false

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val targetField = Ui.field(ctx, "目标地址", hint = "IP 或域名", initial = "114.114.114.114")
        val portField = Ui.numberField(ctx, "目标端口", "TCP", "53", decimal = false)
        val countField = Ui.numberField(ctx, "探测次数", "次", "20", decimal = false)
        val intervalField = Ui.numberField(ctx, "间隔", "ms", "400", decimal = false)

        val status = Ui.body(ctx, "未开始")
        val recent = Ui.caption(ctx, "最近结果：—")
        val panel = ResultPanel(ctx)

        val startButton = Ui.primaryButton(ctx, "开始探测") {
            start(
                probe = env.net,
                host = targetField.value.ifBlank { "114.114.114.114" },
                port = (portField.numberOrNull()?.toInt() ?: 53).coerceIn(1, 65535),
                count = (countField.numberOrNull()?.toInt() ?: 20).coerceIn(1, 200),
                interval = (intervalField.numberOrNull()?.toLong() ?: 400L).coerceIn(100, 3000),
                status = status,
                recent = recent,
                panel = panel
            )
        }
        val stopButton = Ui.secondaryButton(ctx, "停止") { running = false }

        root.add(
            Ui.section(
                ctx, "探测参数", Ui.column(ctx).apply {
                    add(targetField)
                    add(portField)
                    add(countField)
                    add(intervalField)
                    add(startButton, bottomDp = 8)
                    add(stopButton)
                }
            ), bottomDp = 12
        )

        root.add(panel, bottomDp = 12)

        root.add(
            Ui.section(
                ctx, "状态", Ui.column(ctx).apply {
                    add(status, bottomDp = 6)
                    add(recent)
                }
            ), bottomDp = 12
        )

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "说明：TCP 建连 RTT 约等于网络往返时延，比 ping 更接近真实上网体验；" +
                        "目标需开放该端口，常用 53（DNS）、443（HTTPS）、80（HTTP）。" +
                        "运营商网络对 ICMP 常有限速或丢弃，故本工具不使用 ICMP。"
                )
            )
        )
    }

    override fun onToolStop() {
        running = false
    }

    private fun start(
        probe: NetworkProbe,
        host: String,
        port: Int,
        count: Int,
        interval: Long,
        status: TextView,
        recent: TextView,
        panel: ResultPanel
    ) {
        if (running) {
            toast("正在探测中，请先停止")
            return
        }
        running = true
        panel.clear()
        status.text = "探测中：$host:$port"

        Async.io {
            val samples = mutableListOf<Long>()
            var sent = 0
            for (index in 1..count) {
                if (!running) break
                val rtt = probe.tcpRtt(host, port, 1500)
                sent++
                if (rtt != null) samples.add(rtt)
                Async.ui {
                    if (!isAdded) return@ui
                    status.text = "已探测 $sent / $count，成功 ${samples.size}"
                    recent.text = "最近结果：" + (rtt?.let { "$it ms" } ?: "超时")
                    panel.put("丢包率", lossText(sent, samples.size), if (samples.size == sent) R.color.ok else R.color.warn)
                    if (samples.isNotEmpty()) {
                        panel.put("平均延迟", Fmt.ms(Stats.avg(samples).toLong()))
                        panel.put("抖动", String.format(Locale.US, "%.1f ms", Stats.jitter(samples)))
                    }
                }
                if (index < count && running) Thread.sleep(interval)
            }
            Async.ui {
                if (!isAdded) return@ui
                running = false
                if (samples.isEmpty()) {
                    status.text = "全部超时：目标不可达或端口未开放"
                    panel.put("结论", "不可达", R.color.bad)
                    return@ui
                }
                panel.put("发送 / 成功", "$sent / ${samples.size}")
                panel.put("最小", Fmt.ms(Stats.min(samples)))
                panel.put("平均", Fmt.ms(Stats.avg(samples).toLong()))
                panel.put("最大", Fmt.ms(Stats.max(samples)))
                panel.put("抖动", String.format(Locale.US, "%.1f ms", Stats.jitter(samples)))
                panel.put("丢包率", lossText(sent, samples.size), if (samples.size == sent) R.color.ok else R.color.warn)
                status.text = "探测完成（$sent 次）"
            }
        }
    }

    private fun lossText(sent: Int, ok: Int): String {
        if (sent == 0) return "—"
        val loss = (sent - ok) * 100.0 / sent
        return String.format(Locale.US, "%.0f%%（%d/%d）", loss, sent - ok, sent)
    }
}
