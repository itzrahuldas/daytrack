package com.example.daytrack.alarm

import com.example.daytrack.wakeTime
import com.example.daytrack.morningIntervalMinutes
import com.example.daytrack.morningCutoff
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.buildCheckIns
import com.example.daytrack.data.morningFireTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The Phase 8 schedule: a strict morning (09:00, every 5 minutes, cut-off 10:30), three named check-ins, review 22:00. */
class NewScheduleTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val tomorrow = date.plusDays(1)
    private val settings = Settings()

    private fun at(h: Int, m: Int = 0, s: Int = 0, d: LocalDate = date): ZonedDateTime =
        ZonedDateTime.of(d, LocalTime.of(h, m, s), zone)

    private fun state(plan: Status = Status.PENDING, skipped: Boolean = false) =
        DayState(Day(date, planStatus = plan, daySkipped = skipped), buildCheckIns(date, settings.schedule.normalizedSlots()), null)

    private fun plan(now: ZonedDateTime, st: DayState = state()) = planAlarms(now, settings, st)

    private fun List<PlannedAlarm>.of(type: AlarmType) = first { it.type == type }

    @Test
    fun theMorningRingsEveryFiveMinutesFromNineUntilTheCutoff() {
        val times = morningFireTimes(date, zone, settings.wakeTime, settings.morningIntervalMinutes, settings.morningCutoff)
        assertEquals(at(9, 0), times.first())
        assertEquals(at(10, 25), times.last())
        assertEquals(18, times.size) // 09:00, 09:05 ... 10:25
        assertTrue(times.zipWithNext().all { (a, b) -> b == a.plusMinutes(5) })
    }

    @Test
    fun beforeNineTheNextMorningAlarmIsAtNine() {
        assertEquals(at(9, 0).toInstant(), plan(at(8, 0)).of(AlarmType.MORNING).triggerAt)
    }

    @Test
    fun theAlarmAtNineIsFollowedByOneFiveMinutesLater() {
        assertEquals(at(9, 5).toInstant(), plan(at(9, 0)).of(AlarmType.MORNING).triggerAt)
        assertEquals(at(9, 5).toInstant(), plan(at(9, 0, 1)).of(AlarmType.MORNING).triggerAt)
        assertEquals(at(9, 10).toInstant(), plan(at(9, 5, 30)).of(AlarmType.MORNING).triggerAt)
    }

    @Test
    fun theLastMorningAlarmIsTenTwentyFiveThenTomorrow() {
        assertEquals(at(10, 25).toInstant(), plan(at(10, 20, 1)).of(AlarmType.MORNING).triggerAt)
        assertEquals(at(9, 0, d = tomorrow).toInstant(), plan(at(10, 25, 1)).of(AlarmType.MORNING).triggerAt)
    }

    @Test
    fun theCutoffIsAtTenThirty() {
        assertEquals(at(10, 30).toInstant(), plan(at(9, 0)).of(AlarmType.MORNING_CUTOFF).triggerAt)
    }

    @Test
    fun onceThePlanPhotoIsSavedTheMorningWaitsForTomorrow() {
        val p = plan(at(9, 7), state(plan = Status.DONE))
        assertEquals(at(9, 0, d = tomorrow).toInstant(), p.of(AlarmType.MORNING).triggerAt)
        assertEquals(at(10, 30, d = tomorrow).toInstant(), p.of(AlarmType.MORNING_CUTOFF).triggerAt)
    }

    @Test
    fun aMissedPlanStopsTheMorningAlarmsForTheDay() {
        val p = plan(at(10, 40), state(plan = Status.MISSED))
        assertEquals(at(9, 0, d = tomorrow).toInstant(), p.of(AlarmType.MORNING).triggerAt)
    }

    @Test
    fun skipTodaySilencesTheMorning() {
        val p = plan(at(9, 0), state(skipped = true))
        assertEquals(at(9, 0, d = tomorrow).toInstant(), p.of(AlarmType.MORNING).triggerAt)
    }

    @Test
    fun theThreeCheckInsAreSetInOrderWithTheirOwnRequestCodes() {
        val checkIns = plan(at(8, 0)).filter { it.type == AlarmType.CHECK_IN }
        assertEquals(listOf("12:30", "15:00", "19:00"), checkIns.map { it.key })
        assertEquals(listOf(200, 201, 202), checkIns.map { it.requestCode })
        assertEquals(listOf(at(12, 30), at(15, 0), at(19, 0)).map { it.toInstant() }, checkIns.map { it.triggerAt })
    }

    @Test
    fun theReviewIsAtTenInTheEvening() {
        assertEquals(at(22, 0).toInstant(), plan(at(8, 0)).of(AlarmType.REVIEW).triggerAt)
    }

    @Test
    fun afterTheLastAlarmOfTheDayEverythingIsTomorrowAtTheNewTimes() {
        val st = DayState(Day(date, planStatus = Status.DONE), buildCheckIns(date, settings.schedule.normalizedSlots()).map { it.copy(status = Status.DONE) }, null)
        val p = plan(at(23, 0), st)
        assertEquals(at(9, 0, d = tomorrow).toInstant(), p.of(AlarmType.MORNING).triggerAt)
        assertEquals(at(12, 30, d = tomorrow).toInstant(), p.first { it.key == "12:30" }.triggerAt)
        assertEquals(at(15, 0, d = tomorrow).toInstant(), p.first { it.key == "15:00" }.triggerAt)
        assertEquals(at(19, 0, d = tomorrow).toInstant(), p.first { it.key == "19:00" }.triggerAt)
        assertEquals(at(22, 0, d = tomorrow).toInstant(), p.of(AlarmType.REVIEW).triggerAt)
    }

    @Test
    fun aSecondCheckInAlarmChainStartsAtItsOwnSlot() {
        // 15:07: the 15:00 check-in is open and started, so its snooze chain (code 301) is next at 15:15.
        val chain = plan(at(15, 7)).first { it.requestCode == RequestCodes.snooze(1) }
        assertEquals(AlarmType.CHECK_IN_SNOOZE, chain.type)
        assertEquals(at(15, 15).toInstant(), chain.triggerAt)
        assertNull(plan(at(15, 7)).firstOrNull { it.requestCode == RequestCodes.snooze(0) && it.triggerAt < at(12, 31).toInstant() })
    }

    @Test
    fun theRequestCodesStayInsideTheirRanges() {
        val codes = plan(at(15, 7)).map { it.requestCode }
        assertEquals(codes.size, codes.toSet().size) // no clashes
        assertTrue(codes.all { it in setOf(100, 101, 400) || it in 200..219 || it in 300..319 })
    }

    @Test
    fun theMorningNotificationAndTheCutoffShareOneId() {
        assertEquals(
            RequestCodes.notificationId(AlarmType.MORNING, "09:00"),
            RequestCodes.notificationId(AlarmType.MORNING_CUTOFF, "cutoff"),
        )
    }
}
