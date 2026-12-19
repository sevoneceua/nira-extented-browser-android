package com.prirai.android.nira.browser.profile

/**
 * User-Agent presets of a profile. Only Firefox and its relatives, on purpose: the engine is
 * Gecko, and a page can tell Gecko from Blink by a dozen things that no string hides (the error
 * stack format, the CSS and JS features that exist, the missing window.chrome and Client Hints).
 * A Chrome user agent on Gecko is the one lie that is easy to catch. The version in every preset is
 * the engine's own major version, for the same reason: a page that checks which features exist
 * finds the ones of the version it was told.
 *
 * A UA string alone is not an identity: the presets also set navigator.platform, oscpu and
 * appVersion to match. What they cannot change is the screen, touch support and sensors of the
 * device; a desktop preset on a phone is therefore the easier one to see through, and the Android
 * presets are the consistent ones.
 */
object UserAgents {
    const val CUSTOM = "custom"

    class Preset(val id: String, val group: String, val label: String, private val template: String, val platform: String?, val oscpu: String?, val appVersion: String?) {
        fun userAgent(engineMajor: Int): String = template.replace("{v}", engineMajor.toString())
    }

    /** What the engine is told for one profile. A null part is left as the engine has it. */
    class Spec(val userAgent: String, val platform: String?, val oscpu: String?, val appVersion: String?)

    private fun android(version: Int, kind: String) = Preset(
        id = "fx-android-$version" + if (kind == "Tablet") "-tablet" else "",
        group = "Firefox for Android",
        label = "Android $version" + if (kind == "Tablet") " (tablet)" else "",
        template = "Mozilla/5.0 (Android $version; $kind; rv:{v}.0) Gecko/{v}.0 Firefox/{v}.0",
        platform = null, // the real device's own: Linux armv8l / aarch64
        oscpu = null,
        appVersion = null,
    )

    val PRESETS: List<Preset> = listOf(
        android(15, "Mobile"),
        android(14, "Mobile"),
        android(13, "Mobile"),
        android(12, "Mobile"),
        android(14, "Tablet"),
        Preset("fx-win", "Firefox (desktop)", "Windows 10/11", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:{v}.0) Gecko/20100101 Firefox/{v}.0", "Win32", "Windows NT 10.0; Win64; x64", "5.0 (Windows)"),
        Preset("fx-mac", "Firefox (desktop)", "macOS", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:{v}.0) Gecko/20100101 Firefox/{v}.0", "MacIntel", "Intel Mac OS X 10.15", "5.0 (Macintosh)"),
        Preset("fx-linux", "Firefox (desktop)", "Linux", "Mozilla/5.0 (X11; Linux x86_64; rv:{v}.0) Gecko/20100101 Firefox/{v}.0", "Linux x86_64", "Linux x86_64", "5.0 (X11)"),
        Preset("fx-ubuntu", "Firefox (desktop)", "Ubuntu", "Mozilla/5.0 (X11; Ubuntu; Linux x86_64; rv:{v}.0) Gecko/20100101 Firefox/{v}.0", "Linux x86_64", "Linux x86_64", "5.0 (X11)"),
        Preset("fx-uniform-win", "Mullvad / Tor Browser / LibreWolf style", "Windows, uniform string", "Mozilla/5.0 (Windows NT 10.0; rv:{v}.0) Gecko/20100101 Firefox/{v}.0", "Win32", "Windows NT 10.0; Win64; x64", "5.0 (Windows)"),
    )

    fun preset(id: String): Preset? = PRESETS.firstOrNull { it.id == id }

    /** The spec for a profile's choice, or null for "leave the engine's own". [engineMajor] is Gecko's major version. */
    fun resolve(presetId: String, custom: String, engineMajor: Int): Spec? {
        if (presetId == CUSTOM) {
            val ua = custom.trim()
            if (ua.isEmpty() || ua.contains('\n') || ua.contains('\r')) return null
            return fromCustom(ua)
        }
        val p = preset(presetId) ?: return null
        return Spec(p.userAgent(engineMajor), p.platform, p.oscpu, p.appVersion)
    }

    /** A typed string: the OS words in it decide the matching platform values; none found = leave them. */
    internal fun fromCustom(ua: String): Spec = when {
        ua.contains("Windows NT") -> Spec(ua, "Win32", "Windows NT 10.0; Win64; x64", "5.0 (Windows)")
        ua.contains("Macintosh") -> Spec(ua, "MacIntel", "Intel Mac OS X 10.15", "5.0 (Macintosh)")
        ua.contains("Android") -> Spec(ua, null, null, null)
        ua.contains("X11") || ua.contains("Linux") -> Spec(ua, "Linux x86_64", "Linux x86_64", "5.0 (X11)")
        else -> Spec(ua, null, null, null)
    }

    /** Engine preferences for the spec (merged into the Gecko config file at start). */
    fun prefs(spec: Spec): Map<String, Any> {
        val m = LinkedHashMap<String, Any>()
        m["general.useragent.override"] = spec.userAgent
        spec.platform?.let { m["general.platform.override"] = it }
        spec.oscpu?.let { m["general.oscpu.override"] = it }
        spec.appVersion?.let { m["general.appversion.override"] = it }
        return m
    }

    /** "160.0" or "160.0.1" -> 160; null if it is not a version. */
    fun majorOf(version: String): Int? = version.trim().substringBefore('.').toIntOrNull()
}
