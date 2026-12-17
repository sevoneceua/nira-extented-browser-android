package com.prirai.android.nira.privacycheck

/**
 * The yes/no rules behind the check rows, kept apart from Android so they can be tested. The
 * rule that matters most: a row is only a *problem* when the page really said something wrong.
 * A value the scan did not deliver is "not read", never a red mark.
 */
internal object CheckRules {
    private val OFF_WORDS = Regex("^(disabled|off|blocked|not supported|unsupported|no|none|n/a|-+|—+)$", RegexOption.IGNORE_CASE)

    /** WebRTC value without the "(…)" notes, e.g. "203.0.113.5 (public)" -> "203.0.113.5". */
    fun bare(v: String) = v.replace(Regex("\\(.*?\\)"), "").trim()

    /**
     * WebRTC is fine when it is off (nothing can leak - this is the profile's goal), when it
     * shows no address, or when the address is the exit IP. Only a *different address* is a leak.
     */
    fun webrtcOk(webrtcValue: String, exitIp: String): Boolean {
        val w = bare(webrtcValue)
        return w.isEmpty() || OFF_WORDS.matches(w) || w == exitIp
    }

    /** Bot detection: "No" is good, a blank is "not read", anything else is a finding. */
    fun botStatus(value: String): CheckStatus = when {
        value.isBlank() -> CheckStatus.INFO
        value.trim().equals("no", ignoreCase = true) -> CheckStatus.OK
        else -> CheckStatus.BAD
    }

    /** Time zone of the IP against the browser's: not comparable (INFO) when either is missing. */
    fun timezoneStatus(tzIp: String, tzBrowser: String): CheckStatus = when {
        tzIp.isBlank() || tzBrowser.isBlank() -> CheckStatus.INFO
        tzBrowser.contains(tzIp) -> CheckStatus.OK
        else -> CheckStatus.BAD
    }

    /** "Firefox, Android"; "—" when nothing was read, never a bare ", ". */
    fun joinParts(sep: String, vararg parts: String): String =
        parts.filter { it.isNotBlank() }.joinToString(sep).ifBlank { "—" }
}
