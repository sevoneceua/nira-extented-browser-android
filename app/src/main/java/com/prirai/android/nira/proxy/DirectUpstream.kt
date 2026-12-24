package com.prirai.android.nira.proxy

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * "Upstream" for a profile without proxies that still goes through its gateway (a profile limited
 * to some Wi-Fi networks needs the gateway to be able to refuse and to cut connections).
 */
class DirectUpstream : Upstream {
    override val id = "direct"
    override val label = "direct"

    override fun connect(host: String, port: Int): Tunnel {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(host, port), CONNECT_MS)
        } catch (e: IOException) {
            try { s.close() } catch (_: IOException) {}
            throw UpstreamException(UpstreamException.Kind.TARGET_FAILED, "direct: " + (e.message ?: e.javaClass.simpleName), e)
        }
        s.tcpNoDelay = true
        return Tunnel(s.getInputStream(), s.getOutputStream(), s)
    }

    private companion object {
        const val CONNECT_MS = 15_000
    }
}
