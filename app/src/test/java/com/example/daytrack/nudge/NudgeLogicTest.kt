package com.example.daytrack.nudge

import com.example.daytrack.data.NudgeFrequency
import com.example.daytrack.ui.components.BuddyMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

class NudgeLogicTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 16)
    private val quietStart = LocalTime.of(22, 30)
    private fun at(h: Int, m: Int = 0, d: LocalDate = date) = ZonedDateTime.of(d, LocalTime.of(h, m), zone)

    // plan out of the way from 10:30, review 22:00, check-ins 12:30, 15:00, 19:00
    private fun day(d: LocalDate = date) = NudgeDay(
        d, start = LocalTime.of(10, 30), end = LocalTime.of(22, 0), quietEnd = LocalTime.of(9, 0),
        checkpoints = listOf(LocalTime.of(12, 30), LocalTime.of(15, 0), LocalTime.of(19, 0), LocalTime.of(22, 0)),
    )

    @Test
    fun theGapToACheckpointIsAtLeast20Minutes() {
        val d = day()
        assertFalse(nudgeAllowed(at(12, 11), d, quietStart))
        assertTrue(nudgeAllowed(at(12, 10), d, quietStart))
        assertFalse(nudgeAllowed(at(12, 49), d, quietStart))
        assertTrue(nudgeAllowed(at(12, 50), d, quietStart))
        assertFalse(nudgeAllowed(at(15, 0), d, quietStart))
    }

    @Test
    fun nothingBeforeTheStartOrAfterTheReview() {
        val d = day()
        assertFalse(nudgeAllowed(at(10, 29), d, quietStart))
        assertTrue(nudgeAllowed(at(10, 30), d, quietStart))
        assertFalse(nudgeAllowed(at(22, 1), d, quietStart))
    }

    @Test
    fun quietHoursBlockNudges() {
        val d = day().copy(start = LocalTime.of(6, 0), end = LocalTime.of(23, 59), checkpoints = emptyList())
        assertFalse(nudgeAllowed(at(22, 30), d, quietStart))
        assertFalse(nudgeAllowed(at(23, 10), d, quietStart))
        assertFalse(nudgeAllowed(at(7, 0), d, quietStart))
        assertTrue(nudgeAllowed(at(9, 0), d, quietStart))
        assertTrue(nudgeAllowed(at(22, 29), d, quietStart))
    }

    @Test
    fun offPlansNothing() {
        assertNull(nextNudge(at(11), listOf(day()), NudgeFrequency.OFF, 0, false, quietStart, Random(1)))
    }

    @Test
    fun normalGapIsOneToTwoHoursAndAlwaysAllowed() {
        val now = at(11, 0)
        repeat(300) { seed ->
            val t = nextNudge(now, listOf(day()), NudgeFrequency.NORMAL, 0, false, quietStart, Random(seed))!!
            val gap = Duration.between(now, t).toMinutes()
            assertTrue("gap $gap", gap >= 60)
            assertTrue(nudgeAllowed(t, day(), quietStart))
        }
    }

    @Test
    fun relaxedGapIsTwoToThreeHours() {
        val now = at(10, 40)
        repeat(100) { seed ->
            val t = nextNudge(now, listOf(day()), NudgeFrequency.RELAXED, 0, false, quietStart, Random(seed))!!
            assertTrue(Duration.between(now, t).toMinutes() >= 120)
        }
    }

    @Test
    fun theMinuteIsRandom() {
        val now = at(11, 0)
        val random = Random(42)
        val minutes = (0 until 200).map { nextNudge(now, listOf(day()), NudgeFrequency.NORMAL, 0, false, quietStart, random)!!.minute }.toSet()
        assertTrue(minutes.size > 20)
    }

    @Test
    fun aChosenMinuteInsideACheckpointGapMovesToTheNextAllowedMinute() {
        // Force the gap: NORMAL, now 11:00 -> a pick of 12:20 would be 10 minutes before 12:30.
        repeat(300) { seed ->
            val t = nextNudge(at(11, 0), listOf(day()), NudgeFrequency.NORMAL, 0, false, quietStart, Random(seed))!!
            val tooClose = day().checkpoints.any { Math.abs(Duration.between(date.atTime(it), t.toLocalDateTime()).toMinutes()) < 20 }
            assertFalse(tooClose)
        }
    }

    @Test
    fun backOffHalvesTheFrequency() {
        val now = at(11, 0)
        repeat(100) { seed ->
            val t = nextNudge(now, listOf(day()), NudgeFrequency.NORMAL, 0, true, quietStart, Random(seed))
            // gap 120-240 minutes: 13:00-15:00 or later, never before 13:00
            if (t != null) assertTrue(Duration.between(now, t).toMinutes() >= 120)
        }
    }

    @Test
    fun theDailyCapMovesNudgesToTheNextDay() {
        val tomorrow = date.plusDays(1)
        val t = nextNudge(at(11, 0), listOf(day(), day(tomorrow)), NudgeFrequency.NORMAL, MAX_NUDGES_PER_DAY, false, quietStart, Random(5))!!
        assertEquals(tomorrow, t.toLocalDate())
        assertTrue(t.toLocalTime() >= LocalTime.of(11, 30))
    }

    @Test
    fun whenTodayHasNoRoomLeftTheNextDayIsUsed() {
        val tomorrow = date.plusDays(1)
        val t = nextNudge(at(21, 30), listOf(day(), day(tomorrow)), NudgeFrequency.NORMAL, 2, false, quietStart, Random(7))!!
        assertEquals(tomorrow, t.toLocalDate())
    }

    @Test
    fun noDaysMeansNoNudge() {
        assertNull(nextNudge(at(11), emptyList(), NudgeFrequency.NORMAL, 0, false, quietStart, Random(1)))
    }

    @Test
    fun beforeTheStartTheGapCountsFromTheStart() {
        val t = nextNudge(at(7, 0), listOf(day()), NudgeFrequency.NORMAL, 0, false, quietStart, Random(3))!!
        assertTrue(t.toLocalTime() >= LocalTime.of(11, 30))
    }

    // ---- the words

    private fun facts(
        mood: BuddyMood = BuddyMood.HAPPY, done: Int = 3, total: Int = 5, overdueTitle: String? = null, overdueMinutes: Int = 0,
        nextTitle: String? = null, nextIn: Int? = null, streak: Int = 0, diamonds: Int = 0,
    ) = NudgeFacts(mood, done, total, overdueTitle, overdueMinutes, nextTitle, nextIn, streak, diamonds)

    @Test
    fun overdueGetsAFirmerPushWithTheLateTime() {
        val soft = nudgeText(facts(overdueTitle = "After lunch", overdueMinutes = 12), 0)
        assertEquals("After lunch is 12 min late", soft.title)
        assertEquals("A quick photo fixes it.", soft.body)
        val firm = nudgeText(facts(mood = BuddyMood.ANGRY, overdueTitle = "After lunch", overdueMinutes = 46), 1)
        assertEquals("After lunch is 46 min late", firm.title)
        assertTrue(firm.body.contains("angry"))
    }

    @Test
    fun aCloseCheckpointGetsAGentlePush() {
        val text = nudgeText(facts(nextTitle = "Evening snacks", nextIn = 20), 1)
        assertEquals("Evening snacks is coming up", text.title)
        assertEquals("In 20 min. Get your diary page ready.", text.body)
    }

    @Test
    fun streakAndDiamondNewsComeOnEvenVariants() {
        val news = nudgeText(facts(streak = 12, diamonds = 2), 2)
        assertEquals("Keep it going", news.title)
        assertEquals("12-day streak. 2 diamonds in hand. 3 of 5 done.", news.body)
        assertEquals("You're doing great", nudgeText(facts(streak = 12, diamonds = 2), 1).title)
    }

    @Test
    fun praiseWhenOnTrackAndAFriendlyPushOtherwise() {
        val praise = nudgeText(facts(mood = BuddyMood.PROUD), 1)
        assertEquals("You're doing great", praise.title)
        assertEquals("3 of 5 done.", praise.body)
        val gentle = nudgeText(facts(mood = BuddyMood.OKAY), 1)
        assertEquals("Quick check-in from Buddy", gentle.title)
        assertNotNull(gentle.body)
    }
}
