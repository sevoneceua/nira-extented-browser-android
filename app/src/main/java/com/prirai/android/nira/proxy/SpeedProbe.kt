package com.prirai.android.nira.proxy

import java.io.IOException
import java.net.URI
import javax.net.ssl.SSLSocketFactory

/**
 * A LibreSpeed-style test point. [base] is the backend directory of an instance (the official
 * server-list.json calls it "server"), [pingPath] and [downloadPath] the files inside it that
 * answer a ping and stream random bytes. Defaults match the reference PHP backend; instances with
 * the backend under a subdirectory (Rust/Go builds often) just need different paths.
 */
data class SpeedServer(
    val label: String,
    val base: String,
    val pingPath: String = "empty.php",
    val downloadPath: String = "garbage.php",
) {
    val host: String get() = base.substringAfter("://").substringBefore("/").substringBefore(":")
}

/** What one proxy managed against one test server. */
data class SpeedMeasurement(
    val server: String = "",
    /** Mean time to first byte of a few tiny requests, proxy handshake excluded. */
    val ttfbMs: Long = 0,
    /** Bytes per second of a bounded download, 0 when the server refused to stream. */
    val downloadMbps: Double = 0.0,
    val bytes: Long = 0,
    val error: String = "",
) {
    val usable: Boolean get() = error.isEmpty() && ttfbMs > 0

    /** Sorting key: throughput when it was measured, otherwise latency. */
    val rank: Double get() = if (downloadMbps > 0) -downloadMbps else if (ttfbMs > 0) 1_000_000.0 / ttfbMs else Double.MAX_VALUE

    fun render(): String = when {
        error.isNotEmpty() -> error
        else -> listOf(
            if (ttfbMs > 0) "$ttfbMs ms" else "",
            if (downloadMbps > 0) String.format("%.1f Mbit/s", downloadMbps) else "",
            server,
        ).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
    }
}

/**
 * Latency and download throughput measured *through* an already open proxy chain, with plain HTTP
 * on a single keep-alive connection. Nothing here touches the browser: it is the same kind of
 * socket work [GeoLookup] does, so it can run in the ":profiles" process.
 *
 * TLS inside the tunnel is supported because nearly every public instance is https-only; the
 * tunnel socket is upgraded in place, which is what "HTTPS through a proxy" means.
 */
object SpeedProbe {
    private const val READ_MS = 12_000
    private const val PING_ROUNDS = 3
    private const val DOWNLOAD_BUDGET_MS = 4_000L
    private const val DOWNLOAD_MAX_BYTES = 8L * 1024 * 1024
    private const val HEADER_LIMIT = 64 * 1024

    /**
     * Blocking. Tries the servers in order and returns the first that answers; when none does the
     * error says whether the list was empty, so the settings screen can be pointed at.
     */
    fun probe(open: (host: String, port: Int) -> Tunnel, servers: List<SpeedServer>): SpeedMeasurement {
        if (servers.isEmpty()) return SpeedMeasurement(error = "no test servers configured")
        var last = "no server answered"
        for (server in servers) {
            val target = Target.of(server.base) ?: run { last = "bad url ${server.base}"; continue }
            val result = try {
                measure(open, target, server)
            } catch (e: UpstreamException) {
                return SpeedMeasurement(server = server.label, error = e.message ?: e.kind.name)
            } catch (e: IOException) {
                last = e.javaClass.simpleName
                null
            } catch (e: IllegalArgumentException) {
                last = e.message ?: "bad url"
                null
            }
            if (result != null) return result
        }
        return SpeedMeasurement(error = last)
    }

    private fun measure(open: (String, Int) -> Tunnel, target: Target, server: SpeedServer): SpeedMeasurement {
        val raw = open(target.host, target.port)
        val tunnel = if (target.tls) tls(raw, target) else raw
        tunnel.use { t ->
            t.setReadTimeout(READ_MS)
            var total = 0L
            var rounds = 0
            repeat(PING_ROUNDS) { i ->
                val start = System.nanoTime()
                val head = request(t, target, "${server.pingPath}?ignore=${i}${System.nanoTime()}")
                if (head !is Response.Headers) throw IOException(head.error ?: "ping failed")
                total += System.nanoTime() - start
                rounds++
                drain(t, head)
            }
            if (rounds == 0) throw IOException("ping failed")
            val ttfb = total / rounds / 1_000_000
            val (bytes, millis) = download(t, target, server)
            val mbps = if (millis > 0) bytes * 8.0 / (millis / 1000.0) / 1_000_000.0 else 0.0
            return SpeedMeasurement(
                server = server.label,
                ttfbMs = ttfb,
                downloadMbps = if (bytes > 16 * 1024) mbps else 0.0,
                bytes = bytes,
            )
        }
    }

