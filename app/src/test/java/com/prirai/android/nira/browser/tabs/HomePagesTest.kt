package com.prirai.android.nira.browser.tabs

import org.junit.Assert.assertFalse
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
}
