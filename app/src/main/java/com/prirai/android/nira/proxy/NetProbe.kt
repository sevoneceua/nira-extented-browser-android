package com.prirai.android.nira.proxy

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * A test point: where to open a connection, and which two files answer a ping and stream bytes.
 * Paths that already carry a query string are used as they are (the Cloudflare endpoints need
 * that); for the LibreSpeed ones the probe appends its own cache-buster.
 */
data class SpeedServer(
    val label: String,
    val base: String,
    val pingPath: String = "empty.php",
    val downloadPath: String = "garbage.php",
) {
    val host: String get() = base.substringAfter("://").substringBefore("/").substringBefore(":")
}

/**
 * One proxy, one chain of numbers. Every field is a separate measurement on purpose: what the user
 * compares against his PC is the ping, and a number that quietly folds a proxy handshake, a TLS
 * handshake and a slow third-party GEO lookup into "ping" is worse than no number at all.
 */
data class NetMeasurement(
    val server: String = "",
    /** Opening the tunnel through the proxy, 0 when it did not open in time. */
    val connectMs: Long = 0,
    /** TLS inside that tunnel, 0 for a plain HTTP backend. */
    val tlsMs: Long = 0,
    /** Mean time to first byte of a few tiny requests on one established connection. */
    val pingMs: Long = 0,
    /** Spread of those requests, the way a ping utility reports it. */
    val jitterMs: Long = 0,
    val downloadMbps: Double = 0.0,
    val bytes: Long = 0,
    /** Why nothing was measured, or which stage is missing. */
    val note: String = "",
) {
    val ok: Boolean get() = pingMs > 0 || downloadMbps > 0

    /** Latency first, throughput as a tie-break: the ranking a person can verify by hand. */
    val rank: Double get() = when {
        pingMs > 0 && downloadMbps > 0 -> pingMs - minOf(downloadMbps, 200.0)
        pingMs > 0 -> pingMs.toDouble()
        downloadMbps > 0 -> 1_000_000.0 / downloadMbps
        else -> Double.MAX_VALUE
    }

    fun render(): String = if (!ok) note.ifBlank { "no answer" } else {
        listOf(
            if (connectMs > 0) "+$connectMs connect" else "",
            if (pingMs > 0) "ping $pingMs" + (if (jitterMs > 0) "\u00b1$jitterMs" else "") + " ms" else "",
            if (downloadMbps > 0) String.format("%.1f Mbit/s", downloadMbps) else "",
            server,
        ).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
    }
}

/**
 * Ping, jitter and download throughput through an already established proxy chain, on plain
 * sockets: the same kind of work [GeoLookup] does, so it is safe in the ":profiles" process.
 *
 * Two rules keep the numbers believable:
 * - no stage waits longer than [STAGE_TIMEOUT_MS], and a wait that ran out is reported as a
 *   timeout instead of becoming a very large latency;
 * - the ping is measured over several round trips on one live connection, so the proxy handshake
 *   and the TLS handshake are separate fields rather than hidden inside it.
 */
object NetProbe {
    const val STAGE_TIMEOUT_MS = 2500

    /** A proxy that is gone takes its own time to notice; this is the outer limit we allow. */
    const val OPEN_TIMEOUT_MS = 5000
    private const val PING_ROUNDS = 4
    private const val PING_BUDGET_MS = 2000L
    private const val DOWNLOAD_BUDGET_MS = 3000L
    private const val DOWNLOAD_MAX_BYTES = 6L * 1024 * 1024
    private const val DOWNLOAD_MIN_BYTES = 32L * 1024
    private const val HEADER_LIMIT = 32 * 1024
    private const val KB = 1024
    private const val MB = 1024L * 1024L

    /** Opened tunnels are handed to a worker so a dead proxy cannot block the caller for 10 s. */
    private val connector = Executors.newCachedThreadPool { r -> Thread(r, "nira-probe-connect").apply { isDaemon = true } }

