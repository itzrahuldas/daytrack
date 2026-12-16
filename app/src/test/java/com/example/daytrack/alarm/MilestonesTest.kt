package com.example.daytrack.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class MilestonesTest {
    private val today = LocalDate.of(2026, 12, 16)

    @Test
    fun onlySevenThirtyAndOneHundredAreMilestones() {
        assertEquals(7, milestoneDue(7, emptySet(), today))
        assertEquals(30, milestoneDue(30, emptySet(), today))
        assertEquals(100, milestoneDue(100, emptySet(), today))
        for (n in listOf(0, 1, 6, 8, 29, 31, 99, 101)) assertNull(milestoneDue(n, emptySet(), today))
    }

    @Test
    fun aCelebratedMilestoneWaitsTwoWeeks() {
        assertNull(milestoneDue(7, setOf("7@2026-12-10"), today))
        assertEquals(7, milestoneDue(7, setOf("7@2026-12-01"), today))
        assertEquals(7, milestoneDue(7, setOf("30@2026-12-10"), today))
        assertEquals(7, milestoneDue(7, setOf("garbage"), today))
    }

    @Test
    fun everyMilestoneHasWords() {
        for (m in STREAK_MILESTONES) assertEquals(true, milestoneText(m).first.startsWith("$m days"))
    }
}
