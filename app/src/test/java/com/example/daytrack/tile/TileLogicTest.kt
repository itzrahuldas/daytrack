package com.example.daytrack.tile

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Holiday
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Defaults: morning 09:00 to 10:30, check-ins 12:30 / 15:00 / 19:00, review 22:00. */
class TileLogicTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private val settings = Settings()
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)

    private fun state(
        plan: Status = Status.DONE,
        a: Status = Status.PENDING,
        b: Status = Status.PENDING,
        c: Status = Status.PENDING,
        review: Review? = null,
        skipped: Boolean = false,
    ) = DayState(
        Day(date, planStatus = plan, daySkipped = skipped),
        listOf(
            CheckIn(1, date, LocalTime.of(12, 30), status = a),
            CheckIn(2, date, LocalTime.of(15, 0), status = b),
            CheckIn(3, date, LocalTime.of(19, 0), status = c),
        ),
        review,
    )

    private val review = Review(date, 5, "", "", "", Instant.EPOCH)

    @Test
    fun aCheckInThatIsDueShowsItsTimeAndOpensItsCamera() {
        val info = tileInfo(at(12, 45), state(), settings)
        assertEquals("12:30 due", info.subtitle)
        assertEquals(TileTarget.CheckInCamera(1), info.target)
        assertTrue(info.due)
    }

    @Test
    fun theEarliestDueCheckInWins() {
        val info = tileInfo(at(16), state(), settings)
        assertEquals("12:30 due", info.subtitle)
        assertEquals(TileTarget.CheckInCamera(1), info.target)
    }

    @Test
    fun whenTheEarlierOneIsDoneTheNextDueOneShows() {
        val info = tileInfo(at(16), state(a = Status.DONE), settings)
        assertEquals("15:00 due", info.subtitle)
        assertEquals(TileTarget.CheckInCamera(2), info.target)
    }

    @Test
    fun beforeTheFirstCheckInTheNextOneShows() {
        val info = tileInfo(at(11), state(), settings)
        assertEquals("Next 12:30", info.subtitle)
        assertEquals(TileTarget.CheckInCamera(1), info.target)
        assertFalse(info.due)
    }

    @Test
    fun betweenCheckInsTheNextOneShows() {
        val info = tileInfo(at(13), state(a = Status.DONE), settings)
        assertEquals("Next 15:00", info.subtitle)
        assertEquals(TileTarget.CheckInCamera(2), info.target)
    }

    @Test
    fun aMissedCheckInIsNotDueAnyMore() {
        val info = tileInfo(at(16), state(a = Status.MISSED, b = Status.DONE), settings)
        assertEquals("Next 19:00", info.subtitle)
    }

    @Test
    fun theMorningPlanIsDueFromTheMorningStart() {
        val info = tileInfo(at(9, 10), state(plan = Status.PENDING), settings)
        assertEquals("Plan due", info.subtitle)
        assertEquals(TileTarget.PlanCamera, info.target)
        assertTrue(info.due)
    }

    @Test
    fun theMorningPlanBeforeItStartsIsNotDueYet() {
        val info = tileInfo(at(8), state(plan = Status.PENDING), settings)
        assertEquals("Plan 09:00", info.subtitle)
        assertEquals(TileTarget.PlanCamera, info.target)
        assertFalse(info.due)
    }

    @Test
    fun afterTheCutOffAMissedPlanIsLeftAlone() {
        val info = tileInfo(at(11), state(plan = Status.MISSED), settings)
        assertEquals("Next 12:30", info.subtitle)
    }

    @Test
    fun onlyTheReviewLeftBeforeItsTime() {
        val info = tileInfo(at(20), state(a = Status.DONE, b = Status.DONE, c = Status.DONE), settings)
        assertEquals("Review 22:00", info.subtitle)
        assertEquals(TileTarget.Review, info.target)
        assertFalse(info.due)
    }

    @Test
    fun onlyTheReviewLeftAfterItsTime() {
        val info = tileInfo(at(22, 30), state(a = Status.DONE, b = Status.DONE, c = Status.DONE), settings)
        assertEquals("Review due", info.subtitle)
        assertTrue(info.due)
    }

    @Test
    fun everythingDoneIsDayDone() {
        val info = tileInfo(at(22, 30), state(a = Status.DONE, b = Status.DONE, c = Status.DONE, review = review), settings)
        assertEquals("Day done", info.subtitle)
        assertEquals(null, info.target)
        assertFalse(info.due)
    }

    @Test
    fun aHolidayShowsHoliday() {
        val s = settings.copy(holiday = Holiday(date, date.plusDays(2)))
        val info = tileInfo(at(13), state(), s)
        assertEquals("Holiday", info.subtitle)
        assertEquals(null, info.target)
        assertFalse(info.due)
    }

    @Test
    fun skipTodayShowsDaySkipped() {
        val info = tileInfo(at(13), state(plan = Status.SKIPPED, skipped = true), settings)
        assertEquals("Day skipped", info.subtitle)
        assertEquals(null, info.target)
    }
}
