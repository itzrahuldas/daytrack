package com.example.daytrack.data

import java.time.LocalDate
import java.time.ZonedDateTime

/*
 * Pure functions: no Android, no database, no clock. They are unit-tested on the JVM.
 */

/** A day with its check-ins (sorted by time) and review. */
data class DayState(
    val day: Day,
    val checkIns: List<CheckIn>,
    val review: Review?,
)

/** How a finished or running day counts towards the streak. */
enum class DayOutcome {
    COMPLETE, INCOMPLETE, SKIPPED, HOLIDAY,

    /** An incomplete day that a diamond saved (Phase 12): it keeps the streak alive but adds nothing. */
    FROZEN,
}

/** One PENDING check-in per configured slot, sorted by time, duplicate times removed, carrying the slot's label. */
fun buildCheckIns(date: LocalDate, slots: List<CheckInSlot>): List<CheckIn> =
    Schedule(slots = slots).normalizedSlots().map { CheckIn(date = date, slotTime = it.time, label = it.label) }

/**
 * A day is COMPLETE when the plan is DONE, every check-in is DONE or SKIPPED, and the review is saved.
 * A day with "Skip today" on is SKIPPED, and a holiday day is HOLIDAY; neither adds to nor breaks the streak.
 */
fun dayOutcome(day: Day, checkIns: List<CheckIn>, review: Review?): DayOutcome = when {
    day.daySkipped -> DayOutcome.SKIPPED
    isHolidayDay(day, checkIns) -> DayOutcome.HOLIDAY
    day.planStatus == Status.DONE &&
        checkIns.all { it.status == Status.DONE || it.status == Status.SKIPPED } &&
        review != null -> DayOutcome.COMPLETE
    else -> DayOutcome.INCOMPLETE
}

/** True when the plan or any check-in of the day has the status HOLIDAY. */
fun isHolidayDay(day: Day, checkIns: List<CheckIn>): Boolean =
    day.planStatus == Status.HOLIDAY || checkIns.any { it.status == Status.HOLIDAY }

/** The schedule this day runs on: its saved copy, or (for days from before Phase 11) the current one of its kind. */
fun Day.scheduleIn(settings: Settings): Schedule =
    scheduleSnapshot?.let(::decodeSchedule) ?: settings.scheduleOf(scheduleKind)

/**
 * True while a day's schedule may still be replaced by a changed one: nothing was done or snoozed, and the first
 * reminder time of [schedule] has not been reached yet. Holiday rows count as untouched.
 */
fun nothingFiredYet(now: ZonedDateTime, day: Day, checkIns: List<CheckIn>, schedule: Schedule): Boolean {
    val date = day.date
    if (date.isBefore(now.toLocalDate())) return false
    if (date.isAfter(now.toLocalDate())) return true
    val untouched = (day.planStatus == Status.PENDING || day.planStatus == Status.HOLIDAY) && day.planPhotoPath == null &&
        checkIns.all {
            (it.status == Status.PENDING || it.status == Status.HOLIDAY) && it.photoPath == null && it.snoozeCount == 0
        }
    return untouched && now.isBefore(date.atTime(schedule.firstReminderTime()).atZone(now.zone))
}

/**
 * Streak = consecutive COMPLETE days ending yesterday, plus today once it is complete.
 *
 * - Today that is not complete yet does not break the streak.
 * - A SKIPPED, HOLIDAY or FROZEN day is neutral: it adds nothing and does not break the run.
 *   (A day becomes FROZEN through [withFrozenDays], using the diamond ledger.)
 * - An INCOMPLETE day, or a date with no record at all, ends the run.
 */
fun streak(today: LocalDate, outcomes: Map<LocalDate, DayOutcome>): Int {
    var count = if (outcomes[today] == DayOutcome.COMPLETE) 1 else 0
    var date = today.minusDays(1)
    while (true) {
        when (outcomes[date]) {
            DayOutcome.COMPLETE -> count++
            DayOutcome.SKIPPED, DayOutcome.HOLIDAY, DayOutcome.FROZEN -> Unit
            DayOutcome.INCOMPLETE, null -> return count
        }
        date = date.minusDays(1)
    }
}
