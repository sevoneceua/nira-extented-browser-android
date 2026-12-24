package com.prirai.android.nira.proxy

import com.prirai.android.nira.proxy.UpstreamException.Kind
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local SOCKS5 server for the browser engine. CONNECT only: UDP ASSOCIATE and BIND are refused so
 * nothing can bypass the proxy. Host names are handed to [connector] unresolved (remote DNS).
 *
 * Known limit: it listens on 127.0.0.1 on a random port without authentication, so another app on
 * the same phone could use it. Mitigations are future work.
 */
class Socks5Server(private val connector: (host: String, port: Int) -> Tunnel) {
    private var executor: ExecutorService? = null
    @Volatile private var server: ServerSocket? = null

    /** Client sockets of the connections in progress, so they can be cut together. */
    private val live: MutableSet<Socket> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Closes every connection in progress (each relay then closes its upstream side). */
    fun dropAll() {
        for (c in live.toList()) {
            try { c.close() } catch (_: IOException) {}
        }
        live.clear()
    }

    val port: Int get() = server?.localPort ?: -1

    fun start(): Int {
        // Explicit IPv4 127.0.0.1: getLoopbackAddress() may be ::1 on Android, which the engine
        // (configured with 127.0.0.1) cannot reach.
        val s = ServerSocket(0, 128, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        GatewayDiagnostics.reset("127.0.0.1:${s.localPort}")
        val ex = Executors.newCachedThreadPool { r -> Thread(r, "nira-socks").apply { isDaemon = true } }
        server = s
        executor = ex
        ex.execute {
            while (!s.isClosed) {
                try {
                    val c = s.accept()
                    GatewayDiagnostics.accepted.incrementAndGet()
                    ex.execute { handle(c, ex) }
                } catch (_: IOException) {
                    break
                }
            }
        }
        return s.localPort
    }

    fun stop() {
        try { server?.close() } catch (_: IOException) {}
        server = null
        executor?.shutdownNow()
        executor = null
    }

    private fun handle(client: Socket, ex: ExecutorService) {
        var tunnel: Tunnel? = null
        live.add(client)
        try {
            client.tcpNoDelay = true
            client.soTimeout = HANDSHAKE_MS
            val inp = DataInputStream(BufferedInputStream(client.getInputStream(), 8192))
            val out = client.getOutputStream()

            if (inp.readUnsignedByte() != 5) return client.closeQuietly()
            val methods = ByteArray(inp.readUnsignedByte()).also { inp.readFully(it) }
            if (0.toByte() !in methods) {
                out.write(byteArrayOf(5, 0xFF.toByte())); out.flush()
                return client.closeQuietly()
            }
            out.write(byteArrayOf(5, 0)); out.flush()

            if (inp.readUnsignedByte() != 5) return client.closeQuietly()
            val cmd = inp.readUnsignedByte()
            inp.readUnsignedByte()
            val host = when (inp.readUnsignedByte()) {
                1 -> ByteArray(4).also { inp.readFully(it) }.joinToString(".") { (it.toInt() and 0xFF).toString() }
                3 -> String(ByteArray(inp.readUnsignedByte()).also { inp.readFully(it) }, Charsets.ISO_8859_1)
                4 -> InetAddress.getByAddress(ByteArray(16).also { inp.readFully(it) }).hostAddress ?: ""
                else -> { reply(out, 8); return client.closeQuietly() }
            }
            val port = inp.readUnsignedShort()
            if (cmd != 1) { reply(out, 7); return client.closeQuietly() }
            if (host.isEmpty()) { reply(out, 1); return client.closeQuietly() }

            tunnel = try {
                connector(host, port)
            } catch (e: UpstreamException) {
                GatewayDiagnostics.error((if (e.kind == Kind.TARGET_FAILED) "target: " else "proxy: ") + (e.message ?: e.kind.name))
                reply(out, if (e.kind == Kind.TARGET_FAILED) 4 else 1)
                return client.closeQuietly()
            } catch (e: AllUpstreamsDownException) {
                GatewayDiagnostics.error("all proxies down: " + (e.message ?: ""))
                reply(out, 1)
                return client.closeQuietly()
            } catch (e: IOException) {
                GatewayDiagnostics.error("io: " + e.javaClass.simpleName)
                reply(out, 1)
                return client.closeQuietly()
            }
            GatewayDiagnostics.opened.incrementAndGet()
            reply(out, 0)
            client.soTimeout = IDLE_MS
            tunnel.setReadTimeout(IDLE_MS)
            relay(client, inp, tunnel, ex)
        } catch (e: Exception) {
            // never drop a connection silently: record why
            if (e !is IOException || tunnel == null) GatewayDiagnostics.error("handshake: " + e.javaClass.simpleName)
            tunnel?.close()
            client.closeQuietly()
        }
    }

    private fun reply(out: OutputStream, code: Int) {
        out.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        out.flush()
    }

    private fun relay(client: Socket, fromClient: InputStream, tunnel: Tunnel, ex: ExecutorService) {
        val finished = AtomicInteger(0)
        fun closeAll() { tunnel.close(); client.closeQuietly() }
        fun done() { if (finished.incrementAndGet() == 2) closeAll() }
        ex.execute {
            pump(fromClient, tunnel.output, onEof = { tunnel.shutdownOutput() }, onError = ::closeAll)
            done()
        }
        pump(tunnel.input, client.getOutputStream(), onEof = { try { client.shutdownOutput() } catch (_: IOException) {} }, onError = ::closeAll)
        done()
    }

    private fun pump(from: InputStream, to: OutputStream, onEof: () -> Unit, onError: () -> Unit) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = from.read(buf)
                if (n < 0) { onEof(); return }
                to.write(buf, 0, n)
                to.flush()
            }
        } catch (_: IOException) {
            onError()
        }
    }

    private fun Socket.closeQuietly() {
        live.remove(this)
        try { close() } catch (_: IOException) {}
    }

    private companion object {
        const val HANDSHAKE_MS = 15_000
        const val IDLE_MS = 10 * 60 * 1000
    }
}
