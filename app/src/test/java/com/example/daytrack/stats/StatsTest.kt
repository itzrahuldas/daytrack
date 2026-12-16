package com.example.daytrack.stats

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayOutcome
import com.example.daytrack.data.DiamondEntry
import com.example.daytrack.data.DiamondReason
import com.example.daytrack.data.PlanTask
import com.example.daytrack.data.Review
import com.example.daytrack.data.Status
import com.example.daytrack.data.TaskSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * Fixed example periods with every number counted by hand. Today is Wednesday 16 December 2026, so a period ends on
 * Tuesday 15 December: the week is 9 to 15 December and the month (30 days) is 16 November to 15 December.
 */
class StatsTest {
    private val today = LocalDate.of(2026, 12, 16)
    private val slots = listOf(
        LocalTime.of(12, 30) to "Before lunch",
        LocalTime.of(15, 0) to "After lunch",
        LocalTime.of(19, 0) to "Evening snacks",
    )

    private fun d(month: Int, day: Int) = LocalDate.of(2026, month, day)

    private fun statsDay(
        date: LocalDate,
        plan: Status,
        checks: List<Status>,
        rating: Int? = null,
        tasks: List<Boolean> = emptyList(),
        skipped: Boolean = false,
    ) = StatsDay(
        day = Day(date = date, planStatus = plan, daySkipped = skipped),
        checkIns = slots.mapIndexed { i, (time, label) -> CheckIn(date = date, slotTime = time, label = label, status = checks[i]) },
        review = rating?.let { Review(date, it, "", "", "", Instant.EPOCH) },
        tasks = tasks.mapIndexed { i, done -> PlanTask(date = date, text = "t$i", position = i, done = done, source = TaskSource.MANUAL) },
    )

    private fun allOf(status: Status) = List(3) { status }

    private fun entry(date: LocalDate, reason: DiamondReason) =
        DiamondEntry(date = date, change = if (reason == DiamondReason.EARNED) 1 else -1, reason = reason, createdAt = Instant.EPOCH)

    private fun compute(
        period: StatsPeriod,
        history: List<StatsDay>,
        first: LocalDate? = history.minOfOrNull { it.day.date },
        ledger: List<DiamondEntry> = emptyList(),
        current: Int = 0,
        longest: Int = 0,
    ) = computeStats(period, today, history, first, ledger, current, longest)

    // ---- the week: 9 to 15 December, counted by hand

    private val week = listOf(
        // Wed 9: complete, rating 4, 3 of 3 tasks
        statsDay(d(12, 9), Status.DONE, allOf(Status.DONE), 4, listOf(true, true, true)),
        // Thu 10: complete, rating 5, 2 of 2
        statsDay(d(12, 10), Status.DONE, allOf(Status.DONE), 5, listOf(true, true)),
        // Fri 11: 15:00 missed, rating 3, 1 of 4 tasks
        statsDay(d(12, 11), Status.DONE, listOf(Status.DONE, Status.MISSED, Status.DONE), 3, listOf(true, false, false, false)),
        // Sat 12: Skip today (its two tasks must not count)
        statsDay(d(12, 12), Status.SKIPPED, allOf(Status.SKIPPED), null, listOf(false, false), skipped = true),
        // Sun 13: holiday
        statsDay(d(12, 13), Status.HOLIDAY, allOf(Status.HOLIDAY)),
        // Mon 14: everything missed, no review, no tasks (the photo could not be read)
        statsDay(d(12, 14), Status.MISSED, allOf(Status.MISSED)),
        // Tue 15: 12:30 skipped, 15:00 missed, rating 2, 2 of 3 tasks
        statsDay(d(12, 15), Status.DONE, listOf(Status.SKIPPED, Status.MISSED, Status.DONE), 2, listOf(true, true, false)),
    )
    private val weekLedger = listOf(
        entry(d(12, 1), DiamondReason.EARNED), entry(d(12, 10), DiamondReason.EARNED), entry(d(12, 11), DiamondReason.USED),
    )

    @Test
    fun theWeekEndsYesterdayAndCoversSevenDays() {
        val span = periodSpan(StatsPeriod.WEEK, today)
        assertEquals(d(12, 9), span.start)
        assertEquals(d(12, 15), span.end)
        assertEquals(DateSpanOf(d(11, 16), d(12, 15)), periodSpan(StatsPeriod.MONTH, today).let { DateSpanOf(it.start, it.end) })
    }

    private data class DateSpanOf(val start: LocalDate, val end: LocalDate)

