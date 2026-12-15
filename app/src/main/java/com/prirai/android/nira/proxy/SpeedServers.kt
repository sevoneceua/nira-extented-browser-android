package com.prirai.android.nira.proxy

import android.content.Context
import com.prirai.android.nira.browser.profile.CrossProcessPrefs

/**
 * The speed test servers [com.prirai.android.nira.proxy.NetProbe] is allowed to talk to, and whether the profile list measures
 * speed at all. Public instances come and go and their paths are theirs to change, so the list is
 * editable and what is stored here overrides the built-in set instead of being merged with it.
 *
 * One server per line in the editor: either a bare url, or `name|url`, or
 * `name|url|pingFile|downloadFile` for an instance whose backend is not the reference PHP one.
 */
object SpeedServers {
    private const val PREFS = "nira_speed_servers"
    private const val KEY_LIST = "list"
    private const val KEY_ENABLED = "enabled"

    /**
     * Taken from the official server-list.json of the LibreSpeed project (December 2026). Kept
     * deliberately short: these are candidates, not a promise, which is why the list is editable.
     */
    /**
     * Cloudflare's own speed endpoints, the ones its browser test uses. Not a LibreSpeed instance,
     * and that is the point: when the whole list above is dead or blocked, ping and download still
     * get measured somewhere, and that somewhere is the same service a user can compare against.
     */
    val FALLBACK = SpeedServer("Cloudflare", "https://speed.cloudflare.com", "__down?bytes=0", "__down?bytes=6000000")

    val BUILT_IN = listOf(
        SpeedServer("Amsterdam \u00b7 Clouvider", "https://ams.speedtest.clouvider.net/backend"),
        SpeedServer("Frankfurt \u00b7 Clouvider", "https://fra.speedtest.clouvider.net/backend"),
        SpeedServer("Nuremberg \u00b7 LibreSpeed", "https://de4.backend.librespeed.org"),
        SpeedServer("Vilnius \u00b7 Time4VPS", "https://lt1.backend.librespeed.org"),
        SpeedServer("Prague \u00b7 CESNET", "https://speedtest.cesnet.cz", "backend/empty.php", "backend/garbage.php"),
        SpeedServer("New York \u00b7 Clouvider", "https://nyc.speedtest.clouvider.net/backend"),
        SpeedServer("Los Angeles \u00b7 Sharktech", "https://laxspeed.sharktech.net", "backend/empty.php", "backend/garbage.php"),
        SpeedServer("Singapore \u00b7 dsgroupmedia", "https://speedtest.dsgroupmedia.com", "backend/empty.php", "backend/garbage.php"),
    )

    private fun prefs(context: Context) = CrossProcessPrefs(context.applicationContext, PREFS)

    /** Off by default: a throughput probe of every proxy of every profile costs seconds. */
    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) = prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }

    fun list(context: Context): List<SpeedServer> {
        val raw = prefs(context).getString(KEY_LIST, null)?.trim()
        if (raw.isNullOrEmpty()) return BUILT_IN
        return raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { parseLine(it) }.toList()
            .ifEmpty { BUILT_IN }
    }

    fun setList(context: Context, lines: String) = prefs(context).edit { putString(KEY_LIST, lines.trim()) }

    /** What the editor shows: the stored list, or the built-in one written out in its own format. */
    fun text(context: Context): String {
        val raw = prefs(context).getString(KEY_LIST, null)?.trim()
        if (!raw.isNullOrEmpty()) return raw
        return BUILT_IN.joinToString("\n") { "${it.label}|${it.base}|${it.pingPath}|${it.downloadPath}" }
    }

    fun isDefaultList(context: Context) = prefs(context).getString(KEY_LIST, null).isNullOrBlank()

    fun resetToBuiltIn(context: Context) = prefs(context).edit { remove(KEY_LIST) }

    private fun parseLine(line: String): SpeedServer? {
        val parts = line.split('|').map { it.trim() }
        val url = if (parts.size == 1) parts[0] else parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: parts[0]
        if (!url.startsWith("http")) return null
        val label = if (parts.size == 1) url.substringAfter("://").substringBefore("/") else parts[0]
        val ping = parts.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: "empty.php"
        val download = parts.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: "garbage.php"
        return SpeedServer(label.ifBlank { url }, url, ping, download)
    }
}
