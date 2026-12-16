package com.example.daytrack.widget

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WidgetFocusLockTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 16)
    private val state = DayState(
        Day(date, planStatus = Status.DONE),
        listOf(CheckIn(id = 1, date = date, slotTime = LocalTime.of(12, 30), label = "Before lunch")),
        null,
    )

    private fun model(h: Int, m: Int, settings: Settings = Settings()) =
        buildWidgetModel(ZonedDateTime.of(date, LocalTime.of(h, m), zone), state, settings, streak = 0)

    @Test
    fun theLockIconShowsWhileACheckInIsOverdue() = assertTrue(model(12, 40).focusLocked)

    @Test
    fun noLockIconBeforeTheCheckIn() = assertFalse(model(12, 0).focusLocked)

    @Test
    fun noLockIconWithNoLockedApps() = assertFalse(model(12, 40, Settings(lockedApps = emptySet())).focusLocked)
}
