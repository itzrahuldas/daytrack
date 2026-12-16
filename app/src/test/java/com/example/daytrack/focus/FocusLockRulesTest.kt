package com.example.daytrack.focus

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Default schedule: plan 09:00 to 10:30, check-ins 12:30 / 15:00 / 19:00 (missed 1 hour after: 4 x 15 min), review 22:00. */
class FocusLockRulesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 16)
    private val settings = Settings()

    private fun at(h: Int, m: Int = 0, s: Int = 0, d: LocalDate = date) = ZonedDateTime.of(d, LocalTime.of(h, m, s), zone)

    private fun checkIn(id: Long, h: Int, m: Int = 0, status: Status = Status.PENDING, label: String = "") =
        CheckIn(id = id, date = date, slotTime = LocalTime.of(h, m), status = status, label = label)

    private fun state(
        plan: Status = Status.DONE,
        c1: Status = Status.PENDING,
        c2: Status = Status.PENDING,
        c3: Status = Status.PENDING,
        skipped: Boolean = false,
        review: Review? = null,
    ) = DayState(
        Day(date, planStatus = plan, daySkipped = skipped),
        listOf(
            checkIn(1, 12, 30, c1, "Before lunch"),
            checkIn(2, 15, 0, c2, "After lunch"),
            checkIn(3, 19, 0, c3, "Evening snacks"),
        ),
        review,
    )

    private fun lock(now: ZonedDateTime, st: DayState = state(), s: Settings = settings) = lockState(now, st, s)

    // --- overdue ---

    @Test
    fun aCheckInIsLockedFromItsAlarmOn() {
        val result = lock(at(12, 30)) as LockState.Locked
        assertEquals(1L, result.checkpoint.checkInId)
        assertEquals("Before lunch (12:30)", result.checkpoint.title)
        assertFalse(result.checkpoint.isPlan)
    }

    @Test
    fun beforeItsAlarmNothingIsLocked() {
        assertEquals(LockState.Inactive, lock(at(12, 29, 59)))
    }

    @Test
    fun theMorningPlanLocksFromTheMorningAlarm() {
        val result = lock(at(9, 0), state(plan = Status.PENDING)) as LockState.Locked
        assertTrue(result.checkpoint.isPlan)
        assertNull(result.checkpoint.checkInId)
        assertEquals(at(9, 0), result.checkpoint.since)
    }

    @Test
    fun beforeTheMorningAlarmNothingIsLocked() {
        assertEquals(LockState.Inactive, lock(at(8, 59), state(plan = Status.PENDING)))
    }

    @Test
    fun theEarliestOverdueCheckpointIsShown() {
        // The plan (from 09:00) and a check-in set to 09:30 are both overdue at 10:00: the plan is shown.
        val st = DayState(Day(date, planStatus = Status.PENDING), listOf(checkIn(7, 9, 30)), null)
        val result = lock(at(10, 0), st) as LockState.Locked
        assertTrue(result.checkpoint.isPlan)
    }

    // --- done, skipped, missed ---

    @Test
    fun aSavedPhotoEndsTheLock() {
        assertEquals(LockState.Inactive, lock(at(12, 45), state(c1 = Status.DONE)))
    }

    @Test
    fun aSkippedCheckInDoesNotLock() {
        assertEquals(LockState.Inactive, lock(at(12, 45), state(c1 = Status.SKIPPED)))
    }

    @Test
    fun aMissedCheckInDoesNotLock() {
        assertEquals(LockState.Inactive, lock(at(12, 45), state(c1 = Status.MISSED)))
    }

    @Test
    fun theLockEndsAtTheMissedMomentEvenIfTheRowIsStillPending() {
        // 12:30 + (3 snoozes + 1) x 15 min = 13:30
        assertTrue(lock(at(13, 29, 59)) is LockState.Locked)
        assertEquals(LockState.Inactive, lock(at(13, 30)))
    }

    @Test
    fun theMorningPlanLockEndsAtTheCutoff() {
        assertTrue(lock(at(10, 29, 59), state(plan = Status.PENDING)) is LockState.Locked)
        assertEquals(LockState.Inactive, lock(at(10, 30), state(plan = Status.PENDING)))
    }

    @Test
    fun aMissedPlanDoesNotLock() {
        assertEquals(LockState.Inactive, lock(at(9, 45), state(plan = Status.MISSED)))
    }

    @Test
    fun aDonePlanDoesNotLock() {
        assertEquals(LockState.Inactive, lock(at(9, 45), state(plan = Status.DONE)))
    }

    // --- review and night hours ---

    @Test
    fun theReviewNeverLocksAnything() {
        // Everything is finished; only the review is open at 21:30.
        val st = state(c1 = Status.DONE, c2 = Status.DONE, c3 = Status.DONE)
        assertEquals(LockState.Inactive, lock(at(21, 30), st))
    }

    @Test
    fun fromReviewTimeOnNothingLocksEvenWithAnOverdueCheckIn() {
        val late = settings.copy(maxSnoozes = 30) // the 19:00 chain would still be running at 22:00
        assertEquals(LockState.Inactive, lock(at(22, 0), state(), late))
        assertEquals(LockState.Inactive, lock(at(23, 59), state(), late))
    }

    @Test
    fun justBeforeReviewTimeAStillOverdueCheckInLocks() {
        val late = settings.copy(maxSnoozes = 30)
        assertTrue(lock(at(21, 59, 59), state(c1 = Status.DONE, c2 = Status.DONE), late) is LockState.Locked)
    }

    @Test
    fun inTheNightBeforeTheMorningAlarmNothingLocks() {
        assertEquals(LockState.Inactive, lock(at(2, 0), state(plan = Status.PENDING)))
        assertEquals(LockState.Inactive, lock(at(8, 59), state(plan = Status.PENDING)))
    }

    @Test
    fun aDayThatIsNotTodayNeverLocks() {
        assertEquals(LockState.Inactive, lock(at(12, 45, d = date.plusDays(1))))
    }

    // --- skip today ---

    @Test
    fun skipTodayOnTheDayNeverLocks() {
        assertEquals(LockState.Inactive, lock(at(12, 45), state(skipped = true)))
    }

    @Test
    fun skipTodayInSettingsNeverLocks() {
        assertEquals(LockState.Inactive, lock(at(12, 45), state(), settings.copy(skipTodayDate = date)))
    }

    @Test
    fun skipTodayOfAnotherDayDoesNotStopTheLock() {
        assertTrue(lock(at(12, 45), state(), settings.copy(skipTodayDate = date.minusDays(1))) is LockState.Locked)
    }

    // --- emergency pass ---

    @Test
    fun aRunningPassOpensTheAppsAndKeepsTheCheckpoint() {
        val pass = EmergencyPass(date, 1, at(12, 50).toInstant())
        val result = lock(at(12, 45), state(), settings.copy(emergency = pass))
        assertTrue(result is LockState.OnPass)
        assertEquals(1L, (result as LockState.OnPass).checkpoint.checkInId)
        assertFalse(result.blocksApps)
    }

    @Test
    fun aPassThatEndsMoreThanTenMinutesAheadIsIgnored() {
        // Written while the phone's clock was a day ahead: it must not keep the lock off today.
        val stale = EmergencyPass(date.plusDays(1), 2, at(13, 2, d = date.plusDays(1)).toInstant())
        assertTrue(lock(at(15, 8), state(), settings.copy(emergency = stale)) is LockState.Locked)
    }

    @Test
    fun aPassEndingExactlyTenMinutesAheadStillCounts() {
        val pass = EmergencyPass(date, 1, at(12, 55).toInstant())
        assertTrue(lock(at(12, 45), state(), settings.copy(emergency = pass)) is LockState.OnPass)
    }

    @Test
    fun whenThePassRunsOutTheLockReturns() {
        val pass = EmergencyPass(date, 1, at(12, 50).toInstant())
        assertTrue(lock(at(12, 50), state(), settings.copy(emergency = pass)) is LockState.Locked)
    }

    @Test
    fun aFirstPassLastsTenMinutesAndCountsOne() {
        val used = EmergencyPass().use(at(12, 40))!!
        assertEquals(date, used.date)
        assertEquals(1, used.count)
        assertEquals(at(12, 50).toInstant(), used.until)
    }

    @Test
    fun twoPassesAreAllowedPerDay() {
        val first = EmergencyPass().use(at(12, 40))!!
        assertEquals(1, first.left(date))
        val second = first.use(at(13, 5))!!
        assertEquals(2, second.count)
        assertEquals(0, second.left(date))
    }

    @Test
    fun theThirdPassIsRefused() {
        val two = EmergencyPass().use(at(12, 40))!!.use(at(13, 5))!!
        assertNull(two.use(at(13, 20)))
    }

    @Test
    fun passesStartAgainTheNextDay() {
        val two = EmergencyPass().use(at(12, 40))!!.use(at(13, 5))!!
        val tomorrow = date.plusDays(1)
        assertEquals(2, two.left(tomorrow))
        val next = two.use(at(9, 5, d = tomorrow))!!
        assertEquals(1, next.count)
        assertEquals(tomorrow, next.date)
    }

    @Test
    fun anOldPassOfYesterdayDoesNotOpenTheAppsToday() {
        val old = EmergencyPass(date.minusDays(1), 2, Instant.parse("2026-12-15T07:00:00Z"))
        assertTrue(lock(at(12, 45), state(), settings.copy(emergency = old)) is LockState.Locked)
    }

    // --- texts ---

    @Test
    fun overdueTimeIsCountedFromTheAlarm() {
        val result = lock(at(12, 42)) as LockState.Locked
        assertEquals(Duration.ofMinutes(12), overdueFor(at(12, 42), result.checkpoint))
        assertEquals("12 min", formatOverdue(Duration.ofMinutes(12)))
        assertEquals("less than a minute", formatOverdue(Duration.ofSeconds(30)))
        assertEquals("1 h 05 min", formatOverdue(Duration.ofMinutes(65)))
    }

    @Test
    fun theDefaultLockedAppsAreTheThreeFromTheBrief() {
        assertEquals(
            setOf("com.instagram.android", "com.snapchat.android", "com.google.android.youtube"),
            DEFAULT_LOCKED_APPS,
        )
        assertEquals(DEFAULT_LOCKED_APPS, Settings().lockedApps)
    }
}
