package com.wlzw.toolbox.core.net

/** DNS 解析结果。 */
data class DnsResult(
    val host: String,
    val addresses: List<String>,
    val costMs: Long,
    val error: String? = null
) {
    val ok: Boolean get() = error == null && addresses.isNotEmpty()
}

/** 传输进度采样 / 结果。 */
data class SpeedSample(val bytes: Long, val elapsedMs: Long) {
    val mbps: Double
        get() = if (elapsedMs <= 0) 0.0 else bytes * 8.0 / elapsedMs / 1000.0
}

data class SpeedResult(
    val bytes: Long,
    val elapsedMs: Long,
    val error: String? = null
) {
    val ok: Boolean get() = error == null
    val mbps: Double
        get() = if (elapsedMs <= 0) 0.0 else bytes * 8.0 / elapsedMs / 1000.0
}

/** 公网出口信息（用于判断宽带/流量归属运营商）。 */
data class PublicIpInfo(
    val ip: String,
    val isp: String,
    val asName: String,
    val location: String,
    val error: String? = null
) {
    val ok: Boolean get() = error == null
    val carrier: String? get() = CarrierResolver.normalize(isp, null, asName)
}

/**
 * 网络探测能力接口。工具只依赖此接口，具体实现（Socket/HttpURLConnection）可替换、可 mock。
 */
interface NetworkProbe {

    /** 查询公网出口 IP 与运营商归属，失败时返回带 error 的结果。 */
    fun publicIp(): PublicIpInfo

    /** TCP 建连往返耗时（毫秒），失败返回 null。免 root 的延迟测量方式。 */
    fun tcpRtt(host: String, port: Int, timeoutMs: Int = 1500): Long?

    fun resolve(host: String): DnsResult

    /**
     * HTTP 下载测速。[onSample] 会被定期回调（后台线程），[shouldStop] 返回 true 时提前结束。
     */
    fun download(
        url: String,
        maxBytes: Long = 60L * 1024 * 1024,
        maxMillis: Long = 12_000,
        onSample: (SpeedSample) -> Unit = {},
        shouldStop: () -> Boolean = { false }
    ): SpeedResult

    /**
     * HTTP 上传测速，发送 [payloadBytes] 字节随机数据。
     */
    fun upload(
        url: String,
        payloadBytes: Long = 15L * 1024 * 1024,
        maxMillis: Long = 12_000,
        onSample: (SpeedSample) -> Unit = {},
        shouldStop: () -> Boolean = { false }
    ): SpeedResult
}
