package com.example.daytrack.widget

import com.example.daytrack.checkInSlots
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Holiday
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.legacySettings
import com.example.daytrack.ui.components.BuddyMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The Phase 15/16 widget parts: Buddy's mood, overdue minutes, the title and subtitle lines, the progress ring and dots.
 * Defaults of the test schedule: morning 07:00 to 10:00, check-ins 10:00, 13:00, 16:00, 19:00, review 22:00.
 */
class WidgetDesignTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val settings = legacySettings()
    private val rated4 = Review(date, 4, "", "", "", Instant.EPOCH)

    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)

    private fun state(
        plan: Status = Status.DONE,
        slots: List<Status> = List(4) { Status.PENDING },
        review: Review? = null,
        skipped: Boolean = false,
    ) = DayState(
        Day(date, planStatus = plan, daySkipped = skipped),
        settings.checkInSlots.zip(slots).mapIndexed { i, (time, status) -> CheckIn(id = i + 1L, date = date, slotTime = time, status = status) },
        review,
    )

    private fun model(now: ZonedDateTime, st: DayState, s: Settings = settings) = buildWidgetModel(now, st, s, streak = 5, diamonds = 1)

    // ---- small pure helpers

    @Test
    fun durationWordsUsesMinutesThenHours() {
        assertEquals("0 min", durationWords(0))
        assertEquals("0 min", durationWords(-5))
        assertEquals("46 min", durationWords(46))
        assertEquals("1 h", durationWords(60))
        assertEquals("1 h 5 min", durationWords(65))
        assertEquals("2 h 20 min", durationWords(140))
    }

    @Test
    fun ringStepsIsZeroOnlyWhenNothingIsDoneAndTwelveOnlyWhenAllAre() {
        assertEquals(0, ringSteps(0, 5))
        assertEquals(0, ringSteps(0, 0))
        assertEquals(12, ringSteps(5, 5))
        assertEquals(2, ringSteps(1, 5))
        assertEquals(6, ringSteps(3, 6))
        assertEquals(10, ringSteps(4, 5))
        assertEquals(1, ringSteps(1, 100))
        assertEquals(11, ringSteps(99, 100))
    }

    @Test
    fun minutesUntilRoundsUp() {
        assertEquals(180, minutesUntil(at(10), at(13)))
        assertEquals(1, minutesUntil(at(12, 59).plusSeconds(10), at(13)))
        assertEquals(0, minutesUntil(at(13), at(10)))
    }

    // ---- Buddy's mood

    @Test
    fun moodFollowsTheSimpleRule() {
        assertEquals(BuddyMood.HOLIDAY, widgetMood(holiday = true, skipped = false, overdueMinutes = 90, afterReviewTime = true))
        assertEquals(BuddyMood.SLEEPING, widgetMood(holiday = false, skipped = true, overdueMinutes = 90, afterReviewTime = false))
        assertEquals(BuddyMood.ANGRY, widgetMood(false, false, overdueMinutes = 31, afterReviewTime = false))
        assertEquals(BuddyMood.ANNOYED, widgetMood(false, false, overdueMinutes = 30, afterReviewTime = false))
        assertEquals(BuddyMood.ANNOYED, widgetMood(false, false, overdueMinutes = 0, afterReviewTime = false))
        assertEquals(BuddyMood.ANNOYED, widgetMood(false, false, overdueMinutes = 5, afterReviewTime = true))
        assertEquals(BuddyMood.SLEEPING, widgetMood(false, false, overdueMinutes = null, afterReviewTime = true))
        assertEquals(BuddyMood.HAPPY, widgetMood(false, false, overdueMinutes = null, afterReviewTime = false))
    }

    // ---- the model

    @Test
    fun anOverdueCheckInCountsMinutesFromItsTime() {
        val m = model(at(13, 46), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        assertTrue(m.overdue)
        assertEquals(46, m.overdueMinutes)
        assertEquals(BuddyMood.ANGRY, m.mood)
        assertEquals("Check-in", m.title)
        assertEquals("13:00 \u00B7 46 min late", m.subtitle)
        assertEquals("46 min late", m.caption)
        assertEquals("13:00", m.timeLabel)
        assertEquals("13:00", m.smallTitle)
        assertTrue(m.opensCamera)
        assertEquals("Take photo", m.widgetButtonLabel)
    }

    @Test
    fun justAfterTheTimeBuddyIsAnnoyedNotAngry() {
        val m = model(at(13, 10), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        assertEquals(10, m.overdueMinutes)
        assertEquals(BuddyMood.ANNOYED, m.mood)
    }

    @Test
    fun theMorningPlanIsOverdueFromItsFirstAlarmUntilTheCutOff() {
        val late = model(at(7, 30), state(plan = Status.PENDING))
        assertTrue(late.overdue)
        assertEquals(30, late.overdueMinutes)
        assertEquals("Morning plan", late.title)
        assertEquals("07:00 \u00B7 30 min late", late.subtitle)
        assertEquals("Plan photo", late.widgetButtonLabel)
        assertEquals(BuddyMood.ANNOYED, late.mood)

        val early = model(at(6), state(plan = Status.PENDING))
        assertFalse(early.overdue)
        assertEquals("Starts at 07:00", early.subtitle)
        assertEquals(BuddyMood.HAPPY, early.mood)
    }

    @Test
    fun theNextCheckInShowsACountdownAndNothingIsOverdue() {
        val m = model(at(10), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        assertFalse(m.overdue)
        assertEquals(0, m.overdueMinutes)
        assertEquals("13:00 \u00B7 in 3 h", m.subtitle)
        assertEquals(BuddyMood.HAPPY, m.mood)
        assertEquals(m.title, m.caption)
        assertFalse(m.opensCamera)
        assertEquals("Open", m.widgetButtonLabel)
    }

    @Test
    fun aLabelledSlotUsesItsLabelAsTheTitle() {
        val named = settings.copy(schedule = settings.schedule.copy(slots = settings.schedule.slots.mapIndexed { i, s -> if (i == 1) s.copy(label = "After lunch") else s }))
        val st = DayState(
            Day(date, planStatus = Status.DONE),
            named.schedule.slots.mapIndexed { i, s -> CheckIn(id = i + 1L, date = date, slotTime = s.time, label = s.label, status = if (i == 0) Status.DONE else Status.PENDING) },
            null,
        )
        assertEquals("After lunch", model(at(13, 5), st, named).title)
    }

    @Test
    fun theReviewIsDueAfterReviewTimeAndBuddySleeps() {
        val m = model(at(22, 30), state(slots = List(4) { Status.DONE }))
        assertFalse(m.overdue)
        assertEquals(WidgetTarget.Review, m.target)
        assertEquals("Evening review", m.title)
        assertEquals("Rate your day", m.subtitle)
        assertEquals("Review", m.widgetButtonLabel)
        assertEquals(BuddyMood.SLEEPING, m.mood)
    }

    @Test
    fun aFinishedDayShowsTheRating() {
        val m = model(at(22, 30), state(slots = List(4) { Status.DONE }, review = rated4))
        assertEquals("Day done", m.title)
        assertEquals("Rated 4/5", m.subtitle)
        assertEquals("Day done", m.smallTitle)
        assertEquals("Rated 4/5", m.caption)
        assertEquals(BuddyMood.SLEEPING, m.mood)
        assertEquals(6, m.progress.size)
        assertEquals("6 of 6 done", m.progressText)
        assertEquals(12, m.ringSteps)
    }

    @Test
    fun progressCountsThePlanTheCheckInsAndTheReview() {
        val m = model(at(13, 5), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        assertEquals(listOf(Status.DONE, Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING, Status.PENDING), m.progress)
        assertEquals(2, m.progressDone)
        assertEquals("2 of 6 done", m.progressText)
        assertEquals(4, m.ringSteps)
    }

    @Test
    fun aSkippedDaySleepsWithoutAnOverdueState() {
        val m = model(at(13, 46), state(plan = Status.SKIPPED, skipped = true, slots = List(4) { Status.SKIPPED }))
        assertFalse(m.overdue)
        assertEquals(BuddyMood.SLEEPING, m.mood)
        assertEquals("Day skipped", m.title)
        assertEquals("Day skipped", m.smallTitle)
        assertEquals("Reminders off", m.caption)
    }

    @Test
    fun aHolidayShowsBuddyOnHolidayWithNoDots() {
        val holiday = Settings(holiday = Holiday(date.minusDays(1), LocalDate.of(2026, 12, 24)))
        val st = DayState(Day(date, planStatus = Status.HOLIDAY), listOf(CheckIn(1, date, LocalTime.of(12, 30), status = Status.HOLIDAY)), null)
        val m = buildWidgetModel(at(13), st, holiday, streak = 4)
        assertEquals(BuddyMood.HOLIDAY, m.mood)
        assertEquals("Holiday", m.smallTitle)
        assertEquals("until Thu 24 Dec", m.caption)
        assertTrue(m.progress.isEmpty())
        assertEquals("", m.progressText)
        assertEquals(0, m.ringSteps)
        assertFalse(m.overdue)
    }
}
