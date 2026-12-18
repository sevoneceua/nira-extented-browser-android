package com.prirai.android.nira.proxy

import java.io.IOException

/** What the outside world sees for a connection: exit IP and where it is. */
data class GeoInfo(
    val ip: String,
    val countryCode: String = "",
    val country: String = "",
    val city: String = "",
    val timezone: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
)

/** The geo, or the reason none of the test points gave one ([proxyDown]: the tunnel itself did not open). */
data class GeoResult(val info: GeoInfo?, val why: String = "", val proxyDown: Boolean = false)

/**
 * Looks up exit IP, country, time zone and coordinates through whatever tunnel [open] provides
 * (a proxy of the profile, or the gateway). Uses plain HTTP so that no TLS is needed in the
 * tunnel. First ip-api.com (full data); then Cloudflare's trace and two plain-IP services (IP and
 * country only, or IP only), so one rate-limited or filtered service does not blind the check.
 *
 * Two things the old version got wrong, and both read as "the proxy is broken":
 * - it waited for the server to close the connection, and a tunnel that does not pass the close
 *   on (some local proxy cores) ran into the timeout and threw away a complete answer: the reply
 *   is now read until its Content-Length / last chunk, and a partial one is still used;
 * - every failure collapsed into null, so a proxy that refused the connection and a proxy that
 *   worked but could not reach the test server produced the same message: [lookupDetailed] says
 *   which one it was and what each test point answered.
 */
object GeoLookup {
    /** Kept short on purpose: a slow GEO endpoint must not pass itself on as the proxy's latency. */
    private const val TIMEOUT_MS = 3000
    private const val MAX_REPLY_BYTES = 64 * 1024

    private class Point(val name: String, val host: String, val path: String, val parse: (String) -> GeoInfo?)

    private val POINTS = listOf(
        Point("ip-api", "ip-api.com", "/json/?fields=status,country,countryCode,city,timezone,lat,lon,query", ::parseIpApi),
        // the next two also carry the time zone, which the profile's JS time is set from
        Point("ipinfo", "ipinfo.io", "/json", ::parseIpInfo),
        Point("worldtime", "worldtimeapi.org", "/api/ip", ::parseWorldTime),
        Point("cloudflare", "cp.cloudflare.com", "/cdn-cgi/trace", ::parseTrace),
        Point("ipify", "api.ipify.org", "/?format=json", ::parseIpOnly),
        Point("icanhazip", "icanhazip.com", "/", ::parseIpOnly),
    )

    fun lookup(open: (host: String, port: Int) -> Tunnel): GeoInfo? = lookupDetailed(open).info

    fun lookupDetailed(open: (host: String, port: Int) -> Tunnel): GeoResult {
        val reasons = ArrayList<String>()
        for (point in POINTS) {
            when (val r = fetch(open, point.host, point.path)) {
                is Fetched.Body -> {
                    val geo = point.parse(r.text)
                    if (geo != null) return GeoResult(geo)
                    reasons += "${point.name}: no address in the answer"
                }

                is Fetched.Failed -> {
                    reasons += "${point.name}: ${r.reason}"
                    // the tunnel itself is down: three more attempts would only repeat the wait
                    if (r.proxyDown) return GeoResult(null, reasons.joinToString("; ").take(200), proxyDown = true)
                }
            }
        }
        return GeoResult(null, reasons.joinToString("; ").take(200))
    }

    private sealed interface Fetched {
        class Body(val text: String) : Fetched
        class Failed(val reason: String, val proxyDown: Boolean = false) : Fetched
    }

