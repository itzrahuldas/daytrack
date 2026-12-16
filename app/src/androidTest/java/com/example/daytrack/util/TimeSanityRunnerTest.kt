package com.example.daytrack.util

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.daytrack.alarm.AlarmLogger
import com.example.daytrack.data.AlarmLog
import com.example.daytrack.data.AppDatabase
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.QuoteHistory
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Runs on the phone against an in-memory database and a temporary settings file: the database half of TimeSanity. */
class TimeSanityRunnerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 16)
    private val now = ZonedDateTime.of(today, LocalTime.of(15, 8), zone)
    private val clock = Clock.fixed(now.toInstant(), zone)
    private val tomorrow = today.plusDays(1)
    private val inTwoDays = today.plusDays(2)

    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsStore
    private lateinit var runner: TimeSanityRunner
    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private var elapsed = 1_000L

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        file = File(context.cacheDir, "time-sanity-test-${System.nanoTime()}.preferences_pb")
        settings = SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { file })
        runner = TimeSanityRunner(db, settings, AlarmLogger(db.alarmLogDao(), clock), clock, ElapsedClock { elapsed })
    }

    @After
    fun close() {
        db.close()
        scope.cancel()
        file.delete()
    }

    private fun seedFutureData() = runBlocking {
        db.dayDao().insertIgnore(Day(date = today, planStatus = Status.DONE))
        db.dayDao().insertIgnore(Day(date = tomorrow, planStatus = Status.PENDING)) // empty: nothing of mine
        db.checkInDao().insertIgnore(listOf(CheckIn(date = tomorrow, slotTime = LocalTime.of(12, 30), label = "Before lunch")))
        db.dayDao().insertIgnore(Day(date = inTwoDays, planStatus = Status.DONE, planPhotoPath = "/p/plan.jpg")) // holds a photo
        db.quoteHistoryDao().insert(QuoteHistory(quoteKey = "a: b", shownOn = tomorrow))
        db.quoteHistoryDao().insert(QuoteHistory(quoteKey = "c: d", shownOn = today))
        db.alarmLogDao().insert(AlarmLog(type = "CHECK_IN", key = "12:30", scheduledFor = now.toInstant(), firedAt = now.toInstant().plusSeconds(86_400)))
    }

    @Test
    fun futureRowsAreCorrectedAndEverythingIsLogged() = runBlocking {
        seedFutureData()
        val corrections = runner.run("test")

        assertNull(db.dayDao().get(tomorrow)) // the empty future day is gone, its check-in with it
        assertTrue(db.checkInDao().getForDate(tomorrow).isEmpty())
        assertNotNull(db.dayDao().get(inTwoDays)) // the day with a photo is kept
        assertNotNull(db.dayDao().get(today))
        assertEquals(listOf("c: d"), db.quoteHistoryDao().lastShown().map { it.quoteKey })
        assertEquals(0, db.alarmLogDao().latest(100).count { it.firedAt != null && it.firedAt!!.isAfter(now.toInstant()) })

        val log = db.alarmLogDao().latest(100).filter { it.type == AlarmLogger.TYPE_TIME_SANITY }
        assertEquals(corrections, log.size)
        assertTrue(log.all { it.note!!.startsWith("test: ") })
        assertTrue(log.none { it.note!!.contains("[time corrected") }) // its own rows are not "corrected"
        assertTrue(log.any { it.key == "day $inTwoDays" && it.note!!.contains("KEPT") })
    }

    @Test
    fun aSecondRunFindsNothingNew() = runBlocking {
        seedFutureData()
        runner.run("first")
        // The kept day (it holds a photo) is reported again; nothing else is.
        val again = db.alarmLogDao().latest(100).size.let { runner.run("second") }
        assertEquals(1, again)
    }

    @Test
    fun aPassFromAClockThatWasADayAheadIsRemovedAtAppStart() = runBlocking {
        // Used when the clock read tomorrow 12:52 and the elapsed clock read 9,000,000; the phone then restarted
        // (elapsed is 1,000 now) and the clock is right again.
        val then = ZonedDateTime.of(tomorrow, LocalTime.of(12, 52), zone)
        settings.useEmergencyPass(then, elapsedNow = 9_000_000L)
        assertNotNull(settings.settings.first().emergency.until)

        runner.run("app start")
        val pass = settings.settings.first().emergency
        assertNull(pass.until)
        assertNull(pass.date)
        assertNull(pass.startedElapsedMs)
        assertEquals(0, pass.count)
    }

    @Test
    fun aRunningPassIsLeftAlone() = runBlocking {
        // Used a minute ago by the elapsed clock (elapsed 1,000 then, 61,000 now).
        settings.useEmergencyPass(now.minusMinutes(1), elapsedNow = 1_000L)
        elapsed = 61_000L
        runner.run("TIME_SET")
        assertNotNull(settings.settings.first().emergency.until)
    }

    @Test
    fun ensureDayNeverCreatesAFutureDay() = runBlocking {
        val repository = DayRepository(db, settings, clock)
        repository.ensureDay(tomorrow)
        assertNull(db.dayDao().get(tomorrow))
        repository.ensureDay(today)
        assertNotNull(db.dayDao().get(today))
    }
}
