package com.example.daytrack.util

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A [Clock] that always follows the phone's *current* time zone.
 * [Clock.systemDefaultZone] freezes the zone at creation, which would go stale after a time-zone change.
 */
class DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = system(zone)
    override fun instant(): Instant = Instant.now()
}

/** Today's date according to this clock. */
fun Clock.today(): LocalDate = LocalDate.now(this)

private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** Formats as 24-hour "HH:mm", e.g. "07:00". */
fun LocalTime.toHHmm(): String = format(HHMM)

/** How long from [now] until the next local midnight (the start of the next date in [now]'s zone). Always positive. */
fun durationUntilNextDay(now: ZonedDateTime): Duration =
    Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone))
