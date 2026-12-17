package com.prirai.android.nira.privacycheck

/**
 * When the profile check runs by itself. It is the base of the browser - the place to see and
 * control a profile's state - but a scan that opens a web page must not fire every time the start
 * page is shown again. The rule, in one place:
 *
 *  - the profile changed since the last check (its [signature] differs), or
 *  - the last check is at least [MAX_AGE_MS] old, or
 *  - there is no last check;
 *
 * otherwise the stored result is shown and the buttons run it by hand.
 */
internal object CheckSchedule {
    const val MAX_AGE_MS = 60L * 60L * 1000L

    fun due(now: Long, lastAt: Long, lastSignature: String?, signature: String): Boolean = when {
        lastAt <= 0L || lastSignature == null -> true
        lastSignature != signature -> true
        now < lastAt -> true // the clock was set back: the age cannot be trusted
        else -> now - lastAt >= MAX_AGE_MS
    }

    /** Only what changes what the scan sees, hashed so no proxy address or password is stored. */
    fun signature(vararg parts: Any?): String = parts.joinToString("|") { it.toString() }.hashCode().toString(16)
}
