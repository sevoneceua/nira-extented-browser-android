package com.prirai.android.nira.browser.profile

import com.prirai.android.nira.browser.profile.IdentityStatus.Level
import com.prirai.android.nira.proxy.WebRtcMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityStatusTest {
    private fun s(connected: Boolean, vararg stages: Pair<String, String>) =
        IdentityStatus.summarize(WebRtcMode.REPLACE, connected, mapOf(*stages))

    @Test
    fun otherModesAreNotJudged() {
        assertEquals(Level.INFO, IdentityStatus.summarize(WebRtcMode.DISABLED, false, emptyMap()).level)
        assertEquals(Level.INFO, IdentityStatus.summarize(WebRtcMode.REAL, false, emptyMap()).level)
    }

    @Test
    fun deliveredCandidatesMeanItWorks() {
        assertEquals(Level.OK, s(true, "installed" to "", "emitted" to "srflx 2").level)
    }

    @Test
    fun anErrorWinsOverEverything() {
        val r = s(true, "installed" to "", "emitted" to "x", "error" to "install: boom")
        assertEquals(Level.BAD, r.level)
        assertTrue(r.text, r.text.contains("boom"))
    }

    @Test
    fun startedButNotDeliveredIsAWarning() {
        assertEquals(Level.WARN, s(true, "installed" to "", "begin" to "").level)
    }

    @Test
    fun readyButUnusedIsInformation() {
        assertEquals(Level.INFO, s(true, "installed" to "", "config" to "replace ip").level)
    }

    @Test
    fun noSignOfTheScriptIsBadOnlyWhenTheExtensionIsConnected() {
        assertEquals(Level.BAD, s(true).level)
        assertEquals(Level.WARN, s(false).level)
    }
}
