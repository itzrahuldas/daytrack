package com.example.daytrack.widget

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Holiday
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.focus.LockState
import com.example.daytrack.focus.lockState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WidgetHolidayTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val holiday = Settings(holiday = Holiday(date.minusDays(1), LocalDate.of(2026, 12, 24)))
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)
    private val state = DayState(
        Day(date, planStatus = Status.HOLIDAY),
        listOf(CheckIn(1, date, LocalTime.of(12, 30), status = Status.HOLIDAY)),
        review = null,
    )

    @Test
    fun theWidgetSaysHolidayUntilTheLastDay() {
        val m = buildWidgetModel(at(13), state, holiday, streak = 4)
        assertEquals("Holiday until Thu 24 Dec", m.headline)
        assertEquals(WidgetTarget.Today, m.target)
        assertTrue(m.holiday)
        assertEquals(4, m.streak)
    }

    @Test
    fun theFocusLockStaysOffOnAHoliday() {
        // Even a PENDING row on a holiday date (not yet converted) must not lock anything.
        val pending = state.copy(day = Day(date), checkIns = listOf(CheckIn(1, date, LocalTime.of(12, 30))))
        assertEquals(LockState.Inactive, lockState(at(13), pending, holiday))
        assertEquals(LockState.Inactive, lockState(at(13), state, holiday))
    }

    @Test
    fun withoutAHolidayThePendingRowLocks() {
        val pending = DayState(Day(date, planStatus = Status.DONE), listOf(CheckIn(1, date, LocalTime.of(12, 30))), null)
        assertFalse(lockState(at(13), pending, Settings()) == LockState.Inactive)
    }

    @Test
    fun theWidgetIsNormalAgainWhenTheHolidayIsOver() {
        val over = Settings(holiday = Holiday(date.minusDays(5), date.minusDays(1)))
        val pending = DayState(Day(date, planStatus = Status.DONE), listOf(CheckIn(1, date, LocalTime.of(12, 30))), null)
        assertFalse(buildWidgetModel(at(13), pending, over, 0).holiday)
    }
}
