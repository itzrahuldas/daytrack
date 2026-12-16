package com.example.daytrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class ScheduleTest {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    @Test
    fun theDefaultScheduleHasFiveCheckpoints() {
        val s = Schedule()
        assertEquals(t(9), s.morningStart)
        assertEquals(5, s.morningIntervalMinutes)
        assertEquals(t(10, 30), s.morningCutoff)
        assertEquals(
            listOf(CheckInSlot(t(12, 30), "Before lunch"), CheckInSlot(t(15), "After lunch"), CheckInSlot(t(19), "Evening snacks")),
            s.slots,
        )
        assertEquals(t(22), s.reviewTime)
    }

    @Test
    fun slotsAreSortedAndOnePerTime() {
        val s = Schedule(slots = listOf(CheckInSlot(t(19), "b"), CheckInSlot(t(8), "a"), CheckInSlot(t(19), "dup")))
        assertEquals(listOf(CheckInSlot(t(8), "a"), CheckInSlot(t(19), "b")), s.normalizedSlots())
    }

    @Test
    fun labelsAreCleanedToOneShortLine() {
        assertEquals("a b c", cleanLabel("  a|b\nc  "))
        assertEquals(MAX_LABEL_LENGTH, cleanLabel("x".repeat(100)).length)
        assertEquals("", cleanLabel("  \n "))
    }

    @Test
    fun slotsSurviveStorage() {
        val slots = listOf(CheckInSlot(t(12, 30), "Before lunch"), CheckInSlot(t(15), ""), CheckInSlot(t(19), "Evening snacks"))
        assertEquals(slots, decodeSlots(encodeSlots(slots)))
    }

    @Test
    fun anEmptyListIsStoredAsNothingAndComesBackEmpty() {
        assertEquals("", encodeSlots(emptyList()))
        assertTrue(decodeSlots("").isEmpty())
    }

    @Test
    fun brokenLinesAreSkippedWhenReading() {
        assertEquals(listOf(CheckInSlot(t(9), "ok")), decodeSlots("nonsense|x\n09:00|ok\n25:99|late"))
    }

    @Test
    fun aLabelWithTheSeparatorCannotBreakStorage() {
        val stored = encodeSlots(listOf(CheckInSlot(t(9), "a|b")))
        assertEquals(listOf(CheckInSlot(t(9), "a b")), decodeSlots(stored))
    }
}
