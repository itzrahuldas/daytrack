package com.example.daytrack.quotes

import android.content.Context
import com.example.daytrack.data.QuoteHistory
import com.example.daytrack.data.QuoteHistoryDao
import com.example.daytrack.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random

/** How long the quote on Today stays, unless the moment changes first. */
private const val QUOTE_HOURS = 3L

/**
 * Reads assets/quotes.json (bundled; nothing comes from the internet) and keeps the quote history in the database.
 * The picking rules are the pure [pickQuote].
 */
class QuoteKeeper(
    private val context: Context,
    private val dao: QuoteHistoryDao,
    private val settingsStore: SettingsStore,
    private val clock: Clock,
) {
    private val lock = Mutex()

    private val all: List<Quote> by lazy {
        val text = context.assets.open("quotes.json").bufferedReader().use { it.readText() }
        parseQuotes(text)
    }

    /** The quote for Today's card: the same for up to 3 hours while the moment ([tags]) stays the same. */
    suspend fun current(tags: List<String>, now: Instant = clock.instant()): Quote? = lock.withLock {
        withContext(Dispatchers.IO) {
            val settings = settingsStore.settings.first()
            val tagsKey = tags.joinToString(",")
            val stored = settings.currentQuote?.split('|')
            if (stored != null && stored.size == 3 && stored[2] == tagsKey) {
                val at = stored[1].toLongOrNull()?.let(Instant::ofEpochMilli)
                if (at != null && Duration.between(at, now) < Duration.ofHours(QUOTE_HOURS)) {
                    all.firstOrNull { it.key == stored[0] }?.let { return@withContext it }
                }
            }
            val picked = pick(tags, settings.includeQuotes, LocalDate.now(clock)) ?: return@withContext null
            settingsStore.setCurrentQuote("${picked.key}|${now.toEpochMilli()}|$tagsKey")
            picked
        }
    }

    /** A quote for a nudge (it may be Buddy's own line when [includeSourced] is false). It is recorded as shown. */
    suspend fun next(tags: List<String>, includeSourced: Boolean): Quote? = lock.withLock {
        withContext(Dispatchers.IO) { pick(tags, includeSourced, LocalDate.now(clock)) }
    }

    private suspend fun pick(tags: List<String>, includeSourced: Boolean, today: LocalDate): Quote? {
        val shown = dao.lastShown().associate { it.quoteKey to it.lastShown }
        val picked = pickQuote(all, tags, shown, today, Random.Default, includeSourced) ?: return null
        dao.insert(QuoteHistory(quoteKey = picked.key, shownOn = today))
        dao.deleteBefore(today.minusDays(NO_REPEAT_DAYS * 2L))
        return picked
    }
}

/** Parses the quotes.json text: an array of {text, author, source, tags}. */
fun parseQuotes(json: String): List<Quote> {
    val array = JSONArray(json)
    return (0 until array.length()).map { index ->
        val o = array.getJSONObject(index)
        val tags = o.getJSONArray("tags")
        Quote(
            text = o.getString("text"),
            author = o.getString("author"),
            source = o.getString("source"),
            tags = (0 until tags.length()).map { tags.getString(it) },
        )
    }
}
