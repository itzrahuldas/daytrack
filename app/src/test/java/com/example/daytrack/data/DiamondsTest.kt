package com.example.daytrack.data

import com.example.daytrack.data.DayOutcome.COMPLETE
import com.example.daytrack.data.DayOutcome.HOLIDAY
import com.example.daytrack.data.DayOutcome.INCOMPLETE
import com.example.daytrack.data.DayOutcome.SKIPPED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random

class DiamondsTest {
    /** Letters as in the Debug screen: C complete, X bad, S skipped, H holiday, . no record. */
    private fun history(pattern: String, first: LocalDate): Map<LocalDate, DayOutcome> {
        val map = LinkedHashMap<LocalDate, DayOutcome>()
        pattern.filter { !it.isWhitespace() }.forEachIndexed { i, c ->
            val date = first.plusDays(i.toLong())
            when (c) {
                'C' -> map[date] = COMPLETE
                'X' -> map[date] = INCOMPLETE
                'S' -> map[date] = SKIPPED
                'H' -> map[date] = HOLIDAY
                '.' -> Unit
                else -> error("bad letter $c")
            }
        }
        return map
    }

    private fun lastOf(pattern: String, first: LocalDate) = first.plusDays(pattern.filter { !it.isWhitespace() }.length - 1L)

    private fun plan(pattern: String, first: LocalDate = LocalDate.of(2026, 3, 1)) =
        planDiamonds(history(pattern, first), lastOf(pattern, first))

    private val start = LocalDate.of(2026, 3, 1)

    // ---- earning

    @Test
    fun nineCompleteDaysEarnNothing() {
        assertEquals(emptyList<LocalDate>(), plan("CCCCCCCCC").earned)
    }

    @Test
    fun theTenthCompleteDayEarnsADiamond() {
        val p = plan("CCCCCCCCCC")
        assertEquals(listOf(start.plusDays(9)), p.earned)
        assertEquals(1, p.balance)
    }

    @Test
    fun theTwentiethCompleteDayEarnsTheSecondDiamond() {
        val p = plan("CCCCCCCCCC CCCCCCCCCC")
        assertEquals(listOf(start.plusDays(9), start.plusDays(19)), p.earned)
        assertEquals(2, p.balance)
    }

    @Test
    fun noCapOnSavedDiamonds() {
        assertEquals(5, plan("C".repeat(50)).balance)
    }

    // ---- using a diamond

    @Test
    fun aBadDayWithADiamondIsFrozenAndTheStreakGoesOn() {
        val pattern = "CCCCCCCCCC X C"
        val first = start
        val outcomes = history(pattern, first)
        val p = planDiamonds(outcomes, lastOf(pattern, first))
        assertEquals(listOf(first.plusDays(10)), p.used)
        assertEquals(0, p.balance)
        val today = lastOf(pattern, first).plusDays(1)
        // 10 complete days, the frozen day adds nothing, one more complete day.
        assertEquals(11, streak(today, withFrozenDays(outcomes, p.used)))
    }

    @Test
    fun aFrozenDayDoesNotCountTowardsTheNextDiamond() {
        // 10 complete (diamond), a frozen day, then 9 more complete days: the second diamond is still 1 day away.
        val nine = plan("CCCCCCCCCC X CCCCCCCCC")
        assertEquals(1, nine.earned.size)
        val ten = plan("CCCCCCCCCC X CCCCCCCCCC")
        assertEquals(2, ten.earned.size)
        assertEquals(start.plusDays(20), ten.earned[1])
    }

    @Test
    fun noDiamondMeansTheStreakBreaks() {
        val pattern = "CCCCC X CC"
        val outcomes = history(pattern, start)
        val p = planDiamonds(outcomes, lastOf(pattern, start))
        assertTrue(p.used.isEmpty())
        assertEquals(2, streak(lastOf(pattern, start).plusDays(1), withFrozenDays(outcomes, p.used)))
    }

    @Test
    fun aDiamondIsUsedOnlyWhenTheStreakIsAlive() {
        // A bad day before any complete day does not use a diamond, even if one is in hand.
        val outcomes = history("X", start) + history("CCCCCCCCCC", start.plusDays(1))
        val withBad = outcomes + (start.plusDays(11) to INCOMPLETE)
        val p = planDiamonds(withBad, start.plusDays(11))
        assertEquals(listOf(start.plusDays(11)), p.used) // streak alive after 10 complete days
        val onlyBad = planDiamonds(history("X", start), start)
        assertTrue(onlyBad.used.isEmpty())
    }

