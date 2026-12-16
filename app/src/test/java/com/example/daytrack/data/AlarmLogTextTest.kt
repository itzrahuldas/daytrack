package com.example.daytrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AlarmLogTextTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val header = listOf("DayTrack alarm log")

    private fun at(time: String): Instant = Instant.parse("2026-12-15T${time}Z") // UTC; Kolkata is +05:30

    @Test
    fun rowsAreListedOldestFirstUnderTheHeader() {
        val newest = AlarmLog(id = 2, type = "RESCHEDULE", key = "second", scheduledFor = at("08:00:00"), firedAt = at("08:00:00"), note = "2 alarms")
        val oldest = AlarmLog(id = 1, type = "RESCHEDULE", key = "first", scheduledFor = at("07:00:00"), firedAt = at("07:00:00"), note = "1 alarm")
        val lines = formatAlarmLog(listOf(newest, oldest), zone, header).lines()
        assertEquals("DayTrack alarm log", lines[0])
        assertEquals("Rows: 2 (oldest first)", lines[1])
        assertEquals("2026-12-15 12:30:00 | RESCHEDULE first | 1 alarm", lines[3])
        assertEquals("2026-12-15 13:30:00 | RESCHEDULE second | 2 alarms", lines[4])
    }

    @Test
    fun anAlarmThatFiredShowsHowLateItWas() {
        val row = AlarmLog(type = "CHECK_IN", key = "13:00", scheduledFor = at("07:30:00"), firedAt = at("07:30:07"), note = "notified")
        val text = formatAlarmLog(listOf(row), zone, header)
        assertTrue(text, "CHECK_IN 13:00 | set for 2026-12-15 13:00:00 | fired 2026-12-15 13:00:07 (late 7s) | notified" in text)
    }

    @Test
    fun anAlarmOnTheSecondIsOnTime() {
        val row = AlarmLog(type = "REVIEW", key = "review", scheduledFor = at("16:30:00"), firedAt = at("16:30:01"))
        assertTrue("(on time)" in formatAlarmLog(listOf(row), zone, header))
    }

    @Test
    fun anAlarmThatNeverFiredSaysSo() {
        val row = AlarmLog(type = "MORNING", key = "07:00", scheduledFor = at("01:30:00"), note = "scheduled")
        val text = formatAlarmLog(listOf(row), zone, header)
        assertTrue(text, "MORNING 07:00 | set for 2026-12-15 07:00:00 | NOT FIRED | scheduled" in text)
    }

    @Test
    fun anErrorRowReadsLikeAnEvent() {
        val row = AlarmLog(type = "ERROR", key = "boot", scheduledFor = at("02:00:00"), firedAt = at("02:00:00"), note = "re-plan failed")
        assertTrue("2026-12-15 07:30:00 | ERROR boot | re-plan failed" in formatAlarmLog(listOf(row), zone, header))
    }

    @Test
    fun anEmptyLogStillHasTheHeader() {
        val text = formatAlarmLog(emptyList(), zone, header)
        assertTrue("Rows: 0" in text)
    }
}
