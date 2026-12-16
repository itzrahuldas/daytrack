package com.example.daytrack.alarm

import com.example.daytrack.legacySettings
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.CheckInSlot
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Holiday
import com.example.daytrack.data.Schedule
import com.example.daytrack.data.ScheduleKind
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.buildCheckIns
import com.example.daytrack.data.encodeSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Which schedule the alarm planner uses for which date (weekday or weekend, across midnight and from Friday to Saturday)
 * and how a holiday empties its dates. 2026-12-18 is a Friday.
 */
class WeekendHolidayPlannerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val tue = LocalDate.of(2026, 12, 15)
    private val wed = tue.plusDays(1)
    private val thu = tue.plusDays(2)
    private val fri = tue.plusDays(3)
    private val sat = tue.plusDays(4)
    private val sun = tue.plusDays(5)
    private val mon = tue.plusDays(6)

    /** Weekday: 07:00 every 30 min, cut-off 10:00, check-ins 10/13/16/19, review 22:00 (see TestSettings). */
    private val weekend = Schedule(
        morningStart = LocalTime.of(10, 0),
        morningIntervalMinutes = 15,
        morningCutoff = LocalTime.of(11, 30),
        slots = listOf(CheckInSlot(LocalTime.of(11, 0)), CheckInSlot(LocalTime.of(14, 0))),
        reviewTime = LocalTime.of(23, 0),
    )
    private val settings: Settings = legacySettings().copy(
        weekendSchedule = weekend,
        weekendDays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
    )

    private fun at(d: LocalDate, h: Int, m: Int = 0) = ZonedDateTime.of(d, LocalTime.of(h, m), zone)

    /** A day row created the way the app does: with the schedule and the check-in rows of [s]. */
    private fun dayState(
        date: LocalDate,
        s: Settings = settings,
        status: Status = Status.PENDING,
        plan: Status = Status.PENDING,
    ): DayState {
        val kind = s.kindFor(date)
        val schedule = s.scheduleOf(kind)
        val day = Day(date, planStatus = plan, scheduleKind = kind, scheduleSnapshot = encodeSchedule(schedule))
        val rows: List<CheckIn> = buildCheckIns(date, schedule.slots).map { it.copy(status = status) }
        return DayState(day, rows, review = null)
    }

    private fun List<PlannedAlarm>.at(code: Int): ZonedDateTime? =
        firstOrNull { it.requestCode == code }?.triggerAt?.atZone(zone)

    // ---- weekday or weekend, per date

    @Test
    fun theDefaultWeekendIsSaturdayAndSunday() {
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), Settings().weekendDays)
        assertEquals(ScheduleKind.WEEKEND, Settings().kindFor(sat))
        assertEquals(ScheduleKind.WEEKEND, Settings().kindFor(sun))
        assertEquals(ScheduleKind.WEEKDAY, Settings().kindFor(fri))
        assertEquals(ScheduleKind.WEEKDAY, Settings().kindFor(mon))
    }

    @Test
    fun theWeekendDaysCanBeChanged() {
        val s = settings.copy(weekendDays = setOf(DayOfWeek.FRIDAY))
        assertEquals(ScheduleKind.WEEKEND, s.kindFor(fri))
        assertEquals(ScheduleKind.WEEKDAY, s.kindFor(sat))
    }

    @Test
    fun fridayNightPlansSaturdaysWeekendTimes() {
        val p = planAlarms(at(fri, 23), settings, dayState(fri, status = Status.DONE, plan = Status.DONE))
        assertEquals(at(sat, 10), p.at(RequestCodes.MORNING)) // the weekend morning starts at 10:00, not 07:00
        assertEquals(at(sat, 11, 30), p.at(RequestCodes.MORNING_CUTOFF))
        assertEquals(at(sat, 11), p.at(RequestCodes.checkIn(0)))
        assertEquals(at(sat, 14), p.at(RequestCodes.checkIn(1)))
        assertEquals(at(sat, 23), p.at(RequestCodes.REVIEW))
    }

    @Test
    fun theWeekendHasFewerSlotsSoTheExtraWeekdayAlarmsAreNotPlanned() {
        val p = planAlarms(at(fri, 23), settings, dayState(fri, status = Status.DONE, plan = Status.DONE))
        assertNull(p.at(RequestCodes.checkIn(2)))
        assertNull(p.at(RequestCodes.checkIn(3)))
    }

    @Test
    fun fridayDuringTheDayMixesTodaysWeekdaySlotsWithSaturdaysSlots() {
        val p = planAlarms(at(fri, 14), settings, dayState(fri, plan = Status.DONE))
        // Slot 0 (10:00) and slot 1 (13:00) already passed today, so their next alarms are Saturday's slot 0 and 1.
        assertEquals(at(sat, 11), p.at(RequestCodes.checkIn(0)))
        assertEquals(at(sat, 14), p.at(RequestCodes.checkIn(1)))
        // Slots 2 and 3 (16:00, 19:00) are still ahead today; Saturday has no third and fourth slot.
        assertEquals(at(fri, 16), p.at(RequestCodes.checkIn(2)))
        assertEquals(at(fri, 19), p.at(RequestCodes.checkIn(3)))
        assertEquals(at(fri, 22), p.at(RequestCodes.REVIEW)) // today's review still comes first
    }

    @Test
    fun saturdayUsesTheWeekendSchedule() {
        val p = planAlarms(at(sat, 9), settings, dayState(sat))
        assertEquals(at(sat, 10), p.at(RequestCodes.MORNING))
        assertEquals(at(sat, 11, 30), p.at(RequestCodes.MORNING_CUTOFF))
        assertEquals(at(sat, 11), p.at(RequestCodes.checkIn(0)))
        assertEquals(at(sat, 14), p.at(RequestCodes.checkIn(1)))
        assertEquals(at(sat, 23), p.at(RequestCodes.REVIEW))
    }

    @Test
    fun sundayNightGoesBackToTheWeekdayTimes() {
        val p = planAlarms(at(sun, 23, 30), settings, dayState(sun, status = Status.DONE, plan = Status.DONE))
        assertEquals(at(mon, 7), p.at(RequestCodes.MORNING))
        assertEquals(at(mon, 10), p.at(RequestCodes.checkIn(0)))
        assertEquals(at(mon, 19), p.at(RequestCodes.checkIn(3)))
        assertEquals(at(mon, 22), p.at(RequestCodes.REVIEW))
    }

    @Test
    fun theSwitchHappensAtMidnight() {
        val before = planAlarms(at(fri, 23, 59), settings, dayState(fri, status = Status.DONE, plan = Status.DONE))
        val after = planAlarms(at(sat, 0, 1), settings, dayState(sat))
        assertEquals(at(sat, 10), before.at(RequestCodes.MORNING))
        assertEquals(at(sat, 10), after.at(RequestCodes.MORNING)) // the same alarm before and after midnight
        assertEquals(before.at(RequestCodes.checkIn(1)), after.at(RequestCodes.checkIn(1)))
    }

    @Test
    fun todaysAlarmsFollowTheDaysSavedCopyNotTheCurrentSettings() {
        val saved = dayState(tue) // weekday copy of Tuesday
        val changed = settings.copy(schedule = settings.schedule.copy(reviewTime = LocalTime.of(21, 0)))
        val p = planAlarms(at(tue, 8), changed, saved)
        assertEquals(at(tue, 22), p.at(RequestCodes.REVIEW)) // today keeps the copy
        val after = planAlarms(at(tue, 23), changed, dayState(tue, status = Status.DONE, plan = Status.DONE))
        assertEquals(at(wed, 21), after.at(RequestCodes.REVIEW)) // tomorrow follows the new settings
    }

    @Test
    fun aDayFromBeforeThePhaseWithoutACopyUsesTheCurrentSettings() {
        val old = DayState(Day(tue), buildCheckIns(tue, settings.schedule.slots), null)
        val p = planAlarms(at(tue, 8), settings, old)
        assertEquals(at(tue, 22), p.at(RequestCodes.REVIEW))
    }

    // ---- holiday

    private val holiday = settings.copy(holiday = Holiday(wed, thu, "trip"))

    @Test
    fun nothingIsPlannedOnHolidayDates() {
        val p = planAlarms(at(tue, 23), holiday, dayState(tue, status = Status.DONE, plan = Status.DONE))
        // The next working date after Wed and Thu is Friday.
        assertTrue(p.all { it.triggerAt.atZone(zone).toLocalDate() == fri })
        assertEquals(at(fri, 7), p.at(RequestCodes.MORNING))
        assertEquals(at(fri, 22), p.at(RequestCodes.REVIEW))
    }

    @Test
    fun theLastWorkingEveningStillRingsToday() {
        val p = planAlarms(at(tue, 20), holiday, dayState(tue, status = Status.DONE, plan = Status.DONE))
        assertEquals(at(tue, 22), p.at(RequestCodes.REVIEW)) // today is not a holiday, so its review still rings
        assertEquals(at(fri, 10), p.at(RequestCodes.checkIn(0)))
    }

    @Test
    fun onAHolidayDayNothingRingsTodayEvenWithPendingRows() {
        val p = planAlarms(at(wed, 6), holiday, dayState(wed, holiday, status = Status.PENDING, plan = Status.PENDING))
        assertTrue(p.none { it.triggerAt.atZone(zone).toLocalDate() <= thu })
        assertEquals(at(fri, 7), p.at(RequestCodes.MORNING))
    }

    @Test
    fun aHolidayDayWithHolidayRowsPlansTheFirstMorningAfterIt() {
        val p = planAlarms(at(thu, 12), holiday, dayState(thu, holiday, status = Status.HOLIDAY, plan = Status.HOLIDAY))
        assertEquals(at(fri, 7), p.at(RequestCodes.MORNING))
        assertEquals(at(fri, 7), p.map { it.triggerAt.atZone(zone) }.min())
    }

    @Test
    fun aHolidayThatEndsOnFridayContinuesWithTheWeekendSchedule() {
        val s = settings.copy(holiday = Holiday(wed, fri))
        val p = planAlarms(at(wed, 12), s, dayState(wed, s, status = Status.HOLIDAY, plan = Status.HOLIDAY))
        assertEquals(at(sat, 10), p.at(RequestCodes.MORNING))
        assertEquals(at(sat, 11), p.at(RequestCodes.checkIn(0)))
    }

    @Test
    fun aOneDayHolidayEmptiesOnlyThatDay() {
        val s = settings.copy(holiday = Holiday(wed, wed))
        val p = planAlarms(at(tue, 23), s, dayState(tue, status = Status.DONE, plan = Status.DONE))
        assertEquals(at(thu, 7), p.at(RequestCodes.MORNING))
    }

    @Test
    fun afterTheHolidayEndedItDoesNotMatterAnyMore() {
        val s = settings.copy(holiday = Holiday(tue.minusDays(5), tue.minusDays(2)))
        val p = planAlarms(at(tue, 8), s, dayState(tue))
        assertEquals(at(tue, 10), p.at(RequestCodes.checkIn(0)))
        assertEquals(at(tue, 22), p.at(RequestCodes.REVIEW))
    }

    @Test
    fun aHolidayEndedEarlyPlansTodayAgain() {
        // "End holiday now" on Wednesday cuts the holiday to end on Tuesday, so Wednesday is a working day again.
        val ended = Holiday(tue, thu).endedOn(tue)
        val s = settings.copy(holiday = ended)
        val p = planAlarms(at(wed, 8), s, dayState(wed, s))
        assertEquals(at(wed, 10), p.at(RequestCodes.checkIn(0)))
        assertEquals(at(wed, 22), p.at(RequestCodes.REVIEW))
    }

    @Test
    fun aHolidayStartingTomorrowSkipsTomorrow() {
        val s = settings.copy(holiday = Holiday(wed, wed))
        val p = planAlarms(at(tue, 8), s, dayState(tue))
        assertEquals(at(tue, 10), p.at(RequestCodes.checkIn(0))) // today still rings
        // The check-in chain for slots already passed would go to Wednesday: it must skip to Thursday instead.
        val late = planAlarms(at(tue, 20), s, dayState(tue))
        assertEquals(at(thu, 10), late.at(RequestCodes.checkIn(0)))
        assertFalse(late.any { it.triggerAt.atZone(zone).toLocalDate() == wed })
    }
}