    @Test
    fun weekDayCounts() {
        val s = compute(StatsPeriod.WEEK, week, ledger = weekLedger, current = 0, longest = 2)
        assertEquals(5, s.activeDays)      // 9, 10, 11, 14, 15
        assertEquals(2, s.completeDays)    // 9 and 10
        assertEquals(1, s.skippedDays)
        assertEquals(1, s.holidayDays)
        assertEquals(0, s.noRecordDays)
    }

    @Test
    fun weekCheckpointRates() {
        val s = compute(StatsPeriod.WEEK, week)
        fun c(key: String) = s.checkpoints.first { it.key == key }
        assertEquals(listOf("plan", "12:30", "15:00", "19:00", "review"), s.checkpoints.map { it.key })
        // plan: done 9, 10, 11, 15; missed 14
        assertEquals(4, c("plan").done); assertEquals(1, c("plan").missed); assertEquals(0.8, c("plan").rate!!, 1e-9)
        // 12:30: done 9, 10, 11; missed 14; skipped 15 (not a miss, not in the rate)
        assertEquals(3, c("12:30").done); assertEquals(1, c("12:30").missed); assertEquals(1, c("12:30").skipped)
        assertEquals(0.75, c("12:30").rate!!, 1e-9)
        // 15:00: done 9, 10; missed 11, 14, 15
        assertEquals(2, c("15:00").done); assertEquals(3, c("15:00").missed); assertEquals(0.4, c("15:00").rate!!, 1e-9)
        // 19:00: done 9, 10, 11, 15; missed 14
        assertEquals(4, c("19:00").done); assertEquals(1, c("19:00").missed)
        // review: saved 9, 10, 11, 15; not saved 14
        assertEquals(4, c("review").done); assertEquals(1, c("review").missed)
        assertEquals("After lunch (15:00)", c("15:00").name)
        assertEquals(7, s.totalMissed)
    }

    @Test
    fun weekMostMissedIsTheThreeOClockCheckIn() {
        val s = compute(StatsPeriod.WEEK, week)
        assertEquals("15:00", s.mostMissed!!.key)
        assertEquals(3, s.mostMissed!!.missed)
    }

    @Test
    fun weekRatingAverageAndDailyTrend() {
        val s = compute(StatsPeriod.WEEK, week)
        assertEquals(4, s.ratingCount)
        assertEquals(3.5, s.averageRating!!, 1e-9) // (4 + 5 + 3 + 2) / 4
        assertEquals(7, s.ratingTrend.size)
        assertEquals(listOf(4.0, 5.0, 3.0, null, null, null, 2.0), s.ratingTrend.map { it.average })
        assertEquals(d(12, 9), s.ratingTrend.first().from)
        assertEquals(d(12, 15), s.ratingTrend.last().to)
    }

    @Test
    fun weekBestAndWorstWeekday() {
        val s = compute(StatsPeriod.WEEK, week)
        assertEquals(listOf(1, 1, 1, 1, 1, 0, 0), s.weekdays.map { it.days })        // Mon..Sun
        assertEquals(listOf(0, 0, 1, 1, 0, 0, 0), s.weekdays.map { it.complete })
        assertEquals(DayOfWeek.WEDNESDAY, s.bestWeekday!!.weekday) // Wed and Thu both 100%: the earlier one
        assertEquals(DayOfWeek.MONDAY, s.worstWeekday!!.weekday)   // Mon, Tue, Fri all 0%: the earliest
    }

    @Test
    fun weekTaskCompletion() {
        val s = compute(StatsPeriod.WEEK, week)
        // 9: 3/3, 10: 2/2, 11: 1/4, 14: none, 15: 2/3 = 8 of 12. The skipped day's two tasks are left out.
        assertEquals(12, s.tasksTotal)
        assertEquals(8, s.tasksDone)
        assertEquals(8.0 / 12, s.taskRate!!, 1e-9)
        // Rating when the whole plan was done (9 and 10) and when not (11 and 15).
        assertEquals(4.5, s.ratingPlanDone!!, 1e-9); assertEquals(2, s.daysPlanDone)
        assertEquals(2.5, s.ratingPlanNotDone!!, 1e-9); assertEquals(2, s.daysPlanNotDone)
    }

    @Test
    fun weekDiamondsAndStreaksAreTakenOverAsGiven() {
        val s = compute(StatsPeriod.WEEK, week, ledger = weekLedger, current = 3, longest = 12)
        assertEquals(3, s.currentStreak)
        assertEquals(12, s.longestStreak)
        assertEquals(1, s.diamondsEarned) // 10 December (1 December is before the week)
        assertEquals(1, s.diamondsUsed)   // 11 December
        assertEquals(1, s.diamondBalance) // +1 +1 -1 over the whole ledger
    }

