package com.wlzw.toolbox.core.net

/**
 * 当前网络快照：字段全部可空表示"取不到"。
 * 除链路参数外，还带上蜂窝侧归属（SIM 运营商/制式），便于现场判断"走的是哪家网"。
 */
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
    val ssidRestricted: Boolean = false,
    /** 子网前缀长度，例如 /24 里的 24。 */
    val prefixLength: Int? = null,
    /** 本机 IPv6 地址（不含链路本地）。 */
    val ipv6: List<String> = emptyList(),
    /** HTTP 代理，未设置为 null。 */
    val httpProxy: String? = null,
    val isVpn: Boolean = false,
    /** SIM 卡归属运营商（不依赖读手机状态权限的兜底映射）。 */
    val simCarrier: String? = null,
    /** 蜂窝制式：5G / 4G / 3G / 2G，仅移动数据时有意义。 */
    val cellularType: String? = null
)

/** 当前网络信息能力接口，便于替换实现与单测。 */
interface WifiProvider {
    fun snapshot(): WifiSnapshot
}
