package com.example.daytrack.data

import com.example.daytrack.wakeTime
import com.example.daytrack.morningIntervalMinutes
import com.example.daytrack.morningCutoff
import com.example.daytrack.reviewTime
import com.example.daytrack.checkInSlots
import com.example.daytrack.legacySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class CheckInBuilderTest {
    private val date = LocalDate.of(2026, 12, 15)

    private fun slot(h: Int, m: Int = 0, label: String = "") = CheckInSlot(LocalTime.of(h, m), label)

    @Test
    fun buildsOnePendingCheckInPerSlot() {
        val result = buildCheckIns(date, legacySettings().schedule.normalizedSlots())
        assertEquals(listOf(10, 13, 16, 19), result.map { it.slotTime.hour })
        assertTrue(result.all { it.date == date && it.status == Status.PENDING && it.snoozeCount == 0 })
        assertTrue(result.all { it.photoPath == null && it.doneAt == null })
        assertTrue(result.all { it.photoSource == null && it.photoCapturedAt == null })
    }

    @Test
    fun sortsSlotsAndRemovesDuplicateTimes() {
        val result = buildCheckIns(date, listOf(slot(16), slot(9, 30), slot(16, label = "again")))
        assertEquals(listOf(LocalTime.of(9, 30), LocalTime.of(16, 0)), result.map { it.slotTime })
        assertEquals("", result[1].label) // the first slot at a time wins
    }

    @Test
    fun eachRowCarriesItsSlotsName() {
        val result = buildCheckIns(date, listOf(slot(12, 30, "Before lunch"), slot(19, 0, "  Evening snacks ")))
        assertEquals(listOf("Before lunch", "Evening snacks"), result.map { it.label })
    }

    @Test
    fun noSlotsMeansNoCheckIns() {
        assertTrue(buildCheckIns(date, emptyList()).isEmpty())
    }

    @Test
    fun anyNumberOfSlotsWorks() {
        assertEquals(1, buildCheckIns(date, listOf(slot(12))).size)
        assertEquals(7, buildCheckIns(date, (8..14).map { slot(it) }).size)
    }

    @Test
    fun defaultSettingsMatchTheBrief() {
        val s = Settings()
        assertEquals(LocalTime.of(9, 0), s.wakeTime)
        assertEquals(5, s.morningIntervalMinutes)
        assertEquals(LocalTime.of(10, 30), s.morningCutoff)
        assertEquals(2, s.ringMinutes)
        assertEquals(listOf(LocalTime.of(12, 30), LocalTime.of(15, 0), LocalTime.of(19, 0)), s.checkInSlots)
        assertEquals(listOf("Before lunch", "After lunch", "Evening snacks"), s.schedule.slots.map { it.label })
        assertEquals(15, s.snoozeMinutes)
        assertEquals(3, s.maxSnoozes)
        assertEquals(LocalTime.of(22, 0), s.reviewTime)
        assertEquals(null, s.skipTodayDate)
        assertEquals(false, s.setupDone)
    }

    @Test
    fun skipTodayOnlyAppliesOnItsOwnDate() {
        val s = Settings(skipTodayDate = date)
        assertTrue(s.isSkipToday(date))
        assertTrue(!s.isSkipToday(date.plusDays(1)))
    }

    @Test
    fun aCheckInIsNamedByItsLabelOrItsTime() {
        val named = CheckIn(date = date, slotTime = LocalTime.of(12, 30), label = "Before lunch")
        val plain = CheckIn(date = date, slotTime = LocalTime.of(12, 30))
        assertEquals("Before lunch", named.displayName())
        assertEquals("Before lunch (12:30)", named.title())
        assertEquals("12:30", plain.displayName())
        assertEquals("Check-in 12:30", plain.title())
    }
}
