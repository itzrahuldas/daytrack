package com.example.daytrack.quotes

import com.example.daytrack.ui.components.BuddyMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class QuotesTest {
    private val today = LocalDate.of(2026, 12, 16)
    private fun q(text: String, vararg tags: String, author: String = "Seneca") = Quote(text, author, "Letters", tags.toList())
    private val late1 = q("late one", "late")
    private val late2 = q("late two", "late")
    private val great1 = q("great one", "great")
    private val buddyLate = q("buddy late", "late", author = "Buddy")
    private val all = listOf(late1, late2, great1, buddyLate)

    @Test
    fun overdueAsksForLateThenSlippingThenComeback() {
        assertEquals(listOf("late", "slipping", "comeback", "evening"), momentTags(BuddyMood.ANGRY, true, false, 18, 3))
    }

    @Test
    fun anAngryBuddyWithNothingOverdueAsksForAComeback() {
        assertEquals(listOf("slipping", "comeback", "morning"), momentTags(BuddyMood.ANNOYED, false, true, 9, 0))
    }

    @Test
    fun aGoodDayWithAStreakMentionsTheStreakFirst() {
        assertEquals(listOf("streak", "great", "steady"), momentTags(BuddyMood.PROUD, false, false, 14, 8))
        assertEquals(listOf("great", "steady", "evening"), momentTags(BuddyMood.HAPPY, false, false, 19, 2))
    }

    @Test
    fun theTimeOfDayTagFollowsThePlanAndTheHour() {
        assertEquals("morning", momentTags(BuddyMood.OKAY, false, true, 9, 0).last())
        assertEquals("morning", momentTags(BuddyMood.OKAY, false, false, 8, 0).last())
        assertEquals("evening", momentTags(BuddyMood.OKAY, false, false, 17, 0).last())
        assertEquals(listOf("steady"), momentTags(BuddyMood.OKAY, false, false, 14, 0))
    }

    @Test
    fun pickingFollowsTheTags() {
        val picked = pickQuote(all, listOf("great"), emptyMap(), today, Random(1))
        assertEquals(great1, picked)
    }

    @Test
    fun aQuoteShownInTheLast30DaysIsNotPickedWhileAFreshOneExists() {
        val shown = mapOf(late1.key to today.minusDays(5))
        repeat(40) { seed ->
            val picked = pickQuote(listOf(late1, late2), listOf("late"), shown, today, Random(seed))
            assertEquals(late2, picked)
        }
    }

    @Test
    fun aQuoteComesBackAfter30Days() {
        val shown = mapOf(late1.key to today.minusDays(30), late2.key to today.minusDays(3))
        repeat(20) { seed -> assertEquals(late1, pickQuote(listOf(late1, late2), listOf("late"), shown, today, Random(seed))) }
        val tooSoon = mapOf(late1.key to today.minusDays(29), late2.key to today.minusDays(3))
        assertEquals(late1, pickQuote(listOf(late1, late2), listOf("late"), tooSoon, today, Random(1))) // pool used up: least recent
    }

    @Test
    fun whenTheFirstTagIsUsedUpTheNextTagIsTried() {
        val shown = mapOf(late1.key to today.minusDays(1))
        val picked = pickQuote(listOf(late1, great1), listOf("late", "great"), shown, today, Random(2))
        assertEquals(great1, picked)
    }

    @Test
    fun withNoFreshQuoteTheLeastRecentlyShownIsUsed() {
        val shown = mapOf(late1.key to today.minusDays(2), late2.key to today.minusDays(9))
        assertEquals(late2, pickQuote(listOf(late1, late2), listOf("late"), shown, today, Random(3)))
    }

    @Test
    fun withoutSourcedQuotesOnlyBuddySpeaks() {
        repeat(20) { seed ->
            val picked = pickQuote(all, listOf("late"), emptyMap(), today, Random(seed), allowSourced = false)
            assertEquals(buddyLate, picked)
        }
    }

    @Test
    fun anEmptyPoolGivesNull() {
        assertNull(pickQuote(emptyList(), listOf("late"), emptyMap(), today, Random(1)))
        assertNull(pickQuote(listOf(late1), listOf("late"), emptyMap(), today, Random(1), allowSourced = false))
    }

    @Test
    fun creditNamesTheSourceOrJustBuddy() {
        assertEquals("Seneca, Letters", late1.credit)
        assertEquals("Buddy", buddyLate.credit)
        assertEquals("Proverb", Quote("x", "Proverb", "Proverb", listOf("late")).credit)
        assertTrue(buddyLate.isBuddy)
        assertFalse(late1.isBuddy)
        assertNotNull(late1.key)
    }
}
