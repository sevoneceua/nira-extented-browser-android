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
        val ttfbMs: Long = 0,
        val downloadMbps: Double = 0.0,
        val server: String = "",
        val at: Long = 0,
    ) {
        val usable get() = ttfbMs > 0 || downloadMbps > 0
        /** Throughput wins; without it latency decides; a proxy that never answered goes last. */
        val rank: Double get() = when {
            downloadMbps > 0 -> -downloadMbps
            ttfbMs > 0 -> 1_000_000.0 / ttfbMs
            else -> Double.MAX_VALUE
        }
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
                    ttfbMs = e.optLong("ttfb"),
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
        .put("ttfb", e.ttfbMs)
        .put("mbps", e.downloadMbps)
        .put("server", e.server)
        .put("at", e.at)

    private const val KEY = "measurements"
}
