package com.wlzw.toolbox.core.net

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Random

/** 基于 Socket / HttpURLConnection 的零依赖实现。 */
class AndroidNetworkProbe : NetworkProbe {

    override fun publicIp(): PublicIpInfo {
        queryPublicIpFrom("http://ip-api.com/json/?lang=zh-CN&fields=status,message,country,regionName,city,isp,as,query")
            ?.let { return it }
        queryPublicIpFrom("https://ipinfo.io/json")
            ?.let { return it }
        return PublicIpInfo("", "", "", "", "公网出口查询失败，请检查网络")
    }

    /** 依次尝试两个免鉴权的公网 IP 接口，成功返回解析结果，失败返回 null 以便换源。 */
    private fun queryPublicIpFrom(endpoint: String): PublicIpInfo? {
        return try {
            val conn = URL(endpoint).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.setRequestProperty("User-Agent", "WlzwToolbox/1.0")
            try {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val ip = json.optString("query").ifBlank { json.optString("ip") }
                if (ip.isBlank()) return null
                val isp = json.optString("isp").ifBlank { json.optString("org") }
                val asName = json.optString("as")
                val location = listOf(
                    json.optString("country"),
                    json.optString("regionName"),
                    json.optString("region"),
                    json.optString("city")
                ).filter { it.isNotBlank() }.distinct().joinToString(" ")
                PublicIpInfo(ip = ip, isp = isp, asName = asName, location = location)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    override fun tcpRtt(host: String, port: Int, timeoutMs: Int): Long? {
        val start = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            (System.nanoTime() - start) / 1_000_000
        } catch (e: IOException) {
            null
        }
    }

    override fun resolve(host: String): DnsResult {
        val start = System.nanoTime()
        return try {
            val list = InetAddress.getAllByName(host).map { it.hostAddress ?: "" }.filter { it.isNotEmpty() }
            val cost = (System.nanoTime() - start) / 1_000_000
            if (list.isEmpty()) DnsResult(host, emptyList(), cost, "无解析结果")
            else DnsResult(host, list, cost)
        } catch (e: Exception) {
            DnsResult(host, emptyList(), (System.nanoTime() - start) / 1_000_000, e.message ?: "解析失败")
        }
    }

    override fun download(
        url: String,
        maxBytes: Long,
        maxMillis: Long,
        onSample: (SpeedSample) -> Unit,
        shouldStop: () -> Boolean
    ): SpeedResult {
        var conn: HttpURLConnection? = null
        val start = System.nanoTime()
        var total = 0L
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "WlzwToolbox/1.0")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return SpeedResult(total, elapsedMs(start), "HTTP $code")
            }
            val buffer = ByteArray(64 * 1024)
            var lastSample = System.nanoTime()
            conn.inputStream.use { input ->
                while (true) {
                    if (shouldStop()) break
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    val now = System.nanoTime()
                    if (now - lastSample >= 200_000_000L) {
                        lastSample = now
                        onSample(SpeedSample(total, elapsedMs(start)))
                    }
                    if (total >= maxBytes) break
                    if (elapsedMs(start) >= maxMillis) break
                }
            }
            return SpeedResult(total, elapsedMs(start))
        } catch (e: Exception) {
            return SpeedResult(total, elapsedMs(start), e.message ?: "下载失败")
        } finally {
            conn?.disconnect()
        }
    }

    override fun upload(
        url: String,
        payloadBytes: Long,
        maxMillis: Long,
        onSample: (SpeedSample) -> Unit,
        shouldStop: () -> Boolean
    ): SpeedResult {
        var conn: HttpURLConnection? = null
        val start = System.nanoTime()
        var sent = 0L
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 15000
                doOutput = true
                setFixedLengthStreamingMode(payloadBytes.toInt())
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("User-Agent", "WlzwToolbox/1.0")
            }
            val chunk = ByteArray(64 * 1024).also { Random().nextBytes(it) }
            var lastSample = System.nanoTime()
            conn.outputStream.use { out ->
                while (sent < payloadBytes) {
                    if (shouldStop()) break
                    if (elapsedMs(start) >= maxMillis) break
                    val size = minOf(chunk.size.toLong(), payloadBytes - sent).toInt()
                    out.write(chunk, 0, size)
                    sent += size
                    val now = System.nanoTime()
                    if (now - lastSample >= 200_000_000L) {
                        lastSample = now
                        onSample(SpeedSample(sent, elapsedMs(start)))
                    }
                }
                out.flush()
            }
            // 读取响应，确保服务端接收完成
            runCatching { conn.inputStream?.close() }
            runCatching { conn.responseCode }
            return SpeedResult(sent, elapsedMs(start))
        } catch (e: Exception) {
            return SpeedResult(sent, elapsedMs(start), e.message ?: "上传失败")
        } finally {
            conn?.disconnect()
        }
    }

    private fun elapsedMs(startNano: Long): Long = (System.nanoTime() - startNano) / 1_000_000
}
