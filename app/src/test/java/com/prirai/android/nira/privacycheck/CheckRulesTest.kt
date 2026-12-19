package com.prirai.android.nira.privacycheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckRulesTest {
    @Test
    fun disabledWebRtcIsNotALeak() {
        assertTrue(CheckRules.webrtcOk("disabled", "203.0.113.5"))
        assertTrue(CheckRules.webrtcOk("Not supported", "203.0.113.5"))
        assertTrue(CheckRules.webrtcOk("", "203.0.113.5"))
    }

    @Test
    fun webRtcWithTheExitAddressIsFineAndAnotherAddressIsALeak() {
        assertTrue(CheckRules.webrtcOk("203.0.113.5 (public)", "203.0.113.5"))
        assertFalse(CheckRules.webrtcOk("198.51.100.77", "203.0.113.5"))
    }

    @Test
    fun anUnreadBotRowIsNotAProblem() {
        assertEquals(CheckStatus.INFO, CheckRules.botStatus(""))
        assertEquals(CheckStatus.OK, CheckRules.botStatus("No"))
        assertEquals(CheckStatus.BAD, CheckRules.botStatus("Yes"))
    }

    @Test
    fun timeZoneNeedsBothSidesToJudge() {
        assertEquals(CheckStatus.INFO, CheckRules.timezoneStatus("", "Europe/Amsterdam"))
        assertEquals(CheckStatus.OK, CheckRules.timezoneStatus("Europe/Amsterdam", "Europe/Amsterdam"))
        assertEquals(CheckStatus.BAD, CheckRules.timezoneStatus("Europe/Amsterdam", "Europe/Kyiv"))
    }

    @Test
    fun missingPartsDoNotLeaveBareSeparators() {
        assertEquals("—", CheckRules.joinParts(", ", "", ""))
        assertEquals("Firefox", CheckRules.joinParts(", ", "Firefox", ""))
        assertEquals("Firefox, Android", CheckRules.joinParts(", ", "Firefox", "Android"))
    }

    @Test
    fun jsTimeIsJudgedAgainstTheProfilesOffset() {
        assertEquals(CheckStatus.OK, CheckRules.jsTimeStatus(60, 60))
        assertEquals(CheckStatus.BAD, CheckRules.jsTimeStatus(120, 60))
        assertEquals(CheckStatus.INFO, CheckRules.jsTimeStatus(120, null))
    }

    @Test
    fun offsetsAndClockAreReadable() {
        assertEquals("UTC", CheckRules.utcLabel(0))
        assertEquals("UTC+1", CheckRules.utcLabel(60))
        assertEquals("UTC-3:30", CheckRules.utcLabel(-210))
        assertEquals("UTC+5:45", CheckRules.utcLabel(345))
        // 2026-12-18 12:00:00 UTC
        assertEquals("13:00", CheckRules.clock(1_797_595_200_000L, 60))
        assertEquals("09:00", CheckRules.clock(1_797_595_200_000L, -180))
    }

    @Test
    fun webRtcValueIsJudgedByTheAddressesItShows() {
        assertTrue(CheckRules.webrtcOk("local: 3f2b0f0e-0a1b-4c2d-8e3f-123456789abc.local, public: 203.0.113.5", "203.0.113.5"))
        assertTrue(CheckRules.webrtcOk("3f2b0f0e-0a1b-4c2d-8e3f-123456789abc.local", "203.0.113.5"))
        assertFalse(CheckRules.webrtcOk("192.168.1.77 (local), 203.0.113.5 (public)", "203.0.113.5"))
        assertFalse(CheckRules.webrtcOk("198.51.100.77", "203.0.113.5"))
        assertTrue(CheckRules.webrtcOk("disabled", "203.0.113.5"))
    }

    @Test
    fun userAgentIsComparedWithThePresetAndItsPlatform() {
        assertEquals(CheckStatus.INFO, CheckRules.uaStatus("x", null, "y", null))
        assertEquals(CheckStatus.OK, CheckRules.uaStatus("ua", "ua", "Win32", "Win32"))
        assertEquals(CheckStatus.OK, CheckRules.uaStatus("ua", "ua", "Linux armv81", null))
        assertEquals(CheckStatus.BAD, CheckRules.uaStatus("other", "ua", "Win32", "Win32"))
        assertEquals(CheckStatus.BAD, CheckRules.uaStatus("ua", "ua", "Linux armv81", "Win32"))
    }
}