    /**
     * Blocking. [servers] is tried in order and the first that answers wins; [fallback] (Cloudflare's
     * own speed endpoints) is always tried last, so a stale list of hobby instances costs a couple
     * of seconds instead of costing the measurement.
     */
    fun probe(
        open: (host: String, port: Int) -> Tunnel,
        servers: List<SpeedServer>,
        fallback: SpeedServer,
    ): NetMeasurement {
        val attempts = (listOf(fallback) + servers.take(2)).distinctBy { it.base }
        val notes = ArrayList<String>(attempts.size)
        for (server in attempts) {
            val target = Target.of(server.base)
            if (target == null) {
                notes += "${server.label}: bad url"
                continue
            }
            val opened = openThrough(open, target)
            if (opened == null) {
                notes += "${server.label}: connect >${OPEN_TIMEOUT_MS / 1000}s"
                continue
            }
            val (tunnel, connectMs) = opened
            val outcome = try {
                tunnel.use { live ->
                    val stage = try {
                        if (target.tls) upgradeToTls(live, target) else live to 0L
                    } catch (e: Exception) {
                        notes += "${server.label}: tls ${short(e)}"
                        return@use null
                    }
                    val (connection, tlsMs) = stage
                    try {
                        measure(connection, target, server, connectMs, tlsMs)
                    } catch (e: Exception) {
                        NetMeasurement(connectMs = connectMs, tlsMs = tlsMs, note = short(e))
                    }
                }
            } catch (e: Exception) {
                NetMeasurement(connectMs = connectMs, note = short(e))
            }
            if (outcome != null && outcome.ok) return outcome
            // the tls branch above already wrote its reason, so this one only speaks when nothing did
            val why = outcome?.note?.ifBlank { "no answer" } ?: ""
            if (why.isNotEmpty()) notes += "${server.label}: ${clean(why)}"
            else if (notes.none { it.startsWith("${server.label}:") }) notes += "${server.label}: tls"
            if (notes.size >= 6) break
        }
        return NetMeasurement(note = notes.joinToString("; ").take(240))
    }

