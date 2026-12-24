package com.prirai.android.nira.browser.profile

import com.prirai.android.nira.browser.profile.WifiRules.Decision
import com.prirai.android.nira.browser.profile.WifiRules.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiRulesTest {
    private val allowed = listOf("Home", "Office 5G")

    @Test
    fun namesAreReadFromAndroidsQuotedForm() {
        assertEquals("Home", WifiRules.normalizeSsid("\"Home\""))
        assertEquals("Office 5G", WifiRules.normalizeSsid(" Office 5G "))
        assertNull(WifiRules.normalizeSsid("<unknown ssid>"))
        assertNull(WifiRules.normalizeSsid("0x"))
        assertNull(WifiRules.normalizeSsid("\"\""))
        assertNull(WifiRules.normalizeSsid(null))
    }

    @Test
    fun anAllowedNetworkLetsTheProfileWork() {
        assertEquals(Decision.Allowed("Home"), WifiRules.decide(allowed, listOf("Home")))
        assertEquals(Decision.Allowed("Office 5G"), WifiRules.decide(allowed, listOf("Cafe", "Office 5G")))
    }

    @Test
    fun noWifiAtAllIsBlocked() {
        assertEquals(Decision.Blocked(Reason.NO_WIFI), WifiRules.decide(allowed, emptyList()))
    }

    @Test
    fun anotherNetworkIsBlockedAndNamed() {
        assertEquals(Decision.Blocked(Reason.NOT_ALLOWED, "Cafe"), WifiRules.decide(allowed, listOf("Cafe")))
    }

    @Test
    fun anUnreadableNameIsNeverAnAllowedOne() {
        assertEquals(Decision.Blocked(Reason.NAME_UNREADABLE), WifiRules.decide(allowed, listOf(null)))
        // but a readable allowed network beside it still counts
        assertEquals(Decision.Allowed("Home"), WifiRules.decide(allowed, listOf(null, "Home")))
    }

    @Test
    fun theNameMustMatchExactly() {
        assertEquals(Decision.Blocked(Reason.NOT_ALLOWED, "home"), WifiRules.decide(allowed, listOf("home")))
    }
}