    @Test
    fun weekInsightNamesTheMostMissedCheckIn() {
        assertEquals("You miss the 15:00 check-in most: 3 times this week", insightLine(compute(StatsPeriod.WEEK, week)))
    }

    // ---- the month: 16 November to 15 December, counted by hand

    // Mon..Sun rows: C complete, X everything missed, S skipped, H holiday, . no record.
    private val pattern = "CCCXCSS" + "C.CCXCC" + "XCCCCCC" + "CCXCCCH" + "CC"

    private fun monthHistory(): List<StatsDay> {
        val start = d(11, 16)
        return pattern.mapIndexedNotNull { i, ch ->
            val date = start.plusDays(i.toLong())
            when (ch) {
                'C' -> statsDay(date, Status.DONE, allOf(Status.DONE), 3 + date.dayOfMonth % 3, listOf(true, true, true, true))
                'X' -> statsDay(date, Status.MISSED, allOf(Status.MISSED), null, listOf(true, false, false, false))
                'S' -> statsDay(date, Status.SKIPPED, allOf(Status.SKIPPED), null, emptyList(), skipped = true)
                'H' -> statsDay(date, Status.HOLIDAY, allOf(Status.HOLIDAY))
                else -> null
            }
        }
    }

    @Test
    fun monthDayCounts() {
        val s = compute(StatsPeriod.MONTH, monthHistory())
        assertEquals(26, s.activeDays) // 30 - 2 skipped - 1 holiday - 1 no record
        assertEquals(22, s.completeDays)
        assertEquals(2, s.skippedDays)
        assertEquals(1, s.holidayDays)
        assertEquals(1, s.noRecordDays) // 24 November
    }

    @Test
    fun monthCheckpointRatesAndMostMissed() {
        val s = compute(StatsPeriod.MONTH, monthHistory())
        assertEquals(5, s.checkpoints.size)
        s.checkpoints.forEach {
            assertEquals(22, it.done); assertEquals(4, it.missed); assertEquals(22.0 / 26, it.rate!!, 1e-9)
        }
        assertEquals("85%", percentText(s.checkpoints[0].rate))
        // Every checkpoint was missed 4 times at the same rate: the first one (the plan) is named.
        assertEquals("plan", s.mostMissed!!.key)
        assertEquals("You miss the morning plan most: 4 times this month", insightLine(s))
    }

    @Test
    fun monthRatingAverageAndWeeklyTrend() {
        val s = compute(StatsPeriod.MONTH, monthHistory())
        assertEquals(22, s.ratingCount)
        assertEquals(93.0 / 22, s.averageRating!!, 1e-9) // ratings 3 + day-of-month % 3 add up to 40 + 53
        assertEquals("4.2", ratingText(s.averageRating))
        // Buckets of 7 days back from 15 December; the oldest has only 16 and 17 November.
        assertEquals(5, s.ratingTrend.size)
        assertEquals(listOf(d(11, 16), d(11, 18), d(11, 25), d(12, 2), d(12, 9)), s.ratingTrend.map { it.from })
        assertEquals(listOf(d(11, 17), d(11, 24), d(12, 1), d(12, 8), d(12, 15)), s.ratingTrend.map { it.to })
        assertEquals(listOf(2, 3, 5, 7, 5), s.ratingTrend.map { it.count })
        assertEquals(4.5, s.ratingTrend[0].average!!, 1e-9)
        assertEquals(13.0 / 3, s.ratingTrend[1].average!!, 1e-9)
        assertEquals(4.4, s.ratingTrend[2].average!!, 1e-9)
        assertEquals(29.0 / 7, s.ratingTrend[3].average!!, 1e-9)
        assertEquals(4.0, s.ratingTrend[4].average!!, 1e-9)
    }

    @Test
    fun monthWeekdays() {
        val s = compute(StatsPeriod.MONTH, monthHistory())
        assertEquals(listOf(5, 4, 4, 4, 4, 3, 2), s.weekdays.map { it.days })
        assertEquals(listOf(4, 4, 3, 3, 3, 3, 2), s.weekdays.map { it.complete })
        assertEquals(DayOfWeek.TUESDAY, s.bestWeekday!!.weekday)   // Tue, Sat, Sun all 100%: the earliest
        assertEquals(DayOfWeek.WEDNESDAY, s.worstWeekday!!.weekday) // Wed, Thu, Fri all 75%: the earliest
    }

