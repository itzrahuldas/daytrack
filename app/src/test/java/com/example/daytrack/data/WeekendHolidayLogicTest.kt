package com.example.daytrack.data

import com.example.daytrack.data.DayOutcome.COMPLETE
import com.example.daytrack.data.DayOutcome.HOLIDAY
import com.example.daytrack.data.DayOutcome.INCOMPLETE
import com.example.daytrack.data.DayOutcome.SKIPPED
import com.example.daytrack.legacySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WeekendHolidayLogicTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 15) // Tuesday
    private fun at(date: LocalDate, h: Int, m: Int = 0) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)

    // ---- schedule text

    @Test
    fun aScheduleSurvivesItsTextForm() {
        val s = Schedule(
            morningStart = LocalTime.of(8, 15),
            morningIntervalMinutes = 7,
            morningCutoff = LocalTime.of(9, 45),
            slots = listOf(CheckInSlot(LocalTime.of(13, 0), "Lunch"), CheckInSlot(LocalTime.of(17, 30))),
            reviewTime = LocalTime.of(21, 5),
        )
        assertEquals(s, decodeSchedule(encodeSchedule(s)))
    }

    @Test
    fun aScheduleWithoutCheckInsSurvivesToo() {
        val s = Schedule(slots = emptyList())
        assertEquals(s, decodeSchedule(encodeSchedule(s)))
    }

    @Test
    fun garbageIsNotASchedule() {
        assertNull(decodeSchedule(""))
        assertNull(decodeSchedule("hello"))
        assertNull(decodeSchedule("09:00|x|10:30|22:00"))
    }

    @Test
    fun theDefaultWeekendStartsLaterThanTheWeekday() {
        assertEquals(LocalTime.of(10, 0), DEFAULT_WEEKEND_SCHEDULE.morningStart)
        assertEquals(LocalTime.of(11, 30), DEFAULT_WEEKEND_SCHEDULE.morningCutoff)
        assertEquals(Schedule().slots, DEFAULT_WEEKEND_SCHEDULE.slots)
    }

    @Test
    fun theFirstReminderIsTheEarliestOfMorningCheckInsAndReview() {
        assertEquals(LocalTime.of(9, 0), Schedule().firstReminderTime())
        // A morning that never rings (start after cut-off) does not count.
        assertEquals(LocalTime.of(12, 30), Schedule(morningStart = LocalTime.of(11, 0), morningCutoff = LocalTime.of(10, 0)).firstReminderTime())
        assertEquals(LocalTime.of(22, 0), Schedule(slots = emptyList(), morningStart = LocalTime.of(11, 0), morningCutoff = LocalTime.of(10, 0)).firstReminderTime())
    }

    // ---- which schedule a date uses

    @Test
    fun kindsFollowTheChosenDaysOfTheWeek() {
        val days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        assertEquals(ScheduleKind.WEEKDAY, scheduleKindFor(LocalDate.of(2026, 12, 18), days)) // Friday
        assertEquals(ScheduleKind.WEEKEND, scheduleKindFor(LocalDate.of(2026, 12, 19), days)) // Saturday
        assertEquals(ScheduleKind.WEEKEND, scheduleKindFor(LocalDate.of(2026, 12, 20), days)) // Sunday
        assertEquals(ScheduleKind.WEEKDAY, scheduleKindFor(LocalDate.of(2026, 12, 21), days)) // Monday
        assertEquals(ScheduleKind.WEEKDAY, scheduleKindFor(LocalDate.of(2026, 12, 19), emptySet()))
    }

    @Test
    fun aDayUsesItsSavedCopyOfTheScheduleOtherwiseTheCurrentOneOfItsKind() {
        val settings = Settings()
        val copy = Schedule(reviewTime = LocalTime.of(20, 0))
        assertEquals(copy, Day(today, scheduleSnapshot = encodeSchedule(copy)).scheduleIn(settings))
        assertEquals(settings.schedule, Day(today).scheduleIn(settings))
        assertEquals(settings.weekendSchedule, Day(today, scheduleKind = ScheduleKind.WEEKEND).scheduleIn(settings))
    }

    // ---- "nothing has fired yet"

    private val schedule = Schedule() // first reminder 09:00
    private val row = CheckIn(date = today, slotTime = LocalTime.of(12, 30))

    @Test
    fun beforeTheFirstReminderAndUntouchedTheScheduleMayChange() {
        assertTrue(nothingFiredYet(at(today, 8, 59), Day(today), listOf(row), schedule))
    }

    @Test
    fun fromTheFirstReminderOnItMayNot() {
        assertFalse(nothingFiredYet(at(today, 9, 0), Day(today), listOf(row), schedule))
        assertFalse(nothingFiredYet(at(today, 14), Day(today), listOf(row), schedule))
    }

    @Test
    fun aTouchedDayMayNotChangeEvenBeforeTheFirstReminder() {
        assertFalse(nothingFiredYet(at(today, 6), Day(today, planStatus = Status.DONE, planPhotoPath = "/p.jpg"), listOf(row), schedule))
        assertFalse(nothingFiredYet(at(today, 6), Day(today), listOf(row.copy(status = Status.SKIPPED)), schedule))
        assertFalse(nothingFiredYet(at(today, 6), Day(today), listOf(row.copy(snoozeCount = 1)), schedule))
    }

    @Test
    fun futureDaysAlwaysMayChangeAndPastDaysNever() {
        assertTrue(nothingFiredYet(at(today, 23), Day(today.plusDays(1)), emptyList(), schedule))
        assertFalse(nothingFiredYet(at(today, 0, 5), Day(today.minusDays(1)), emptyList(), schedule))
    }

    @Test
    fun holidayRowsCountAsUntouched() {
        val holidayRow = row.copy(status = Status.HOLIDAY)
        assertTrue(nothingFiredYet(at(today, 6), Day(today, planStatus = Status.HOLIDAY), listOf(holidayRow), schedule))
    }

    // ---- the holiday value

    @Test
    fun aHolidayContainsItsFirstAndLastDay() {
        val h = Holiday(today, today.plusDays(2))
        assertFalse(today.minusDays(1) in h)
        assertTrue(today in h)
        assertTrue(today.plusDays(1) in h)
        assertTrue(today.plusDays(2) in h)
        assertFalse(today.plusDays(3) in h)
    }

    @Test
    fun aOneDayHolidayIsJustThatDay() {
        val h = Holiday(today, today)
        assertTrue(today in h)
        assertFalse(today.plusDays(1) in h)
    }

    @Test
    fun endingAHolidayEarlyCutsItAfterTheLastDayThatStays() {
        val h = Holiday(today.minusDays(2), today.plusDays(5), "trip")
        assertEquals(Holiday(today.minusDays(2), today.minusDays(1), "trip"), h.endedOn(today.minusDays(1)))
        assertEquals(h, h.endedOn(today.plusDays(9))) // never longer than before
    }

    @Test
    fun endingAHolidayOnItsFirstDayLeavesNothing() {
        assertNull(Holiday(today, today.plusDays(3)).endedOn(today.minusDays(1)))
    }

    @Test
    fun theFirstWorkingDateSkipsTheHoliday() {
        val s = Settings(holiday = Holiday(today.plusDays(1), today.plusDays(3)))
        assertEquals(today, s.firstWorkingDateFrom(today))
        assertEquals(today.plusDays(4), s.firstWorkingDateFrom(today.plusDays(1)))
        assertEquals(today.plusDays(4), s.firstWorkingDateFrom(today.plusDays(3)))
        assertEquals(today.plusDays(4), s.firstWorkingDateFrom(today.plusDays(4)))
        assertEquals(today, Settings().firstWorkingDateFrom(today))
    }

    @Test
    fun theHolidayHeadlineNamesTheLastDay() {
        assertEquals("Holiday until Thu 24 Dec", holidayHeadline(LocalDate.of(2026, 12, 24)))
    }

    // ---- streak with holiday days

    private val review = Review(today, 4, "", "", "", Instant.EPOCH)
    private fun holidayDay(date: LocalDate) = Day(date, planStatus = Status.HOLIDAY)

    @Test
    fun aHolidayDayHasTheOutcomeHoliday() {
        assertEquals(HOLIDAY, dayOutcome(holidayDay(today), emptyList(), null))
        assertEquals(HOLIDAY, dayOutcome(holidayDay(today), listOf(CheckIn(date = today, slotTime = LocalTime.NOON, status = Status.HOLIDAY)), null))
    }

    @Test
    fun aDayThatBecameAHolidayHalfWayIsStillAHoliday() {
        // The plan was done in the morning, then a holiday was started: the later check-ins are HOLIDAY.
        val day = Day(today, planStatus = Status.DONE)
        val rows = listOf(
            CheckIn(date = today, slotTime = LocalTime.of(12, 30), status = Status.DONE),
            CheckIn(date = today, slotTime = LocalTime.of(15, 0), status = Status.HOLIDAY),
        )
        assertEquals(HOLIDAY, dayOutcome(day, rows, null))
    }

    @Test
    fun holidayDaysNeitherAddToNorBreakTheStreak() {
        val outcomes = mapOf(
            today.minusDays(1) to HOLIDAY, today.minusDays(2) to HOLIDAY, today.minusDays(3) to HOLIDAY,
            today.minusDays(4) to COMPLETE, today.minusDays(5) to COMPLETE,
        )
        assertEquals(2, streak(today, outcomes)) // the holiday adds nothing and the run before it still counts
    }

    @Test
    fun aHolidayAfterAnIncompleteDayStillEndsTheRunThere() {
        val outcomes = mapOf(today.minusDays(1) to HOLIDAY, today.minusDays(2) to INCOMPLETE, today.minusDays(3) to COMPLETE)
        assertEquals(0, streak(today, outcomes))
    }

    @Test
    fun theStreakIsTheSameWithAndWithoutTheHoliday() {
        val before = mapOf(today.minusDays(5) to COMPLETE, today.minusDays(6) to COMPLETE)
        val with = before + mapOf(today.minusDays(1) to HOLIDAY, today.minusDays(2) to HOLIDAY, today.minusDays(3) to HOLIDAY, today.minusDays(4) to HOLIDAY)
        assertEquals(streak(today.minusDays(4), before), streak(today, with))
    }

    @Test
    fun skippedAndHolidayDaysMixFreely() {
        val outcomes = mapOf(today.minusDays(1) to HOLIDAY, today.minusDays(2) to SKIPPED, today.minusDays(3) to COMPLETE)
        assertEquals(1, streak(today, outcomes))
    }

    @Test
    fun todayOnAHolidayAddsNothingToo() {
        val outcomes = mapOf(today to HOLIDAY, today.minusDays(1) to COMPLETE)
        assertEquals(1, streak(today, outcomes))
    }

    @Test
    fun aCompleteDayThatHasAReviewStillCompletes() {
        val day = Day(today, planStatus = Status.DONE)
        val rows = listOf(CheckIn(date = today, slotTime = LocalTime.NOON, status = Status.DONE))
        assertEquals(COMPLETE, dayOutcome(day, rows, review))
    }

    @Test
    fun historyCallsAHolidayDayAHoliday() {
        assertEquals(DayCategory.HOLIDAY, dayCategory(holidayDay(today.minusDays(1)), emptyList(), null, today))
        assertEquals(DayCategory.HOLIDAY, dayCategory(holidayDay(today), emptyList(), null, today))
    }

    @Test
    fun legacyWeekdaySettingsReadTheSameAsBefore() {
        assertEquals(LocalTime.of(7, 0), legacySettings().schedule.morningStart)
    }
}
