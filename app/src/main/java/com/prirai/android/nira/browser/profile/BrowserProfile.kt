package com.prirai.android.nira.browser.profile

import java.util.UUID

/**
 * Represents a browser profile with isolated browsing data
 * Each profile has its own cookies, session storage, and tabs
 */
data class BrowserProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val color: Int,
    /** Optional second accent; 0 means none. */
    val secondaryColor: Int = 0,
    val emoji: String = "👤",
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Free-form note shown on the profile list and editable while the profile runs. */
    val note: String = "",
    /** Proxies in priority order (first = preferred, the rest are fallbacks). Empty = direct. */
    val proxies: List<com.prirai.android.nira.proxy.ProxyEntry> = emptyList(),
    /** Epoch millis of the last launch; 0 = never. */
    val lastLaunchedAt: Long = 0L,
    /** BCP-47 language tag the profile should present, e.g. "ru-RU"; empty = device default. */
    val language: String = "",
    /**
     * IANA time zone id, e.g. "Europe/Kyiv"; empty = device default; "auto" = the time zone of
     * the proxy's exit IP (see [detectedTimezone]).
     */
    val timezone: String = "",
    /** Time zone found for the exit IP at the last launch; used when [timezone] is "auto". */
    val detectedTimezone: String = "",
    /** Slugs (addons.mozilla.org) of the extensions this profile gets, from the app-wide list. */
    val extensions: List<String> = emptyList(),
) {
    /** The time zone the engine should present, or empty for the device's own. */
    val effectiveTimezone: String get() = when (timezone) {
        "" -> ""
        AUTO_TIMEZONE -> detectedTimezone
        else -> timezone
    }

    companion object {
        const val AUTO_TIMEZONE = "auto"

        /**
         * The default profile that exists for all users
         * Replaces the old "Normal" mode
         */
        fun getDefaultProfile() = BrowserProfile(
            id = "default",
            name = "Default",
            color = com.prirai.android.nira.theme.ColorConstants.Profiles.DEFAULT_COLOR,
            emoji = "👤",
            isDefault = true
        )
        
        /**
         * Predefined colors for new profiles
         */
        val PROFILE_COLORS = com.prirai.android.nira.theme.ColorConstants.Profiles.COLORS
        
        /**
         * Predefined profile avatars: stable icon KEYS (see [ProfileIcons]),
         * stored in the same String field the old emoji list used - no
         * schema change. Legacy emoji values map to icons at render time.
         */
        val PROFILE_EMOJIS = ProfileIcons.KEYS

        /**
         * Get the icon key for a profile picker index
         */
        fun getEmojiForIndex(index: Int): String {
            return PROFILE_EMOJIS.getOrElse(index) { ProfileIcons.KEYS.first() }
        }

        /**
         * Canonical mapping from a (profile, private-mode) tuple to the
         * `contextId` string we persist on `TabSessionState` and
         * `TabGroup` rows.
         *
         * The built-in default profile is deliberately mapped to `null`
         * so it shares Gecko's default storage partition with custom
         * tabs (external VIEW intents) - keeping cookies and site data
         * aligned across the two surfaces. See
         * [com.prirai.android.nira.browser.profile.DefaultProfileTabMigration]
         * for the migration that cleared the previous
         * `"profile_default"` sentinel.
         */
        fun contextIdFor(profileId: String, isPrivate: Boolean = false): String? = when {
            isPrivate -> "private"
            profileId == "default" -> null
            else -> "profile_$profileId"
        }

        /** @see contextIdFor */
        fun contextIdFor(profile: BrowserProfile, isPrivate: Boolean = false): String? =
            contextIdFor(profile.id, isPrivate)
    }
}
