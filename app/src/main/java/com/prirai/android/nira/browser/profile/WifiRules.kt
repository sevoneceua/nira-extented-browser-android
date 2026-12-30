package com.prirai.android.nira.browser.profile

/**
 * The decision behind "this profile works only on these Wi-Fi networks", kept apart from Android
 * so it can be tested. It fails closed: a network whose name cannot be read is not an allowed one.
 */
object WifiRules {
    enum class Reason { NO_WIFI, NAME_UNREADABLE, NOT_ALLOWED, MOBILE_DATA }

    sealed interface Decision {
        data class Allowed(val ssid: String) : Decision
        data class Blocked(val reason: Reason, val ssid: String? = null) : Decision
    }

    /** "\"Home\"" -> Home; the placeholders Android gives when it may not tell the name -> null. */
    fun normalizeSsid(raw: String?): String? {
        var s = raw?.trim() ?: return null
        if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length - 1)
        if (s.isEmpty() || s == "<unknown ssid>" || s == "0x") return null
        return s
    }

    /** Why the name of the current Wi-Fi network could not be read, in one line for the person (and for a bug report). */
    fun explainUnreadable(
        sdk: Int,
        fineLocation: Boolean,
        coarseLocation: Boolean,
        locationOn: Boolean?,
        wifiStatePermission: Boolean,
        wifiNetworks: Int,
        raw: String,
    ): String {
        val parts = ArrayList<String>()
        if (!fineLocation) parts += if (coarseLocation) "only approximate location is granted: allow precise location" else "the location permission is not granted"
        if (locationOn == false) parts += "Location is switched off in the phone's quick settings"
        if (!wifiStatePermission) parts += "the Wi-Fi state permission is missing"
        if (wifiNetworks == 0) parts += "no Wi-Fi network is connected (mobile data does not count)"
        if (parts.isEmpty()) parts += "Android answered with an unknown name"
        return parts.joinToString("; ") + " [Android $sdk" + (if (raw.isNotBlank()) "; $raw" else "") + "]"
    }

    /**
     * [connected]: the names of the Wi-Fi networks the phone is on right now (null = connected but
     * the name is unreadable, e.g. no location permission). Allowed when any of them is on the list.
     */
    fun decide(allowed: List<String>, connected: List<String?>, defaultIsCellular: Boolean = false): Decision {
        if (connected.isEmpty()) return Decision.Blocked(Reason.NO_WIFI)
        connected.firstOrNull { it != null && it in allowed }?.let {
            // an allowed network, but Android sends the traffic through mobile data (the Wi-Fi has
            // no internet, or the phone prefers mobile data): that is a way out of the Wi-Fi limit
            if (defaultIsCellular) return Decision.Blocked(Reason.MOBILE_DATA, it)
            return Decision.Allowed(it)
        }
        if (connected.any { it == null }) return Decision.Blocked(Reason.NAME_UNREADABLE)
        return Decision.Blocked(Reason.NOT_ALLOWED, connected.firstOrNull())
    }
}
