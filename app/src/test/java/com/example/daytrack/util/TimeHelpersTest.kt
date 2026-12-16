package com.example.daytrack.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class TimeHelpersTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")

    private fun at(text: String, zone: ZoneId = kolkata): ZonedDateTime = LocalDateTime.parse(text).atZone(zone)

    @Test
    fun midMorningIsHoursFromMidnight() {
        assertEquals(Duration.ofHours(14).plusMinutes(30), durationUntilNextDay(at("2026-12-15T09:30:00")))
    }

    @Test
    fun justAfterMidnightIsAlmostAFullDay() {
        assertEquals(Duration.ofHours(24).minusSeconds(1), durationUntilNextDay(at("2026-12-15T00:00:01")))
    }

    @Test
    fun exactlyAtMidnightIsAFullDayNotZero() {
        // Otherwise the date ticker would spin: at 00:00:00 "the next midnight" is tomorrow's.
        assertEquals(Duration.ofHours(24), durationUntilNextDay(at("2026-12-15T00:00:00")))
    }

    @Test
    fun lastSecondOfTheDayIsOneSecond() {
        assertEquals(Duration.ofSeconds(1), durationUntilNextDay(at("2026-12-15T23:59:59")))
    }

    @Test
    fun followsTheZoneOfNow() {
        // 23:00 in London is 04:30 the next day in Kolkata: different distance to the local midnight.
        val london = ZoneId.of("Europe/London")
        assertEquals(Duration.ofHours(1), durationUntilNextDay(at("2026-12-15T23:00:00", london)))
        assertTrue(durationUntilNextDay(at("2026-12-16T04:30:00")) > Duration.ofHours(19))
    }

    @Test
    fun aDaylightSavingDayIsTwentyThreeHoursLong() {
        val newYork = ZoneId.of("America/New_York")
        // 2026-03-08: clocks jump from 02:00 to 03:00, so 00:00 -> next midnight is 23 hours.
        assertEquals(Duration.ofHours(23), durationUntilNextDay(at("2026-03-08T00:00:00", newYork)))
    }
}
