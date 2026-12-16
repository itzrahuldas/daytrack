package com.example.daytrack.alarm

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The streak lengths that Buddy celebrates (Phase 17). */
val STREAK_MILESTONES = listOf(7, 30, 100)

/** The same milestone is not celebrated again within this many days (a streak kept alive by a diamond stays at its length). */
const val MILESTONE_REPEAT_DAYS = 14

/**
 * The milestone to celebrate for a streak of [streak] days, or null. It must be exactly 7, 30 or 100, and not already
 * celebrated within [MILESTONE_REPEAT_DAYS]. [celebrated] holds entries like "7@2026-12-10".
 */
fun milestoneDue(streak: Int, celebrated: Set<String>, today: LocalDate): Int? {
    if (streak !in STREAK_MILESTONES) return null
    val recent = celebrated.any { entry ->
        val m = entry.substringBefore('@').toIntOrNull()
        val on = runCatching { LocalDate.parse(entry.substringAfter('@')) }.getOrNull()
        m == streak && on != null && ChronoUnit.DAYS.between(on, today) < MILESTONE_REPEAT_DAYS
    }
    return if (recent) null else streak
}

/** The text of a milestone celebration. */
fun milestoneText(days: Int): Pair<String, String> = when (days) {
    7 -> "7 days in a row!" to "A whole week of diary photos. Buddy is so proud."
    30 -> "30 days in a row!" to "A full month. That is a real habit now."
    else -> "100 days in a row!" to "One hundred days. Buddy has no words, only sparkles."
}
