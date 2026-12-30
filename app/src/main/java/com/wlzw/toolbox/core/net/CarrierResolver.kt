package com.wlzw.toolbox.core.net

import android.telephony.TelephonyManager

/**
 * 运营商归属解析：
 * 1) 蜂窝侧：SIM 的 MCC/MNC 静态映射（无需读手机状态权限）；
 * 2) 宽带侧：公网出口 IP 的 ISP/AS 名称归一化到四大运营商。
 */
object CarrierResolver {

    private val MCC_MNC = mapOf(
        "46000" to "中国移动", "46002" to "中国移动", "46004" to "中国移动",
        "46007" to "中国移动", "46008" to "中国移动", "46013" to "中国移动",
        "46001" to "中国联通", "46006" to "中国联通", "46009" to "中国联通",
        "46003" to "中国电信", "46005" to "中国电信", "46011" to "中国电信",
        "46012" to "中国电信", "46015" to "中国广电", "46016" to "中国广电"
    )

    fun fromMccMnc(mccMnc: String?): String? = MCC_MNC[mccMnc?.take(5)]

    fun simCarrier(tm: TelephonyManager?): String? {
        if (tm == null) return null
        fromMccMnc(runCatching { tm.simOperator }.getOrNull())?.let { return it }
        val name = runCatching { tm.simOperatorName }.getOrNull()
        return name?.takeIf { it.isNotBlank() }
    }

    fun cellularType(tm: TelephonyManager?): String? {
        if (tm == null) return null
        val type = runCatching { tm.dataNetworkType }.getOrNull() ?: return null
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G"
            TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_UMTS,
            TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A,
            TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
            TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_GSM, TelephonyManager.NETWORK_TYPE_CDMA,
            TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_IDEN -> "2G"
            else -> null
        }
    }

    /** 把 ISP/组织/AS 名称归一化成"是哪家运营商"。 */
    fun normalize(isp: String?, org: String?, asName: String?): String? {
        val text = listOfNotNull(isp, org, asName).joinToString(" ")
        if (text.isBlank()) return null
        return when {
            text.contains("电信") || text.contains("telecom", true) -> "中国电信"
            text.contains("联通") || text.contains("unicom", true) -> "中国联通"
            text.contains("移动") || text.contains("mobile", true) -> "中国移动"
            text.contains("广电") || text.contains("radio and television", true) -> "中国广电"
            text.contains("铁通") -> "中国铁通（移动）"
            text.contains("教育") || text.contains("cernet", true) -> "教育网"
            text.contains("科技网") || text.contains("cstnet", true) -> "科技网"
            else -> null
        }
    }
}
