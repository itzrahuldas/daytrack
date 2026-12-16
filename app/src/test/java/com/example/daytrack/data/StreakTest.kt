package com.example.daytrack.data

import com.example.daytrack.data.DayOutcome.COMPLETE
import com.example.daytrack.data.DayOutcome.INCOMPLETE
import com.example.daytrack.data.DayOutcome.SKIPPED
import org.junit.Assert.assertEquals
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Test

class StreakTest {
    private val today = LocalDate.of(2026, 12, 15)
    private fun daysAgo(n: Long): LocalDate = today.minusDays(n)

    @Test
    fun unbrokenRunEndingYesterday() {
        val outcomes = mapOf(daysAgo(1) to COMPLETE, daysAgo(2) to COMPLETE, daysAgo(3) to COMPLETE)
        assertEquals(3, streak(today, outcomes))
    }

    @Test
    fun runBrokenYesterdayIsZero() {
        val outcomes = mapOf(daysAgo(1) to INCOMPLETE, daysAgo(2) to COMPLETE, daysAgo(3) to COMPLETE)
        assertEquals(0, streak(today, outcomes))
    }

    @Test
    fun skippedDayInTheMiddleDoesNotBreakOrAdd() {
        val outcomes = mapOf(daysAgo(1) to COMPLETE, daysAgo(2) to SKIPPED, daysAgo(3) to COMPLETE)
        assertEquals(2, streak(today, outcomes))
    }

    @Test
    fun todayAlreadyCompleteAddsOne() {
        val outcomes = mapOf(today to COMPLETE, daysAgo(1) to COMPLETE, daysAgo(2) to COMPLETE)
        assertEquals(3, streak(today, outcomes))
    }

    @Test
    fun todayNotCompleteYetDoesNotBreakTheRun() {
        val outcomes = mapOf(today to INCOMPLETE, daysAgo(1) to COMPLETE, daysAgo(2) to COMPLETE)
        assertEquals(2, streak(today, outcomes))
    }

    @Test
    fun todaySkippedIsNeutral() {
        val outcomes = mapOf(today to SKIPPED, daysAgo(1) to COMPLETE)
        assertEquals(1, streak(today, outcomes))
    }

    @Test
    fun missingDayEndsTheRun() {
        val outcomes = mapOf(daysAgo(1) to COMPLETE, daysAgo(3) to COMPLETE)
        assertEquals(1, streak(today, outcomes))
    }

    @Test
    fun noDaysAtAllIsZero() {
        assertEquals(0, streak(today, emptyMap()))
    }

    // --- dayOutcome ---

    private val date = today
    private val doneDay = Day(date, planPhotoPath = "p.jpg", planStatus = Status.DONE)
    private fun checkIn(status: Status, hour: Int) =
        CheckIn(date = date, slotTime = LocalTime.of(hour, 0), status = status)
    private val review = Review(date, 4, "a", "b", "c", Instant.EPOCH)

    @Test
    fun completeDayNeedsPlanCheckInsAndReview() {
        val checkIns = listOf(checkIn(Status.DONE, 10), checkIn(Status.SKIPPED, 13))
        assertEquals(COMPLETE, dayOutcome(doneDay, checkIns, review))
    }

    @Test
    fun missingReviewMakesDayIncomplete() {
        assertEquals(INCOMPLETE, dayOutcome(doneDay, listOf(checkIn(Status.DONE, 10)), null))
    }

    @Test
    fun missedCheckInMakesDayIncomplete() {
        assertEquals(INCOMPLETE, dayOutcome(doneDay, listOf(checkIn(Status.MISSED, 10)), review))
    }

    @Test
    fun planNotDoneMakesDayIncomplete() {
        val day = doneDay.copy(planStatus = Status.MISSED)
        assertEquals(INCOMPLETE, dayOutcome(day, listOf(checkIn(Status.DONE, 10)), review))
    }

    @Test
    fun skipTodayDayIsSkippedEvenIfOtherwiseComplete() {
        val day = doneDay.copy(daySkipped = true)
        assertEquals(SKIPPED, dayOutcome(day, listOf(checkIn(Status.DONE, 10)), review))
    }
}
