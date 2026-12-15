package com.prirai.android.nira.proxy

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

/** Proxy protocols a profile can use. XRAY is a placeholder, see docs/xray-upstream.md. */
enum class ProxyType { SOCKS4A, SOCKS5, HTTP, HTTPS, SHADOWSOCKS, XRAY }

/** One proxy of a profile. Position in the profile's list is its priority. */
data class ProxyEntry(
    val id: String,
    val type: ProxyType,
    val host: String,
    val port: Int,
    val username: String? = null,
    val password: String? = null,
    /** Shadowsocks cipher, e.g. "aes-256-gcm". */
    val method: String? = null,
    /** Optional human-friendly name, to tell many similar addresses apart. */
    val name: String = "",
) {
    val label: String get() = "$host:$port"

    /** "Name (host:port)" when a name is set, otherwise just "host:port". */
    val displayName: String get() = if (name.isBlank()) label else "${name.trim()} ($label)"

    /** Never print credentials. */
    override fun toString() = "ProxyEntry($id, $type, $host:$port)"
}

/** An established, ready-to-use byte tunnel to the requested target. */
/** The socket is exposed so a tunnel can be upgraded to TLS in place (speed test servers are
 *  https-only), which is the only thing that needs the transport underneath the streams. */
class Tunnel(val input: InputStream, val output: OutputStream, val socket: Socket) : Closeable {
    fun setReadTimeout(ms: Int) {
        try { socket.soTimeout = ms } catch (_: Exception) {}
    }

    fun shutdownOutput() {
        try {
            output.flush()
            socket.shutdownOutput()
        } catch (_: Exception) {
        }
    }

    override fun close() {
        try { socket.close() } catch (_: Exception) {}
    }
}

/**
 * UPSTREAM_DOWN: the proxy itself is unusable (unreachable, bad handshake, auth failure) -> fail over.
 * TARGET_FAILED: the proxy works but could not reach the requested site -> do NOT fail over.
 */
class UpstreamException(val kind: Kind, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Kind { UPSTREAM_DOWN, TARGET_FAILED }
}

/** Every proxy of the profile is down. The gateway never falls back to a direct connection. */
class AllUpstreamsDownException(message: String = "no working proxy") : IOException(message)

interface Upstream {
    val id: String
    val label: String

    /** Opens a tunnel to [host]:[port]. The host name is sent to the proxy, never resolved locally. */
    @Throws(IOException::class)
    fun connect(host: String, port: Int): Tunnel
}
