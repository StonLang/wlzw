package com.wlzw.toolbox.feature.tools.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import java.util.Locale

/** WiFi 现场信息：SSID/信号/信道/速率/IP/网关/DNS，附处置建议。 */
class WifiInfoFragment : ToolFragment() {

    private var container: LinearLayout? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { render() }

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val box = Ui.column(ctx)
        container = box

        root.add(box, bottomDp = 12)
        root.add(Ui.secondaryButton(ctx, "刷新信息") { render() }, bottomDp = 12)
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
    }

    private fun render() {
        val ctx = context ?: return
        val box = container ?: return
        val snapshot = env.wifi.snapshot()

        box.removeAllViews()
        val rows = Ui.column(ctx)
        rows.add(Ui.kv(ctx, "网络类型", snapshot.transport))
        rows.add(Ui.kv(ctx, "联网状态", if (snapshot.connected) "已联网" else "未联网",
            if (snapshot.connected) R.color.ok else R.color.bad))
        rows.add(Ui.kv(ctx, "SSID", snapshot.ssid ?: if (snapshot.ssidRestricted) "未授权读取" else "—"))
        snapshot.bssid?.let { rows.add(Ui.kv(ctx, "BSSID", it)) }

        snapshot.rssi?.let { rssi ->
            val (label, color) = signalLevel(rssi)
            rows.add(Ui.kv(ctx, "信号强度", String.format(Locale.US, "%d dBm（%s）", rssi, label), color))
            rows.add(Ui.kv(ctx, "建议", advice(rssi), color))
        }

        snapshot.frequencyMhz?.let { freq ->
            val band = if (freq < 3000) "2.4 GHz" else "5 GHz"
            val channel = channelOf(freq)
            rows.add(Ui.kv(ctx, "频段 / 信道", "$band / CH$channel"))
        }
        snapshot.linkSpeedMbps?.let { rows.add(Ui.kv(ctx, "协商速率", "$it Mbps")) }
        snapshot.ip?.let { rows.add(Ui.kv(ctx, "本机 IP", it)) }
        snapshot.gateway?.let { rows.add(Ui.kv(ctx, "网关", it)) }
        if (snapshot.dns.isNotEmpty()) rows.add(Ui.kv(ctx, "DNS", snapshot.dns.joinToString(" / ")))

        box.add(Ui.section(ctx, "现场信息", rows), bottomDp = 12)

        box.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "建议：千兆宽带请优先引导客户使用 5 GHz（近场、干扰少）；" +
                        "远场或穿墙场景再切 2.4 GHz。信道重叠严重时手动指定 1/6/11（2.4G）。"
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
