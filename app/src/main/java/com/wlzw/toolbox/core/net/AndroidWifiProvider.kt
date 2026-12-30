package com.wlzw.toolbox.core.net

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * 基于 ConnectivityManager + WifiManager 的实现。
 * Android 8+ 读取 SSID/BSSID 需要定位权限，缺失时降级返回占位值并标记 ssidRestricted。
 */
class AndroidWifiProvider(private val context: Context) : WifiProvider {

    override fun snapshot(): WifiSnapshot {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }

        val transport = when {
            caps == null -> "无网络"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "有线以太网"
            else -> "其他"
        }

        var ssid: String? = null
        var bssid: String? = null
        var rssi: Int? = null
        var linkSpeed: Int? = null
        var frequency: Int? = null
        var restricted = false

        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            val wm = context.applicationContext.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")
            val info = wm?.connectionInfo
            if (info != null) {
                val rawSsid = info.ssid?.replace("\"", "")
                if (rawSsid.isNullOrBlank() || rawSsid.contains("<unknown>")) {
                    restricted = !hasLocationPermission()
                } else {
                    ssid = rawSsid
                }
                bssid = info.bssid?.takeIf { it != "02:00:00:00:00:00" }
                rssi = info.rssi
                linkSpeed = info.linkSpeed.takeIf { it > 0 }
                frequency = info.frequency.takeIf { it > 0 }
            }
        }

        var ip: String? = null
        var prefixLength: Int? = null
        var gateway: String? = null
        val dns = mutableListOf<String>()
        val ipv6 = mutableListOf<String>()
        var httpProxy: String? = null
        network?.let { n ->
            val lp = cm?.getLinkProperties(n)
            lp?.linkAddresses?.firstOrNull { !it.address.isLoopbackAddress && it.address.address.size == 4 }
                ?.let {
                    ip = it.address.hostAddress
                    prefixLength = it.prefixLength
                }
            lp?.linkAddresses?.forEach { link ->
                if (link.address.address.size == 16 && !link.address.isLoopbackAddress && !link.address.isLinkLocalAddress) {
                    link.address.hostAddress?.let { v6 -> ipv6.add(v6.substringBefore('%')) }
                }
            }
            lp?.routes?.firstOrNull { it.isDefaultRoute && it.gateway != null }
                ?.let { gateway = it.gateway?.hostAddress }
            lp?.dnsServers?.forEach { d -> d.hostAddress?.let { dns.add(it) } }
            lp?.httpProxy?.let { proxy ->
                httpProxy = if (proxy.port > 0) "${proxy.host}:${proxy.port}" else proxy.host
            }
        }

        val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        val telephony = context.getSystemService(TelephonyManager::class.java)
        val simCarrier = CarrierResolver.simCarrier(telephony)
        val cellularType = if (isCellular) CarrierResolver.cellularType(telephony) else null

        return WifiSnapshot(
            connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            transport = transport,
            ssid = ssid,
            bssid = bssid,
            rssi = rssi,
            linkSpeedMbps = linkSpeed,
            frequencyMhz = frequency,
            ip = ip,
            gateway = gateway,
            dns = dns,
            ssidRestricted = restricted,
            prefixLength = prefixLength,
            ipv6 = ipv6,
            httpProxy = httpProxy,
            isVpn = isVpn,
            simCarrier = simCarrier,
            cellularType = cellularType
        )
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
}
