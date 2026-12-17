package com.prirai.android.nira.privacycheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckScheduleTest {
    private val hour = CheckSchedule.MAX_AGE_MS

    @Test
    fun neverCheckedIsDue() {
        assertTrue(CheckSchedule.due(1_000, 0L, null, "a"))
    }

    @Test
    fun sameProfileWithinTheHourIsNotDue() {
        assertFalse(CheckSchedule.due(10_000 + hour - 1, 10_000, "a", "a"))
    }

    @Test
    fun anHourLaterIsDue() {
        assertTrue(CheckSchedule.due(10_000 + hour, 10_000, "a", "a"))
    }

    @Test
    fun aChangedProfileIsDueAtOnce() {
        assertTrue(CheckSchedule.due(10_001, 10_000, "a", "b"))
    }

    @Test
    fun aClockSetBackIsDue() {
        assertTrue(CheckSchedule.due(5_000, 10_000, "a", "a"))
    }

    @Test
    fun theSignatureTracksChangesAndIsStable() {
        assertEquals(CheckSchedule.signature("p", 1, "ru"), CheckSchedule.signature("p", 1, "ru"))
        assertNotEquals(CheckSchedule.signature("p", 1, "ru"), CheckSchedule.signature("p", 1, "en"))
    }
}
