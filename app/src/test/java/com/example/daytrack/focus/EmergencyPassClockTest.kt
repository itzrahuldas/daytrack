package com.example.daytrack.focus

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The emergency pass is a time SPAN, so it is measured with the elapsed-time clock (SystemClock.elapsedRealtime): moving the
 * phone's date or time can neither stretch nor shorten it. These tests move the wall clock around a running pass.
 */
class EmergencyPassClockTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 16)
    private val minute = 60_000L

    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = ZonedDateTime.of(d, LocalTime.of(h, m), zone)

    /** A pass started at 15:00 on [day], when the elapsed-time clock read 5,000,000 ms. */
    private val startElapsed = 5_000_000L
    private val pass = EmergencyPass(day, 1, at(15, 10).toInstant(), startElapsed)

    private fun running(now: ZonedDateTime, elapsed: Long?, p: EmergencyPass = pass) = p.runningUntil(now, elapsed)

    @Test
    fun aPassRunsTenMinutesOfElapsedTime() {
        assertNotNull(running(at(15, 0), startElapsed))
        assertEquals(at(15, 5).plusMinutes(5), running(at(15, 5), startElapsed + 5 * minute))
        assertNull(running(at(15, 10), startElapsed + 10 * minute))
    }

    @Test
    fun theClockJumpingForwardADayDoesNotEndThePassEarly() {
        // One minute in, the clock is set a day ahead: the wall clock says the pass ended yesterday.
        val tomorrow = at(15, 1, day.plusDays(1))
        assertEquals(tomorrow.plusMinutes(9), running(tomorrow, startElapsed + minute))
    }

    @Test
    fun theClockJumpingForwardADayThenBackStillEndsAtTenMinutes() {
        // +1 minute: clock a day ahead. +3 minutes: clock back to where it was. The pass still ends at +10 minutes.
        assertNotNull(running(at(15, 1, day.plusDays(1)), startElapsed + 1 * minute))
        assertNotNull(running(at(15, 3), startElapsed + 3 * minute))
        assertNull(running(at(15, 10), startElapsed + 10 * minute))
        // Back at the right time the wall clock agrees; a wrong wall clock at +11 minutes must not keep it alive either.
        assertNull(running(at(15, 4, day.plusDays(1)), startElapsed + 11 * minute))
    }

    @Test
    fun theClockJumpingBackDoesNotStretchThePass() {
        // Two hours back: the wall clock says the pass has 2 h 10 min to go, but only 10 minutes of real time are allowed.
        val earlier = at(13, 0)
        assertNotNull(running(earlier, startElapsed + 2 * minute))
        assertNull(running(earlier.plusMinutes(9), startElapsed + 11 * minute))
    }

    @Test
    fun aRestartDuringAPassFallsBackToTheWallClock() {
        // After a restart the elapsed-time clock starts again, so it is lower than the saved start.
        val afterReboot = 90_000L
        assertTrue(afterReboot < startElapsed)
        // 15:04 on the wall clock: the saved end 15:10 is 6 minutes ahead, so the pass still counts.
        assertEquals(at(15, 10), running(at(15, 4), afterReboot))
        // The wall clock is past the end.
        assertNull(running(at(15, 12), afterReboot))
        // The wall clock is a day behind: an end more than ten minutes ahead cannot be a real pass.
        assertNull(running(at(15, 4, day.minusDays(1)), afterReboot))
    }

    @Test
    fun aPassSavedBeforeTheElapsedStartWasKeptUsesTheWallClock() {
        val old = EmergencyPass(day, 1, at(15, 10).toInstant(), startedElapsedMs = null)
        assertEquals(at(15, 10), running(at(15, 5), elapsed = 123_456L, p = old))
        assertNull(running(at(15, 11), elapsed = 123_456L, p = old))
    }

    @Test
    fun aPassWhoseEndIsADayAheadIsIgnoredWithoutAnElapsedStart() {
        val stale = EmergencyPass(day.plusDays(1), 2, at(13, 2, day.plusDays(1)).toInstant())
        assertNull(running(at(15, 8), elapsed = 1L, p = stale))
    }

    @Test
    fun usingAPassSavesTheElapsedStart() {
        val used = EmergencyPass().use(at(15, 0), elapsedNow = 777L)!!
        assertEquals(777L, used.startedElapsedMs)
        assertEquals(at(15, 10).toInstant(), used.until)
        assertEquals(1, used.count)
        // Without an elapsed reading none is saved.
        assertNull(EmergencyPass().use(at(15, 0))!!.startedElapsedMs)
    }

    // --- the lock itself ---

    private fun overdueState() = DayState(
        Day(day, planStatus = Status.DONE),
        listOf(CheckIn(id = 1, date = day, slotTime = LocalTime.of(15, 0), status = Status.PENDING, label = "After lunch")),
        null,
    )

    private fun lock(now: ZonedDateTime, elapsed: Long?, p: EmergencyPass) =
        lockState(now, overdueState(), Settings(emergency = p), elapsed)

    @Test
    fun theLockStaysOffForTheWholePassWhateverTheClockSays() {
        // Two minutes in, the clock is set 40 minutes ahead (15:42): the saved end 15:10 looks long gone.
        assertTrue(lock(at(15, 42), startElapsed + 2 * minute, pass) is LockState.OnPass)
        // Without the elapsed reading the old wall-clock rule would have ended it.
        assertTrue(lock(at(15, 42), null, pass) is LockState.Locked)
    }

    @Test
    fun theLockReturnsAfterTenMinutesEvenIfTheClockWasMovedBack() {
        // The lock needs the checkpoint overdue at the wall time; 15:05 is inside 15:00..16:00.
        assertTrue(lock(at(15, 5), startElapsed + 11 * minute, pass) is LockState.Locked)
    }

    @Test
    fun theRemainingTimeIsShownFromNow() {
        val state = lock(at(15, 5), startElapsed + 4 * minute, pass) as LockState.OnPass
        assertEquals(Duration.ofMinutes(6), Duration.between(at(15, 5), state.until))
        assertFalse(state.blocksApps)
    }
}
