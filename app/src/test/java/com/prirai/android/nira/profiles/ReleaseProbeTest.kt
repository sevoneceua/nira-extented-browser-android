package com.prirai.android.nira.profiles

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ordering of the version scheme used by this repository: the second number carries the fix count,
 * so "0.61" is one fix above 0.6 and still below 0.7. A plain string or component-wise compare
 * gets that wrong, which is what made the update check useless.
 */
class ReleaseProbeTest {

    @Test
    fun `fixes stay below the next minor`() {
        assertTrue(ReleaseProbe.isNewerVersion("0.61", "0.6"))
        assertTrue(ReleaseProbe.isNewerVersion("0.7", "0.61"))
        assertTrue(ReleaseProbe.isNewerVersion("0.7", "0.69"))
        assertFalse(ReleaseProbe.isNewerVersion("0.61", "0.7"))
        assertFalse(ReleaseProbe.isNewerVersion("0.6", "0.6"))
    }

    @Test
    fun `tag prefix and longer versions are tolerated`() {
        assertTrue(ReleaseProbe.isNewerVersion("v0.71", "0.7"))
        assertTrue(ReleaseProbe.isNewerVersion("1.2.4", "1.2.3"))
        assertFalse(ReleaseProbe.isNewerVersion("1.2.3", "1.2.4"))
        assertTrue(ReleaseProbe.isNewerVersion("1.3", "1.2.9"))
    }
}
