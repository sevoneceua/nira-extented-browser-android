package com.prirai.android.nira.browser.profile

import com.prirai.android.nira.proxy.WebRtcMode
import com.prirai.android.nira.proxy.WebRtcPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserAgentsTest {
    @Test
    fun everyPresetCarriesTheEnginesOwnVersionAndOnlyFirefoxFamilyTokens() {
        for (p in UserAgents.PRESETS) {
            val ua = p.userAgent(160)
            assertTrue(ua, ua.startsWith("Mozilla/5.0 ("))
            assertTrue(ua, ua.contains("Firefox/160.0"))
            assertTrue(ua, ua.contains("rv:160.0"))
            assertFalse(ua, ua.contains("Chrome") || ua.contains("Safari/") || ua.contains("{v}"))
        }
    }

    @Test
    fun presetIdsAreUnique() {
        assertEquals(UserAgents.PRESETS.size, UserAgents.PRESETS.map { it.id }.toSet().size)
    }

    @Test
    fun androidPresetsKeepTheDevicesOwnPlatformDesktopOnesSetIt() {
        val android = UserAgents.resolve("fx-android-14", "", 160)!!
        assertEquals("Mozilla/5.0 (Android 14; Mobile; rv:160.0) Gecko/160.0 Firefox/160.0", android.userAgent)
        assertNull(android.platform)
        val win = UserAgents.resolve("fx-win", "", 160)!!
        assertEquals("Win32", win.platform)
        assertEquals("Windows NT 10.0; Win64; x64", win.oscpu)
        assertEquals("Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:160.0) Gecko/20100101 Firefox/160.0", win.userAgent)
    }

    @Test
    fun noChoiceOrAnUnknownOneLeavesTheEngineAlone() {
        assertNull(UserAgents.resolve("", "", 160))
        assertNull(UserAgents.resolve("fx-nonexistent", "", 160))
        assertNull(UserAgents.resolve(UserAgents.CUSTOM, "   ", 160))
        assertNull(UserAgents.resolve(UserAgents.CUSTOM, "a\nb", 160))
    }

    @Test
    fun aCustomStringGetsThePlatformOfItsOperatingSystem() {
        val mac = UserAgents.resolve(UserAgents.CUSTOM, " Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:1.0) Gecko/20100101 Firefox/1.0 ", 160)!!
        assertEquals("MacIntel", mac.platform)
        assertTrue(mac.userAgent.startsWith("Mozilla/5.0 (Macintosh"))
        assertNull(UserAgents.resolve(UserAgents.CUSTOM, "SomethingElse/1.0", 160)!!.platform)
    }

    @Test
    fun prefsCarryOnlyWhatTheSpecSets() {
        val android = UserAgents.prefs(UserAgents.resolve("fx-android-14", "", 160)!!)
        assertEquals(setOf("general.useragent.override"), android.keys)
        val linux = UserAgents.prefs(UserAgents.resolve("fx-linux", "", 160)!!)
        assertEquals("Linux x86_64", linux["general.platform.override"])
        assertNotNull(linux["general.appversion.override"])
    }

    @Test
    fun majorVersionIsParsedFromTheEnginesVersion() {
        assertEquals(160, UserAgents.majorOf("160.0"))
        assertEquals(160, UserAgents.majorOf(" 160.0.1 "))
        assertNull(UserAgents.majorOf("x"))
    }

    @Test
    fun webRtcDefaultsFollowTheProxies() {
        assertEquals(WebRtcMode.REPLACE, WebRtcPolicy.mode("", true))
        assertEquals(WebRtcMode.REAL, WebRtcPolicy.mode("", false))
        assertEquals(WebRtcMode.DISABLED, WebRtcPolicy.mode("disabled", true))
        assertEquals(WebRtcMode.REAL, WebRtcPolicy.mode("real", true))
        assertEquals(WebRtcMode.REPLACE, WebRtcPolicy.mode("garbage", true))
    }

    @Test
    fun webRtcPrefsNeverLetTheEngineGatherARealAddressInReplaceMode() {
        val p = WebRtcPolicy.prefs(WebRtcMode.REPLACE, hasProxies = true)
        assertEquals(true, p["media.peerconnection.enabled"])
        assertEquals(true, p["media.peerconnection.ice.no_host"])
        assertEquals(true, p["media.peerconnection.ice.default_address_only"])
        assertEquals(true, p["media.peerconnection.ice.proxy_only_if_behind_proxy"])
        assertEquals(false, WebRtcPolicy.prefs(WebRtcMode.DISABLED, true)["media.peerconnection.enabled"])
        assertTrue(WebRtcPolicy.prefs(WebRtcMode.REAL, true).isEmpty())
        assertTrue(WebRtcPolicy.prefs(WebRtcMode.REPLACE, hasProxies = false).isEmpty())
    }
}
