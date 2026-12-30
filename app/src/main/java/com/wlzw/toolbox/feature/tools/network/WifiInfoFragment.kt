package com.wlzw.toolbox.feature.tools.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.async.Async
import com.wlzw.toolbox.core.net.PublicIpInfo
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import java.util.Locale

/**
 * WiFi 现场信息：链路参数 + 本机地址 + 公网出口归属运营商，附处置建议。
 * 运营商判断分两路：蜂窝看 SIM 的 MCC/MNC；宽带看公网出口 IP 的 ISP/AS。
 */
class WifiInfoFragment : ToolFragment() {

    private var container: LinearLayout? = null
    private var publicInfo: PublicIpInfo? = null
    private var loadingPublic = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { render() }

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val box = Ui.column(ctx)
        container = box

        root.add(box, bottomDp = 12)
        root.add(
            Ui.secondaryButton(ctx, "刷新信息") {
                publicInfo = null
                loadPublicIp()
            }, bottomDp = 12
        )
        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "Android 8 以上读取 SSID/BSSID 需要定位权限，仅用于读取 WiFi 名称，不会上传任何数据；" +
                        "拒绝后仍可查看信号强度、速率与 IP 信息。"
                )
            )
        )

        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        render()
        loadPublicIp()
    }

    /** 公网出口查询走后台线程，避免"当前运营商"一行卡住界面。 */
    private fun loadPublicIp() {
        if (loadingPublic) return
        loadingPublic = true
        render()
        Async.io {
            val info = env.net.publicIp()
            Async.ui {
                loadingPublic = false
                if (!isAdded) return@ui
                publicInfo = info
                render()
            }
        }
    }

    private fun render() {
        val ctx = context ?: return
        val box = container ?: return
        val snap = env.wifi.snapshot()

        box.removeAllViews()

        // ① 链路与接入方式
        val rows = Ui.column(ctx)
        rows.add(Ui.kv(ctx, "网络类型", snap.transport))
        rows.add(
            Ui.kv(
                ctx, "联网状态", if (snap.connected) "已联网" else "未联网",
                if (snap.connected) R.color.ok else R.color.bad
            )
        )
        val access = when {
            snap.transport == "WiFi" -> "WiFi 接入（宽带归属见下方「公网出口」）"
            snap.simCarrier != null -> buildString {
                append("移动数据 · ${snap.simCarrier}")
                snap.cellularType?.let { append(" · ").append(it) }
            }
            else -> "—"
        }
        rows.add(Ui.kv(ctx, "接入运营商", access, R.color.ok))
        if (snap.ssid != null) {
            rows.add(Ui.kv(ctx, "SSID", snap.ssid))
        } else if (snap.ssidRestricted) {
            rows.add(Ui.kv(ctx, "SSID", "未授权读取", R.color.muted))
        }
        snap.bssid?.let { rows.add(Ui.kv(ctx, "BSSID", it)) }

        snap.rssi?.let { rssi ->
            val (label, color) = signalLevel(rssi)
            rows.add(Ui.kv(ctx, "信号强度", String.format(Locale.US, "%d dBm（%s）", rssi, label), color))
            rows.add(Ui.kv(ctx, "建议", advice(rssi), color))
        }
        snap.frequencyMhz?.let { freq ->
            val band = if (freq < 3000) "2.4 GHz" else "5 GHz"
            rows.add(Ui.kv(ctx, "频段 / 信道", "$band / CH${channelOf(freq)}"))
        }
        snap.linkSpeedMbps?.let { rows.add(Ui.kv(ctx, "协商速率", "$it Mbps")) }
        box.add(Ui.section(ctx, "现场信息", rows), bottomDp = 12)

        // ② 地址与配置
        val addrRows = Ui.column(ctx)
        snap.ip?.let { ip ->
            val suffix = snap.prefixLength?.let { "/$it" } ?: ""
            addrRows.add(Ui.kv(ctx, "本机 IPv4", "$ip$suffix"))
        }
        if (snap.ipv6.isNotEmpty()) {
            addrRows.add(Ui.kv(ctx, "本机 IPv6", snap.ipv6.take(2).joinToString("\n")))
        }
        snap.gateway?.let { addrRows.add(Ui.kv(ctx, "网关", it)) }
        if (snap.dns.isNotEmpty()) addrRows.add(Ui.kv(ctx, "DNS", snap.dns.joinToString(" / ")))
        addrRows.add(Ui.kv(ctx, "HTTP 代理", snap.httpProxy ?: "未设置"))
        if (snap.isVpn) addrRows.add(Ui.kv(ctx, "VPN", "已启用（测速/归属可能受影响）", R.color.warn))
        box.add(Ui.section(ctx, "本机地址与配置", addrRows), bottomDp = 12)

        // ③ 公网出口：判断宽带属于哪家运营商
        val pubRows = Ui.column(ctx)
        val pub = publicInfo
        when {
            pub == null || loadingPublic -> pubRows.add(Ui.kv(ctx, "状态", "查询公网出口中…", R.color.muted))
            pub.error != null -> pubRows.add(Ui.kv(ctx, "状态", pub.error, R.color.warn))
            else -> {
                pubRows.add(Ui.kv(ctx, "公网 IP", pub.ip))
                pubRows.add(
                    Ui.kv(
                        ctx, "归属运营商", pub.carrier ?: "未识别到四大运营商",
                        if (pub.carrier != null) R.color.ok else R.color.warn
                    )
                )
                val ispText = listOf(pub.isp, pub.asName).filter { it.isNotBlank() }.joinToString(" · ")
                if (ispText.isNotBlank()) pubRows.add(Ui.kv(ctx, "ISP / AS", ispText))
                if (pub.location.isNotBlank()) pubRows.add(Ui.kv(ctx, "出口归属地", pub.location))
            }
        }
        box.add(Ui.section(ctx, "公网出口（宽带归属）", pubRows), bottomDp = 12)

        box.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "宽带归属由公网出口 IP 判定，反映的是「这条宽带是谁的出口」；" +
                        "若与套餐不符，多为代理/VPN、企业专线或运营商 CGNAT 出口复用。\n" +
                        "建议：千兆宽带优先用 5 GHz（近场、干扰少）；远场或穿墙再切 2.4 GHz，" +
                        "信道重叠严重时手动指定 1/6/11。"
                )
            )
        )
    }

    private fun signalLevel(rssi: Int): Pair<String, Int> = when {
        rssi >= -50 -> "极佳" to R.color.ok
        rssi >= -60 -> "良好" to R.color.ok
        rssi >= -70 -> "一般" to R.color.warn
        rssi >= -80 -> "较弱" to R.color.warn
        else -> "极弱" to R.color.bad
    }

    private fun advice(rssi: Int): String = when {
        rssi >= -60 -> "信号良好，可直接测速验收"
        rssi >= -70 -> "可用，建议靠近 AP 或调整摆放位置"
        rssi >= -80 -> "偏弱，易掉速，建议加 AP 或改用 2.4G"
        else -> "极弱，基本不可用，需重做覆盖"
    }

    private fun channelOf(freqMhz: Int): Int =
        if (freqMhz < 3000) (freqMhz - 2407) / 5 else (freqMhz - 5000) / 5
}
