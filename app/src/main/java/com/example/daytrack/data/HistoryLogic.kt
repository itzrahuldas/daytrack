package com.example.daytrack.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/*
 * Pure functions for the History screen and the photo clean-up. No Android, no database, no clock.
 */

/** How a day is coloured in the History calendar. */
enum class DayCategory {
    /** Plan DONE, every check-in DONE or SKIPPED, review saved. */
    COMPLETE,

    /** Something was DONE (plan, a check-in or the review) but the day is not complete. */
    PARTIAL,

    /** A finished day on which nothing was DONE. */
    MISSED,

    /** "Skip today" was on. */
    SKIPPED,

    /** A holiday day: nothing was asked. */
    HOLIDAY,

    /** An incomplete day that a diamond saved: the streak went on. */
    FROZEN,

    /** Today or a later day with nothing DONE yet: still open, so not called missed. */
    OPEN,
}

/**
 * Sorts one day into a [DayCategory]. [today] decides whether an empty day is still open or already missed.
 * [frozen] is true when a diamond saved the day (see the diamond ledger).
 */
fun dayCategory(
    day: Day,
    checkIns: List<CheckIn>,
    review: Review?,
    today: LocalDate,
    frozen: Boolean = false,
): DayCategory {
    val anythingDone = day.planStatus == Status.DONE || checkIns.any { it.status == Status.DONE } || review != null
    return when {
        day.daySkipped -> DayCategory.SKIPPED
        isHolidayDay(day, checkIns) -> DayCategory.HOLIDAY
        dayOutcome(day, checkIns, review) == DayOutcome.COMPLETE -> DayCategory.COMPLETE
        frozen -> DayCategory.FROZEN
        anythingDone -> DayCategory.PARTIAL
        !day.date.isBefore(today) -> DayCategory.OPEN
        else -> DayCategory.MISSED
    }
}

/**
 * The cells of a month calendar: the days of [month] in order, with null padding so that
 * the first day sits under its weekday and the last row is full. Rows have 7 cells, starting on [weekStart].
 */
fun monthGrid(month: YearMonth, weekStart: DayOfWeek = DayOfWeek.MONDAY): List<LocalDate?> {
    val first = month.atDay(1)
    val leading = (first.dayOfWeek.value - weekStart.value + 7) % 7
    val cells = ArrayList<LocalDate?>()
    repeat(leading) { cells.add(null) }
    for (day in 1..month.lengthOfMonth()) cells.add(month.atDay(day))
    while (cells.size % 7 != 0) cells.add(null)
    return cells
}

/** The weekday labels for a calendar header, starting on [weekStart], for example Mon Tue Wed. */
fun weekdayOrder(weekStart: DayOfWeek = DayOfWeek.MONDAY): List<DayOfWeek> =
    (0 until 7).map { weekStart.plus(it.toLong()) }

/**
 * Which photo folders (named yyyy-MM-dd) are older than [keepDays] days before [today] and may be deleted.
 * A folder dated exactly [keepDays] days ago is kept. Names that are not dates are never touched.
 */
fun foldersToDelete(folderNames: List<String>, today: LocalDate, keepDays: Int): List<String> {
    val cutoff = today.minusDays(keepDays.toLong())
    return folderNames.filter { name ->
        val date = runCatching { LocalDate.parse(name) }.getOrNull()
        date != null && date.isBefore(cutoff)
    }
}