    @Test
    fun monthTasks() {
        val s = compute(StatsPeriod.MONTH, monthHistory())
        assertEquals(104, s.tasksTotal) // 22 days x 4 + 4 bad days x 4
        assertEquals(92, s.tasksDone)   // 88 + 4 (one per bad day)
        assertEquals("88%", percentText(s.taskRate))
    }

    @Test
    fun monthDiamondsInThePeriodAndInHand() {
        val ledger = listOf(entry(d(11, 10), DiamondReason.EARNED), entry(d(12, 1), DiamondReason.EARNED), entry(d(12, 9), DiamondReason.USED))
        val s = compute(StatsPeriod.MONTH, monthHistory(), ledger = ledger)
        assertEquals(1, s.diamondsEarned) // 10 November is before the period
        assertEquals(1, s.diamondsUsed)
        assertEquals(1, s.diamondBalance)
    }

    // ---- edge cases

    @Test
    fun anEmptyHistoryGivesEmptyStats() {
        val s = compute(StatsPeriod.WEEK, emptyList(), first = null)
        assertEquals(0, s.activeDays)
        assertTrue(s.checkpoints.isEmpty())
        assertNull(s.mostMissed); assertNull(s.averageRating); assertNull(s.taskRate)
        assertNull(s.bestWeekday); assertNull(s.worstWeekday)
        assertEquals(0, s.noRecordDays)
        assertEquals(7, s.ratingTrend.size)
        assertTrue(s.ratingTrend.all { it.average == null })
        assertTrue(insightLine(s).startsWith("Not enough finished days yet"))
    }

    @Test
    fun daysBeforeTheFirstRecordedDayAreNotNoRecordDays() {
        val s = compute(StatsPeriod.WEEK, week.takeLast(3), first = d(12, 13)) // 13, 14, 15
        assertEquals(0, s.noRecordDays)
        val later = compute(StatsPeriod.WEEK, week.takeLast(3), first = d(12, 10))   // the first recorded day is the 10th, but only 13, 14 and 15 have rows: 10, 11 and 12 have no record
        assertEquals(3, later.noRecordDays)
    }

    @Test
    fun aPendingItemOfAFinishedDayCountsAsMissed() {
        val day = statsDay(d(12, 15), Status.PENDING, allOf(Status.PENDING))
        val s = compute(StatsPeriod.WEEK, listOf(day))
        assertEquals(1, s.checkpoints.first { it.key == "plan" }.missed)
        assertEquals(1, s.checkpoints.first { it.key == "15:00" }.missed)
    }

    @Test
    fun aSkippedPlanIsNotAMiss() {
        val day = statsDay(d(12, 15), Status.SKIPPED, allOf(Status.DONE), 4)
        val plan = compute(StatsPeriod.WEEK, listOf(day)).checkpoints.first { it.key == "plan" }
        assertEquals(1, plan.skipped); assertEquals(0, plan.missed); assertNull(plan.rate)
    }

    @Test
    fun statsIgnoreDaysOutsideThePeriod() {
        val outside = statsDay(d(12, 8), Status.MISSED, allOf(Status.MISSED))
        val s = compute(StatsPeriod.WEEK, week + outside)
        assertEquals(5, s.activeDays)
    }

    @Test
    fun allWeekdaysEqualGivesNoBestOrWorst() {
        val days = listOf(
            statsDay(d(12, 14), Status.DONE, allOf(Status.DONE), 4),
            statsDay(d(12, 15), Status.DONE, allOf(Status.DONE), 4),
        )
        val s = compute(StatsPeriod.WEEK, days)
        assertNull(s.bestWeekday); assertNull(s.worstWeekday)
    }

    // ---- the insight line

    private fun threeCompleteDays(ratings: List<Int>, tasksDone: List<Boolean>): List<StatsDay> =
        ratings.indices.map { i ->
            statsDay(d(12, 10 + i), Status.DONE, allOf(Status.DONE), ratings[i], listOf(tasksDone[i], true))
        }

    @Test
    fun insightSaysRatingIsHigherWhenThePlanIsFinished() {
        val s = compute(StatsPeriod.WEEK, threeCompleteDays(listOf(5, 5, 3, 3), listOf(true, true, false, false)))
        assertNull(s.mostMissed)
        assertEquals("Your rating is higher on days you finish your plan: 5.0 against 3.0", insightLine(s))
    }

