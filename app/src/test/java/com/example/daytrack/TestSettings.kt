package com.example.daytrack

import com.example.daytrack.data.CheckInSlot
import com.example.daytrack.data.Schedule
import com.example.daytrack.data.Settings
import java.time.LocalTime

/*
 * Most planner, widget and snooze tests were written for the original schedule (wake 07:00 every 30 minutes, cut-off
 * 10:00, check-ins 10:00 / 13:00 / 16:00 / 19:00, no names). They keep using it through these helpers, so a change to
 * the app's default schedule does not silently change what they test. The new defaults have their own tests.
 */

/** The original schedule from before Phase 8. */
fun legacySettings(): Settings = Settings(
    schedule = Schedule(
        morningStart = LocalTime.of(7, 0),
        morningIntervalMinutes = 30,
        morningCutoff = LocalTime.of(10, 0),
        slots = listOf(10, 13, 16, 19).map { CheckInSlot(LocalTime.of(it, 0)) },
        reviewTime = LocalTime.of(22, 0),
    ),
    // These tests run on any date, so no day of the week uses the Weekend schedule.
    weekendDays = emptySet(),
)

/** The same settings with these check-in times (no names). */
fun Settings.withSlots(times: List<LocalTime>): Settings =
    copy(schedule = schedule.copy(slots = times.map { CheckInSlot(it) }))

/** The same settings with a different morning loop. */
fun Settings.withMorning(
    start: LocalTime = schedule.morningStart,
    intervalMinutes: Int = schedule.morningIntervalMinutes,
    cutoff: LocalTime = schedule.morningCutoff,
): Settings = copy(schedule = schedule.copy(morningStart = start, morningIntervalMinutes = intervalMinutes, morningCutoff = cutoff))

/** The Weekday schedule's values, as the tests used to read them straight from the settings. */
val Settings.wakeTime: LocalTime get() = schedule.morningStart
val Settings.morningIntervalMinutes: Int get() = schedule.morningIntervalMinutes
val Settings.morningCutoff: LocalTime get() = schedule.morningCutoff
val Settings.reviewTime: LocalTime get() = schedule.reviewTime
val Settings.checkInSlots: List<LocalTime> get() = schedule.normalizedSlots().map { it.time }
