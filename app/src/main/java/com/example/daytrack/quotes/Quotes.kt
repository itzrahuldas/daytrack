package com.example.daytrack.quotes

import com.example.daytrack.ui.components.BuddyMood
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/*
 * Phase 17 quotes. Pure functions: no Android, no database, no clock. The quotes themselves are in assets/quotes.json;
 * every quote there has a source you can name, or is a proverb, or is one of Buddy's own lines (author "Buddy").
 */

/** A quote never repeats within this many days (when the pool is big enough). */
const val NO_REPEAT_DAYS = 30

/** One quote. [tags] come from: great, steady, slipping, late, comeback, morning, evening, streak. */
data class Quote(val text: String, val author: String, val source: String, val tags: List<String>) {
    /** The key kept in the quote history. */
    val key: String get() = "$author: $text"

    val isBuddy: Boolean get() = author == "Buddy"

    /** "Seneca, Letters to Lucilius, 1" or just "Buddy". */
    val credit: String get() = when {
        isBuddy -> "Buddy"
        author == source -> author
        else -> "$author, $source"
    }
}

/**
 * The tags that fit this moment, best first. Overdue beats everything; a streak of 7 or more is mentioned first when all is
 * well; a low mood asks for a comeback; the time of day fills the rest.
 */
fun momentTags(mood: BuddyMood, overdue: Boolean, planPending: Boolean, hour: Int, streak: Int): List<String> {
    val timeTag = when {
        planPending && hour < 12 -> "morning"
        hour >= 17 -> "evening"
        hour < 12 -> "morning"
        else -> null
    }
    val tags = ArrayList<String>()
    when {
        overdue -> { tags += "late"; tags += "slipping"; tags += "comeback" }
        mood == BuddyMood.ANGRY || mood == BuddyMood.ANNOYED -> { tags += "slipping"; tags += "comeback" }
        else -> {
            if (streak >= 7) tags += "streak"
            if (mood == BuddyMood.PROUD || mood == BuddyMood.HAPPY) tags += "great"
            tags += "steady"
        }
    }
    timeTag?.let { tags += it }
    return tags.distinct()
}

/**
 * Picks a quote for [tags] (best first). It prefers one not shown in the last [NO_REPEAT_DAYS] days, trying each tag in order.
 * With [allowSourced] false only Buddy's own lines are used. If nothing fresh is left, the least recently shown fits
 * the tags best; null only when [all] has nothing that fits at all.
 */
fun pickQuote(
    all: List<Quote>,
    tags: List<String>,
    lastShown: Map<String, LocalDate>,
    today: LocalDate,
    random: Random,
    allowSourced: Boolean = true,
): Quote? {
    val pool = if (allowSourced) all else all.filter { it.isBuddy }
    fun fresh(q: Quote): Boolean {
        val last = lastShown[q.key] ?: return true
        return ChronoUnit.DAYS.between(last, today) >= NO_REPEAT_DAYS
    }
    for (tag in tags) {
        val fresh = pool.filter { tag in it.tags && fresh(it) }
        if (fresh.isNotEmpty()) return fresh.random(random)
    }
    val fitting = pool.filter { q -> tags.any { it in q.tags } }.ifEmpty { pool }
    if (fitting.isEmpty()) return null
    val oldest = fitting.minOf { lastShown[it.key] ?: LocalDate.MIN }
    return fitting.filter { (lastShown[it.key] ?: LocalDate.MIN) == oldest }.random(random)
}
