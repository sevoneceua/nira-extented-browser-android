package com.prirai.android.nira.profiles

import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.proxy.GeoLookup
import com.prirai.android.nira.proxy.NetMeasurement
import com.prirai.android.nira.proxy.NetProbe
import com.prirai.android.nira.proxy.ProxyEntry
import com.prirai.android.nira.proxy.ProxyTester
import com.prirai.android.nira.proxy.SpeedServer
import com.prirai.android.nira.proxy.Tunnel
import com.prirai.android.nira.proxy.UpstreamFactory
import java.net.InetSocketAddress
import java.net.Socket

/** One proxy of one profile, as the list check saw it. */
data class ProxySpeed(
    val id: String = "",
    val label: String = "",
    val reachable: Boolean = false,
    /** Tunnel set-up through the proxy, proxy handshake included. */
    val connectMs: Long = 0,
    /** Round trips to the test point on that connection: the number to compare with a PC test. */
    val pingMs: Long = 0,
    val jitterMs: Long = 0,
    val downloadMbps: Double = 0.0,
    val server: String = "",
    val country: String = "",
    val error: String = "",
) {
    val rank: Double get() = when {
        !reachable -> Double.MAX_VALUE
        pingMs > 0 && downloadMbps > 0 -> pingMs - minOf(downloadMbps, 200.0)
        pingMs > 0 -> pingMs.toDouble()
        downloadMbps > 0 -> 1_000_000.0 / downloadMbps
        else -> Double.MAX_VALUE
    }

    /** "ping 140±20 ms · 42.1 Mbit/s", with whatever stages actually measured. */
    fun renderMetrics(): String = listOf(
        if (connectMs > 0) "+${connectMs}ms connect" else "",
        if (pingMs > 0) "ping $pingMs" + (if (jitterMs > 0) "\u00b1$jitterMs" else "") + " ms" else "",
        if (downloadMbps > 0) String.format("%.1f Mbit/s", downloadMbps) else "",
    ).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
}

/**
 * "Are these profiles actually usable?" check for the profile list: every profile is probed
 * through its own proxies (or directly when it has none) without opening it and without starting
 * the browser.
 *
 * Two phases, because they want opposite things. Reachability is a yes/no per profile and runs in
 * parallel - a dozen profiles in the time of one. The speed measurement is deliberately serial:
 * several downloads at once through the same access point measure the access point, not the
 * proxies, and two proxies of one profile share a chain anyway.
 *
 * Runs in the ":profiles" process, so it must not touch the browser components or the gateway:
 * only [ProxyTester], [GeoLookup] and [NetProbe], which are plain sockets.
 */
data class ProfileNetResult(
    val reachable: Boolean,
    /** Exit IP as seen from outside. */
    val exitIp: String = "",
    val country: String = "",
    val city: String = "",
    /** Which proxy answered ("direct" when the profile has no proxies). */
    val via: String = "",
    /** Ping when it was measured, the GEO lookup time otherwise - never a sum of everything. */
    val millis: Long = 0,
    val pingMs: Long = 0,
    val jitterMs: Long = 0,
    /** How long the exit-geo lookup took; kept apart from the ping on purpose. */
    val geoMs: Long = 0,
    val downloadMbps: Double = 0.0,
    val server: String = "",
    val error: String = "",
    /** Per proxy, in the profile's own order; empty unless the speed test ran. */
    val proxies: List<ProxySpeed> = emptyList(),
)

object ProfilesQuickCheck {

    /** Internet + exit geo for one profile, stopping at the first proxy that answers. */
    fun reachability(profile: BrowserProfile): ProfileNetResult {
        if (profile.proxies.isEmpty()) return directReachability()
        var last = "no answer"
        for (entry in profile.proxies) {
            when (val r = ProxyTester.test(entry)) {
                is ProxyTester.Result.Ok -> return ProfileNetResult(
                    reachable = true,
                    exitIp = r.geo?.ip ?: "",
                    country = r.geo?.countryCode ?: "",
                    city = r.geo?.city ?: "",
                    via = entry.displayName,
                    millis = r.millis,
                    geoMs = r.millis,
                )

                is ProxyTester.Result.Failed -> last = r.reason
            }
        }
        return ProfileNetResult(reachable = false, via = profile.proxies.first().displayName, error = last)
    }

    private fun directReachability(): ProfileNetResult {
        val start = System.nanoTime()
        return try {
            val geo = GeoLookup.lookup(::openDirect)
            val ms = (System.nanoTime() - start) / 1_000_000
            ProfileNetResult(
                reachable = geo != null,
                exitIp = geo?.ip ?: "",
                country = geo?.countryCode ?: "",
                city = geo?.city ?: "",
                via = "direct",
                millis = ms,
                geoMs = ms,
                error = if (geo == null) "no answer" else "",
            )
        } catch (t: Throwable) {
            ProfileNetResult(reachable = false, via = "direct", error = t.javaClass.simpleName)
        }
    }

