package com.prirai.android.nira.proxy

object UpstreamFactory {
    fun create(entry: ProxyEntry): Upstream = when (entry.type) {
        ProxyType.SOCKS5 -> Socks5Upstream(entry)
        ProxyType.SOCKS4A -> Socks4aUpstream(entry)
        ProxyType.HTTP -> HttpConnectUpstream(entry, tls = false)
        ProxyType.HTTPS -> HttpConnectUpstream(entry, tls = true)
        ProxyType.SHADOWSOCKS -> ShadowsocksUpstream(entry)
        ProxyType.XRAY -> XrayUpstream(entry)
    }
}

/**
 * Everything one running profile needs: failover pool + health monitor + local SOCKS5 server.
 * The browser engine is pointed at 127.0.0.1:[start] and never talks to a proxy directly.
 */
class ProfileGateway(
    entries: List<ProxyEntry>,
    listener: (PoolEvent) -> Unit = {},
    probeHost: String = "cp.cloudflare.com",
    probeIntervalMs: Long = 30_000,
    /** No proxy: connect directly (the gateway is there to be able to refuse and cut). */
    direct: Boolean = false,
    /** A reason to refuse every connection right now, or null. */
    gate: () -> String? = { null },
) {
    private val upstreams: List<Upstream>
    private val hasProxies: Boolean
    val pool: UpstreamPool
    private val server: Socks5Server
    private val monitor: HealthMonitor

    init {
        require(entries.isNotEmpty() || direct) { "profile has no proxy" }
        hasProxies = entries.isNotEmpty()
        upstreams = if (entries.isEmpty()) listOf(DirectUpstream()) else entries.map(UpstreamFactory::create)
        pool = UpstreamPool(upstreams, listener)
        server = Socks5Server { host, port ->
            gate()?.let { throw AllUpstreamsDownException(it) }
            val tunnel = pool.connect(host, port)
            // the network may have changed while the connection was being made
            gate()?.let {
                tunnel.close()
                throw AllUpstreamsDownException(it)
            }
            tunnel
        }
        monitor = HealthMonitor(pool, upstreams, probeHost = probeHost, intervalMs = probeIntervalMs)
    }

    /** Returns the local port to give to the engine. */
    fun start(): Int {
        val port = server.start()
        if (hasProxies) monitor.start()
        return port
    }

    /** Cuts every connection that is open (the network changed to one the profile may not use). */
    fun dropConnections() = server.dropAll()

    fun stop() {
        monitor.stop()
        server.stop()
    }
}

/** Engine preferences that force all traffic through the gateway and close the usual leak paths. */
object GeckoProxyPrefs {
    fun forGateway(port: Int): Map<String, Any> = mapOf(
        "network.proxy.type" to 1,
        "network.proxy.socks" to "127.0.0.1",
        "network.proxy.socks_port" to port,
        "network.proxy.socks_version" to 5,
        "network.proxy.socks_remote_dns" to true,
        "network.proxy.http" to "",
        "network.proxy.ssl" to "",
        "network.proxy.no_proxies_on" to "",
        "network.proxy.failover_direct" to false,
        // no DNS-over-HTTPS that could bypass the proxy; the proxy resolves names
        "network.trr.mode" to 5,
        "network.dns.disablePrefetch" to true,
        "network.dns.disablePrefetchFromHTTPS" to true,
        "network.predictor.enabled" to false,
        "network.prefetch-next" to false,
        "network.http.speculative-parallel-limit" to 0,
        "network.captive-portal-service.enabled" to false,
        "network.connectivity-service.enabled" to false,
        // WebRTC prefs depend on the profile's mode: see WebRtcPolicy
    )
}
