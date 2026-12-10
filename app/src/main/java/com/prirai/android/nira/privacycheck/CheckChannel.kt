package com.prirai.android.nira.privacycheck

/**
 * The text protocol of the privacy check, as written into the tab title by
 * `assets/extensions/niraex-check/content.js`.
 *
 * Kept separate (and free of Android types) so the parsing can be unit tested: this channel is
 * the only one that survives without native messaging, and it is the first thing to break when
 * the scan site or Gecko changes what a title may hold.
 */
internal object CheckChannel {
    const val PROGRESS_PREFIX = "NIRAEX0:"
    const val RESULT_PREFIX = "NIRAEX1:"

    enum class Kind { NONE, PROGRESS, RESULT }

    fun kind(title: String): Kind = when {
        title.startsWith(RESULT_PREFIX) -> Kind.RESULT
        title.startsWith(PROGRESS_PREFIX) -> Kind.PROGRESS
        else -> Kind.NONE
    }

    /** What the UI shows as the "script" stage. */
    fun progressOf(title: String): String =
        if (kind(title) == Kind.PROGRESS) title.removePrefix(PROGRESS_PREFIX).take(110) else "-"

    /**
     * The JSON the page script handed over, or null when the payload is not (or no longer) valid.
     * MIME decoder on purpose: a title may carry line separators, the strict decoder would fail
     * on them, and a silently truncated title must read as "unreadable", not as an exception.
     */
    fun resultJson(title: String): String? {
        if (kind(title) != Kind.RESULT) return null
        val payload = title.removePrefix(RESULT_PREFIX).trim()
        if (payload.length < 8) return null
        val bytes = runCatching { java.util.Base64.getMimeDecoder().decode(payload) }.getOrNull() ?: return null
        val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull() ?: return null
        return text.trim().takeIf { it.startsWith("{") && it.endsWith("}") }
    }
}
