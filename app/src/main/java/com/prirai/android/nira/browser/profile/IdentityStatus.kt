package com.prirai.android.nira.browser.profile

import com.prirai.android.nira.proxy.WebRtcMode

/**
 * What the identity extension has reported, in words for the profile card and the check: does the
 * page-side WebRTC script run, and if not, where it stopped. [stages] maps a stage name the script
 * reported ("installed", "config", "begin", "emitted", "error", ...) to its detail.
 */
object IdentityStatus {
    enum class Level { OK, WARN, BAD, INFO }

    data class Summary(val level: Level, val text: String)

    fun summarize(mode: WebRtcMode, connected: Boolean, stages: Map<String, String>): Summary {
        if (mode != WebRtcMode.REPLACE) return Summary(Level.INFO, "not used (mode ${mode.id})")
        stages["error"]?.let { return Summary(Level.BAD, "error: $it") }
        stages["emitted"]?.let { return Summary(Level.OK, "working ($it)") }
        val config = stages["config"]
        val injected = stages.containsKey("fallback-injected")
        return when {
            stages.containsKey("begin") -> Summary(Level.WARN, "a page started WebRTC but nothing was delivered yet" + (config?.let { " (config: $it)" } ?: ", config not received"))
            stages.containsKey("installed") || stages.containsKey("ctor") ->
                Summary(Level.INFO, "ready" + (if (injected) " (fallback injection)" else "") + (config?.let { ", config: $it" } ?: ", config not received yet") + "; no page has used WebRTC yet")
            injected -> Summary(Level.WARN, "page-world script was injected as a fallback, nothing more reported")
            stages.containsKey("absent") -> Summary(Level.WARN, "the page has no WebRTC (the engine has it switched off)")
            connected -> Summary(Level.BAD, "extension connected, but its page script has not run on any page")
            else -> Summary(Level.WARN, "extension not connected yet (open any website)")
        }
    }
}
