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
     * IANA time zone id, e.g. "Europe/Kyiv"; "auto" = the time zone of the proxy's exit IP (see
     * [detectedTimezone]). Empty is the device's own zone only for a profile without proxies: with
     * proxies it means "auto" (the device's real zone must not reach a site through a proxy).
     */
    val timezone: String = "",
    /** Time zone found for the exit IP at the last launch; used when [timezone] is "auto". */
    val detectedTimezone: String = "",
    /** Slugs (addons.mozilla.org) of the extensions this profile gets, from the app-wide list. */
    val extensions: List<String> = emptyList(),
    /** WebRTC handling: "" = default (replace with proxies, the engine's own without), "replace", "disabled", "real". */
    val webrtc: String = "",
    /** User-Agent: "" = the engine's own, a preset id from [UserAgents], or "custom" (see [uaCustom]). */
    val uaPreset: String = "",
    val uaCustom: String = "",
    /** Exit IP of the first working proxy at the last launch: the address WebRTC replacement shows. */
    val detectedExitIp: String = "",
    /** The profile works only on the Wi-Fi networks of [allowedWifi]; elsewhere it is cut off and blocked. */
    val wifiOnly: Boolean = false,
    /** Names (SSID) of the allowed Wi-Fi networks. A proxy is independent of this: either or both. */
    val allowedWifi: List<String> = emptyList(),
) {
    /** The zone follows the exit IP: chosen as "auto", or left empty on a profile that has proxies. */
    val followsExitIp: Boolean get() = proxies.isNotEmpty() && (timezone.isBlank() || timezone == AUTO_TIMEZONE)

    /**
     * The time zone the engine should present, or empty for the device's own (profiles without
     * proxies only). When the exit IP's zone is not known yet, UTC: wrong, but it does not tell a
     * site where the device really is, which the device's own zone would.
     */
    val effectiveTimezone: String get() = when {
        followsExitIp -> detectedTimezone.ifBlank { FALLBACK_TIMEZONE }
        timezone.isBlank() || timezone == AUTO_TIMEZONE -> ""
        else -> timezone
    }

    companion object {
        const val AUTO_TIMEZONE = "auto"
        const val FALLBACK_TIMEZONE = "Etc/UTC"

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
