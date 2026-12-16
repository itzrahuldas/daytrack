package com.example.daytrack.widget

import com.example.daytrack.checkInSlots
import com.example.daytrack.legacySettings
import com.example.daytrack.withSlots
import com.example.daytrack.withMorning
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** What the widget shows and where its button goes, with a fixed time. Defaults: cut-off 10:00, slots 10/13/16/19, review 22:00. */
class WidgetModelTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15) // a Tuesday
    private val settings = legacySettings()

    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)

    private fun checkIns(vararg statuses: Status): List<CheckIn> =
        settings.checkInSlots.zip(statuses.toList()).mapIndexed { i, (slot, status) ->
            CheckIn(id = (i + 1).toLong(), date = date, slotTime = slot, status = status)
        }

    private fun state(
        plan: Status = Status.DONE,
        slots: List<Status> = listOf(Status.PENDING, Status.PENDING, Status.PENDING, Status.PENDING),
        review: Review? = null,
        skipped: Boolean = false,
    ) = DayState(Day(date, planStatus = plan, daySkipped = skipped), checkIns(*slots.toTypedArray()), review)

    private fun model(now: ZonedDateTime, st: DayState, s: Settings = settings, streak: Int = 3) =
        buildWidgetModel(now, st, s, streak)

    private val rated4 = Review(date, 4, "", "", "", Instant.EPOCH)

    // ---- 1. Skip today

    @Test
    fun skipTodayShowsDaySkippedAndOpensToday() {
        val m = model(at(8), state(plan = Status.SKIPPED, skipped = true, slots = List(4) { Status.SKIPPED }))
        assertEquals("Day skipped", m.headline)
        assertEquals(WidgetTarget.Today, m.target)
        assertEquals(WidgetTone.NORMAL, m.tone)
    }

    @Test
    fun skipTodayWinsEvenIfTheSettingIsAheadOfTheDatabase() {
        val m = model(at(8), state(plan = Status.PENDING), settings.copy(skipTodayDate = date))
        assertEquals("Day skipped", m.headline)
    }

    @Test
    fun aSkipDateFromAnotherDayDoesNothing() {
        val m = model(at(8), state(plan = Status.PENDING), settings.copy(skipTodayDate = date.minusDays(1)))
        assertEquals("Write today's plan", m.headline)
    }

    // ---- 2. Plan before the cut-off

    @Test
    fun pendingPlanBeforeTheCutoffAsksForThePlanInTheAccentColour() {
        val m = model(at(7, 30), state(plan = Status.PENDING))
        assertEquals("Write today's plan", m.headline)
        assertEquals(WidgetTone.ACCENT, m.tone)
        assertEquals(WidgetTarget.PlanCamera, m.target)
        assertEquals("Take plan photo", m.buttonLabel)
    }

    @Test
    fun theWholeNightBeforeWakeTimeAlreadyAsksForThePlan() {
        assertEquals("Write today's plan", model(at(0, 1), state(plan = Status.PENDING)).headline)
    }

    @Test
    fun atTheCutoffThePlanIsNoLongerOffered() {
        val m = model(at(10), state(plan = Status.PENDING))
        // Plan still PENDING in the database but time is up: the check-in due at 10:00 comes first.
        assertEquals("Check-in 10:00", m.headline)
    }

    @Test
    fun aMissedPlanIsNotOffered() {
        assertEquals("Next check-in 10:00", model(at(10, 0).minusMinutes(30), state(plan = Status.MISSED)).headline)
    }

    // ---- 3. A check-in that is due

    @Test
    fun aDuePendingCheckInIsShownInTheWarningColourAndOpensItsCamera() {
        val m = model(at(13, 5), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        assertEquals("Check-in 13:00", m.headline)
        assertEquals(WidgetTone.WARNING, m.tone)
        assertEquals(WidgetTarget.CheckInCamera(2L), m.target)
        assertEquals("Take photo", m.buttonLabel)
    }

    @Test
    fun theEarliestDueCheckInComesFirst() {
        val m = model(at(16, 30), state(slots = listOf(Status.MISSED, Status.PENDING, Status.PENDING, Status.PENDING)))
        assertEquals("Check-in 13:00", m.headline)
        assertEquals(WidgetTarget.CheckInCamera(2L), m.target)
    }

    @Test
    fun aMissedCheckInIsNotOfferedAgain() {
        val m = model(at(13, 40), state(slots = listOf(Status.DONE, Status.MISSED, Status.PENDING, Status.PENDING)))
        assertEquals("Next check-in 16:00", m.headline)
    }

    @Test
    fun aDueCheckInBeatsTheReview() {
        val m = model(at(22, 30), state(slots = listOf(Status.DONE, Status.DONE, Status.DONE, Status.PENDING)))
        assertEquals("Check-in 19:00", m.headline)
    }

    // ---- 4. Review

    @Test
    fun afterReviewTimeWithoutAReviewTheWidgetAsksForIt() {
        val m = model(at(22), state(slots = List(4) { Status.DONE }))
        assertEquals("Review your day", m.headline)
        assertEquals(WidgetTarget.Review, m.target)
        assertEquals("Write review", m.buttonLabel)
    }

    @Test
    fun missedCheckInsDoNotStopTheReviewPrompt() {
        val m = model(at(22, 10), state(slots = List(4) { Status.MISSED }))
        assertEquals("Review your day", m.headline)
    }

    // ---- 5. Everything done

    @Test
    fun aCompleteDayShowsTheRating() {
        val m = model(at(22, 30), state(slots = List(4) { Status.DONE }, review = rated4))
        assertEquals("Day done, rated 4/5", m.headline)
        assertEquals(WidgetTarget.Today, m.target)
    }

    @Test
    fun skippedCheckInsStillCountAsDone() {
        val m = model(at(23), state(slots = listOf(Status.DONE, Status.SKIPPED, Status.DONE, Status.SKIPPED), review = rated4))
        assertEquals("Day done, rated 4/5", m.headline)
    }

    @Test
    fun aSavedReviewOnAnIncompleteDayIsNotCalledDone() {
        val m = model(at(23), state(slots = List(4) { Status.MISSED }, review = rated4))
        assertEquals("Day over, rated 4/5", m.headline)
    }

    // ---- 6. Otherwise

    @Test
    fun betweenCheckInsItShowsTheNextOne() {
        val m = model(at(14), state(slots = listOf(Status.DONE, Status.DONE, Status.PENDING, Status.PENDING)))
        assertEquals("Next check-in 16:00", m.headline)
        assertEquals(WidgetTarget.Today, m.target)
        assertEquals(WidgetTone.NORMAL, m.tone)
    }

    @Test
    fun withNoCheckInLeftItPointsAtTheReviewTime() {
        val m = model(at(20), state(slots = List(4) { Status.DONE }))
        assertEquals("Review at 22:00", m.headline)
    }

    // ---- The other facts on the 4x2 layout

    @Test
    fun theLargeLayoutFactsAreFilledIn() {
        val m = model(at(14), state(slots = listOf(Status.DONE, Status.SKIPPED, Status.PENDING, Status.MISSED)), streak = 7)
        assertEquals("Tue 15 Dec", m.dateLabel)
        assertEquals(7, m.streak)
        assertEquals(Status.DONE, m.planStatus)
        assertEquals(listOf(Status.DONE, Status.SKIPPED, Status.PENDING, Status.MISSED), m.checkInStatuses)
        assertEquals(1, m.checkInsDone)
        assertEquals(false, m.reviewSaved)
    }

    @Test
    fun theReviewFlagFollowsTheSavedReview() {
        assertEquals(true, model(at(23), state(review = rated4)).reviewSaved)
    }

    @Test
    fun midnightShowsTheNewDaysPlanPrompt() {
        val next = date.plusDays(1)
        val fresh = DayState(
            Day(next),
            settings.checkInSlots.mapIndexed { i, slot -> CheckIn(id = 10L + i, date = next, slotTime = slot) },
            null,
        )
        val m = buildWidgetModel(ZonedDateTime.of(next, LocalTime.of(0, 5), zone), fresh, settings, 5)
        assertEquals("Wed 16 Dec", m.dateLabel)
        assertEquals("Write today's plan", m.headline)
    }

    @Test
    fun slotTimesAreWallClockTimesInTheZoneOfNow() {
        // 13:05 in India is 07:35 in UTC, so the 13:00 slot has passed in India but not in UTC.
        val slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)
        val india = at(13, 5)
        assertEquals("Check-in 13:00", model(india, state(slots = slots)).headline)
        val utc = india.withZoneSameInstant(ZoneId.of("UTC"))
        assertEquals("Next check-in 13:00", model(utc, state(slots = slots)).headline)
    }
}