    private fun fetch(open: (String, Int) -> Tunnel, host: String, path: String): Fetched {
        val tunnel = try {
            open(host, 80)
        } catch (e: UpstreamException) {
            return Fetched.Failed("connect: " + (e.message ?: e.kind.name).take(60), e.kind == UpstreamException.Kind.UPSTREAM_DOWN)
        } catch (e: AllUpstreamsDownException) {
            return Fetched.Failed("connect: " + (e.message ?: "no working proxy").take(60), true)
        } catch (e: IOException) {
            return Fetched.Failed("connect: " + describe(e))
        }
        return tunnel.use { t ->
            try {
                t.setReadTimeout(TIMEOUT_MS)
                t.output.write("GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: NiraEx/1.0\r\nAccept: */*\r\nConnection: close\r\n\r\n".toByteArray())
                t.output.flush()
            } catch (e: IOException) {
                return@use Fetched.Failed("send: " + describe(e))
            }
            val received = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            val until = System.currentTimeMillis() + 2L * TIMEOUT_MS
            var error: String? = null
            while (received.size() < MAX_REPLY_BYTES && System.currentTimeMillis() < until) {
                val n = try {
                    t.input.read(chunk)
                } catch (e: IOException) {
                    error = describe(e)
                    break
                }
                if (n < 0) break
                received.write(chunk, 0, n)
                if (isComplete(received.toByteArray())) break
            }
            reply(received.toByteArray(), error)
        }
    }

    private fun describe(e: IOException): String =
        if (e is java.net.SocketTimeoutException) "timeout" else (e.message ?: e.javaClass.simpleName).take(40)

    /** True once the head and the whole body announced by it are in. Without either, only EOF ends it. */
    internal fun isComplete(bytes: ByteArray): Boolean {
        val text = String(bytes, Charsets.ISO_8859_1)
        val split = text.indexOf("\r\n\r\n")
        if (split < 0) return false
        val head = text.substring(0, split).lowercase()
        val bodyLength = bytes.size - (split + 4)
        val length = Regex("content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            length != null -> bodyLength >= length
            head.contains("transfer-encoding: chunked") -> text.endsWith("0\r\n\r\n")
            else -> false
        }
    }

    private fun reply(bytes: ByteArray, error: String?): Fetched {
        if (bytes.isEmpty()) return Fetched.Failed(error ?: "closed without an answer")
        val text = bytes.toString(Charsets.UTF_8)
        if (!text.startsWith("HTTP/1.")) return Fetched.Failed("not http")
        val status = text.lineSequence().first().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        if (status !in 200..299) return Fetched.Failed("http $status")
        val body = text.substringAfter("\r\n\r\n", "")
        return if (body.isBlank()) Fetched.Failed(error ?: "empty answer") else Fetched.Body(body)
    }

    private fun parseTrace(body: String): GeoInfo? {
        val map = body.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1].trim() } }.toMap()
        val ip = map["ip"] ?: return null
        return GeoInfo(ip = ip, countryCode = map["loc"] ?: "")
    }

    private val IPV4 = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
    private val IPV6 = Regex("\\b(?:[0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{1,4}\\b")

    private fun parseIpOnly(body: String): GeoInfo? {
        val ip = (IPV4.find(body) ?: IPV6.find(body))?.value ?: return null
        return GeoInfo(ip = ip)
    }

    internal fun parseIpApi(body: String): GeoInfo? {
        if (jsonString(body, "status") != "success") return null
        val ip = jsonString(body, "query") ?: return null
        return GeoInfo(
            ip = ip,
            countryCode = jsonString(body, "countryCode") ?: "",
            country = jsonString(body, "country") ?: "",
            city = jsonString(body, "city") ?: "",
            timezone = jsonString(body, "timezone") ?: "",
            lat = jsonNumber(body, "lat"),
            lon = jsonNumber(body, "lon"),
        )
    }

    internal fun parseIpInfo(body: String): GeoInfo? {
        val ip = jsonString(body, "ip") ?: return null
        val loc = jsonString(body, "loc")?.split(',')
        return GeoInfo(
            ip = ip,
            countryCode = jsonString(body, "country") ?: "",
            city = jsonString(body, "city") ?: "",
            timezone = jsonString(body, "timezone") ?: "",
            lat = loc?.getOrNull(0)?.toDoubleOrNull(),
            lon = loc?.getOrNull(1)?.toDoubleOrNull(),
        )
    }

    internal fun parseWorldTime(body: String): GeoInfo? {
        val zone = jsonString(body, "timezone") ?: return null
        val ip = jsonString(body, "client_ip") ?: return null
        return GeoInfo(ip = ip, timezone = zone)
    }

    private fun jsonString(body: String, key: String): String? =
        Regex("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1)

    private fun jsonNumber(body: String, key: String): Double? =
        Regex("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").find(body)?.groupValues?.get(1)?.toDoubleOrNull()
}
