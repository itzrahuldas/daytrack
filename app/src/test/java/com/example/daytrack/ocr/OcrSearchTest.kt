package com.example.daytrack.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrSearchTest {
    @Test
    fun wordsAreLettersAndDigitsInLowerCase() {
        assertEquals(listOf("dsa", "study", "2"), searchWords("DSA, study! 2"))
        assertEquals(emptyList<String>(), searchWords("  ,.; "))
    }

    @Test
    fun aQueryMakesEveryWordAPrefixAndRequiresAll() {
        assertEquals("\"dsa*\"", ftsQuery("DSA"))
        assertEquals("\"dsa*\" \"study*\"", ftsQuery("dsa study"))
    }

    @Test
    fun anEmptyEntryGivesNoQuery() {
        assertNull(ftsQuery(""))
        assertNull(ftsQuery("   "))
        assertNull(ftsQuery("!!!"))
    }

    @Test
    fun searchOperatorsAndQuotesCannotBreakTheQuery() {
        assertEquals("\"or*\" \"dsa*\"", ftsQuery("OR dsa"))
        assertEquals("\"near*\" \"x*\"", ftsQuery("NEAR(x"))
        assertEquals("\"drop*\" \"table*\"", ftsQuery("\"drop\"; table*"))
    }

    @Test
    fun accentedLettersStayInsideTheWord() {
        assertEquals(listOf("caf\u00e9", "na\u00efve"), searchWords("Caf\u00e9, NA\u00cfVE"))
        // A letter with a combining accent (e + U+0301) is one word, not two.
        assertEquals(listOf("cafe\u0301"), searchWords("cafe\u0301"))
    }

    private val lines = listOf("Morning plan", "Study DSA for 2 hours", "Gym at 6", "Revise DSA notes and graphs")

    @Test
    fun theMatchingLineHasEveryWord() {
        assertEquals("Study DSA for 2 hours", matchingLine(lines, "dsa"))
        assertEquals("Revise DSA notes and graphs", matchingLine(lines, "dsa graphs"))
    }

    @Test
    fun withoutALineHavingAllWordsTheFirstWithAnyWordIsUsed() {
        assertEquals("Gym at 6", matchingLine(lines, "gym swimming"))
    }

    @Test
    fun withNoMatchTheFirstNonBlankLineIsUsed() {
        assertEquals("Morning plan", matchingLine(lines, "zebra"))
        assertEquals("First", matchingLine(listOf("", "  ", "First"), "zebra"))
        assertEquals("", matchingLine(emptyList(), "dsa"))
    }

    @Test
    fun matchingIgnoresCaseAndTrims() {
        assertEquals("Study DSA", matchingLine(listOf("  Study DSA  "), "dSa"))
    }

    @Test
    fun linesSurviveTheJsonRoundTrip() {
        val original = listOf("Study DSA", "He said \"hi\"", "back\\slash", "tab\there", "two\nlines", "café ✓", "", "ctrl\u0001x")
        assertEquals(original, decodeLines(encodeLines(original)))
    }

    @Test
    fun theJsonIsAnArrayOfStrings() {
        assertEquals("[\"a\",\"b c\"]", encodeLines(listOf("a", "b c")))
        assertEquals("[]", encodeLines(emptyList()))
        assertEquals(emptyList<String>(), decodeLines("[]"))
        assertEquals(listOf("a", "b"), decodeLines(" [ \"a\" , \"b\" ] "))
    }

    @Test
    fun brokenJsonGivesAnEmptyList() {
        assertEquals(emptyList<String>(), decodeLines(""))
        assertEquals(emptyList<String>(), decodeLines("not json"))
        assertEquals(emptyList<String>(), decodeLines("[\"unclosed]"))
        assertEquals(emptyList<String>(), decodeLines("[1,2]"))
    }
}
