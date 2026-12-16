package com.example.daytrack.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AppLockLogicTest {
    private val now = Instant.parse("2026-12-15T10:00:00Z")

    @Test
    fun withTheLockOffNothingIsEverAsked() {
        assertFalse(mustUnlock(false, unlocked = false, backgroundedAt = null, now = now, timeoutMinutes = 0))
    }

    @Test
    fun aFreshStartMustUnlock() {
        assertTrue(mustUnlock(true, unlocked = false, backgroundedAt = null, now = now, timeoutMinutes = 5))
    }

    @Test
    fun whileTheAppIsInFrontAndUnlockedNothingIsAsked() {
        assertFalse(mustUnlock(true, unlocked = true, backgroundedAt = null, now = now, timeoutMinutes = 0))
    }

    @Test
    fun immediatelyMeansAnyTripToTheBackgroundLocks() {
        assertTrue(mustUnlock(true, true, now.minusSeconds(1), now, 0))
        assertTrue(mustUnlock(true, true, now, now, 0))
    }

    @Test
    fun oneMinuteLocksOnlyAfterAMinute() {
        assertFalse(mustUnlock(true, true, now.minusSeconds(59), now, 1))
        assertTrue(mustUnlock(true, true, now.minusSeconds(60), now, 1))
    }

    @Test
    fun fiveMinutesLocksOnlyAfterFive() {
        assertFalse(mustUnlock(true, true, now.minusSeconds(299), now, 5))
        assertTrue(mustUnlock(true, true, now.minusSeconds(300), now, 5))
    }

    @Test
    fun theChoicesAreImmediatelyOneAndFive() {
        assertEquals(listOf(0, 1, 5), LOCK_TIMEOUT_CHOICES)
        assertEquals("Immediately", lockTimeoutLabel(0))
        assertEquals("After 1 minute", lockTimeoutLabel(1))
        assertEquals("After 5 minutes", lockTimeoutLabel(5))
    }
}
