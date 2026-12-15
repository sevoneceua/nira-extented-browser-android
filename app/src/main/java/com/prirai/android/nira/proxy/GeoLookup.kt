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

/**
 * Looks up exit IP, country, time zone and coordinates through whatever tunnel [open] provides
 * (a proxy of the profile, or the gateway). Uses plain HTTP so that no TLS is needed in the
 * tunnel. First ip-api.com (full data); if that fails Cloudflare's trace (IP + country only).
 */
object GeoLookup {
    /** Kept short on purpose: a slow GEO endpoint must not pass itself on as the proxy's latency. */
    private const val TIMEOUT_MS = 3000

    fun lookup(open: (host: String, port: Int) -> Tunnel): GeoInfo? =
        fromIpApi(open) ?: fromCloudflare(open)

    private fun get(open: (String, Int) -> Tunnel, host: String, path: String): String? = try {
        open(host, 80).use { t ->
            t.setReadTimeout(TIMEOUT_MS)
            t.output.write("GET $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray())
            t.output.flush()
            val raw = t.input.readBytes().toString(Charsets.UTF_8)
            if (raw.startsWith("HTTP/1.")) raw.substringAfter("\r\n\r\n", "") else null
        }
    } catch (_: IOException) {
        null
    }

    private fun fromIpApi(open: (String, Int) -> Tunnel): GeoInfo? {
        val body = get(open, "ip-api.com", "/json/?fields=status,country,countryCode,city,timezone,lat,lon,query") ?: return null
        return parseIpApi(body)
    }

    private fun fromCloudflare(open: (String, Int) -> Tunnel): GeoInfo? {
        val body = get(open, "cp.cloudflare.com", "/cdn-cgi/trace") ?: return null
        val map = body.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1].trim() } }.toMap()
        val ip = map["ip"] ?: return null
        return GeoInfo(ip = ip, countryCode = map["loc"] ?: "")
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

    private fun jsonString(body: String, key: String): String? =
        Regex("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1)

    private fun jsonNumber(body: String, key: String): Double? =
        Regex("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").find(body)?.groupValues?.get(1)?.toDoubleOrNull()
}
