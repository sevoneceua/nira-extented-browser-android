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

    /**
     * The offset the page's JavaScript reports (minutes east of UTC) against the one the profile's
     * time zone should give. No expectation (a profile on the device's own zone) is not judged.
     */
    fun jsTimeStatus(jsOffsetMinutes: Int, expectedOffsetMinutes: Int?): CheckStatus = when {
        expectedOffsetMinutes == null -> CheckStatus.INFO
        jsOffsetMinutes == expectedOffsetMinutes -> CheckStatus.OK
        else -> CheckStatus.BAD
    }

    /** "UTC+1", "UTC-3:30", "UTC". */
    fun utcLabel(offsetMinutes: Int): String {
        if (offsetMinutes == 0) return "UTC"
        val sign = if (offsetMinutes < 0) "-" else "+"
        val abs = kotlin.math.abs(offsetMinutes)
        val minutes = abs % 60
        return "UTC$sign${abs / 60}" + if (minutes == 0) "" else ":%02d".format(minutes)
    }

    /** Wall-clock "HH:mm" of [epochMillis] at [offsetMinutes] east of UTC. */
    fun clock(epochMillis: Long, offsetMinutes: Int): String {
        val local = Math.floorMod(epochMillis / 60_000 + offsetMinutes, 24 * 60)
        return "%02d:%02d".format(local / 60, local % 60)
    }

    /** "Firefox, Android"; "—" when nothing was read, never a bare ", ". */
    fun joinParts(sep: String, vararg parts: String): String =
        parts.filter { it.isNotBlank() }.joinToString(sep).ifBlank { "—" }
}