    @Test
    fun insightNeedsTwoDaysOnEachSideAndAGapOfHalfAPoint() {
        val oneSide = compute(StatsPeriod.WEEK, threeCompleteDays(listOf(5, 5, 3), listOf(true, true, false)))
        assertTrue(!insightLine(oneSide).startsWith("Your rating"))
        val smallGap = compute(StatsPeriod.WEEK, threeCompleteDays(listOf(4, 4, 4, 4), listOf(true, true, false, false)))
        assertTrue(!insightLine(smallGap).startsWith("Your rating"))
    }

    @Test
    fun insightFallsBackToTheWeakestWeekday() {
        // One miss only (15:00 on Friday 11 December), so the weekday rule applies.
        val days = listOf(
            statsDay(d(12, 9), Status.DONE, allOf(Status.DONE), 4),
            statsDay(d(12, 10), Status.DONE, allOf(Status.DONE), 4),
            statsDay(d(12, 11), Status.DONE, listOf(Status.DONE, Status.MISSED, Status.DONE), 4),
        )
        val s = compute(StatsPeriod.WEEK, days)
        assertEquals(1, s.mostMissed!!.missed)
        assertEquals("Friday is your weakest day: 0 of 1 complete", insightLine(s))
    }

    @Test
    fun insightForAWeekWithNothingMissed() {
        val days = listOf(
            statsDay(d(12, 9), Status.DONE, allOf(Status.DONE), 4),
            statsDay(d(12, 10), Status.DONE, allOf(Status.DONE), 4),
            statsDay(d(12, 11), Status.DONE, allOf(Status.DONE), 4),
        )
        assertEquals("No missed checkpoints this week. Keep it up.", insightLine(compute(StatsPeriod.WEEK, days)))
    }

    @Test
    fun insightWithTooFewDays() {
        val days = listOf(statsDay(d(12, 9), Status.DONE, allOf(Status.DONE), 4), statsDay(d(12, 10), Status.MISSED, allOf(Status.MISSED)))
        assertTrue(insightLine(compute(StatsPeriod.WEEK, days)).startsWith("Not enough finished days yet"))
    }

    @Test
    fun anInsightForTheReviewAndForAnyCheckIn() {
        val days = (9..11).map { statsDay(d(12, it), Status.DONE, allOf(Status.DONE), null) }
        assertEquals("You miss the evening review most: 3 times this week", insightLine(compute(StatsPeriod.WEEK, days)))
    }

    // ---- longest streak

    private fun outcomes(vararg pairs: Pair<Int, DayOutcome>) = pairs.associate { (day, o) -> d(12, day) to o }

    @Test
    fun longestStreakCountsTheBestRunAndIgnoresNeutralDays() {
        val o = outcomes(
            1 to DayOutcome.COMPLETE, 2 to DayOutcome.COMPLETE, 3 to DayOutcome.INCOMPLETE,
            4 to DayOutcome.COMPLETE, 5 to DayOutcome.SKIPPED, 6 to DayOutcome.COMPLETE, 7 to DayOutcome.FROZEN,
            8 to DayOutcome.HOLIDAY, 9 to DayOutcome.COMPLETE, 10 to DayOutcome.COMPLETE,
        )
        assertEquals(4, longestStreak(d(12, 16), o)) // 1, 2 is a run of 2; after the bad 3: 4, 6, 9, 10 is a run of 4
    }

    @Test
    fun aDateWithNoRecordEndsTheRun() {
        val o = outcomes(1 to DayOutcome.COMPLETE, 2 to DayOutcome.COMPLETE, 4 to DayOutcome.COMPLETE)
        assertEquals(2, longestStreak(d(12, 16), o))
    }

    @Test
    fun anOpenTodayDoesNotEndTheRunAndACompleteTodayCounts() {
        val o = outcomes(13 to DayOutcome.COMPLETE, 14 to DayOutcome.COMPLETE, 15 to DayOutcome.COMPLETE)
        assertEquals(3, longestStreak(d(12, 16), o))
        assertEquals(4, longestStreak(d(12, 16), o + (d(12, 16) to DayOutcome.COMPLETE)))
        assertEquals(0, longestStreak(d(12, 16), emptyMap()))
    }

    @Test
    fun helpersFormatText() {
        assertEquals("5 of 7 tasks done", tasksDoneText(5, 7))
        assertEquals("No tasks", tasksDoneText(0, 0))
        assertEquals("-", percentText(null))
        assertEquals("100%", percentText(1.0))
        assertEquals("-", ratingText(null))
        assertEquals("3.5", ratingText(3.5))
        assertNotNull(StatsPeriod.entries.firstOrNull { it == StatsPeriod.MONTH })
    }
}
