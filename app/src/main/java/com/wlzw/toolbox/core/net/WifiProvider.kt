package com.wlzw.toolbox.core.net

/** WiFi 现场快照，字段全部可空表示"取不到"。 */
data class WifiSnapshot(
    val connected: Boolean,
    val transport: String,
    val ssid: String?,
    val bssid: String?,
    val rssi: Int?,
    val linkSpeedMbps: Int?,
    val frequencyMhz: Int?,
    val ip: String?,
    val gateway: String?,
    val dns: List<String>,
    val ssidRestricted: Boolean = false
)

/** WiFi 信息能力接口，便于替换实现与单测。 */
interface WifiProvider {
    fun snapshot(): WifiSnapshot
}
