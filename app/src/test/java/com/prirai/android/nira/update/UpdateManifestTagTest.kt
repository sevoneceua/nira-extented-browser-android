package com.prirai.android.nira.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tags of this repository are decimals: v0.61 is one fix above v0.6 and must stay below v0.7. The
 * update decision is a compare of two numbers from this function, so a wrong scale silently turns
 * the updater off (0.7 looked older than 0.61 in an earlier attempt).
 */
class UpdateManifestTagTest {

    @Test
    fun `two-part tags keep the VERSION times 100 order`() {
        assertEquals(60, UpdateManifest.parseVersionCodeFromTag("v0.6"))
        assertEquals(61, UpdateManifest.parseVersionCodeFromTag("v0.61"))
        assertEquals(70, UpdateManifest.parseVersionCodeFromTag("v0.7"))
        val sixOne = UpdateManifest.parseVersionCodeFromTag("v0.61")!!
        val seven = UpdateManifest.parseVersionCodeFromTag("v0.7")!!
        val sevenOne = UpdateManifest.parseVersionCodeFromTag("v0.71")!!
        assertTrue(sixOne < seven)
        assertTrue(seven < sevenOne)
    }

    @Test
    fun `legacy three-part tags still parse`() {
        assertEquals(515, UpdateManifest.parseVersionCodeFromTag("v0.5.15"))
        assertEquals(515, UpdateManifest.parseVersionCodeFromTag("release/v0.5.15"))
    }

    @Test
    fun `nonsense is rejected`() {
        assertNull(UpdateManifest.parseVersionCodeFromTag("v0.5.15.2"))
        assertNull(UpdateManifest.parseVersionCodeFromTag("nightly"))
        assertNull(UpdateManifest.parseVersionCodeFromTag("v0.x"))
    }
}
