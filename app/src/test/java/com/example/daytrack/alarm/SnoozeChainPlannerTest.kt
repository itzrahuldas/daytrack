package com.example.daytrack.alarm

import com.example.daytrack.checkInSlots
import com.example.daytrack.legacySettings
import com.example.daytrack.withSlots
import com.example.daytrack.withMorning
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.CheckInSlot
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.buildCheckIns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The snooze chain inside planAlarms: which alarm exists for a slot that has already started. */
class SnoozeChainPlannerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val settings = legacySettings() // 10:00 13:00 16:00 19:00, snooze 15, max 3

    // The 13:00 slot is the second one, so its request codes are 201 (first) and 301 (snooze chain).
    private val thirteen = LocalTime.of(13, 0)

    private fun at(h: Int, m: Int = 0, s: Int = 0, d: LocalDate = date): ZonedDateTime =
        ZonedDateTime.of(d, LocalTime.of(h, m, s), zone)

    private fun state(slots: List<LocalTime> = settings.checkInSlots, edit: (CheckIn) -> CheckIn = { it }) =
        DayState(Day(date), buildCheckIns(date, slots.map { CheckInSlot(it) }).map(edit), review = null)

    private fun List<PlannedAlarm>.chain(index: Int = 1) = firstOrNull { it.requestCode == RequestCodes.snooze(index) }

    @Test
    fun beforeTheSlotThereIsNoSnoozeAlarm() {
        assertNull(planAlarms(at(12, 59), settings, state()).chain())
    }

    @Test
    fun justAfterTheSlotTheFirstSnoozeIsPlanned() {
        val c = checkNotNull(planAlarms(at(13, 0, 5), settings, state()).chain())
        assertEquals(AlarmType.CHECK_IN_SNOOZE, c.type)
        assertEquals("13:00#1", c.key)
        assertEquals(at(13, 15), c.triggerAt.atZone(zone))
        assertEquals(301, c.requestCode)
    }

    @Test
    fun theChainMovesOneStepAtATime() {
        assertEquals("13:00#2", planAlarms(at(13, 15), settings, state()).chain()!!.key)
        assertEquals("13:00#3", planAlarms(at(13, 30), settings, state()).chain()!!.key)
    }

    @Test
    fun afterTheLastSnoozeTheMissedAlarmIsPlanned() {
        val c = checkNotNull(planAlarms(at(13, 45), settings, state()).chain())
        assertEquals(AlarmType.CHECK_IN_MISSED, c.type)
        assertEquals("13:00", c.key)
        assertEquals(at(14, 0), c.triggerAt.atZone(zone))
    }

    @Test
    fun onceTheMissedMomentHasPassedThereIsNoChain() {
        assertNull(planAlarms(at(14, 0), settings, state()).chain())
        assertNull(planAlarms(at(15, 30), settings, state()).chain())
    }

    @Test
    fun theFirstReminderOfAStartedSlotMovesToTomorrow() {
        val p = planAlarms(at(13, 20), settings, state())
        assertEquals(at(13, 0, d = date.plusDays(1)), p.first { it.requestCode == RequestCodes.checkIn(1) }.triggerAt.atZone(zone))
    }

    @Test
    fun aDoneSlotHasNoChain() {
        val s = state { if (it.slotTime == thirteen) it.copy(status = Status.DONE) else it }
        assertNull(planAlarms(at(13, 20), settings, s).chain())
    }

    @Test
    fun aSkippedSlotHasNoChain() {
        val s = state { if (it.slotTime == thirteen) it.copy(status = Status.SKIPPED) else it }
        assertNull(planAlarms(at(13, 20), settings, s).chain())
    }

    @Test
    fun aMissedSlotHasNoChain() {
        val s = state { if (it.slotTime == thirteen) it.copy(status = Status.MISSED) else it }
        assertNull(planAlarms(at(13, 20), settings, s).chain())
    }

    @Test
    fun skipTodayRemovesTheChain() {
        val skipping = settings.copy(skipTodayDate = date)
        assertNull(planAlarms(at(13, 20), skipping, state()).chain())
    }

    @Test
    fun eachStartedSlotHasItsOwnChain() {
        // At 16:05 the 10:00, 13:00 and 16:00 slots are all started; only 16:00 is still inside its window.
        val p = planAlarms(at(16, 5), settings, state())
        assertNull(p.chain(0))
        assertNull(p.chain(1))
        assertEquals("16:00#1", p.chain(2)!!.key)
        assertEquals(302, p.chain(2)!!.requestCode)
    }

    @Test
    fun aChainNeverRunsPastMidnight() {
        val late = settings.withSlots(listOf(LocalTime.of(23, 50)))
        val p = planAlarms(at(23, 55), late, state(slots = late.checkInSlots))
        // Snooze 1 would be at 00:05 tomorrow, which could be mistaken for tomorrow's 23:50 slot.
        assertNull(p.chain(0))
    }

    @Test
    fun aChainThatEndsBeforeMidnightIsPlanned() {
        val late = settings.withSlots(listOf(LocalTime.of(23, 0)))
        val c = planAlarms(at(23, 5), late, state(slots = late.checkInSlots)).chain(0)
        assertEquals("23:00#1", c!!.key)
    }

    @Test
    fun chainAlarmsAlwaysFireInTheFuture() {
        for (minute in 0 until 24 * 60 step 7) {
            val now = at(0).plusMinutes(minute.toLong())
            planAlarms(now, settings, state()).forEach {
                assertTrue("${it.type} ${it.key} at $now", it.triggerAt.isAfter(now.toInstant()))
            }
        }
    }

    @Test
    fun theFirstReminderSnoozesAndMissedMomentShareOneNotification() {
        val ids = listOf(
            RequestCodes.notificationId(AlarmType.CHECK_IN, "13:00"),
            RequestCodes.notificationId(AlarmType.CHECK_IN_SNOOZE, "13:00#2"),
            RequestCodes.notificationId(AlarmType.CHECK_IN_MISSED, "13:00"),
        )
        assertEquals(1, ids.toSet().size)
        assertEquals(1000 + 13 * 60, ids.first())
    }

    @Test
    fun snoozeRequestCodesDoNotCollideWithOtherCodes() {
        val codes = (0 until RequestCodes.MAX_SLOTS).flatMap { listOf(RequestCodes.checkIn(it), RequestCodes.snooze(it)) } +
            listOf(RequestCodes.MORNING, 101, RequestCodes.REVIEW, RequestCodes.TEST_MORNING, RequestCodes.TEST_CHECK_IN, RequestCodes.TEST_REVIEW)
        assertEquals(codes.size, codes.toSet().size)
    }
}
