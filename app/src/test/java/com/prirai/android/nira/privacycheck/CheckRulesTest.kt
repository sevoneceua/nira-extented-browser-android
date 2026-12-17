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
}
