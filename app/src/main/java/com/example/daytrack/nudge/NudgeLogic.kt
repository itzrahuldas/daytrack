package com.example.daytrack.nudge

import com.example.daytrack.data.NudgeFrequency
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.widget.durationWords
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.random.Random

/*
 * Phase 17: Buddy's random nudges. Pure functions: no Android, no database, no clock.
 */

/** At most this many nudges a day. */
const val MAX_NUDGES_PER_DAY = 6

/** A nudge never lands within this many minutes of a checkpoint alarm. */
const val CHECKPOINT_GAP_MINUTES = 20

/** After this many nudges in a row dismissed without opening the app, the rest of the day gets half as many. */
const val BACKOFF_AFTER_DISMISSED = 3

/** The alarm window: Android may deliver the nudge any time within this many minutes of the planned moment. */
const val NUDGE_WINDOW_MINUTES = 10

/**
 * One day on which nudges may be planned. Nudges fall between [start] (when the morning plan is out of the way) and [end]
 * (the review time), never in quiet hours (from the quiet start until [quietEnd], the morning alarm), and never within
 * [CHECKPOINT_GAP_MINUTES] of a time in [checkpoints].
 */
data class NudgeDay(
    val date: LocalDate,
    val start: LocalTime,
    val end: LocalTime,
    val quietEnd: LocalTime,
    val checkpoints: List<LocalTime>,
)

/** True when a nudge may land at [time] on [day]. */
fun nudgeAllowed(time: ZonedDateTime, day: NudgeDay, quietStart: LocalTime): Boolean {
    val t = time.toLocalTime()
    if (t < day.start || t > day.end) return false
    val quiet = if (quietStart <= day.quietEnd) t >= quietStart && t < day.quietEnd else t >= quietStart || t < day.quietEnd
    if (quiet) return false
    return day.checkpoints.none { abs(java.time.Duration.between(day.date.atTime(it), time.toLocalDateTime()).toMinutes()) < CHECKPOINT_GAP_MINUTES }
}

/**
 * The next nudge moment, or null when there is none (frequency Off, or no allowed minute in [days]).
 *
 * [days] are today and the next days that may have nudges (no holiday, no skipped day), in order. The gap to the next nudge
 * is a random number of minutes from the frequency's range (twice as long when [backedOff]); if that minute is not allowed
 * the next allowed minute after it is used. Today is left out once [sentToday] reaches [MAX_NUDGES_PER_DAY].
 */
fun nextNudge(
    now: ZonedDateTime,
    days: List<NudgeDay>,
    frequency: NudgeFrequency,
    sentToday: Int,
    backedOff: Boolean,
    quietStart: LocalTime,
    random: Random,
): ZonedDateTime? {
    if (frequency == NudgeFrequency.OFF) return null
    val factor = if (backedOff) 2 else 1
    for (day in days) {
        val isToday = day.date == now.toLocalDate()
        if (isToday && sentToday >= MAX_NUDGES_PER_DAY) continue
        val start = day.date.atTime(day.start).atZone(now.zone)
        val end = day.date.atTime(day.end).atZone(now.zone)
        val base = if (isToday && now.isAfter(start)) now else start
        val gap = random.nextInt(frequency.minMinutes * factor, frequency.maxMinutes * factor + 1)
        var t = base.plusMinutes(gap.toLong()).withSecond(0).withNano(0)
        while (!t.isAfter(end)) {
            if (nudgeAllowed(t, day, quietStart)) return t
            t = t.plusMinutes(1)
        }
    }
    return null
}

/** What the words of a nudge depend on. */
data class NudgeFacts(
    val mood: BuddyMood,
    val done: Int,
    val total: Int,
    /** The overdue checkpoint, if any, and how long it is overdue. */
    val overdueTitle: String?,
    val overdueMinutes: Int,
    /** The next checkpoint and how many minutes until it. */
    val nextTitle: String?,
    val nextInMinutes: Int?,
    val streak: Int,
    val diamonds: Int,
)

data class NudgeText(val title: String, val body: String)

/** A checkpoint is "close" when it is this many minutes away or less. */
const val CLOSE_MINUTES = 30

/** Overdue longer than this gets the firmer words. */
const val FIRM_AFTER_MINUTES = 30

/**
 * The words follow the moment: a firmer push with the late time when overdue, a gentle one when a checkpoint is close,
 * streak or diamond news now and then ([variant] even), praise when things go well, otherwise a friendly check-in.
 */
fun nudgeText(facts: NudgeFacts, variant: Int): NudgeText {
    val progress = "${facts.done} of ${facts.total} done."
    if (facts.overdueTitle != null) {
        val late = durationWords(facts.overdueMinutes)
        return if (facts.overdueMinutes > FIRM_AFTER_MINUTES) {
            NudgeText("${facts.overdueTitle} is $late late", "Buddy is getting angry. Take the photo now and he will calm down.")
        } else {
            NudgeText("${facts.overdueTitle} is $late late", "A quick photo fixes it.")
        }
    }
    if (facts.nextTitle != null && facts.nextInMinutes != null && facts.nextInMinutes <= CLOSE_MINUTES) {
        return NudgeText("${facts.nextTitle} is coming up", "In ${durationWords(facts.nextInMinutes)}. Get your diary page ready.")
    }
    if (variant % 2 == 0 && (facts.streak >= 3 || facts.diamonds > 0)) {
        val streak = if (facts.streak >= 3) "${facts.streak}-day streak." else ""
        val diamonds = when (facts.diamonds) { 0 -> ""; 1 -> "1 diamond in hand."; else -> "${facts.diamonds} diamonds in hand." }
        return NudgeText("Keep it going", listOf(streak, diamonds, progress).filter { it.isNotEmpty() }.joinToString(" "))
    }
    if (facts.mood == BuddyMood.PROUD || facts.mood == BuddyMood.HAPPY) {
        return NudgeText("You're doing great", progress)
    }
    return NudgeText("Quick check-in from Buddy", "$progress One photo at a time.")
}
