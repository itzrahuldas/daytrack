package com.example.daytrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The check-in reminder chain with the default 15 minute snooze and 3 snoozes unless a test says otherwise. */
class ReminderTimingTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val slot = at(13, 0)

    private fun at(h: Int, m: Int = 0, s: Int = 0): ZonedDateTime =
        ZonedDateTime.of(date, LocalTime.of(h, m, s), zone)

    private fun next(now: ZonedDateTime, snooze: Int = 15, max: Int = 3) = nextReminderEvent(now, slot, snooze, max)

    @Test
    fun missedMomentIsSlotPlusMaxSnoozesPlusOneTimesSnooze() {
        assertEquals(at(14, 0), missedMoment(slot, 15, 3))
        assertEquals(at(13, 30), missedMoment(slot, 10, 2))
        assertEquals(at(13, 15), missedMoment(slot, 15, 0))
    }

    @Test
    fun beforeTheSlotTheFirstSnoozeIsOneSnoozeAfterTheSlot() {
        val e = checkNotNull(next(at(12, 0)))
        assertEquals(1, e.number)
        assertEquals(at(13, 15), e.at)
        assertFalse(e.isMissed)
    }

    @Test
    fun atTheSlotItselfTheFirstSnoozeIsNext() {
        assertEquals(at(13, 15), next(at(13, 0))!!.at)
    }

    @Test
    fun eachSnoozeFollowsTheOneBefore() {
        assertEquals(1 to at(13, 15), next(at(13, 0, 1))!!.let { it.number to it.at })
        assertEquals(2 to at(13, 30), next(at(13, 16))!!.let { it.number to it.at })
        assertEquals(3 to at(13, 45), next(at(13, 31))!!.let { it.number to it.at })
    }

    @Test
    fun anAlarmThatFiresExactlyOnTimeMovesOnToTheNextStep() {
        // "Strictly after now" is what stops an alarm from scheduling itself again.
        assertEquals(2, next(at(13, 15))!!.number)
        assertEquals(3, next(at(13, 30))!!.number)
    }

    @Test
    fun afterTheLastSnoozeTheMissedMomentIsNext() {
        val e = checkNotNull(next(at(13, 46)))
        assertEquals(4, e.number)
        assertEquals(at(14, 0), e.at)
        assertTrue(e.isMissed)
    }

    @Test
    fun noEventsRemainOnceTheMissedMomentHasPassed() {
        assertNull(next(at(14, 0)))
        assertNull(next(at(14, 0, 1)))
        assertNull(next(at(20, 0)))
    }

    @Test
    fun anIgnoredCheckInGetsExactlyThreeMoreRemindersThenMissed() {
        var now = slot
        val reminders = mutableListOf<ReminderEvent>()
        while (true) {
            val e = next(now) ?: break
            reminders += e
            now = e.at // the alarm fires on time, then the next one is planned
        }
        assertEquals(3, reminders.count { !it.isMissed })
        assertEquals(1, reminders.count { it.isMissed })
        assertTrue(reminders.last().isMissed)
        assertEquals(listOf(at(13, 15), at(13, 30), at(13, 45), at(14, 0)), reminders.map { it.at })
    }

    @Test
    fun withZeroSnoozesTheSlotIsMissedAfterOneSnoozeLength() {
        val e = checkNotNull(next(at(13, 0), max = 0))
        assertTrue(e.isMissed)
        assertEquals(at(13, 15), e.at)
        assertNull(next(at(13, 15), max = 0))
    }

    @Test
    fun otherSnoozeLengthsWork() {
        assertEquals(at(13, 5), next(at(13, 0), snooze = 5, max = 2)!!.at)
        assertEquals(at(13, 15), missedMoment(slot, 5, 2))
        assertTrue(next(at(13, 11), snooze = 5, max = 2)!!.isMissed)
    }

    @Test
    fun aSnoozeLengthBelowOneMinuteIsTreatedAsOne() {
        assertEquals(at(13, 1), next(at(13, 0), snooze = 0, max = 1)!!.at)
    }

    @Test
    fun aPhoneThatWasOffSkipsStepsThatAreAlreadyInThePast() {
        // Back on at 13:40: snoozes 1 and 2 are gone, so the next real step is snooze 3.
        assertEquals(3, next(at(13, 40))!!.number)
    }
}
