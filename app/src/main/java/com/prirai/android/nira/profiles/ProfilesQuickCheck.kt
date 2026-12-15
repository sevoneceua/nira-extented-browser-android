package com.prirai.android.nira.profiles

import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.proxy.GeoLookup
import com.prirai.android.nira.proxy.ProxyEntry
import com.prirai.android.nira.proxy.ProxyTester
import com.prirai.android.nira.proxy.SpeedMeasurement
import com.prirai.android.nira.proxy.SpeedProbe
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
    /** Round trip of a tiny request through this proxy, handshake included in the geo number. */
    val ttfbMs: Long = 0,
    val downloadMbps: Double = 0.0,
    val server: String = "",
    val country: String = "",
    val error: String = "",
) {
    val rank: Double get() = when {
        !reachable -> Double.MAX_VALUE
        downloadMbps > 0 -> -downloadMbps
        ttfbMs > 0 -> 1_000_000.0 / ttfbMs
        else -> Double.MAX_VALUE
    }
}

/**
 * "Are these profiles actually usable?" check for the profile list: every profile is probed
 * through its own proxies (or directly when it has none) without opening it and without starting
 * the browser. It answers is there internet through this chain, what is the exit geo, and - when
 * the speed test is switched on - how fast each proxy of the profile actually is.
 *
 * Runs in the ":profiles" process, so it must not touch the browser components or the gateway:
 * only [ProxyTester], [GeoLookup] and [SpeedProbe], which are plain sockets.
 */
data class ProfileNetResult(
    val reachable: Boolean,
    /** Exit IP as seen from outside. */
    val exitIp: String = "",
    val country: String = "",
    val city: String = "",
    /** Which proxy answered ("direct" when the profile has no proxies). */
    val via: String = "",
    val millis: Long = 0,
    val error: String = "",
    /** Per proxy, in the profile's own order; empty unless the speed test ran. */
    val proxies: List<ProxySpeed> = emptyList(),
    val downloadMbps: Double = 0.0,
)

object ProfilesQuickCheck {

    /** Blocking; call on a worker thread. Probes are serial on purpose (one tunnel at a time). */
    fun run(profiles: List<BrowserProfile>, speed: Boolean = false, servers: List<SpeedServer> = emptyList()) =
        profiles.associate { it.id to probe(it, speed, servers) }

    fun probe(
        profile: BrowserProfile,
        speed: Boolean = false,
        servers: List<SpeedServer> = emptyList(),
    ): ProfileNetResult {
        if (profile.proxies.isEmpty()) return direct(speed, servers)
        if (!speed) return firstAnswer(profile)
        return everyProxy(profile, servers)
    }

    /** Old behaviour: stop at the first proxy that answers, which is the one the profile would use. */
    private fun firstAnswer(profile: BrowserProfile): ProfileNetResult {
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
                )

