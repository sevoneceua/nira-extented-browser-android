package com.prirai.android.nira.profiles

import android.content.Context
import com.prirai.android.nira.browser.profile.CrossProcessPrefs
import org.json.JSONObject

/**
 * The last measured speed of every proxy, kept by proxy id so a profile that was checked from the
 * list can be sorted inside its own editor without checking it again. Written by the profile-list
 * check, read by [ProfileEditScreen]; the numbers are hints, not truth, so they are never used to
 * route traffic - only to order the list the user then edits by hand.
 */
internal object ProxySpeedStore {

    /** Older than this and the ranking is presented as a guess rather than a measurement. */
    const val FRESH_MS = 7 * 24 * 60 * 60 * 1000L

    data class Entry(
        val connectMs: Long = 0,
        val pingMs: Long = 0,
        val jitterMs: Long = 0,
        val downloadMbps: Double = 0.0,
        val server: String = "",
        val at: Long = 0,
    ) {
        val usable get() = pingMs > 0 || downloadMbps > 0
        /** Same key as [com.prirai.android.nira.profiles.ProxySpeed.rank]: latency first. */
        val rank: Double get() = when {
            pingMs > 0 && downloadMbps > 0 -> pingMs - minOf(downloadMbps, 200.0)
            pingMs > 0 -> pingMs.toDouble()
            downloadMbps > 0 -> 1_000_000.0 / downloadMbps
            else -> Double.MAX_VALUE
        }

        /** What the editor shows next to the proxy after a sort. */
        fun render(): String = listOf(
            if (pingMs > 0) "ping $pingMs" + (if (jitterMs > 0) "±$jitterMs" else "") + " ms" else "",
            if (downloadMbps > 0) String.format("%.1f Mbit/s", downloadMbps) else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun prefs(context: Context) = CrossProcessPrefs(context.applicationContext, "nira_proxy_speed")

    fun all(context: Context): Map<String, Entry> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val out = LinkedHashMap<String, Entry>()
            for (id in obj.keys()) {
                val e = obj.optJSONObject(id) ?: continue
                out[id] = Entry(
                    connectMs = e.optLong("connect"),
                    pingMs = e.optLong("ping"),
                    jitterMs = e.optLong("jitter"),
                    downloadMbps = e.optDouble("mbps", 0.0),
                    server = e.optString("server"),
                    at = e.optLong("at"),
                )
            }
            out
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun remember(context: Context, measurements: Map<String, Entry>) {
        if (measurements.isEmpty()) return
        val merged = JSONObject()
        all(context).forEach { (id, e) -> merged.put(id, json(e)) }
        measurements.forEach { (id, e) -> merged.put(id, json(e)) }
        prefs(context).edit { putString(KEY, merged.toString()) }
    }

    private fun json(e: Entry) = JSONObject()
        .put("connect", e.connectMs)
        .put("ping", e.pingMs)
        .put("jitter", e.jitterMs)
        .put("mbps", e.downloadMbps)
        .put("server", e.server)
        .put("at", e.at)

    private const val KEY = "measurements"
}