    /**
     * Blocking, one proxy at a time: ping, jitter and download through this proxy's chain.
     * [fallback] is Cloudflare's speed endpoint, so a dead LibreSpeed list still yields a ping.
     */
    fun measureProxy(entry: ProxyEntry, servers: List<SpeedServer>, fallback: SpeedServer): ProxySpeed {
        val open = try {
            UpstreamFactory.create(entry)
        } catch (e: Exception) {
            return ProxySpeed(id = entry.id, label = entry.displayName, error = e.message ?: "invalid settings")
        }
        val through = { host: String, port: Int -> open.connect(host, port) }
        val found = try {
            GeoLookup.lookupDetailed(through)
        } catch (e: Exception) {
            return ProxySpeed(id = entry.id, label = entry.displayName, error = e.message ?: "no exit geo")
        }
        val geo = found.info
            ?: return ProxySpeed(id = entry.id, label = entry.displayName, error = found.why.ifBlank { "no exit geo" })
        val m = try {
            NetProbe.probe(through, servers, fallback)
        } catch (e: Exception) {
            NetMeasurement(note = e.message ?: e.javaClass.simpleName)
        }
        return ProxySpeed(
            id = entry.id,
            label = entry.displayName,
            reachable = true,
            connectMs = m.connectMs,
            pingMs = m.pingMs,
            jitterMs = m.jitterMs,
            downloadMbps = m.downloadMbps,
            server = m.server,
            country = geo.countryCode,
            error = if (m.ok) m.note else m.note.ifBlank { "not measured" },
        )
    }

    /** The same, with no proxy in front - the reference number for the whole list. */
    fun measureDirect(servers: List<SpeedServer>, fallback: SpeedServer): ProxySpeed {
        val found = try {
            GeoLookup.lookupDetailed(::openDirect)
        } catch (_: Exception) {
            null
        }
        val geo = found?.info
            ?: return ProxySpeed(id = "direct", label = "direct", error = found?.why?.ifBlank { null } ?: "no exit geo")
        val m = try {
            NetProbe.probe(::openDirect, servers, fallback)
        } catch (e: Exception) {
            NetMeasurement(note = e.message ?: e.javaClass.simpleName)
        }
        return ProxySpeed(
            id = "direct",
            label = "direct",
            reachable = true,
            connectMs = m.connectMs,
            pingMs = m.pingMs,
            jitterMs = m.jitterMs,
            downloadMbps = m.downloadMbps,
            server = m.server,
            country = geo.countryCode,
            error = if (m.ok) m.note else m.note.ifBlank { "not measured" },
        )
    }

    /**
     * The merged row for a profile whose proxies were measured one by one. The profile shows the
     * best proxy, not the first one, and keeps every number in [ProfileNetResult.proxies].
     */
    fun withSpeed(base: ProfileNetResult, profile: BrowserProfile, rows: List<ProxySpeed>): ProfileNetResult {
        val best = rows.filter { it.reachable }.minByOrNull { it.rank }
        return base.copy(
            reachable = best != null || base.reachable,
            country = best?.country?.ifBlank { null } ?: base.country,
            via = best?.label ?: base.via,
            millis = best?.pingMs?.takeIf { it > 0 } ?: base.millis,
            pingMs = best?.pingMs ?: 0,
            jitterMs = best?.jitterMs ?: 0,
            downloadMbps = best?.downloadMbps ?: 0.0,
            server = best?.server ?: "",
            proxies = rows,
            error = if (best == null) rows.firstOrNull { it.error.isNotBlank() }?.error ?: base.error else base.error,
        )
    }

    private fun openDirect(host: String, port: Int): Tunnel {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), NetProbe.STAGE_TIMEOUT_MS)
        s.soTimeout = NetProbe.STAGE_TIMEOUT_MS
        return Tunnel(s.getInputStream(), s.getOutputStream(), s)
    }

    /** Proxy ids measured by the last run, for [ProxySpeedStore]. */
    internal fun measurements(results: Map<String, ProfileNetResult>, at: Long = System.currentTimeMillis()): Map<String, ProxySpeedStore.Entry> =
        results.values.flatMap { it.proxies }.filter { it.reachable }.associate { row ->
            row.id to ProxySpeedStore.Entry(
                connectMs = row.connectMs,
                pingMs = row.pingMs,
                jitterMs = row.jitterMs,
                downloadMbps = row.downloadMbps,
                server = row.server,
                at = at,
            )
        }

    /**
     * The text of the result panel, and the same text for the clipboard. Pure function of the
     * data, so it can be tested and so what the user reads is exactly what gets sent.
     */
    fun render(
        profiles: List<BrowserProfile>,
        results: Map<String, ProfileNetResult>,
        unreachableLabel: String = "unreachable",
    ): String = profiles.sortedBy { it.name.lowercase() }.mapNotNull { p -> results[p.id]?.let { p to it } }
        .joinToString("\n") { (p, r) ->
            val mark = if (r.reachable) "\u2713" else "\u2717"
            val via = if (r.via.isBlank()) "" else " \u00b7 " + r.via
            val ping = if (r.pingMs > 0) " \u00b7 ${r.pingMs} ms" + (if (r.jitterMs > 0) "\u00b1${r.jitterMs}" else "") else ""
            val mbps = if (r.downloadMbps > 0) String.format(" \u00b7 %.1f Mbit/s", r.downloadMbps) else ""
            val geo = listOf(r.exitIp, r.country, r.city).filter { it.isNotBlank() }.joinToString(", ")
            val tail = if (r.reachable) geo.ifBlank { "?" } else r.error.ifBlank { unreachableLabel }
            val head = mark + " " + p.name + via + ": " + tail + ping + mbps
            if (r.proxies.size <= 1) head else head + "\n" + r.proxies.sortedBy { it.rank }.joinToString("\n") { row ->
                val state = if (row.reachable) {
                    listOf(row.renderMetrics(), row.country, row.server, row.error).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
                } else row.error.ifBlank { unreachableLabel }
                "   \u00b7 " + row.label + ": " + state
            }
        }
}
