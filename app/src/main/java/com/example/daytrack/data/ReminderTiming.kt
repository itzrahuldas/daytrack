package com.example.daytrack.data

import java.time.ZonedDateTime

/*
 * Pure functions for the check-in reminder chain. No Android, no database, no clock.
 *
 * For a slot that starts at S, with snooze length m and at most n snoozes, the chain is:
 *   S            first reminder (the normal check-in alarm)
 *   S + 1*m      snooze reminder 1
 *   ...
 *   S + n*m      snooze reminder n
 *   S + (n+1)*m  the slot becomes MISSED and its notification is removed
 */

/** One step of the chain after the first reminder. [number] 1..n are snooze reminders; n+1 is the MISSED moment. */
data class ReminderEvent(
    val number: Int,
    val at: ZonedDateTime,
    val isMissed: Boolean,
)

/** The moment an unanswered slot becomes MISSED: slot + (maxSnoozes + 1) x snoozeMinutes. */
fun missedMoment(slotStart: ZonedDateTime, snoozeMinutes: Int, maxSnoozes: Int): ZonedDateTime =
    slotStart.plusMinutes((maxSnoozes + 1L) * snoozeMinutes.coerceAtLeast(1))

/**
 * The next snooze reminder, or the MISSED moment, strictly after [now].
 * Returns null once the MISSED moment has passed.
 *
 * Time decides the step, not a counter: if the phone was off for a while, the chain simply
 * continues with the next step that is still ahead.
 */
fun nextReminderEvent(
    now: ZonedDateTime,
    slotStart: ZonedDateTime,
    snoozeMinutes: Int,
    maxSnoozes: Int,
): ReminderEvent? {
    val step = snoozeMinutes.coerceAtLeast(1).toLong()
    for (number in 1..maxSnoozes + 1) {
        val at = slotStart.plusMinutes(number * step)
        if (at.isAfter(now)) return ReminderEvent(number, at, isMissed = number == maxSnoozes + 1)
    }
    return null
}

/*
 * The morning plan loop: an alarm at wakeTime, then one every morningInterval, as long as the
 * fire time is before morningCutoff. At the cut-off a quiet alarm marks the plan MISSED.
 */

/**
 * Every morning alarm time of one [date]: [wake], then every [intervalMinutes], each strictly before [cutoff].
 * Empty if [wake] is not before [cutoff].
 */
fun morningFireTimes(
    date: java.time.LocalDate,
    zone: java.time.ZoneId,
    wake: java.time.LocalTime,
    intervalMinutes: Int,
    cutoff: java.time.LocalTime,
): List<ZonedDateTime> {
    val step = intervalMinutes.coerceAtLeast(1).toLong()
    val end = date.atTime(cutoff).atZone(zone)
    val times = mutableListOf<ZonedDateTime>()
    var t = date.atTime(wake).atZone(zone)
    while (t.isBefore(end) && times.size < MAX_MORNING_ALARMS) {
        times += t
        t = t.plusMinutes(step)
    }
    return times
}

/**
 * The next morning alarm strictly after [now], or null if the morning never rings (wake is not before cut-off).
 * Today's remaining alarms count only when [planOpen] is true (the plan is PENDING and Skip today is off);
 * otherwise, or once today's last alarm has passed, the answer is tomorrow's first alarm.
 */
fun nextMorningAlarm(
    now: ZonedDateTime,
    wake: java.time.LocalTime,
    intervalMinutes: Int,
    cutoff: java.time.LocalTime,
    planOpen: Boolean,
): ZonedDateTime? {
    val today = now.toLocalDate()
    if (planOpen) {
        morningFireTimes(today, now.zone, wake, intervalMinutes, cutoff).firstOrNull { it.isAfter(now) }?.let { return it }
    }
    return morningFireTimes(today.plusDays(1), now.zone, wake, intervalMinutes, cutoff).firstOrNull()
}

private const val MAX_MORNING_ALARMS = 24 * 60
