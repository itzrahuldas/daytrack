package com.example.daytrack.alarm

import com.example.daytrack.checkInSlots
import com.example.daytrack.legacySettings
import com.example.daytrack.withSlots
import com.example.daytrack.withMorning
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.CheckInSlot
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.buildCheckIns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmPlannerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val tomorrow = date.plusDays(1)
    private val settings = legacySettings() // 10:00 13:00 16:00 19:00, review 22:00

    private fun at(h: Int, m: Int = 0, s: Int = 0, d: LocalDate = date): ZonedDateTime =
        ZonedDateTime.of(d, LocalTime.of(h, m, s), zone)

    private fun state(
        slots: List<LocalTime> = settings.checkInSlots,
        edit: (CheckIn) -> CheckIn = { it },
        skipped: Boolean = false,
        review: Review? = null,
    ) = DayState(Day(date, daySkipped = skipped), buildCheckIns(date, slots.map { CheckInSlot(it) }).map(edit), review)

    private fun plan(now: ZonedDateTime, s: Settings = settings, st: DayState = state()) = planAlarms(now, s, st)

    private fun List<PlannedAlarm>.triggerOf(key: String): ZonedDateTime =
        first { it.key == key }.triggerAt.atZone(zone)

    private val review = Review(date, 4, "a", "b", "c", Instant.EPOCH)

    @Test
    fun beforeAllSlotsEverythingIsToday() {
        val p = plan(at(9))
        assertEquals(at(10), p.triggerOf("10:00"))
        assertEquals(at(13), p.triggerOf("13:00"))
        assertEquals(at(16), p.triggerOf("16:00"))
        assertEquals(at(19), p.triggerOf("19:00"))
        assertEquals(at(22), p.triggerOf("review"))
    }

    @Test
    fun passedSlotsMoveToTomorrowAndOthersStayToday() {
        val p = plan(at(14))
        assertEquals(at(10, d = tomorrow), p.triggerOf("10:00"))
        assertEquals(at(13, d = tomorrow), p.triggerOf("13:00"))
        assertEquals(at(16), p.triggerOf("16:00"))
        assertEquals(at(19), p.triggerOf("19:00"))
    }

    @Test
    fun afterTheReviewTimeEverythingIsTomorrow() {
        val p = plan(at(23))
        assertTrue(p.all { it.triggerAt.atZone(zone).toLocalDate() == tomorrow })
    }

    @Test
    fun exactlyAtTheSlotTimeSchedulesTomorrowNotTheSameInstant() {
        val p = plan(at(13))
        assertEquals(at(13, d = tomorrow), p.triggerOf("13:00"))
        assertEquals(at(16), p.triggerOf("16:00"))
    }

    @Test
    fun oneMillisecondBeforeTheSlotStillFiresToday() {
        val now = at(13).minusNanos(1_000_000)
        assertEquals(at(13), plan(now).triggerOf("13:00"))
    }

    @Test
    fun finishedSlotsGoToTomorrowEvenIfTheirTimeIsAhead() {
        for (status in listOf(Status.DONE, Status.SKIPPED, Status.MISSED)) {
            val st = state(edit = { if (it.slotTime == LocalTime.of(16, 0)) it.copy(status = status) else it })
            val p = plan(at(9), st = st)
            assertEquals("16:00 $status", at(16, d = tomorrow), p.triggerOf("16:00"))
            assertEquals("19:00 stays today", at(19), p.triggerOf("19:00"))
        }
    }

    @Test
    fun savedReviewMovesTheReviewToTomorrow() {
        val p = plan(at(9), st = state(review = review))
        assertEquals(at(22, d = tomorrow), p.triggerOf("review"))
        assertEquals(at(10), p.triggerOf("10:00"))
    }

    @Test
    fun skipTodayInSettingsMovesEverythingToTomorrow() {
        val p = plan(at(9), s = settings.copy(skipTodayDate = date))
        assertTrue(p.all { it.triggerAt.atZone(zone).toLocalDate() == tomorrow })
    }

    @Test
    fun skipTodayOnTheDayRowMovesEverythingToTomorrow() {
        val p = plan(at(9), st = state(skipped = true))
        assertTrue(p.all { it.triggerAt.atZone(zone).toLocalDate() == tomorrow })
    }

    @Test
    fun skipTodaySetForYesterdayDoesNotApplyToday() {
        val p = plan(at(9), s = settings.copy(skipTodayDate = date.minusDays(1)))
        assertEquals(at(10), p.triggerOf("10:00"))
    }

    @Test
    fun justAfterMidnightPlansTheWholeNewDay() {
        val p = plan(at(0, 5))
        assertEquals(at(10), p.triggerOf("10:00"))
        assertEquals(at(22), p.triggerOf("review"))
    }

    @Test
    fun slotIndexGivesTheRequestCodeAndSlotsAreSorted() {
        val slots = listOf(LocalTime.of(16, 0), LocalTime.of(8, 30), LocalTime.of(16, 0), LocalTime.of(12, 0))
        val p = plan(at(7), s = settings.withSlots(slots), st = state(slots = slots))
        val checkIns = p.filter { it.type == AlarmType.CHECK_IN }
        assertEquals(listOf("08:30", "12:00", "16:00"), checkIns.map { it.key })
        assertEquals(listOf(200, 201, 202), checkIns.map { it.requestCode })
        assertEquals(RequestCodes.REVIEW, p.first { it.type == AlarmType.REVIEW }.requestCode)
    }

    @Test
    fun noSlotsMeansNoCheckInAlarms() {
        val p = plan(at(9), s = settings.withSlots(emptyList()), st = state(slots = emptyList()))
        assertEquals(listOf(AlarmType.MORNING, AlarmType.MORNING_CUTOFF, AlarmType.REVIEW), p.map { it.type })
    }

    @Test
    fun slotsBeyondTheMaximumAreIgnored() {
        val slots = (0 until 30).map { LocalTime.of(it % 24, if (it < 24) 0 else 30) }
        val p = plan(at(0, 1), s = settings.withSlots(slots), st = state(slots = slots))
        assertEquals(RequestCodes.MAX_SLOTS, p.count { it.type == AlarmType.CHECK_IN })
        assertEquals(219, p.filter { it.type == AlarmType.CHECK_IN }.maxOf { it.requestCode })
    }

    @Test
    fun aSlotThatFallsInTheSpringForwardGapResolvesToTheNextValidTime() {
        val ny = ZoneId.of("America/New_York")
        val now = ZonedDateTime.of(LocalDate.of(2027, 3, 13), LocalTime.of(12, 0), ny)
        val trigger = nextFireTime(now, LocalTime.of(2, 30), allowToday = false)
        assertEquals(LocalDate.of(2027, 3, 14), trigger.toLocalDate())
        assertEquals(LocalTime.of(3, 30), trigger.toLocalTime())
    }

    @Test
    fun triggersAreAlwaysInTheFuture() {
        for (h in 0..23) {
            val now = at(h, 30, 15)
            assertTrue(plan(now).all { it.triggerAt.isAfter(now.toInstant()) })
        }
    }

    @Test
    fun notificationIdsAreStablePerItem() {
        assertEquals(100, RequestCodes.notificationId(AlarmType.MORNING, "x"))
        assertEquals(400, RequestCodes.notificationId(AlarmType.REVIEW, REVIEW_KEY))
        assertEquals(1000 + 13 * 60, RequestCodes.notificationId(AlarmType.CHECK_IN, "13:00"))
        assertEquals(901, RequestCodes.notificationId(AlarmType.TEST_CHECK_IN, "test"))
        assertEquals(900, RequestCodes.test(AlarmType.TEST_MORNING))
        assertEquals(902, RequestCodes.test(AlarmType.TEST_REVIEW))
    }
}
