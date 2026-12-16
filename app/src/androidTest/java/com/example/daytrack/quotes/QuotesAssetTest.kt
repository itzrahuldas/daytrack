package com.example.daytrack.quotes

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the bundled assets/quotes.json: well formed, tagged, no duplicates, 40 Buddy lines, no empty source. */
class QuotesAssetTest {
    private val validTags = setOf("great", "steady", "slipping", "late", "comeback", "morning", "evening", "streak")

    private val quotes: List<Quote> by lazy {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        parseQuotes(context.assets.open("quotes.json").bufferedReader().use { it.readText() })
    }

    @Test
    fun theFileHasAbout150QuotesWith40OfBuddysOwn() {
        assertTrue("only ${quotes.size} quotes", quotes.size >= 120)
        assertEquals(40, quotes.count { it.isBuddy })
    }

    @Test
    fun everyQuoteHasTextAuthorSourceAndKnownTags() {
        for (q in quotes) {
            assertTrue(q.text.isNotBlank() && q.author.isNotBlank() && q.source.isNotBlank())
            assertTrue(q.tags.isNotEmpty() && q.tags.all { it in validTags })
            assertTrue("too long: ${q.text}", q.text.length <= 200)
        }
    }

    @Test
    fun noQuoteIsListedTwiceAndEveryTagHasEnoughOfThem() {
        assertEquals(quotes.size, quotes.map { it.key }.toSet().size)
        for (tag in validTags) assertTrue("tag $tag", quotes.count { tag in it.tags } >= 10)
    }
}
