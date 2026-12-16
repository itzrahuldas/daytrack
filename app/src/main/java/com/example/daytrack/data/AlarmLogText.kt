package com.example.daytrack.data

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Pure function: turns AlarmLog rows into plain text that can be pasted into a message.
 */

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/** Rows of these types record something that happened at one moment, not an alarm that was set and may fire. */
private val EVENT_TYPES = setOf("RESCHEDULE", "ACTION", "ERROR", "TIME_SANITY")

/**
 * The log as text, oldest first, under the [header] lines. [rowsNewestFirst] is the order the database returns.
 *
 * An alarm row reads "MORNING 07:00 | set for ... | fired ... (late 2s) | note" (or "NOT FIRED"), so a missed or late
 * alarm is visible at a glance. A RESCHEDULE, ACTION or ERROR row reads "time | TYPE key | note".
 */
fun formatAlarmLog(rowsNewestFirst: List<AlarmLog>, zone: ZoneId, header: List<String>): String {
    fun Instant.stamp(): String = atZone(zone).format(STAMP)
    return buildString {
        header.forEach { appendLine(it) }
        appendLine("Rows: ${rowsNewestFirst.size} (oldest first)")
        appendLine()
        for (row in rowsNewestFirst.asReversed()) {
            if (row.type in EVENT_TYPES) {
                append(row.scheduledFor.stamp()).append(" | ").append(row.type).append(' ').append(row.key)
                row.note?.let { append(" | ").append(it) }
            } else {
                append(row.type).append(' ').append(row.key)
                append(" | set for ").append(row.scheduledFor.stamp())
                val fired = row.firedAt
                if (fired == null) {
                    append(" | NOT FIRED")
                } else {
                    val late = Duration.between(row.scheduledFor, fired).seconds
                    append(" | fired ").append(fired.stamp()).append(" (").append(lateness(late)).append(')')
                }
                row.note?.let { append(" | ").append(it) }
            }
            appendLine()
        }
    }
}

private fun lateness(seconds: Long): String = when {
    seconds in -1..1 -> "on time"
    seconds > 1 -> "late ${seconds}s"
    else -> "early ${-seconds}s"
}
