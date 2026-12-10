package com.prirai.android.nira.profiles

import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.proxy.GeoLookup
import com.prirai.android.nira.proxy.ProxyTester
import com.prirai.android.nira.proxy.Tunnel
import java.net.InetSocketAddress
import java.net.Socket

/**
 * "Are these profiles actually usable?" check for the profile list: every profile is probed
 * through its own proxies (or directly when it has none) without opening it and without starting
 * the browser. It answers exactly two things - is there internet through this chain, and what is
 * the exit geo.
 *
 * Runs in the ":profiles" process, so it must not touch the browser components or the gateway:
 * only [ProxyTester] and [GeoLookup], which are plain sockets.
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
)

object ProfilesQuickCheck {

    /** Blocking; call on a worker thread. Probes are serial on purpose (one tunnel at a time). */
    fun run(profiles: List<BrowserProfile>): Map<String, ProfileNetResult> =
        profiles.associate { it.id to probe(it) }

    fun probe(profile: BrowserProfile): ProfileNetResult {
        if (profile.proxies.isEmpty()) return direct()
        var last = "no answer"
        // priority order: the first proxy that answers is the one the profile would use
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

    private fun direct(): ProfileNetResult {
        val start = System.nanoTime()
        return try {
            val geo = GeoLookup.lookup { host, port ->
                val s = Socket()
                s.connect(InetSocketAddress(host, port), 8000)
                s.soTimeout = 8000
                Tunnel(s.getInputStream(), s.getOutputStream(), s)
            }
            ProfileNetResult(
                reachable = geo != null,
                exitIp = geo?.ip ?: "",
                country = geo?.countryCode ?: "",
                city = geo?.city ?: "",
                via = "direct",
                millis = (System.nanoTime() - start) / 1_000_000,
                error = if (geo == null) "no answer" else "",
            )
        } catch (t: Throwable) {
            ProfileNetResult(reachable = false, via = "direct", error = t.javaClass.simpleName)
        }
    }

    /**
     * The text of the result panel, and the same text for the clipboard. Pure function of the
     * data, so it can be tested and so what the user reads is exactly what gets sent.
     */
    fun render(
        profiles: List<BrowserProfile>,
        results: Map<String, ProfileNetResult>,
        unreachableLabel: String = "unreachable",
    ): String = profiles.mapNotNull { p -> results[p.id]?.let { p to it } }
        .joinToString("\n") { (p, r) ->
            val mark = if (r.reachable) "\u2713" else "\u2717"
            val via = if (r.via.isBlank()) "" else " \u00b7 " + r.via
            val ms = if (r.reachable && r.millis > 0) " \u00b7 " + r.millis + " ms" else ""
            val geo = listOf(r.exitIp, r.country, r.city).filter { it.isNotBlank() }.joinToString(", ")
            val tail = if (r.reachable) geo.ifBlank { "?" } else r.error.ifBlank { unreachableLabel }
            mark + " " + p.name + via + ": " + tail + ms
        }
}
