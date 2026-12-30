package com.prirai.android.nira.browser.profile

import com.prirai.android.nira.browser.profile.WifiRules.Decision
import com.prirai.android.nira.browser.profile.WifiRules.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun anAllowedNetworkWhoseTrafficGoesThroughMobileDataIsBlocked() {
        assertEquals(Decision.Blocked(Reason.MOBILE_DATA, "Home"), WifiRules.decide(allowed, listOf("Home"), defaultIsCellular = true))
        assertEquals(Decision.Allowed("Home"), WifiRules.decide(allowed, listOf("Home"), defaultIsCellular = false))
        // mobile data as the default changes nothing for a network that is not allowed anyway
        assertEquals(Decision.Blocked(Reason.NOT_ALLOWED, "Cafe"), WifiRules.decide(allowed, listOf("Cafe"), defaultIsCellular = true))
    }

    @Test
    fun theReasonForAnUnreadableNameIsSpelledOut() {
        val a = WifiRules.explainUnreadable(34, fineLocation = false, coarseLocation = true, locationOn = true, wifiStatePermission = true, wifiNetworks = 1, raw = "caps=<unknown ssid>")
        assertTrue(a, a.contains("precise location"))
        val b = WifiRules.explainUnreadable(34, true, true, locationOn = false, wifiStatePermission = true, wifiNetworks = 1, raw = "")
        assertTrue(b, b.contains("switched off"))
        val c = WifiRules.explainUnreadable(34, true, true, true, wifiStatePermission = false, wifiNetworks = 0, raw = "")
        assertTrue(c, c.contains("Wi-Fi state permission") && c.contains("no Wi-Fi network"))
        val d = WifiRules.explainUnreadable(34, true, true, true, true, 1, "caps=<unknown ssid>, legacy=<unknown ssid>")
        assertTrue(d, d.contains("unknown name") && d.contains("legacy="))
    }
}
