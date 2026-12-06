package com.prirai.android.nira.browser.profile

import android.content.Context

/** App-wide NiraEx settings shared by the profile list and the browser process. */
object AppSettings {
    private const val STORE = "niraex_settings"
    private const val KEY_CACHE_MB = "cache_mb"

    const val DEFAULT_CACHE_MB = 100
    val CACHE_OPTIONS_MB = listOf(25, 50, 100, 250, 500)

    private fun store(context: Context) = CrossProcessPrefs(context.realContext(), STORE)

    /** Maximum size of the page cache of ONE profile, in MB. */
    fun cacheMb(context: Context): Int =
        store(context).getString(KEY_CACHE_MB, null)?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_CACHE_MB

    fun setCacheMb(context: Context, mb: Int) {
        store(context).edit { putString(KEY_CACHE_MB, mb.toString()) }
    }
}
