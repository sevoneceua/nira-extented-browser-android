package com.prirai.android.nira.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class GeoLookupTest {
    @Test
    fun parsesIpApiJson() {
        val g = GeoLookup.parseIpApi(
            """{"status":"success","country":"Netherlands","countryCode":"NL","city":"Amsterdam","lat":52.3676,"lon":4.9041,"timezone":"Europe/Amsterdam","query":"203.0.113.7"}""",
        )!!
        assertEquals("203.0.113.7", g.ip)
        assertEquals("NL", g.countryCode)
        assertEquals("Netherlands", g.country)
        assertEquals("Amsterdam", g.city)
        assertEquals("Europe/Amsterdam", g.timezone)
        assertEquals(52.3676, g.lat)
        assertEquals(4.9041, g.lon)
    }

    @Test
    fun failedStatusGivesNull() {
        assertEquals(null, GeoLookup.parseIpApi("""{"status":"fail","message":"reserved range","query":"10.0.0.1"}"""))
    }

    @Test
    fun lookupTalksPlainHttpThroughTheTunnel() {
        // a tiny HTTP server that plays "ip-api.com"
        val server = ServerSocket(0, 5, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val requests = ArrayList<String>()
        thread(isDaemon = true) {
            val c = server.accept()
            val sb = StringBuilder()
            while (!sb.endsWith("\r\n\r\n")) sb.append(c.getInputStream().read().toChar())
            requests += sb.toString()
            val body = """{"status":"success","countryCode":"DE","country":"Germany","city":"Berlin","timezone":"Europe/Berlin","lat":52.5,"lon":13.4,"query":"198.51.100.2"}"""
            c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n$body".toByteArray())
            c.close()
        }
        val geo = GeoLookup.lookup { host, _ ->
            requests += "connect:$host"
            val s = java.net.Socket(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), server.localPort)
            Tunnel(s.getInputStream(), s.getOutputStream(), s)
        }
        assertEquals("198.51.100.2", geo!!.ip)
        assertEquals("Europe/Berlin", geo.timezone)
        assertTrue(requests.first() == "connect:ip-api.com")
        server.close()
    }

    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    private fun tunnelTo(server: ServerSocket): Tunnel {
        val s = java.net.Socket(loopback, server.localPort)
        return Tunnel(s.getInputStream(), s.getOutputStream(), s)
    }

    @Test
    fun answerWithContentLengthIsUsedEvenIfTheTunnelNeverClosesTheConnection() {
        val server = ServerSocket(0, 5, loopback)
        thread(isDaemon = true) {
            val c = server.accept()
            val sb = StringBuilder()
            while (!sb.endsWith("\r\n\r\n")) sb.append(c.getInputStream().read().toChar())
            val body = "ip=198.51.100.9\nloc=NL\n"
            c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
            Thread.sleep(8000) // a tunnel that does not pass the close on
        }
        val started = System.currentTimeMillis()
        val result = GeoLookup.lookupDetailed { host, _ ->
            if (host == "ip-api.com") throw UpstreamException(UpstreamException.Kind.TARGET_FAILED, "host unreachable")
            tunnelTo(server)
        }
        assertEquals("198.51.100.9", result.info!!.ip)
        assertEquals("NL", result.info!!.countryCode)
        assertTrue("waited for a close that never comes", System.currentTimeMillis() - started < 2500)
        server.close()
    }

    @Test
    fun rateLimitedFirstServiceFallsThroughToTheNextOne() {
        val server = ServerSocket(0, 5, loopback)
        thread(isDaemon = true) {
            repeat(2) { n ->
                val c = server.accept()
                val sb = StringBuilder()
                while (!sb.endsWith("\r\n\r\n")) sb.append(c.getInputStream().read().toChar())
                val reply = if (n == 0) "HTTP/1.1 429 Too Many Requests\r\nConnection: close\r\n\r\n"
                else "HTTP/1.1 200 OK\r\nConnection: close\r\n\r\nip=203.0.113.5\nloc=DE\n"
                c.getOutputStream().write(reply.toByteArray())
                c.close()
            }
        }
        val result = GeoLookup.lookupDetailed { _, _ -> tunnelTo(server) }
        assertEquals("203.0.113.5", result.info!!.ip)
        server.close()
    }

    @Test
    fun aRefusedTunnelIsReportedAsTheProxyAndStopsAfterOneAttempt() {
        var attempts = 0
        val result = GeoLookup.lookupDetailed { _, _ ->
            attempts++
            throw UpstreamException(UpstreamException.Kind.UPSTREAM_DOWN, "connection refused")
        }
        assertEquals(null, result.info)
        assertTrue(result.proxyDown)
        assertTrue(result.why, result.why.contains("refused"))
        assertEquals(1, attempts)
    }

    @Test
    fun ipInfoAndWorldTimeCarryTheTimeZone() {
        val a = GeoLookup.parseIpInfo("""{"ip":"203.0.113.5","city":"Amsterdam","country":"NL","loc":"52.37,4.89","timezone":"Europe/Amsterdam"}""")!!
        assertEquals("Europe/Amsterdam", a.timezone)
        assertEquals("NL", a.countryCode)
        assertEquals(52.37, a.lat!!, 0.001)
        val b = GeoLookup.parseWorldTime("""{"client_ip":"203.0.113.5","timezone":"Europe/Amsterdam","utc_offset":"+01:00"}""")!!
        assertEquals("203.0.113.5", b.ip)
        assertEquals("Europe/Amsterdam", b.timezone)
        assertEquals(null, GeoLookup.parseWorldTime("""{"error":"x"}"""))
    }
}
