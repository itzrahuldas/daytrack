package com.example.daytrack.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTasksTest {
    @Test
    fun oneTaskPerLineInOrder() {
        assertEquals(listOf("Study DSA", "Gym", "Call mom"), splitPlanTasks("Study DSA\nGym\nCall mom"))
    }

    @Test
    fun emptyAndBlankLinesAreDropped() {
        assertEquals(listOf("Study DSA", "Gym"), splitPlanTasks("\n  \nStudy DSA\n\n   \nGym\n"))
        assertTrue(splitPlanTasks("").isEmpty())
        assertTrue(splitPlanTasks("   \n \n").isEmpty())
    }

    @Test
    fun timeOnlyLinesAreDropped() {
        val text = "9:00\nStudy DSA\n10.30\n12 pm\n1:00 - 2:30\n3 to 4\n5-6\nGym"
        assertEquals(listOf("Study DSA", "Gym"), splitPlanTasks(text))
    }

    @Test
    fun aLineThatHasATimeAndAWordStaysWhole() {
        assertEquals(listOf("9:00 Study DSA", "Lunch at 1"), splitPlanTasks("9:00 Study DSA\nLunch at 1"))
    }

    @Test
    fun linesWithNoLetterOrDigitAreDropped() {
        assertEquals(listOf("Gym"), splitPlanTasks("-----\n***\n...\nGym\n~~"))
    }

    @Test
    fun bulletsAndNumbersAreRemoved() {
        val text = "- Study DSA\n* Gym\n• Call mom\n1. Read\n2) Write\n[ ] Pay rent\n[x] Cook\n-Walk"
        assertEquals(listOf("Study DSA", "Gym", "Call mom", "Read", "Write", "Pay rent", "Cook", "Walk"), splitPlanTasks(text))
    }

    @Test
    fun aBulletBeforeATimeLeavesNothing() {
        assertTrue(splitPlanTasks("- 9:00\n1. 10:30").isEmpty())
    }

    @Test
    fun aNumberThatIsPartOfTheTaskIsKept() {
        assertEquals(listOf("2 hours of DSA", "10.30 gym"), splitPlanTasks("2 hours of DSA\n10.30 gym"))
    }

    @Test
    fun repeatedLinesAreKeptOnceIgnoringCase() {
        // The first spelling is the one kept.
        assertEquals(listOf("Gym", "read"), splitPlanTasks("Gym\nread\nGYM\nRead"))
    }

    @Test
    fun windowsLineEndingsAndOddSpacesAreHandled() {
        assertEquals(listOf("Study DSA", "Gym"), splitPlanTasks("  Study DSA  \r\nGym\r\n"))
    }

    @Test
    fun aVeryLongLineIsCut() {
        val task = splitPlanTasks("a".repeat(500)).single()
        assertEquals(200, task.length)
    }

    @Test
    fun atMostSixtyTasksAreReturned() {
        val text = (1..100).joinToString("\n") { "Task number $it" }
        val tasks = splitPlanTasks(text)
        assertEquals(MAX_PLAN_TASKS, tasks.size)
        assertEquals("Task number 1", tasks.first())
    }
}
