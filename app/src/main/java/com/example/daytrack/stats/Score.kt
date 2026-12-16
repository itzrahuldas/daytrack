package com.example.daytrack.stats

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.Schedule
import com.example.daytrack.data.Status
import com.example.daytrack.ui.components.BuddyMood
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/*
 * Phase 17: the consistency score and Buddy's mood. Pure functions: no Android, no database, no clock.
 *
 * Only photo checkpoints score: the morning plan and each check-in. A DONE one is worth 100 up to [ON_TIME_MINUTES] late,
 * 70 up to [LATE_MINUTES], 40 after that; a MISSED one is worth 0. Pending, skipped and holiday checkpoints are left out.
 */

/** Up to this many minutes late still counts as on time. */
const val ON_TIME_MINUTES = 10

/** Up to this many minutes late is worth 70 points; later is worth 40. */
const val LATE_MINUTES = 30

/** One minus-point of live penalty for every this many minutes the current checkpoint is overdue. */
const val PENALTY_EVERY_MINUTES = 3

/** The live penalty never goes beyond this. */
const val MAX_PENALTY = 30

/** Buddy changes at most one mood step this often. */
const val MOOD_STEP_MINUTES = 30L

/** The score assumed before any checkpoint has been scored, so a new user starts with a HAPPY Buddy. */
const val STARTING_SCORE = 80

/** Points of one checkpoint, or null when it is left out of the score. [minutesLate] is null while there is no photo time. */
fun checkpointPoints(status: Status, minutesLate: Int?): Int? = when (status) {
    Status.DONE -> when {
        minutesLate == null || minutesLate <= ON_TIME_MINUTES -> 100
        minutesLate <= LATE_MINUTES -> 70
        else -> 40
    }
    Status.MISSED -> 0
    Status.PENDING, Status.SKIPPED, Status.HOLIDAY -> null
}

/** Whole minutes between a scheduled time and the photo time, never negative. */
fun minutesAfter(date: LocalDate, scheduled: LocalTime, at: Instant?, zone: ZoneId): Int? {
    if (at == null) return null
    val due = date.atTime(scheduled).atZone(zone).toInstant()
    return Duration.between(due, at).toMinutes().toInt().coerceAtLeast(0)
}

/** What the score needs of one day: the row, its check-ins and the schedule that day used. */
data class ScoredDay(val day: Day, val checkIns: List<CheckIn>, val schedule: Schedule)

/** The points of every scored checkpoint of one day (empty for a skipped or holiday day). */
fun dayPoints(scored: ScoredDay, zone: ZoneId): List<Int> {
    val day = scored.day
    if (day.daySkipped || day.planStatus == Status.HOLIDAY) return emptyList()
    val plan = checkpointPoints(day.planStatus, minutesAfter(day.date, scored.schedule.morningStart, day.planSavedAt, zone))
    val slots = scored.checkIns.mapNotNull { checkpointPoints(it.status, minutesAfter(day.date, it.slotTime, it.doneAt, zone)) }
    return listOfNotNull(plan) + slots
}

/**
 * The week score: the average points over [days] (the last 7 days including today, so today's finished checkpoints count).
 * Null when nothing has been scored yet.
 */
fun weekScore(days: List<ScoredDay>, zone: ZoneId): Int? {
    val points = days.flatMap { dayPoints(it, zone) }
    if (points.isEmpty()) return null
    return Math.round(points.sum().toDouble() / points.size).toInt()
}

/** Minus points while the current checkpoint is overdue: one per 3 minutes, at most 30. */
fun livePenalty(overdueMinutes: Int?): Int =
    if (overdueMinutes == null || overdueMinutes <= 0) 0 else minOf(MAX_PENALTY, overdueMinutes / PENALTY_EVERY_MINUTES)

/** The score used for the mood: the week score (or [STARTING_SCORE]) minus the live penalty, kept within 0..100. */
fun liveScore(week: Int?, overdueMinutes: Int?): Int = ((week ?: STARTING_SCORE) - livePenalty(overdueMinutes)).coerceIn(0, 100)

/** The ladder of moods that follow the score, worst first. */
val MOOD_LADDER = listOf(BuddyMood.ANGRY, BuddyMood.ANNOYED, BuddyMood.OKAY, BuddyMood.HAPPY, BuddyMood.PROUD)

/** The mood of a score: 90-100 PROUD, 70-89 HAPPY, 50-69 OKAY, 30-49 ANNOYED, 0-29 ANGRY. */
fun moodForScore(score: Int): BuddyMood = when {
    score >= 90 -> BuddyMood.PROUD
    score >= 70 -> BuddyMood.HAPPY
    score >= 50 -> BuddyMood.OKAY
    score >= 30 -> BuddyMood.ANNOYED
    else -> BuddyMood.ANGRY
}

/**
 * The mood Buddy is heading for. A holiday is HOLIDAY; a skipped day or quiet hours are SLEEPING; otherwise it follows the
 * [liveScore]. Smoothing is applied afterwards by [smoothMood].
 */
fun targetMood(week: Int?, overdueMinutes: Int?, holiday: Boolean, skipped: Boolean, quiet: Boolean): BuddyMood = when {
    holiday -> BuddyMood.HOLIDAY
    skipped || quiet -> BuddyMood.SLEEPING
    else -> moodForScore(liveScore(week, overdueMinutes))
}

/** What is remembered between looks: the ladder mood shown last, since when, and whether a checkpoint was overdue then. */
data class MoodMemory(val mood: BuddyMood, val since: Instant, val overdue: Boolean)

/** The mood to show and the memory to store. */
data class Smoothed(val shown: BuddyMood, val memory: MoodMemory)

/**
 * Buddy moves at most one step on the [MOOD_LADDER] every [MOOD_STEP_MINUTES] minutes, towards [target]. The exception is the
 * reward: when a checkpoint was overdue at the last look and is not any more (the photo was saved) and the target is better,
 * Buddy jumps straight to it. HOLIDAY and SLEEPING are shown at once and leave the memory as it was.
 */
fun smoothMood(memory: MoodMemory?, target: BuddyMood, now: Instant, overdueNow: Boolean): Smoothed {
    val targetIndex = MOOD_LADDER.indexOf(target)
    if (targetIndex < 0) {
        val kept = memory?.copy(overdue = overdueNow) ?: MoodMemory(BuddyMood.HAPPY, now, overdueNow)
        return Smoothed(target, kept)
    }
    if (memory == null) return Smoothed(target, MoodMemory(target, now, overdueNow))
    val current = MOOD_LADDER.indexOf(memory.mood).coerceAtLeast(0)
    val next = when {
        targetIndex == current -> memory.mood
        targetIndex > current && memory.overdue && !overdueNow -> target
        Duration.between(memory.since, now).toMinutes() >= MOOD_STEP_MINUTES ->
            MOOD_LADDER[current + if (targetIndex > current) 1 else -1]
        else -> memory.mood
    }
    val moved = next != memory.mood
    return Smoothed(next, MoodMemory(next, if (moved) now else memory.since, overdueNow))
}

/** Quiet hours: from [quietStart] (default 22:30) until the morning alarm [morningStart]. They may start after midnight too. */
fun inQuietHours(time: LocalTime, quietStart: LocalTime, morningStart: LocalTime): Boolean =
    if (quietStart <= morningStart) time >= quietStart && time < morningStart
    else time >= quietStart || time < morningStart