    @Test
    fun aDayWithNoRecordIsABadDay() {
        val pattern = "CCCCCCCCCC . C"
        val outcomes = history(pattern, start)
        val p = planDiamonds(outcomes, lastOf(pattern, start))
        assertEquals(listOf(start.plusDays(10)), p.used) // the gap used the diamond
        assertEquals(11, streak(lastOf(pattern, start).plusDays(1), withFrozenDays(outcomes, p.used)))
    }

    @Test
    fun aDayWithNoRecordBreaksTheStreakWithoutADiamond() {
        val pattern = "CCC . CC"
        val outcomes = history(pattern, start)
        val p = planDiamonds(outcomes, lastOf(pattern, start))
        assertTrue(p.used.isEmpty())
        assertEquals(2, streak(lastOf(pattern, start).plusDays(1), withFrozenDays(outcomes, p.used)))
    }

    // ---- the monthly limit

    @Test
    fun aThirdBadDayInOneMonthBreaksTheStreak() {
        // 30 complete days earn 3 diamonds (1 Mar to 30 Mar), then three bad days in April.
        val pattern = "C".repeat(30) + "C" + "XXX" + "CC"
        val first = start
        val outcomes = history(pattern, first)
        val p = planDiamonds(outcomes, lastOf(pattern, first))
        val april1 = LocalDate.of(2026, 4, 1)
        // 1 Mar + 31 days = 1 Apr: the bad days are 1, 2 and 3 April.
        assertEquals(listOf(april1, april1.plusDays(1)), p.used)
        assertEquals(1, p.balance) // 3 earned, 2 used
        val today = lastOf(pattern, first).plusDays(1)
        assertEquals(2, streak(today, withFrozenDays(outcomes, p.used))) // only the two days after the break
    }