    /** The live tunnel and how long it took, or null if the proxy did not finish in time. */
    private fun openThrough(open: (String, Int) -> Tunnel, target: Target): Pair<Tunnel, Long>? {
        val start = System.nanoTime()
        val future = connector.submit<Pair<Tunnel, Long>?>({
            val t = open(target.host, target.port)
            t.setReadTimeout(STAGE_TIMEOUT_MS)
            t to (System.nanoTime() - start) / 1_000_000
        })
        return try {
            future.get(OPEN_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            future.cancel(true)
            null
        }
    }

    /**
     * TLS on top of the tunnel. Over its *streams*, not over its socket: a shadowsocks or xray
     * tunnel is encrypted by its own layer, so putting TLS directly on the underlying TCP socket
     * sends ciphertext into a ciphertext pipe and the peer drops the connection. Socks and
     * HTTP-connect are byte-transparent, so for them the socket path also works - it stays as the
     * fallback in case a fake socket is refused by the TLS stack.
     */
    private fun upgradeToTls(tunnel: Tunnel, target: Target): Pair<Tunnel, Long> {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val start = System.nanoTime()
        val ssl = try {
            factory.createSocket(StreamTunnelSocket(tunnel, target.host, target.port), target.host, target.port, true) as SSLSocket
        } catch (over: Exception) {
            try {
                factory.createSocket(tunnel.socket, target.host, target.port, true) as SSLSocket
            } catch (e: Exception) {
                throw IOException("tls ${short(e)} (${short(over)})")
            }
        }
        ssl.soTimeout = STAGE_TIMEOUT_MS
        ssl.startHandshake()
        return Tunnel(ssl.getInputStream(), ssl.getOutputStream(), ssl) to (System.nanoTime() - start) / 1_000_000
    }

    /**
     * A socket that is already connected and whose bytes go through a tunnel. Only the methods a
     * TLS stack actually calls are given a sane answer; the rest are inert rather than inherited
     * from an unconnected [Socket], which would throw.
     */
    private class StreamTunnelSocket(private val tunnel: Tunnel, host: String, private val remotePort: Int) : Socket() {
        private val address: InetAddress? = runCatching { InetAddress.getByName(host) }.getOrNull()
        private var closed = false
        private var readTimeout = STAGE_TIMEOUT_MS

        override fun getInputStream(): InputStream = tunnel.input
        override fun getOutputStream(): OutputStream = tunnel.output
        override fun connect(endpoint: SocketAddress?, timeout: Int) {}
        override fun bind(localpoint: SocketAddress?) {}
        override fun isConnected(): Boolean = true
        override fun isBound(): Boolean = true
        override fun isClosed(): Boolean = closed
        override fun isInputShutdown(): Boolean = false
        override fun isOutputShutdown(): Boolean = false
        override fun getInetAddress(): InetAddress = address ?: super.getInetAddress()
        override fun getLocalAddress(): InetAddress = address ?: super.getLocalAddress()
        override fun getRemoteSocketAddress(): SocketAddress? = address?.let { InetSocketAddress(it, remotePort) }
        override fun getLocalSocketAddress(): SocketAddress? = getRemoteSocketAddress()
        override fun setSoTimeout(timeoutMillis: Int) {
            readTimeout = timeoutMillis
            tunnel.setReadTimeout(timeoutMillis)
        }

        override fun getSoTimeout(): Int = readTimeout
        override fun setTcpNoDelay(on: Boolean) {}
        override fun getTcpNoDelay(): Boolean = true
        override fun setKeepAlive(on: Boolean) {}
        override fun getKeepAlive(): Boolean = true
        override fun setReuseAddress(on: Boolean) {}
        override fun getReuseAddress(): Boolean = true
        override fun setSendBufferSize(size: Int) {}
        override fun getSendBufferSize(): Int = 64 * 1024
        override fun setReceiveBufferSize(size: Int) {}
        override fun getReceiveBufferSize(): Int = 64 * 1024
        override fun setTrafficClass(tc: Int) {}
        override fun getTrafficClass(): Int = 0
        override fun setSoLinger(on: Boolean, seconds: Int) {}
        override fun getSoLinger(): Int = -1
        override fun shutdownInput() {}
        override fun shutdownOutput() {}
        override fun sendUrgentData(data: Int) {}
        override fun getChannel(): java.nio.channels.SocketChannel? = null
        override fun close() {
            closed = true
            runCatching { tunnel.close() }
        }
    }

    private fun measure(
        tunnel: Tunnel,
        target: Target,
        server: SpeedServer,
        connectMs: Long,
        tlsMs: Long,
    ): NetMeasurement {
        val pings = ArrayList<Long>(PING_ROUNDS)
        var firstError: String? = null
        val deadline = System.currentTimeMillis() + PING_BUDGET_MS
        repeat(PING_ROUNDS) { i ->
            if (System.currentTimeMillis() >= deadline && pings.isNotEmpty()) return@repeat
            val head = request(tunnel, target, withQuery(server.pingPath, "nira=p$i"))
            if (head.error != null) {
                if (firstError == null) firstError = head.error
                if (pings.isEmpty()) throw IOException(head.error)
                return@repeat
            }
            if (head.tookMs > 0) pings += head.tookMs
            drain(tunnel, head)
        }
        val ping = if (pings.isEmpty()) 0L else pings.sum() / pings.size
        val jitter = if (pings.size > 1) pings.max()!! - pings.min()!! else 0L
        val (bytes, millis) = download(tunnel, target, server)
        val mbps = if (millis > 200 && bytes >= DOWNLOAD_MIN_BYTES) bytes * 8.0 / (millis / 1000.0) / 1_000_000.0 else 0.0
        val missing = when {
            pings.isEmpty() -> firstError ?: "no ping"
            mbps <= 0.0 -> firstError ?: "no download sample"
            else -> ""
        }
        return NetMeasurement(
            server = server.label,
            connectMs = connectMs,
            tlsMs = tlsMs,
            pingMs = ping,
            jitterMs = jitter,
            downloadMbps = mbps,
            bytes = bytes,
            note = missing,
        )
    }

    /** One response head, plus how long the round trip took. */
    private class Head(val length: Long = 0, val chunked: Boolean = false, val tookMs: Long = 0, val error: String? = null)

    /** Sends one GET on the live keep-alive connection and reads only its headers. */
    private fun request(t: Tunnel, target: Target, path: String): Head {
        val get = "GET ${target.url(path)} HTTP/1.1\r\nHost: ${target.host}\r\nUser-Agent: NiraEx/1.0\r\nAccept: */*\r\n\r\n"
        val start = System.nanoTime()
        try {
            t.output.write(get.toByteArray())
            t.output.flush()
        } catch (e: IOException) {
            return Head(error = short(e))
        }
        val head = StringBuilder()
        val buf = ByteArray(1)
        while (head.length < HEADER_LIMIT) {
            val read = try {
                t.input.read(buf)
            } catch (e: IOException) {
                return Head(error = "timeout")
            }
            if (read < 0) return Head(error = "closed", tookMs = elapsed(start))
            if (read == 0) continue
            head.append(buf[0].toInt().toChar())
            if (head.endsWith("\r\n\r\n")) break
        }
        val took = elapsed(start)
        val text = head.toString()
        if (!text.startsWith("HTTP/1.")) return Head(error = "not http")
        val status = text.lineSequence().first().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        if (status !in 200..299) return Head(error = "http $status", tookMs = took)
        val lower = text.lowercase()
        val chunked = lower.contains("transfer-encoding: chunked")
        val length = Regex("content-length:\\s*(\\d+)").find(lower)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        // Without a known end we cannot drain the body, and the next request on this connection
        // would read the leftovers as its answer.
        if (length < 0 && !chunked) return Head(error = "no length", tookMs = took)
        return Head(length, chunked, took)
    }

    private fun elapsed(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

    /** A cache-buster is required, because these files get cached; an existing query is kept. */
    private fun withQuery(path: String, tag: String): String =
        if (path.contains('?')) "$path&$tag" else "$path?$tag"

    private fun drain(t: Tunnel, head: Head) {
        val buf = ByteArray(8 * KB)
        var left = head.length.coerceIn(0L, MB)
        val until = System.currentTimeMillis() + 1500L
        while (left > 0 && System.currentTimeMillis() < until) {
            val read = try {
                t.input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            } catch (_: IOException) {
                return
            }
            if (read < 0) return
            left -= read
        }
    }

    /** Streams the download endpoint until the byte or the time budget runs out. */
    private fun download(t: Tunnel, target: Target, server: SpeedServer): Pair<Long, Long> {
        val query = "nira=dl${System.nanoTime() % 100000}&size=${8 * MB}"
        val head = request(t, target, withQuery(server.downloadPath, query))
        if (head.error != null) return 0L to 0L
        val buf = ByteArray(64 * KB)
        val start = System.currentTimeMillis()
        var bytes = 0L
        val limit = if (head.length > 0) minOf(head.length, DOWNLOAD_MAX_BYTES) else DOWNLOAD_MAX_BYTES
        while (bytes < limit && System.currentTimeMillis() - start < DOWNLOAD_BUDGET_MS) {
            val want = minOf(buf.size.toLong(), limit - bytes).toInt()
            val n = try {
                t.input.read(buf, 0, want)
            } catch (_: IOException) {
                break
            }
            if (n < 0) break
            bytes += n
        }
        return bytes to (System.currentTimeMillis() - start)
    }

    private fun short(e: Throwable): String = clean((e.message ?: e.javaClass.simpleName).take(80))

    /** "Read error: ssl=0xb4000078945fec08: Failure in SSL library, usually a protocol" -> "tls handshake rejected" */
    private fun clean(text: String): String {
        val noPointer = text.replace(Regex("ssl=0x[0-9a-fA-F]+:\\s*"), "")
        return (if (noPointer.contains("Failure in SSL library")) "tls handshake rejected" else noPointer).take(70)
    }

    /** Scheme, host, port and the path a backend lives under. */
    private class Target(val host: String, val port: Int, val tls: Boolean, val prefix: String) {
        /**
         * The request line's path: prefix and file joined with exactly one slash and always
         * starting with one. "GET backend/empty.php" and "GET /backendempty.php" are what the naive
         * join produced - a 400 from Cloudflare and a 404 from every instance under a subdirectory,
         * which looked like broken proxies and was a broken url.
         */
        fun url(file: String): String {
            val name = file.trimStart('/')
            return if (prefix.isEmpty()) "/$name" else "$prefix/$name"
        }

        companion object {
            fun of(base: String): Target? {
                val normalized = if (base.startsWith("//")) "https:$base" else base
                return try {
                    val uri = URI(normalized)
                    val host = uri.host ?: return null
                    val scheme = uri.scheme ?: "https"
                    val path = uri.path.trimEnd('/')
                    Target(
                        host,
                        if (uri.port > 0) uri.port else if (scheme == "http") 80 else 443,
                        scheme == "https",
                        if (path.isEmpty() || path == "/") "" else path,
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}
