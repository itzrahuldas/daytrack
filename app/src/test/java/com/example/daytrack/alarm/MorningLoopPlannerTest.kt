package com.example.daytrack.alarm

import com.example.daytrack.legacySettings
import com.example.daytrack.withSlots
import com.example.daytrack.withMorning
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.buildCheckIns
import com.example.daytrack.data.morningFireTimes
import com.example.daytrack.data.nextMorningAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Next fire times for the morning loop, the cut-off and the review (Phase 4). Defaults: wake 07:00, every 30 min, cut-off 10:00. */
class MorningLoopPlannerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val tomorrow = date.plusDays(1)
    private val settings = legacySettings()

    private fun at(h: Int, m: Int = 0, s: Int = 0, d: LocalDate = date): ZonedDateTime =
        ZonedDateTime.of(d, LocalTime.of(h, m, s), zone)

    private fun state(
        plan: Status = Status.PENDING,
        review: Review? = null,
        skipped: Boolean = false,
    ) = DayState(Day(date, planStatus = plan, daySkipped = skipped), buildCheckIns(date, settings.schedule.normalizedSlots()), review)

    private fun morning(now: ZonedDateTime, s: Settings = settings, st: DayState = state()) =
        planAlarms(now, s, st).first { it.type == AlarmType.MORNING }.triggerAt.atZone(zone)

    private fun cutoff(now: ZonedDateTime, s: Settings = settings, st: DayState = state()) =
        planAlarms(now, s, st).first { it.type == AlarmType.MORNING_CUTOFF }.triggerAt.atZone(zone)

    private val savedReview = Review(date, 4, "a", "b", "c", Instant.EPOCH)

    // ---- the morning alarm times

    @Test
    fun morningAlarmsRunFromWakeTimeEveryIntervalUntilTheCutoff() {
        val times = morningFireTimes(date, zone, LocalTime.of(7, 0), 30, LocalTime.of(10, 0))
        assertEquals(listOf(at(7), at(7, 30), at(8), at(8, 30), at(9), at(9, 30)), times)
    }

    @Test
    fun anAlarmExactlyAtTheCutoffDoesNotRing() {
        val times = morningFireTimes(date, zone, LocalTime.of(7, 0), 60, LocalTime.of(9, 0))
        assertEquals(listOf(at(7), at(8)), times)
    }

    @Test
    fun noMorningAlarmsWhenWakeIsNotBeforeTheCutoff() {
        assertTrue(morningFireTimes(date, zone, LocalTime.of(10, 0), 30, LocalTime.of(10, 0)).isEmpty())
        assertTrue(morningFireTimes(date, zone, LocalTime.of(11, 0), 30, LocalTime.of(10, 0)).isEmpty())
        assertNull(nextMorningAlarm(at(5), LocalTime.of(11, 0), 30, LocalTime.of(10, 0), planOpen = true))
    }

    @Test
    fun anIntervalBelowOneMinuteIsTreatedAsOne() {
        assertEquals(3, morningFireTimes(date, zone, LocalTime.of(7, 0), 0, LocalTime.of(7, 3)).size)
    }

    // ---- the next morning alarm

    @Test
    fun beforeWakeTimeTheFirstAlarmIsTodayAtWakeTime() {
        assertEquals(at(7), morning(at(6, 30)))
        assertEquals(at(7), morning(at(0, 1)))
    }

    @Test
    fun betweenAlarmsTheNextOneIsTheNextSlot() {
        assertEquals(at(7, 30), morning(at(7, 10)))
        assertEquals(at(9, 30), morning(at(9, 5)))
    }

    @Test
    fun anAlarmThatJustFiredMovesOnToTheNextOne() {
        // Strictly after now: 07:00:00 must not plan 07:00:00 again.
        assertEquals(at(7, 30), morning(at(7, 0)))
        assertEquals(at(7, 30), morning(at(7, 0, 0)))
    }

    @Test
    fun afterTheLastAlarmThePlanWaitsForTomorrowMorning() {
        assertEquals(at(7, d = tomorrow), morning(at(9, 31)))
    }

    @Test
    fun afterTheCutoffTheNextAlarmIsTomorrowAtWakeTime() {
        assertEquals(at(7, d = tomorrow), morning(at(10, 0)))
        assertEquals(at(7, d = tomorrow), morning(at(15, 0)))
        assertEquals(at(7, d = tomorrow), morning(at(23, 59)))
    }

    @Test
    fun onceThePlanIsSavedTheMorningAlarmMovesToTomorrow() {
        assertEquals(at(7, d = tomorrow), morning(at(7, 10), st = state(plan = Status.DONE)))
    }

    @Test
    fun aMissedPlanDoesNotRingAgainToday() {
        assertEquals(at(7, d = tomorrow), morning(at(10, 1), st = state(plan = Status.MISSED)))
    }

    @Test
    fun skipTodayMovesTheMorningToTomorrow() {
        assertEquals(at(7, d = tomorrow), morning(at(6, 0), settings.copy(skipTodayDate = date)))
        assertEquals(at(7, d = tomorrow), morning(at(6, 0), st = state(skipped = true)))
    }

    @Test
    fun aStaleSkipTodayDateDoesNothing() {
        assertEquals(at(7), morning(at(6, 0), settings.copy(skipTodayDate = date.minusDays(1))))
    }

    @Test
    fun justAfterMidnightTodaysMorningIsStillAhead() {
        assertEquals(at(7), morning(at(0, 0, 1)))
    }

    @Test
    fun changedSettingsChangeTheLoop() {
        val s = settings.withMorning(start = LocalTime.of(9, 0), intervalMinutes = 10, cutoff = LocalTime.of(9, 25))
        assertEquals(at(9), morning(at(8, 0), s))
        assertEquals(at(9, 10), morning(at(9, 5), s))
        assertEquals(at(9, 20), morning(at(9, 15), s))
        assertEquals(at(9, d = tomorrow), morning(at(9, 21), s))
    }

    // ---- the cut-off alarm

    @Test
    fun theCutoffAlarmIsTodayWhileThePlanIsOpen() {
        assertEquals(at(10), cutoff(at(7, 5)))
        assertEquals(at(10), cutoff(at(9, 59)))
    }

    @Test
    fun theCutoffAlarmMovesToTomorrowWhenItIsNotNeeded() {
        assertEquals(at(10, d = tomorrow), cutoff(at(10, 0)))
        assertEquals(at(10, d = tomorrow), cutoff(at(8, 0), st = state(plan = Status.DONE)))
        assertEquals(at(10, d = tomorrow), cutoff(at(8, 0), settings.copy(skipTodayDate = date)))
    }

    @Test
    fun theCutoffAlarmUsesItsOwnRequestCodeAndTheMorningNotification() {
        val c = planAlarms(at(7, 5), settings, state()).first { it.type == AlarmType.MORNING_CUTOFF }
        assertEquals(101, c.requestCode)
        assertEquals(RequestCodes.MORNING, RequestCodes.notificationId(AlarmType.MORNING_CUTOFF, c.key))
    }

    @Test
    fun morningAlarmsUseCodeHundredAndTheAlarmClockApi() {
        val m = planAlarms(at(6), settings, state()).first { it.type == AlarmType.MORNING }
        assertEquals(100, m.requestCode)
        assertTrue(AlarmType.MORNING.isMorning)
        assertTrue(!AlarmType.MORNING_CUTOFF.isMorning)
    }

    // ---- the review

    @Test
    fun theReviewIsTodayUntilItIsSaved() {
        val r = planAlarms(at(21), settings, state()).first { it.type == AlarmType.REVIEW }
        assertEquals(at(22), r.triggerAt.atZone(zone))
    }

    @Test
    fun onceTheReviewIsSavedItMovesToTomorrow() {
        val r = planAlarms(at(21), settings, state(review = savedReview)).first { it.type == AlarmType.REVIEW }
        assertEquals(at(22, d = tomorrow), r.triggerAt.atZone(zone))
    }

    @Test
    fun afterTheReviewTimeTheNextReviewIsTomorrow() {
        val r = planAlarms(at(22, 0, 1), settings, state()).first { it.type == AlarmType.REVIEW }
        assertEquals(at(22, d = tomorrow), r.triggerAt.atZone(zone))
    }

    @Test
    fun skipTodayMovesTheReviewToTomorrow() {
        val r = planAlarms(at(20), settings.copy(skipTodayDate = date), state()).first { it.type == AlarmType.REVIEW }
        assertEquals(at(22, d = tomorrow), r.triggerAt.atZone(zone))
    }

    // ---- everything together

    @Test
    fun justAfterMidnightEveryAlarmIsTodayAgain() {
        val nextDay = tomorrow
        val st = DayState(Day(nextDay), buildCheckIns(nextDay, settings.schedule.normalizedSlots()), null)
        val p = planAlarms(ZonedDateTime.of(nextDay, LocalTime.of(0, 5), zone), settings, st)
        assertEquals(at(7, d = nextDay), p.first { it.type == AlarmType.MORNING }.triggerAt.atZone(zone))
        assertEquals(at(10, d = nextDay), p.first { it.type == AlarmType.MORNING_CUTOFF }.triggerAt.atZone(zone))
        assertEquals(at(10, d = nextDay), p.first { it.key == "10:00" }.triggerAt.atZone(zone))
        assertEquals(at(22, d = nextDay), p.first { it.type == AlarmType.REVIEW }.triggerAt.atZone(zone))
    }

    @Test
    fun everyPlannedAlarmIsStrictlyInTheFuture() {
        for (minute in 0 until 24 * 60 step 5) {
            val now = at(0).plusMinutes(minute.toLong())
            planAlarms(now, settings, state()).forEach {
                assertTrue("${it.type} ${it.key} at $now", it.triggerAt.isAfter(now.toInstant()))
            }
        }
    }

    @Test
    fun requestCodesStayUnique() {
        val codes = planAlarms(at(12), settings, state()).map { it.requestCode }
        assertEquals(codes.size, codes.toSet().size)
    }

    @Suppress("unused") private val unused: CheckIn? = null
}