    @Test
    fun theLimitStartsAgainInTheNextMonth() {
        // 30 complete days (3 diamonds), bad days 31 Mar... build around a month boundary: two bad days at the end of
        // April and two at the start of May all use a diamond (4 needed).
        val first = LocalDate.of(2026, 3, 1)
        val days = ArrayList<DayOutcome>()
        repeat(40) { days.add(COMPLETE) } // 1 Mar to 9 Apr: 4 diamonds
        val outcomes = LinkedHashMap<LocalDate, DayOutcome>()
        days.forEachIndexed { i, d -> outcomes[first.plusDays(i.toLong())] = d }
        // Make the next days: 30 Apr, 1 May, 2 May bad (and the days between complete).
        var date = first.plusDays(40)
        while (date != LocalDate.of(2026, 4, 29)) { outcomes[date] = COMPLETE; date = date.plusDays(1) }
        for (bad in listOf(
            LocalDate.of(2026, 4, 29), LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 2),
        )) outcomes[bad] = INCOMPLETE
        val p = planDiamonds(outcomes, LocalDate.of(2026, 5, 2))
        assertEquals(
            listOf(LocalDate.of(2026, 4, 29), LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 2)),
            p.used,
        )
    }

    @Test
    fun theLimitCountsTheMonthOfTheBadDay() {
        // Four diamonds in hand; bad days on 30 Apr, 1 May, 2 May, 3 May: 1 use in April, then 2 in May, the 4th breaks.
        val outcomes = LinkedHashMap<LocalDate, DayOutcome>()
        var date = LocalDate.of(2026, 3, 1)
        while (date.isBefore(LocalDate.of(2026, 4, 30))) { outcomes[date] = COMPLETE; date = date.plusDays(1) }
        listOf(30 to 4, 1 to 5, 2 to 5, 3 to 5).forEach { (d, m) -> outcomes[LocalDate.of(2026, m, d)] = INCOMPLETE }
        val p = planDiamonds(outcomes, LocalDate.of(2026, 5, 3))
        assertEquals(listOf(LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 2)), p.used)
    }

    @Test
    fun aNewMonthBringsTheLimitBackAfterABreakOnlyIfAStreakIsAlive() {
        // 30 complete days (3 diamonds). Three bad days in April: 2 used, the third breaks the streak (1 diamond left).
        // A bad day in May has no streak to save, so the diamond stays.
        val outcomes = history("C".repeat(31) + "XXX", start).toMutableMap()
        outcomes[LocalDate.of(2026, 5, 10)] = INCOMPLETE
        val p = planDiamonds(outcomes, LocalDate.of(2026, 5, 10))
        assertEquals(2, p.used.size)
        assertEquals(1, p.balance)
    }

    // ---- holiday and skipped days

    @Test
    fun holidayAndSkippedDaysDoNotCountTowardsTheTenAndDoNotUseDiamonds() {
        val p = plan("CCCCC HHH SS CCCC")
        assertTrue(p.earned.isEmpty()) // only 9 complete days
        val q = plan("CCCCC HHH SS CCCCC")
        assertEquals(listOf(start.plusDays(5 + 3 + 2 + 4)), q.earned) // the 10th complete day
        assertTrue(q.used.isEmpty())
    }

    @Test
    fun aHolidayBetweenTwoBadDaysDoesNotChangeTheRun() {
        val pattern = "CCCCCCCCCC HHH X"
        val p = plan(pattern)
        assertEquals(listOf(start.plusDays(13)), p.used)
    }

    // ---- the same result after a restore, a late start or a repeat

    @Test
    fun theResultDoesNotDependOnTheOrderTheDaysWereStored() {
        val pattern = "CCCCCCCCCC X CCCCCCCCCC XX C"
        val ordered = history(pattern, start)
        val shuffled = ordered.entries.shuffled(Random(4)).associate { it.key to it.value }
        val last = lastOf(pattern, start)
        assertEquals(planDiamonds(ordered, last), planDiamonds(shuffled, last))
    }

    @Test
    fun aRestoredBackupGivesTheSameLedger() {
        val pattern = "CCCCCCCCCC X CCCCCCCCCC XX C"
        val outcomes = history(pattern, start)
        val last = lastOf(pattern, start)
        val now = Instant.parse("2026-06-01T10:00:00Z")
        // The ledger the app wrote before.
        val before = ledgerChange(emptyList(), planDiamonds(outcomes, last), now).insert
        // After a restore the ledger table comes back as it was backed up, or empty: both end in the same ledger.
        val fromBackup = ledgerChange(before, planDiamonds(outcomes, last), now)
        assertTrue(fromBackup.delete.isEmpty())
        assertTrue(fromBackup.insert.isEmpty())
        val fromEmpty = ledgerChange(emptyList(), planDiamonds(outcomes, last), now).insert
        assertEquals(before.map { Triple(it.date, it.change, it.reason) }, fromEmpty.map { Triple(it.date, it.change, it.reason) })
    }

    @Test
    fun aLateAppStartGivesTheSameResultAsDailyRuns() {
        val pattern = "CCCCCCCCCC X CCCCCCCCCC XX C"
        val outcomes = history(pattern, start)
        val last = lastOf(pattern, start)
        // Day by day: the plan of each prefix is a prefix of the final plan.
        var date = start
        while (!date.isAfter(last)) {
            val partial = planDiamonds(outcomes.filterKeys { !it.isAfter(date) }, date)
            val full = planDiamonds(outcomes, last)
            assertEquals(full.earned.filter { !it.isAfter(date) }, partial.earned)
            assertEquals(full.used.filter { !it.isAfter(date) }, partial.used)
            date = date.plusDays(1)
        }
    }

    @Test
    fun removingDaysAndRunningAgainRemovesTheirDiamonds() {
        val now = Instant.parse("2026-06-01T10:00:00Z")
        val withFake = plan("C".repeat(25))
        val stored = ledgerChange(emptyList(), withFake, now).insert.mapIndexed { i, e -> e.copy(id = i + 1L) }
        assertEquals(2, stored.size)
        val change = ledgerChange(stored, DiamondPlan(emptyList(), emptyList()), now)
        assertEquals(2, change.delete.size)
        assertTrue(change.insert.isEmpty())
    }

    // ---- the ledger

    @Test
    fun ledgerChangeKeepsMatchingRowsAndTheirCreatedAt() {
        val p = plan("C".repeat(10))
        val old = Instant.parse("2026-03-11T08:00:00Z")
        val stored = listOf(DiamondEntry(7, start.plusDays(9), 1, DiamondReason.EARNED, old))
        val change = ledgerChange(stored, p, Instant.parse("2026-06-01T10:00:00Z"))
        assertTrue(change.delete.isEmpty())
        assertTrue(change.insert.isEmpty())
    }

    @Test
    fun ledgerChangeRemovesDuplicatesAndWrongSigns() {
        val p = plan("C".repeat(10))
        val d = start.plusDays(9)
        val t = Instant.parse("2026-03-11T08:00:00Z")
        val stored = listOf(
            DiamondEntry(1, d, 1, DiamondReason.EARNED, t),
            DiamondEntry(2, d, 1, DiamondReason.EARNED, t), // duplicate
            DiamondEntry(3, start, -1, DiamondReason.USED, t), // not in the plan
        )
        val change = ledgerChange(stored, p, t)
        assertEquals(setOf(2L, 3L), change.delete.map { it.id }.toSet())
        assertTrue(change.insert.isEmpty())
    }

    @Test
    fun theBalanceIsTheSumOfTheLedgerAndMatchesThePlan() {
        val p = plan("CCCCCCCCCC X CCCCCCCCCC")
        val rows = ledgerChange(emptyList(), p, Instant.EPOCH).insert
        assertEquals(p.balance, diamondBalance(rows))
        assertEquals(1, diamondBalance(rows)) // 2 earned, 1 used
    }

    @Test
    fun usesLeftCountsOnlyTheMonthOfTheDate() {
        val t = Instant.EPOCH
        val ledger = listOf(
            DiamondEntry(1, LocalDate.of(2026, 4, 30), -1, DiamondReason.USED, t),
            DiamondEntry(2, LocalDate.of(2026, 5, 1), -1, DiamondReason.USED, t),
            DiamondEntry(3, LocalDate.of(2026, 5, 2), 1, DiamondReason.EARNED, t),
        )
        assertEquals(1, usesLeftInMonth(ledger, LocalDate.of(2026, 4, 30)))
        assertEquals(1, usesLeftInMonth(ledger, LocalDate.of(2026, 5, 15)))
        assertEquals(2, usesLeftInMonth(ledger, LocalDate.of(2026, 6, 1)))
    }

    @Test
    fun daysToTheNextDiamond() {
        assertEquals(10, daysToNextDiamond(0))
        assertEquals(7, daysToNextDiamond(3))
        assertEquals(1, daysToNextDiamond(9))
        assertEquals(10, daysToNextDiamond(10))
        assertEquals(5, daysToNextDiamond(15))
    }

    // ---- invariants over many random histories

    @Test
    fun randomHistoriesKeepTheRules() {
        val random = Random(12)
        repeat(300) {
            val length = random.nextInt(1, 160)
            val outcomes = LinkedHashMap<LocalDate, DayOutcome>()
            for (i in 0 until length) {
                val roll = random.nextInt(100)
                val date = start.plusDays(i.toLong())
                when {
                    roll < 70 -> outcomes[date] = COMPLETE
                    roll < 82 -> outcomes[date] = INCOMPLETE
                    roll < 88 -> outcomes[date] = SKIPPED
                    roll < 94 -> outcomes[date] = HOLIDAY
                    else -> Unit
                }
            }
            val last = start.plusDays(length - 1L)
            val p = planDiamonds(outcomes, last)

            // At most 2 uses per month, never a use on a good, skipped or holiday day, dates unique and in order.
            val byMonth = p.used.groupBy { YearMonth.from(it) }
            assertTrue(byMonth.values.all { it.size <= MAX_USES_PER_MONTH })
            assertTrue(p.used.all { outcomes[it] == INCOMPLETE || outcomes[it] == null })
            assertEquals(p.used.sorted(), p.used)
            assertEquals(p.earned.sorted(), p.earned)
            assertEquals(p.used.toSet().size, p.used.size)
            assertTrue(p.earned.all { outcomes[it] == COMPLETE })

            // The balance never goes below zero at any date.
            var balance = 0
            var date = start
            while (!date.isAfter(last)) {
                if (date in p.earned) balance++
                if (date in p.used) balance--
                assertTrue(balance >= 0)
                date = date.plusDays(1)
            }

            // The ledger written from the plan has at most one EARNED and one USED row per date.
            val rows = ledgerChange(emptyList(), p, Instant.EPOCH).insert
            assertEquals(rows.size, rows.map { it.date to it.reason }.toSet().size)
            assertEquals(p.balance, diamondBalance(rows))

            // Applying the ledger to a stored copy and comparing again changes nothing.
            val stored = rows.mapIndexed { i, e -> e.copy(id = i + 1L) }
            val again = ledgerChange(stored, p, Instant.EPOCH)
            assertTrue(again.delete.isEmpty() && again.insert.isEmpty())

            // The streak function agrees: the streak of the day after the history is what the walk gives.
            val today = last.plusDays(1)
            val frozen = withFrozenDays(outcomes, p.used)
            var expectedRun = 0
            var d = start
            val usedSet = p.used.toSet()
            while (!d.isAfter(last)) {
                when {
                    d in usedSet -> Unit
                    outcomes[d] == COMPLETE -> expectedRun++
                    outcomes[d] == SKIPPED || outcomes[d] == HOLIDAY -> Unit
                    else -> expectedRun = 0
                }
                d = d.plusDays(1)
            }
            assertEquals("history of $length days", expectedRun, streak(today, frozen))
        }
    }

    // ---- the streak with frozen days

    @Test
    fun aFrozenDayIsNeutralInTheStreak() {
        val today = LocalDate.of(2026, 12, 15)
        val outcomes = mapOf(
            today.minusDays(1) to COMPLETE,
            today.minusDays(2) to DayOutcome.FROZEN,
            today.minusDays(3) to COMPLETE,
            today.minusDays(4) to COMPLETE,
        )
        assertEquals(3, streak(today, outcomes))
    }

    @Test
    fun aFrozenYesterdayKeepsTheStreakAlive() {
        val today = LocalDate.of(2026, 12, 15)
        val outcomes = mapOf(
            today.minusDays(1) to DayOutcome.FROZEN,
            today.minusDays(2) to COMPLETE,
            today.minusDays(3) to COMPLETE,
        )
        assertEquals(2, streak(today, outcomes))
    }

    @Test
    fun withFrozenDaysOnlyReplacesTheGivenDates() {
        val a = LocalDate.of(2026, 12, 1)
        val outcomes = mapOf(a to INCOMPLETE, a.plusDays(1) to COMPLETE)
        val result = withFrozenDays(outcomes, listOf(a, a.plusDays(5)))
        assertEquals(DayOutcome.FROZEN, result[a])
        assertEquals(COMPLETE, result[a.plusDays(1)])
        assertEquals(DayOutcome.FROZEN, result[a.plusDays(5)]) // a gap day saved by a diamond
    }

    // ---- History

    private val day = Day(date = LocalDate.of(2026, 12, 10), planStatus = Status.MISSED)

    @Test
    fun aFrozenDayHasItsOwnHistoryCategory() {
        val today = LocalDate.of(2026, 12, 15)
        assertEquals(DayCategory.FROZEN, dayCategory(day, emptyList(), null, today, frozen = true))
        assertEquals(DayCategory.MISSED, dayCategory(day, emptyList(), null, today, frozen = false))
        // Partial work on a saved day still shows as frozen.
        val partial = day.copy(planStatus = Status.DONE)
        assertEquals(DayCategory.FROZEN, dayCategory(partial, emptyList(), null, today, frozen = true))
    }

    @Test
    fun skippedAndHolidayDaysStayWhatTheyAreEvenIfMarkedFrozen() {
        val today = LocalDate.of(2026, 12, 15)
        assertEquals(DayCategory.SKIPPED, dayCategory(day.copy(daySkipped = true), emptyList(), null, today, frozen = true))
        assertEquals(DayCategory.HOLIDAY, dayCategory(day.copy(planStatus = Status.HOLIDAY), emptyList(), null, today, frozen = true))
    }

    // ---- text

    @Test
    fun streakAndDiamondText() {
        assertEquals("12 days, 2 diamonds", streakText(12, 2))
        assertEquals("1 day, 1 diamond", streakText(1, 1))
        assertEquals("0 days, 0 diamonds", streakText(0, 0))
        assertEquals("days, 2 diamonds", streakCaption(12, 2))
        assertEquals("day, 1 diamond", streakCaption(1, 1))
        assertEquals("12 days, 2 diamonds", StreakInfo(12, 2).text)
    }

    @Test
    fun savedNoticeText() {
        val today = LocalDate.of(2026, 12, 15)
        assertEquals(
            "Yesterday was saved with a diamond. 1 use left this month.",
            savedNoticeText(today.minusDays(1), today, 1),
        )
        assertEquals(
            "Yesterday was saved with a diamond. 0 uses left this month.",
            savedNoticeText(today.minusDays(1), today, 0),
        )
        assertEquals(
            "2026-12-12 was saved with a diamond. 2 uses left this month.",
            savedNoticeText(LocalDate.of(2026, 12, 12), today, 2),
        )
    }

    // ---- notifications

    private val today = LocalDate.of(2026, 12, 15)
    private val t0 = Instant.EPOCH

    @Test
    fun anEarnedDiamondYesterdayIsAnnouncedOnce() {
        val ledger = listOf(DiamondEntry(1, today.minusDays(1), 1, DiamondReason.EARNED, t0))
        val first = dueDiamondNotices(ledger, today, through = today.minusDays(2))
        assertEquals(1, first.size)
        assertEquals("You earned a diamond", first[0].title)
        assertEquals("10 complete days in a row. That makes 1 diamond.", first[0].text)
        // The second alarm of the day finds yesterday already announced.
        assertTrue(dueDiamondNotices(ledger, today, through = today.minusDays(1)).isEmpty())
    }

    @Test
    fun aSavedDayIsAnnouncedWithTheUsesLeft() {
        val ledger = listOf(
            DiamondEntry(1, today.minusDays(3), 1, DiamondReason.EARNED, t0),
            DiamondEntry(2, today.minusDays(1), -1, DiamondReason.USED, t0),
        )
        val notices = dueDiamondNotices(ledger, today, through = today.minusDays(2))
        assertEquals(1, notices.size) // the earned one is older than 'through'
        assertEquals(DiamondReason.USED, notices[0].kind)
        assertEquals("Yesterday was saved with a diamond. 1 use left this month.", notices[0].text)
    }

    @Test
    fun noNoticeWhenNothingHappenedYesterday() {
        val ledger = listOf(DiamondEntry(1, today.minusDays(5), 1, DiamondReason.EARNED, t0))
        assertTrue(dueDiamondNotices(ledger, today, through = today.minusDays(1)).isEmpty())
        assertTrue(dueDiamondNotices(ledger, today, through = today.minusDays(2)).isEmpty())
    }

    @Test
    fun aFirstRunAnnouncesOnlyTheLastWeek() {
        val ledger = listOf(
            DiamondEntry(1, today.minusDays(40), 1, DiamondReason.EARNED, t0),
            DiamondEntry(2, today.minusDays(3), 1, DiamondReason.EARNED, t0),
        )
        val notices = dueDiamondNotices(ledger, today, through = null)
        assertEquals(listOf(today.minusDays(3)), notices.map { it.date })
    }

    @Test
    fun afterAHolidayTheNoticesOfTheDaysInBetweenAreStillPosted() {
        // No alarm for 3 days: yesterday and the two days before it were not announced yet.
        val ledger = listOf(
            DiamondEntry(1, today.minusDays(3), 1, DiamondReason.EARNED, t0),
            DiamondEntry(2, today.minusDays(2), -1, DiamondReason.USED, t0),
        )
        val notices = dueDiamondNotices(ledger, today, through = today.minusDays(4))
        assertEquals(2, notices.size)
    }

    // ---- fake days for the Debug screen

    @Test
    fun aFakePatternEndsOnTheGivenDate() {
        val last = LocalDate.of(2026, 12, 14)
        val plan = parseFakePattern("CCX.S H", last)!!
        assertEquals(LocalDate.of(2026, 12, 14), plan.entries.last().key) // H
        assertEquals(FakeKind.HOLIDAY, plan[last])
        assertEquals(FakeKind.SKIPPED, plan[last.minusDays(1)])
        assertFalse(last.minusDays(2) in plan) // "." leaves no record
        assertEquals(FakeKind.INCOMPLETE, plan[last.minusDays(3)])
        assertEquals(FakeKind.COMPLETE, plan[last.minusDays(5)])
    }

    @Test
    fun anInvalidFakePatternIsRefused() {
        val last = LocalDate.of(2026, 12, 14)
        assertNull(parseFakePattern("CCQ", last))
        assertNull(parseFakePattern("", last))
        assertNull(parseFakePattern("C".repeat(MAX_FAKE_DAYS + 1), last))
    }
}
