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
import com.wlzw.toolbox.core.ui.value
import java.util.Locale

/**
 * 一键体检：网络类型 → WiFi 信号 → 网关 → DNS → 外网 → 稳定性，逐步给结论。
 * 每一步只依赖 core.net 的能力接口，便于替换实现。
 */
class DiagnoseFragment : ToolFragment() {

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val domainField = Ui.field(ctx, "DNS 解析域名", initial = "www.baidu.com")
        val panel = ResultPanel(ctx)
        val verdict = Ui.body(ctx, "点击下方按钮开始体检，依次检测 6 项。")

        root.add(
            Ui.section(ctx, "体检目标", Ui.column(ctx).apply { add(domainField) }),
            bottomDp = 12
        )
        root.add(Ui.primaryButton(ctx, "开始一键体检") { diagnose(domainField.value, panel, verdict) }, bottomDp = 12)
        root.add(panel, bottomDp = 12)
        root.add(Ui.section(ctx, "结论", verdict), bottomDp = 12)
        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "体检为只读取证，不会修改任何配置。判定顺序：先看有没有网（网络类型/网关），" +
                        "再看域名能否解析（DNS），最后看外网连通与抖动丢包。"
                )
            )
        )
    }

    private fun diagnose(domainInput: String, panel: ResultPanel, verdict: TextView) {
        val domain = domainInput.ifBlank { "www.baidu.com" }
        val probe: NetworkProbe = env.net
        val wifi = env.wifi

        verdict.text = "体检中…"
        panel.clear()

        Async.io {
            fun publish(key: String, value: String, color: Int = R.color.text_primary) {
                Async.ui { if (isAdded) panel.put(key, value, color) }
            }

            val snapshot = wifi.snapshot()
            publish("网络类型", "${snapshot.transport}｜${if (snapshot.connected) "已联网" else "未联网"}")
            if (snapshot.ssid != null) publish("WiFi", snapshot.ssid!!)

            if (snapshot.rssi != null) {
                val rssi = snapshot.rssi!!
                val (label, color) = signalLevel(rssi)
                publish("信号强度", "$rssi dBm（$label）", color)
            } else {
                publish("信号强度", "非 WiFi 或未授权读取", R.color.muted)
            }

            val gateway = snapshot.gateway
            if (gateway == null) {
                publish("网关可达", "未获取到网关", R.color.bad)
            } else {
                val rtt = probe.tcpRtt(gateway, 80, 900) ?: probe.tcpRtt(gateway, 53, 900)
                if (rtt == null) publish("网关可达", "$gateway 不可达", R.color.bad)
                else publish("网关可达", "$gateway ${rtt}ms", if (rtt > 50) R.color.warn else R.color.ok)
            }

            val dns = probe.resolve(domain)
            if (dns.ok) {
                publish("DNS 解析", "${dns.costMs}ms → ${dns.addresses.first()}", if (dns.costMs > 200) R.color.warn else R.color.ok)
            } else {
                publish("DNS 解析", "失败（${dns.error}）", R.color.bad)
            }

            val internet = probe.tcpRtt(domain, 443, 2500)
            if (internet == null) publish("外网连通", "不可达（$domain:443）", R.color.bad)
            else publish("外网连通", "$domain:443 ${internet}ms", if (internet > 200) R.color.warn else R.color.ok)

            val samples = mutableListOf<Long>()
            var sent = 0
            if (internet != null) {
                repeat(6) {
                    sent++
                    probe.tcpRtt(domain, 443, 2000)?.let { samples.add(it) }
                    Thread.sleep(150)
                }
                val loss = if (sent == 0) 0.0 else (sent - samples.size) * 100.0 / sent
                val jitter = Stats.jitter(samples)
                publish(
                    "稳定性",
                    String.format(Locale.US, "丢包 %.0f%%｜抖动 %.0fms", loss, jitter),
                    if (loss > 0 || jitter > 60) R.color.warn else R.color.ok
                )
            }

            val conclusion = buildConclusion(
                connected = snapshot.connected,
                gatewayReachable = gateway != null,
                dnsOk = dns.ok,
                internetOk = internet != null
            )

            Async.ui {
                if (!isAdded) return@ui
                verdict.text = conclusion
            }
        }
    }

    private fun buildConclusion(
        connected: Boolean,
        gatewayReachable: Boolean,
        dnsOk: Boolean,
        internetOk: Boolean
    ): String = when {
        !connected -> "结论：设备本身没有联网。先确认 WiFi 已连接或网线插好，再复查光猫 WAN 灯状态。"
        !gatewayReachable -> "结论：网关不可达。多为光猫/路由器未取到地址或本机未连入该局域网，建议重启光猫并复核 IP 获取方式。"
        !dnsOk -> "结论：网关正常但 DNS 解析失败。优先检查光猫/路由器的 DNS 配置，可临时改为 114.114.114.114 或 223.5.5.5 验证。"
        !internetOk -> "结论：能通网关但外网不通。多为宽带账号（PPPoE）异常、欠费停机或上联故障，检查光猫 WAN 连接状态与账号。"
        else -> "结论：链路基本正常。若客户仍反映慢，请继续用「宽带测速」与「延迟丢包」定位是带宽不足还是链路抖动。"
    }

    private fun signalLevel(rssi: Int): Pair<String, Int> = when {
        rssi >= -50 -> "极佳" to R.color.ok
        rssi >= -60 -> "良好" to R.color.ok
        rssi >= -70 -> "一般" to R.color.warn
        rssi >= -80 -> "较弱" to R.color.warn
        else -> "极弱" to R.color.bad
    }
}
