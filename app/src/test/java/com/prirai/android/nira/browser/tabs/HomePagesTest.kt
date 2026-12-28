package com.prirai.android.nira.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePagesTest {
    @Test
    fun onlyTheInfoUrlIsTheInfoPage() {
        assertTrue(HomePages.isInfo("about:info"))
        assertFalse(HomePages.isInfo("about:homepage"))
        assertFalse(HomePages.isInfo("https://example.org/"))
        assertFalse(HomePages.isInfo(null))
    }

    @Test
    fun bothNativePagesCountAsHomeAndNothingElseDoes() {
        assertTrue(HomePages.isHome("about:info"))
        assertTrue(HomePages.isHome("about:homepage"))
        assertFalse(HomePages.isHome("about:blank"))
        assertFalse(HomePages.isHome(""))
        assertFalse(HomePages.isHome(null))
    }

    @Test
    fun typedNativePageNamesAreRecognisedWhateverTheirCase() {
        assertEquals(HomePages.INFO, HomePages.parse("about:info"))
        assertEquals(HomePages.INFO, HomePages.parse("  About:Info/ "))
        assertEquals(HomePages.NEW_TAB, HomePages.parse("about:homepage"))
        assertEquals(HomePages.NEW_TAB, HomePages.parse("ABOUT:HOME"))
        assertEquals(HomePages.NEW_TAB, HomePages.parse("about:newtab"))
        assertNull(HomePages.parse("about:config"))
        assertNull(HomePages.parse("info"))
        assertNull(HomePages.parse(null))
    }

    @Test
    fun aboutAddressesAreAddressesButSentencesAreNot() {
        assertTrue(HomePages.isAboutAddress("about:config"))
        assertTrue(HomePages.isAboutAddress(" about:addons "))
        assertTrue(HomePages.isAboutAddress("about:debugging#/runtime"))
        assertFalse(HomePages.isAboutAddress("about: config"))
        assertFalse(HomePages.isAboutAddress("what is about:config"))
        assertFalse(HomePages.isAboutAddress("https://example.org/about:x"))
        assertFalse(HomePages.isAboutAddress(null))
    }

    @Test
    fun theInfoTabGoesIntoTheContainerOfTheOtherTabs() {
        assertEquals("profile_a", HomePages.containerFor(listOf("profile_a", "profile_a", null), "profile_b"))
        assertEquals(null, HomePages.containerFor(listOf(null, null, "profile_a"), "profile_a"))
        assertEquals("profile_b", HomePages.containerFor(emptyList(), "profile_b"))
        // a tie: the one seen first
        assertEquals("profile_a", HomePages.containerFor(listOf("profile_a", null), "x"))
    }
}