                is ProxyTester.Result.Failed -> last = r.reason
            }
        }
        return ProfileNetResult(reachable = false, via = profile.proxies.first().displayName, error = last)
    }

    /**
     * All of them, because the point of this mode is the comparison: the first answering proxy is
     * not necessarily the one worth putting on top.
     */
    private fun everyProxy(profile: BrowserProfile, servers: List<SpeedServer>): ProfileNetResult {
        val rows = profile.proxies.map { entry -> probeEntry(entry, servers) }
        val best = rows.filter { it.reachable }.minByOrNull { it.rank }
        return ProfileNetResult(
            reachable = best != null,
            exitIp = "",
            country = best?.country ?: "",
            city = "",
            via = best?.label ?: profile.proxies.first().displayName,
            millis = best?.ttfbMs ?: 0,
            downloadMbps = best?.downloadMbps ?: 0.0,
            proxies = rows,
            error = if (best == null) rows.firstOrNull { it.error.isNotBlank() }?.error ?: "no answer" else "",
        )
    }

    private fun probeEntry(entry: ProxyEntry, servers: List<SpeedServer>): ProxySpeed {
        val open = try {
            UpstreamFactory.create(entry)
        } catch (e: Exception) {
            return ProxySpeed(id = entry.id, label = entry.displayName, error = e.message ?: "invalid settings")
        }
        val geo = try {
            GeoLookup.lookup { host, port -> open.connect(host, port) }
        } catch (e: Exception) {
            return ProxySpeed(id = entry.id, label = entry.displayName, error = e.message ?: e.javaClass.simpleName)
        }
        if (geo == null) {
            return ProxySpeed(id = entry.id, label = entry.displayName, error = "no answer")
        }
        val speed: SpeedMeasurement = if (servers.isEmpty()) {
            SpeedMeasurement(error = "")
        } else {
            try {
                SpeedProbe.probe({ host, port -> open.connect(host, port) }, servers)
            } catch (e: Exception) {
                SpeedMeasurement(error = e.message ?: e.javaClass.simpleName)
            }
        }
        return ProxySpeed(
            id = entry.id,
            label = entry.displayName,
            reachable = true,
            ttfbMs = if (speed.ttfbMs > 0) speed.ttfbMs else 0,
            downloadMbps = speed.downloadMbps,
            server = speed.server,
            country = geo.countryCode,
            error = speed.error,
        )
    }

    private fun direct(speed: Boolean, servers: List<SpeedServer>): ProfileNetResult {
        val open = { host: String, port: Int ->
            val s = Socket()
            s.connect(InetSocketAddress(host, port), 8000)
            s.soTimeout = 8000
            Tunnel(s.getInputStream(), s.getOutputStream(), s)
        }
        val start = System.nanoTime()
        return try {
            val geo = GeoLookup.lookup(open)
            val measurement = if (speed && servers.isNotEmpty()) runCatching { SpeedProbe.probe(open, servers) }.getOrNull()
                ?: SpeedMeasurement()
            else SpeedMeasurement()
            ProfileNetResult(
                reachable = geo != null,
                exitIp = geo?.ip ?: "",
                country = geo?.countryCode ?: "",
                city = geo?.city ?: "",
                via = "direct",
                millis = (System.nanoTime() - start) / 1_000_000,
                downloadMbps = measurement.downloadMbps,
                proxies = if (geo != null) listOf(
                    ProxySpeed(
                        id = "direct",
                        label = "direct",
                        reachable = true,
                        ttfbMs = measurement.ttfbMs,
                        downloadMbps = measurement.downloadMbps,
                        server = measurement.server,
                        country = geo.countryCode,
                        error = measurement.error,
                    ),
                ) else emptyList(),
                error = if (geo == null) "no answer" else "",
            )
        } catch (t: Throwable) {
            ProfileNetResult(reachable = false, via = "direct", error = t.javaClass.simpleName)
        }
    }

    /** Proxy ids measured by the last run, newest values only, for [ProxySpeedStore]. */
    internal fun measurements(results: Map<String, ProfileNetResult>, at: Long = System.currentTimeMillis()): Map<String, ProxySpeedStore.Entry> =
        results.values.flatMap { it.proxies }.filter { it.reachable }.associate { row ->
            row.id to ProxySpeedStore.Entry(
                ttfbMs = row.ttfbMs,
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
            val ms = if (r.reachable && r.millis > 0) " \u00b7 " + r.millis + " ms" else ""
            val mbps = if (r.downloadMbps > 0) String.format(" \u00b7 %.1f Mbit/s", r.downloadMbps) else ""
            val geo = listOf(r.exitIp, r.country, r.city).filter { it.isNotBlank() }.joinToString(", ")
            val tail = if (r.reachable) geo.ifBlank { "?" } else r.error.ifBlank { unreachableLabel }
            val head = mark + " " + p.name + via + ": " + tail + ms + mbps
            if (r.proxies.size <= 1) head else head + "\n" + r.proxies.sortedBy { it.rank }.joinToString("\n") { row ->
                val state = if (row.reachable) {
                    listOf(
                        if (row.ttfbMs > 0) "${row.ttfbMs} ms" else "",
                        if (row.downloadMbps > 0) String.format("%.1f Mbit/s", row.downloadMbps) else "",
                        row.country,
                        row.server,
                    ).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
                } else row.error.ifBlank { unreachableLabel }
                "   \u00b7 " + row.label + ": " + state
            }
        }
}
