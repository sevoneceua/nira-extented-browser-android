package com.prirai.android.nira.browser.profile

/**
 * The decision behind "this profile works only on these Wi-Fi networks", kept apart from Android
 * so it can be tested. It fails closed: a network whose name cannot be read is not an allowed one.
 */
object WifiRules {
    enum class Reason { NO_WIFI, NAME_UNREADABLE, NOT_ALLOWED }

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

    /**
     * [connected]: the names of the Wi-Fi networks the phone is on right now (null = connected but
     * the name is unreadable, e.g. no location permission). Allowed when any of them is on the list.
     */
    fun decide(allowed: List<String>, connected: List<String?>): Decision {
        if (connected.isEmpty()) return Decision.Blocked(Reason.NO_WIFI)
        connected.firstOrNull { it != null && it in allowed }?.let { return Decision.Allowed(it) }
        if (connected.any { it == null }) return Decision.Blocked(Reason.NAME_UNREADABLE)
        return Decision.Blocked(Reason.NOT_ALLOWED, connected.firstOrNull())
    }
}