    private fun tls(t: Tunnel, target: Target): Tunnel {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket(t.socket, target.host, target.port, true)
        ssl.soTimeout = READ_MS
        ssl.startHandshake()
        return Tunnel(ssl.getInputStream(), ssl.getOutputStream(), ssl)
    }

    private sealed interface Response {
        data class Headers(val length: Long, val chunked: Boolean) : Response
        data class Error(val error: String) : Response
    }

    /** Sends one GET on the live connection and reads only its headers. */
    private fun request(t: Tunnel, target: Target, path: String): Response {
        val get = "GET ${target.prefix}$path HTTP/1.1\r\nHost: ${target.host}\r\nUser-Agent: NiraEx/1.0\r\nAccept: */*\r\n\r\n"
        t.output.write(get.toByteArray())
        t.output.flush()
        val head = StringBuilder()
        val buf = ByteArray(1)
        while (head.length < HEADER_LIMIT) {
            val read = t.input.read(buf)
            if (read < 0) return Response.Error("closed")
            if (read == 0) continue
            head.append(buf[0].toInt().toChar())
            if (head.endsWith("\r\n\r\n")) break
        }
        val text = head.toString()
        if (!text.startsWith("HTTP/1.")) return Response.Error("not http")
        val status = text.lineSequence().first().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        if (status !in 200..299) return Response.Error("http $status")
        val lower = text.lowercase()
        val length = Regex("content-length:\\s*(\\d+)").find(lower)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        return Response.Headers(length, lower.contains("transfer-encoding: chunked"))
    }

    private fun drain(t: Tunnel, head: Response.Headers) {
        if (head.chunked) {
            // The ping endpoint is tiny: read until the chunked terminator shows up.
            val buf = ByteArray(4096)
            val until = System.currentTimeMillis() + 3000
            while (System.currentTimeMillis() < until) {
                val n = try { t.input.read(buf) } catch (_: IOException) { return }
                if (n < 0) return
            }
            return
        }
        val n = head.length.coerceIn(0L, 64L * 1024)
        if (n <= 0) return
        val buf = ByteArray(4096)
        var left = n
        while (left > 0) {
            val read = t.input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (read < 0) return
            left -= read
        }
    }

    /** Streams the download endpoint until the byte or time budget runs out. */
    private fun download(t: Tunnel, target: Target, server: SpeedServer): Pair<Long, Long> {
        val start = System.currentTimeMillis()
        val head = request(t, target, "${server.downloadPath}?ignore=${System.nanoTime()}&size=25000000")
        if (head !is Response.Headers) return 0L to 0L
        val buf = ByteArray(64 * 1024)
        var bytes = 0L
        if (head.chunked) {
            // Counting a chunked body as payload overcounts by a few hundred bytes per chunk, which
            // is noise against megabytes; the ranking this number feeds does not care.
            while (bytes < DOWNLOAD_MAX_BYTES && System.currentTimeMillis() - start < DOWNLOAD_BUDGET_MS) {
                val n = t.input.read(buf)
                if (n < 0) break
                bytes += n
            }
        } else {
            val limit = if (head.length > 0) minOf(head.length, DOWNLOAD_MAX_BYTES) else DOWNLOAD_MAX_BYTES
            while (bytes < limit && System.currentTimeMillis() - start < DOWNLOAD_BUDGET_MS) {
                val want = minOf(buf.size.toLong(), limit - bytes).toInt()
                val n = t.input.read(buf, 0, want)
                if (n < 0) break
                bytes += n
            }
        }
        val took = System.currentTimeMillis() - start
        return bytes to took
    }

    /** Scheme, host, port and the path prefix a backend lives under. */
    private class Target(val host: String, val port: Int, val tls: Boolean, val prefix: String) {
        companion object {
            fun of(base: String): Target? {
                val normalized = if (base.startsWith("//")) "https:$base" else base
                return try {
                    val uri = URI(normalized)
                    val host = uri.host ?: return null
                    val scheme = uri.scheme ?: "https"
                    val path = uri.path.trimEnd('/')
                    Target(host, if (uri.port > 0) uri.port else if (scheme == "http") 80 else 443,
                        scheme == "https", if (path.isEmpty()) "" else path)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}
