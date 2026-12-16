package com.example.daytrack.work

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class MidnightRolloverTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int = 0, s: Int = 0) =
        ZonedDateTime.of(LocalDate.of(2026, 12, day), LocalTime.of(h, m, s), zone)

    @Test
    fun duringTheDayTheNextRolloverIsTonightJustAfterMidnight() {
        assertEquals(Duration.ofHours(12).plusMinutes(5), delayUntilRollover(at(15, 12)))
    }

    @Test
    fun justBeforeTheRolloverTheDelayIsShort() {
        assertEquals(Duration.ofMinutes(1), delayUntilRollover(at(16, 0, 4)))
    }

    @Test
    fun atExactlyTheRolloverTimeTheNextOneIsTomorrow() {
        assertEquals(Duration.ofHours(24), delayUntilRollover(at(16, 0, 5)))
    }

    @Test
    fun justAfterTheRolloverTheNextOneIsTomorrow() {
        assertEquals(Duration.ofHours(24).minusSeconds(1), delayUntilRollover(at(16, 0, 5, 1)))
    }

    @Test
    fun theRolloverRunsAtFiveMinutesPastMidnight() {
        assertEquals(LocalTime.of(0, 5), ROLLOVER_TIME)
    }
}
