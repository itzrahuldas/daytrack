package com.example.daytrack.ui.today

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
import com.example.daytrack.ui.components.CheckpointState
import com.example.daytrack.widget.WidgetTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The Phase 16 Today model. Test schedule: morning 07:00 to 10:00, check-ins 10:00, 13:00, 16:00, 19:00, review 22:00.
 */
class TodayModelTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val settings = legacySettings()

    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)
    private fun instant(h: Int, m: Int = 0): Instant = at(h, m).toInstant()

    private fun state(
        plan: Status = Status.DONE,
        planSavedAt: Instant? = instant(7, 4),
        slots: List<Status> = List(4) { Status.PENDING },
        doneAt: Map<Int, Instant> = emptyMap(),
        review: Review? = null,
        skipped: Boolean = false,
    ) = DayState(
        Day(date, planStatus = plan, planSavedAt = planSavedAt, planPhotoPath = if (plan == Status.DONE) "p.jpg" else null, daySkipped = skipped),
        settings.checkInSlots.zip(slots).mapIndexed { i, (time, status) ->
            CheckIn(id = i + 1L, date = date, slotTime = time, status = status, doneAt = doneAt[i], photoPath = if (status == Status.DONE) "c$i.jpg" else null)
        },
        review,
    )

    private fun model(now: ZonedDateTime, st: DayState, s: Settings = settings) = buildTodayModel(now, st, s, streak = 12, diamonds = 2)

    // ---- greeting

    @Test
    fun greetingFollowsTheTimeOfDay() {
        assertEquals("Good morning", greetingFor(at(5)))
        assertEquals("Good morning", greetingFor(at(11, 59)))
        assertEquals("Good afternoon", greetingFor(at(12)))
        assertEquals("Good afternoon", greetingFor(at(16, 59)))
        assertEquals("Good evening", greetingFor(at(17)))
        assertEquals("Good evening", greetingFor(at(23)))
    }

    // ---- lateness

    @Test
    fun upToTenMinutesLateStillCountsAsOnTime() {
        assertEquals(0, minutesLate(at(13), instant(13, 10), zone))
        assertEquals(0, minutesLate(at(13), instant(12, 50), zone))
        assertEquals(11, minutesLate(at(13), instant(13, 11), zone))
        assertEquals(27, minutesLate(at(13), instant(13, 27), zone))
    }

    // ---- the hero card

    @Test
    fun nothingDoneYetInTheMorningSaysLetsStartAndBuddyIsHappy() {
        val m = model(at(6, 30), state(plan = Status.PENDING, planSavedAt = null))
        assertEquals(BuddyMood.HAPPY, m.hero.mood)
        assertEquals("Buddy is happy", m.hero.chip)
        assertEquals("6 checkpoints today. Let's start!", m.hero.line)
        assertEquals(0, m.hero.done)
        assertEquals(6, m.hero.total)
    }

    @Test
    fun partWayThroughTheDayCountsDoneAndEncourages() {
        val m = model(at(14), state(slots = listOf(Status.DONE, Status.DONE, Status.PENDING, Status.PENDING)))
        assertEquals("3 of 6 done today. You're on a roll!", m.hero.line)
        assertEquals(0.5f, m.hero.progress, 0.0001f)
        assertEquals(BuddyMood.HAPPY, m.hero.mood)
    }

    @Test
    fun anOverdueCheckInMakesBuddyAnnoyedThenAngry() {
        val st = state(slots = listOf(Status.DONE, Status.DONE, Status.PENDING, Status.PENDING))
        val annoyed = model(at(16, 20), st)
        assertEquals(BuddyMood.ANNOYED, annoyed.hero.mood)
        assertEquals("Check-in 16:00 is 20 min late. A photo fixes it.", annoyed.hero.line)
        assertTrue(annoyed.overdue)
        val angry = model(at(16, 46), st)
        assertEquals(BuddyMood.ANGRY, angry.hero.mood)
        assertTrue(angry.hero.line.endsWith("Let's fix it!"))
        assertEquals("Buddy is angry", angry.hero.chip)
    }

    @Test
    fun aHolidayShowsNoRowsAndNoNextAction() {
        val s = settings.copy(holiday = Holiday(date.minusDays(1), date.plusDays(3), ""))
        val m = model(at(12), state(plan = Status.HOLIDAY, planSavedAt = null, slots = List(4) { Status.HOLIDAY }), s)
        assertEquals(BuddyMood.HOLIDAY, m.hero.mood)
        assertTrue(m.rows.isEmpty())
        assertNull(m.next)
    }

    @Test
    fun aSkippedDayMakesBuddySleepAndAsksForNothing() {
        val m = model(at(12), state(plan = Status.SKIPPED, planSavedAt = null, slots = List(4) { Status.SKIPPED }, skipped = true))
        assertEquals(BuddyMood.SLEEPING, m.hero.mood)
        assertNull(m.next)
    }

    @Test
    fun afterTheReviewTimeBuddySleeps() {
        val m = model(at(22, 30), state(slots = List(4) { Status.DONE }, review = null))
        assertEquals(BuddyMood.SLEEPING, m.hero.mood)
    }

    @Test
    fun aCompleteDaySaysSo() {
        val review = Review(date, 5, "", "", "", Instant.EPOCH)
        val m = model(at(22, 30), state(slots = List(4) { Status.DONE }, review = review))
        assertEquals("Day complete. Great work!", m.hero.line)
        assertEquals(1f, m.hero.progress, 0.0001f)
        assertNull(m.next)
    }

    // ---- the next action

    @Test
    fun beforeTheMorningPlanTheNextActionIsThePlan() {
        val m = model(at(6, 30), state(plan = Status.PENDING, planSavedAt = null))
        val next = m.next!!
        assertEquals(WidgetTarget.PlanCamera, next.target)
        assertEquals("MORNING PLAN", next.label)
        assertEquals(false, next.overdue)
        assertEquals("07:00 \u00B7 in 30 min", next.subtitle)
    }

    @Test
    fun anOverdueCheckInIsTheNextActionInTheOverdueStyle() {
        val m = model(at(13, 46), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        val next = m.next!!
        assertEquals("OVERDUE CHECK-IN", next.label)
        assertTrue(next.overdue)
        assertEquals(WidgetTarget.CheckInCamera(2L), next.target)
        assertEquals("46 min late \u00B7 photo needed", next.subtitle)
    }

    @Test
    fun withNothingDueTheNextCheckInIsOffered() {
        val m = model(at(11), state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING)))
        val next = m.next!!
        assertEquals("NEXT CHECK-IN", next.label)
        assertEquals(false, next.overdue)
        assertEquals(WidgetTarget.CheckInCamera(2L), next.target)
        assertEquals("in 2 h", next.subtitle)
    }

    @Test
    fun whenTheReviewIsDueItIsTheNextAction() {
        val m = model(at(22, 5), state(slots = List(4) { Status.DONE }))
        assertEquals(WidgetTarget.Review, m.next!!.target)
        assertEquals("EVENING REVIEW", m.next!!.label)
    }

    // ---- the rows

    @Test
    fun rowsListThePlanTheCheckInsAndTheReviewInOrder() {
        val m = model(at(14), state())
        assertEquals(listOf("Morning plan", "10:00", "13:00", "16:00", "19:00", "Evening review"), m.rows.map { it.title })
    }

    @Test
    fun aDoneRowIsOnTimeOrLateWithItsMinutes() {
        val st = state(
            slots = listOf(Status.DONE, Status.DONE, Status.PENDING, Status.PENDING),
            doneAt = mapOf(0 to instant(10, 5), 1 to instant(13, 27)),
        )
        val rows = model(at(14), st).rows
        assertEquals(CheckpointState.DONE, rows[0].state)
        assertEquals("On time", rows[0].badge)
        assertEquals("07:00 \u00B7 sent 07:04", rows[0].subtitle)
        assertEquals(CheckpointState.DONE, rows[1].state)
        assertEquals("On time", rows[1].badge)
        assertEquals(CheckpointState.LATE, rows[2].state)
        assertEquals("27 min late", rows[2].badge)
        assertEquals("13:00 \u00B7 sent 13:27", rows[2].subtitle)
    }

    @Test
    fun anOverdueRowIsMarkedOverdueTheFirstUpcomingOneIsNextAndTheRestAreLater() {
        val st = state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING))
        val rows = model(at(13, 46), st).rows
        assertEquals(CheckpointState.OVERDUE, rows[2].state)
        assertEquals("46 min late", rows[2].badge)
        assertEquals("13:00 \u00B7 not sent yet", rows[2].subtitle)
        assertEquals(CheckpointState.NEXT, rows[3].state)
        assertEquals(CheckpointState.LATER, rows[4].state)
        assertEquals(CheckpointState.LATER, rows[5].state)
    }

    @Test
    fun aMissedRowCanStillBeTappedToAddAPhoto() {
        val st = state(slots = listOf(Status.MISSED, Status.PENDING, Status.PENDING, Status.PENDING))
        val row = model(at(12), st).rows[1]
        assertEquals(CheckpointState.OVERDUE, row.state)
        assertEquals("Missed", row.badge)
        assertEquals(RowAction.Open(WidgetTarget.CheckInCamera(1L)), row.action)
    }

    @Test
    fun aDonePhotoOffersItselfAndARetake() {
        val row = model(at(14), state()).rows[0]
        val action = row.action
        assertTrue(action is RowAction.Photo)
        assertEquals("p.jpg", (action as RowAction.Photo).path)
        assertEquals(WidgetTarget.PlanCamera, action.retake)
    }

    @Test
    fun theReviewRowShowsTheRatingOnceSaved() {
        val review = Review(date, 4, "", "", "", Instant.EPOCH)
        val row = model(at(22, 30), state(slots = List(4) { Status.DONE }, review = review)).rows.last()
        assertEquals(CheckpointState.DONE, row.state)
        assertEquals("Saved", row.badge)
        assertEquals("22:00 \u00B7 rated 4 out of 5", row.subtitle)
    }

    @Test
    fun theFocusLockFlagFollowsTheWidgetRule() {
        val st = state(slots = listOf(Status.DONE, Status.PENDING, Status.PENDING, Status.PENDING))
        assertEquals(true, model(at(13, 5), st).focusLocked)
        assertEquals(false, model(at(11), st).focusLocked)
    }
}
