package com.example.daytrack.stats

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.Schedule
import com.example.daytrack.data.Status
import com.example.daytrack.ui.components.BuddyMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ScoreTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)
    private fun at(h: Int, m: Int = 0, d: LocalDate = date): Instant = ZonedDateTime.of(d, LocalTime.of(h, m), zone).toInstant()
    private val schedule = Schedule(morningStart = LocalTime.of(9, 0))

    private fun checkIn(h: Int, status: Status, doneAt: Instant?) =
        CheckIn(date = date, slotTime = LocalTime.of(h, 0), status = status, doneAt = doneAt)

    @Test
    fun onTimeLateAndVeryLatePoints() {
        assertEquals(100, checkpointPoints(Status.DONE, 0))
        assertEquals(100, checkpointPoints(Status.DONE, 10))
        assertEquals(70, checkpointPoints(Status.DONE, 11))
        assertEquals(70, checkpointPoints(Status.DONE, 30))
        assertEquals(40, checkpointPoints(Status.DONE, 31))
        assertEquals(0, checkpointPoints(Status.MISSED, null))
    }

    @Test
    fun pendingSkippedAndHolidayAreLeftOut() {
        assertNull(checkpointPoints(Status.PENDING, null))
        assertNull(checkpointPoints(Status.SKIPPED, null))
        assertNull(checkpointPoints(Status.HOLIDAY, null))
    }

    @Test
    fun minutesAfterNeverGoesBelowZero() {
        assertEquals(0, minutesAfter(date, LocalTime.of(13, 0), at(12, 40), zone))
        assertEquals(27, minutesAfter(date, LocalTime.of(13, 0), at(13, 27), zone))
        assertNull(minutesAfter(date, LocalTime.of(13, 0), null, zone))
    }

    @Test
    fun aDaysPointsComeFromThePlanAndTheCheckIns() {
        val day = Day(date, planStatus = Status.DONE, planSavedAt = at(9, 5))
        val scored = ScoredDay(
            day,
            listOf(checkIn(12, Status.DONE, at(12, 25)), checkIn(15, Status.MISSED, null), checkIn(19, Status.PENDING, null)),
            schedule,
        )
        assertEquals(listOf(100, 70, 0), dayPoints(scored, zone))
    }

    @Test
    fun skippedAndHolidayDaysScoreNothing() {
        val skipped = ScoredDay(Day(date, planStatus = Status.SKIPPED, daySkipped = true), listOf(checkIn(12, Status.SKIPPED, null)), schedule)
        val holiday = ScoredDay(Day(date, planStatus = Status.HOLIDAY), listOf(checkIn(12, Status.HOLIDAY, null)), schedule)
        assertEquals(emptyList<Int>(), dayPoints(skipped, zone))
        assertEquals(emptyList<Int>(), dayPoints(holiday, zone))
        assertNull(weekScore(listOf(skipped, holiday), zone))
    }

    @Test
    fun weekScoreIsTheAverageOverAllCheckpoints() {
        val a = ScoredDay(Day(date, planStatus = Status.DONE, planSavedAt = at(9)), listOf(checkIn(12, Status.DONE, at(12))), schedule) // 100, 100
        val b = ScoredDay(Day(date.minusDays(1), planStatus = Status.MISSED), listOf(checkIn(12, Status.MISSED, null)), schedule) // 0, 0
        assertEquals(50, weekScore(listOf(a, b), zone))
    }

    @Test
    fun livePenaltyIsOnePerThreeMinutesUpToThirty() {
        assertEquals(0, livePenalty(null))
        assertEquals(0, livePenalty(2))
        assertEquals(1, livePenalty(3))
        assertEquals(15, livePenalty(46))
        assertEquals(30, livePenalty(90))
        assertEquals(30, livePenalty(600))
    }

    @Test
    fun liveScoreStartsAt80AndStaysInRange() {
        assertEquals(80, liveScore(null, null))
        assertEquals(70, liveScore(100, 90))
        assertEquals(0, liveScore(10, 600))
        assertEquals(100, liveScore(100, null))
    }

    @Test
    fun moodBandsFollowTheScore() {
        assertEquals(BuddyMood.PROUD, moodForScore(100))
        assertEquals(BuddyMood.PROUD, moodForScore(90))
        assertEquals(BuddyMood.HAPPY, moodForScore(89))
        assertEquals(BuddyMood.HAPPY, moodForScore(70))
        assertEquals(BuddyMood.OKAY, moodForScore(69))
        assertEquals(BuddyMood.OKAY, moodForScore(50))
        assertEquals(BuddyMood.ANNOYED, moodForScore(49))
        assertEquals(BuddyMood.ANNOYED, moodForScore(30))
        assertEquals(BuddyMood.ANGRY, moodForScore(29))
        assertEquals(BuddyMood.ANGRY, moodForScore(0))
    }

    @Test
    fun holidayAndQuietHoursOverrideTheScore() {
        assertEquals(BuddyMood.HOLIDAY, targetMood(100, null, holiday = true, skipped = false, quiet = true))
        assertEquals(BuddyMood.SLEEPING, targetMood(100, null, holiday = false, skipped = true, quiet = false))
        assertEquals(BuddyMood.SLEEPING, targetMood(100, null, holiday = false, skipped = false, quiet = true))
        assertEquals(BuddyMood.PROUD, targetMood(95, null, holiday = false, skipped = false, quiet = false))
    }

    // ---- smoothing

    private val t0 = at(12)
    private fun minutes(n: Long) = t0.plusSeconds(n * 60)

    @Test
    fun firstLookShowsTheTarget() {
        val s = smoothMood(null, BuddyMood.ANGRY, t0, overdueNow = true)
        assertEquals(BuddyMood.ANGRY, s.shown)
    }

    @Test
    fun worseningMovesOneStepEvery30Minutes() {
        val mem = MoodMemory(BuddyMood.PROUD, t0, overdue = true)
        assertEquals(BuddyMood.PROUD, smoothMood(mem, BuddyMood.ANGRY, minutes(29), true).shown)
        val step1 = smoothMood(mem, BuddyMood.ANGRY, minutes(30), true)
        assertEquals(BuddyMood.HAPPY, step1.shown)
        assertEquals(BuddyMood.HAPPY, smoothMood(step1.memory, BuddyMood.ANGRY, minutes(59), true).shown)
        assertEquals(BuddyMood.OKAY, smoothMood(step1.memory, BuddyMood.ANGRY, minutes(60), true).shown)
    }

    @Test
    fun improvingWithoutASavedPhotoAlsoMovesOneStepAtATime() {
        val mem = MoodMemory(BuddyMood.ANGRY, t0, overdue = false)
        assertEquals(BuddyMood.ANGRY, smoothMood(mem, BuddyMood.PROUD, minutes(10), false).shown)
        assertEquals(BuddyMood.ANNOYED, smoothMood(mem, BuddyMood.PROUD, minutes(30), false).shown)
    }

    @Test
    fun savingAnOverduePhotoJumpsStraightToTheBetterMood() {
        val mem = MoodMemory(BuddyMood.ANGRY, t0, overdue = true)
        val s = smoothMood(mem, BuddyMood.HAPPY, minutes(1), overdueNow = false)
        assertEquals(BuddyMood.HAPPY, s.shown)
        assertEquals(false, s.memory.overdue)
    }

    @Test
    fun theJumpNeverMakesBuddyWorse() {
        val mem = MoodMemory(BuddyMood.HAPPY, t0, overdue = true)
        assertEquals(BuddyMood.HAPPY, smoothMood(mem, BuddyMood.ANGRY, minutes(1), overdueNow = false).shown)
    }

    @Test
    fun holidayAndSleepingShowAtOnceAndKeepTheMemory() {
        val mem = MoodMemory(BuddyMood.OKAY, t0, overdue = false)
        val s = smoothMood(mem, BuddyMood.SLEEPING, minutes(1), false)
        assertEquals(BuddyMood.SLEEPING, s.shown)
        assertEquals(BuddyMood.OKAY, s.memory.mood)
        assertEquals(BuddyMood.HOLIDAY, smoothMood(mem, BuddyMood.HOLIDAY, minutes(1), false).shown)
    }
}
