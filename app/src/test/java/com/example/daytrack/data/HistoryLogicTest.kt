package com.example.daytrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

class HistoryLogicTest {
    private val today = LocalDate.of(2026, 12, 15)
    private val past = today.minusDays(3)
    private val slots = listOf(LocalTime.of(10, 0), LocalTime.of(13, 0))

    private fun day(date: LocalDate, plan: Status, skipped: Boolean = false) = Day(date, planStatus = plan, daySkipped = skipped)
    private fun checkIns(date: LocalDate, vararg s: Status) =
        slots.zip(s.toList()).map { (slot, status) -> CheckIn(date = date, slotTime = slot, status = status) }
    private fun review(date: LocalDate) = Review(date, 3, "", "", "", Instant.EPOCH)

    // ---- dayCategory

    @Test
    fun aFullyDoneDayIsComplete() {
        val c = dayCategory(day(past, Status.DONE), checkIns(past, Status.DONE, Status.DONE), review(past), today)
        assertEquals(DayCategory.COMPLETE, c)
    }

    @Test
    fun skippedCheckInsStillMakeADayComplete() {
        val c = dayCategory(day(past, Status.DONE), checkIns(past, Status.DONE, Status.SKIPPED), review(past), today)
        assertEquals(DayCategory.COMPLETE, c)
    }

    @Test
    fun aDayWithSomethingDoneButNotAllIsPartial() {
        assertEquals(DayCategory.PARTIAL, dayCategory(day(past, Status.DONE), checkIns(past, Status.MISSED, Status.MISSED), null, today))
        assertEquals(DayCategory.PARTIAL, dayCategory(day(past, Status.MISSED), checkIns(past, Status.DONE, Status.MISSED), null, today))
        assertEquals(DayCategory.PARTIAL, dayCategory(day(past, Status.MISSED), checkIns(past, Status.MISSED, Status.MISSED), review(past), today))
    }

    @Test
    fun aFinishedDayWithNothingDoneIsMissed() {
        assertEquals(DayCategory.MISSED, dayCategory(day(past, Status.MISSED), checkIns(past, Status.MISSED, Status.MISSED), null, today))
    }

    @Test
    fun aDayWithNoCheckInsAndNoPlanIsMissed() {
        assertEquals(DayCategory.MISSED, dayCategory(day(past, Status.MISSED), emptyList(), null, today))
    }

    @Test
    fun aSkippedDayIsSkippedWhateverElseHappened() {
        assertEquals(DayCategory.SKIPPED, dayCategory(day(past, Status.SKIPPED, skipped = true), checkIns(past, Status.SKIPPED, Status.SKIPPED), null, today))
        assertEquals(DayCategory.SKIPPED, dayCategory(day(past, Status.DONE, skipped = true), checkIns(past, Status.DONE, Status.DONE), review(past), today))
    }

    @Test
    fun todayWithNothingDoneYetIsOpenNotMissed() {
        assertEquals(DayCategory.OPEN, dayCategory(day(today, Status.PENDING), checkIns(today, Status.PENDING, Status.PENDING), null, today))
        assertEquals(DayCategory.OPEN, dayCategory(day(today, Status.MISSED), checkIns(today, Status.MISSED, Status.MISSED), null, today))
    }

    @Test
    fun todayWithSomethingDoneIsPartialUntilComplete() {
        assertEquals(DayCategory.PARTIAL, dayCategory(day(today, Status.DONE), checkIns(today, Status.PENDING, Status.PENDING), null, today))
        assertEquals(DayCategory.COMPLETE, dayCategory(day(today, Status.DONE), checkIns(today, Status.DONE, Status.DONE), review(today), today))
    }

    // ---- monthGrid

    @Test
    fun monthGridStartsUnderTheRightWeekday() {
        // 1 December 2026 is a Tuesday: one empty cell before it with weeks starting on Monday.
        val grid = monthGrid(YearMonth.of(2026, 12))
        assertNull(grid[0])
        assertEquals(LocalDate.of(2026, 12, 1), grid[1])
        assertEquals(LocalDate.of(2026, 12, 31), grid.last { it != null })
    }

    @Test
    fun monthGridRowsAreAlwaysFull() {
        for (month in 1..12) {
            val grid = monthGrid(YearMonth.of(2026, month))
            assertEquals(0, grid.size % 7)
            assertEquals(YearMonth.of(2026, month).lengthOfMonth(), grid.count { it != null })
        }
    }

    @Test
    fun aMonthStartingOnTheFirstWeekdayHasNoLeadingPadding() {
        // 1 June 2026 is a Monday.
        assertEquals(LocalDate.of(2026, 6, 1), monthGrid(YearMonth.of(2026, 6))[0])
    }

    @Test
    fun theWeekCanStartOnSunday() {
        // 1 February 2026 is a Sunday.
        assertEquals(LocalDate.of(2026, 2, 1), monthGrid(YearMonth.of(2026, 2), DayOfWeek.SUNDAY)[0])
        assertEquals(DayOfWeek.SUNDAY, weekdayOrder(DayOfWeek.SUNDAY).first())
    }

    @Test
    fun leapFebruaryHas29Days() {
        assertEquals(29, monthGrid(YearMonth.of(2028, 2)).count { it != null })
    }

    @Test
    fun weekdayOrderHasSevenDaysFromMonday() {
        val days = weekdayOrder()
        assertEquals(7, days.size)
        assertEquals(DayOfWeek.MONDAY, days.first())
        assertEquals(DayOfWeek.SUNDAY, days.last())
    }

    // ---- foldersToDelete

    @Test
    fun onlyFoldersOlderThanTheLimitAreDeleted() {
        val names = listOf("2026-12-15", "2026-09-16", "2026-09-15", "2026-09-14", "2025-01-01")
        // today 15 Dec, keep 90 days: cut-off 16 Sep. Older than that: 15 Sep and before.
        assertEquals(listOf("2026-09-15", "2026-09-14", "2025-01-01"), foldersToDelete(names, today, 90))
    }

    @Test
    fun theFolderExactlyAtTheLimitIsKept() {
        assertTrue(foldersToDelete(listOf(today.minusDays(90).toString()), today, 90).isEmpty())
        assertEquals(1, foldersToDelete(listOf(today.minusDays(91).toString()), today, 90).size)
    }

    @Test
    fun foldersThatAreNotDatesAreNeverTouched() {
        assertTrue(foldersToDelete(listOf("capture", "notes", "2026-13-40", ""), today, 90).isEmpty())
    }

    @Test
    fun futureFoldersAreKept() {
        assertTrue(foldersToDelete(listOf("2027-01-01"), today, 90).isEmpty())
    }
}
