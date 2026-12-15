package com.prirai.android.nira.profiles

import android.content.Context
import com.prirai.android.nira.browser.profile.CrossProcessPrefs
import org.json.JSONObject

/**
 * The last "check all profiles" run: its results, its timestamp and whether the user folded the
 * panel away. Kept in [CrossProcessPrefs] because a check that disappears when the user pops a
 * profile open and comes back is a check that never happened - the numbers were the point.
 *
 * The fold survives everything except a new run: after checking, the results are shown unfolded,
 * and whatever the user folds stays folded.
 */
internal object ProfilesCheckStore {

    /** Older than this and the numbers describe a network the profile may not use any more. */
    const val STALE_AFTER_MS = 24 * 60 * 60 * 1000L

    private const val KEY_SNAPSHOT = "profiles_check_snapshot"
    private const val KEY_COLLAPSED = "profiles_check_collapsed"

    data class Snapshot(val checkedAt: Long, val results: Map<String, ProfileNetResult>)

    private fun prefs(context: Context) = CrossProcessPrefs(context.applicationContext, "nira_profiles_check")

    fun load(context: Context): Snapshot? {
        val raw = prefs(context).getString(KEY_SNAPSHOT, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val results = LinkedHashMap<String, ProfileNetResult>()
            val entries = obj.optJSONObject("results") ?: return null
            for (id in entries.keys()) {
                val e = entries.optJSONObject(id) ?: continue
                results[id] = ProfileNetResult(
                    reachable = e.optBoolean("reachable"),
                    exitIp = e.optString("exit_ip"),
                    country = e.optString("country"),
                    city = e.optString("city"),
                    via = e.optString("via"),
                    millis = e.optLong("millis"),
                    pingMs = e.optLong("ping"),
                    jitterMs = e.optLong("jitter"),
                    geoMs = e.optLong("geo"),
                    downloadMbps = e.optDouble("mbps", 0.0),
                    server = e.optString("server"),
                    error = e.optString("error"),
                    proxies = e.optJSONArray("proxies").let { arr ->
                        if (arr == null) emptyList() else (0 until arr.length()).map { i ->
                            val row = arr.optJSONObject(i) ?: return@map null
                            ProxySpeed(
                                id = row.optString("id"),
                                label = row.optString("label"),
                                reachable = row.optBoolean("reachable"),
                                connectMs = row.optLong("connect"),
                                pingMs = row.optLong("ping"),
                                jitterMs = row.optLong("jitter"),
                                downloadMbps = row.optDouble("mbps", 0.0),
                                server = row.optString("server"),
                                country = row.optString("country"),
                                error = row.optString("error"),
                            )
                        }.filterNotNull()
                    },
                )
            }
            Snapshot(obj.optLong("at"), results)
        } catch (t: Throwable) {
            null
        }
    }

    fun save(context: Context, checkedAt: Long, results: Map<String, ProfileNetResult>) {
        val entries = JSONObject()
        results.forEach { (id, r) ->
            entries.put(
                id,
                JSONObject()
                    .put("reachable", r.reachable)
                    .put("exit_ip", r.exitIp)
                    .put("country", r.country)
                    .put("city", r.city)
                    .put("via", r.via)
                    .put("millis", r.millis)
                    .put("error", r.error)
                    .put("ping", r.pingMs)
                    .put("jitter", r.jitterMs)
                    .put("geo", r.geoMs)
                    .put("mbps", r.downloadMbps)
                    .put("server", r.server)
                    .put(
                        "proxies",
                        org.json.JSONArray().apply {
                            r.proxies.forEach { row ->
                                put(
                                    JSONObject()
                                        .put("id", row.id)
                                        .put("label", row.label)
                                        .put("reachable", row.reachable)
                                        .put("connect", row.connectMs)
                                        .put("ping", row.pingMs)
                                        .put("jitter", row.jitterMs)
                                        .put("mbps", row.downloadMbps)
                                        .put("server", row.server)
                                        .put("country", row.country)
                                        .put("error", row.error),
                                )
                            }
                        },
                    ),
            )
        }
        val json = JSONObject().put("at", checkedAt).put("results", entries).toString()
        prefs(context).edit { putString(KEY_SNAPSHOT, json) }
    }

    fun isCollapsed(context: Context) = prefs(context).getBoolean(KEY_COLLAPSED, false)

    fun setCollapsed(context: Context, collapsed: Boolean) {
        prefs(context).edit { putBoolean(KEY_COLLAPSED, collapsed) }
    }

    fun isStale(checkedAt: Long, now: Long = System.currentTimeMillis()) =
        checkedAt > 0 && now - checkedAt > STALE_AFTER_MS
}
