package com.example.daytrack.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Runs on the phone (or an emulator). Builds a version 1 database in a private test file, fills it like the real app
 * did, migrates it to version 2 with the hand-written [MIGRATION_1_2] and checks that no history is lost.
 * It never touches the real app database.
 */
class MigrationTest {
    private val testDb = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrating1To2KeepsEveryRowAndAddsTheNewColumns() {
        helper.createDatabase(testDb, 1).apply {
            // A finished day with photos, a day without any, a review, and an alarm log row.
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0)")
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-15', NULL, NULL, 'MISSED', 0)")
            execSQL("INSERT INTO check_in (date, slotTime, photoPath, doneAt, status, snoozeCount) VALUES ('2026-12-14', '10:00', '/p/c10.jpg', 2000, 'DONE', 0)")
            execSQL("INSERT INTO check_in (date, slotTime, photoPath, doneAt, status, snoozeCount) VALUES ('2026-12-14', '13:00', NULL, NULL, 'MISSED', 3)")
            execSQL("INSERT INTO review (date, rating, wentWell, slipped, notes, savedAt) VALUES ('2026-12-14', 4, 'good', 'late', 'n', 3000)")
            execSQL("INSERT INTO alarm_log (type, `key`, scheduledFor, firedAt, note) VALUES ('MORNING', '07:00', 4000, 4001, 'x')")
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 2, true, MIGRATION_1_2)

        db.query("SELECT date, planPhotoPath, planSavedAt, planStatus, planSource, planCapturedAt FROM day ORDER BY date").use {
            assertEquals(2, it.count)
            it.moveToFirst()
            assertEquals("2026-12-14", it.getString(0))
            assertEquals("/p/plan.jpg", it.getString(1))
            assertEquals(1000L, it.getLong(2))
            assertEquals("DONE", it.getString(3))
            assertEquals("CAMERA", it.getString(4)) // old photos were all taken with the camera
            assertEquals(1000L, it.getLong(5)) // capture time falls back to the saved time
            it.moveToNext()
            assertEquals("MISSED", it.getString(3))
            assertTrue(it.isNull(4)) // no photo, so no source
            assertTrue(it.isNull(5))
        }

        db.query("SELECT slotTime, photoPath, status, snoozeCount, label, photoSource, photoCapturedAt FROM check_in ORDER BY slotTime").use {
            assertEquals(2, it.count)
            it.moveToFirst()
            assertEquals("10:00", it.getString(0))
            assertEquals("/p/c10.jpg", it.getString(1))
            assertEquals("DONE", it.getString(2))
            assertEquals("", it.getString(4)) // old rows have no label
            assertEquals("CAMERA", it.getString(5))
            assertEquals(2000L, it.getLong(6))
            it.moveToNext()
            assertEquals("MISSED", it.getString(2))
            assertEquals(3, it.getInt(3))
            assertTrue(it.isNull(5))
            assertTrue(it.isNull(6))
        }

        db.query("SELECT rating, wentWell, slipped, notes FROM review").use {
            assertTrue(it.moveToFirst())
            assertEquals(4, it.getInt(0))
            assertEquals("good", it.getString(1))
            assertFalse(it.moveToNext())
        }
        db.query("SELECT count(*) FROM alarm_log").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
    }

    @Test
    fun theMigratedDatabaseOpensWithRoom() {
        helper.createDatabase(testDb, 1).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-14', NULL, NULL, 'PENDING', 0)")
            close()
        }
        helper.runMigrationsAndValidate(testDb, 2, true, MIGRATION_1_2).close()
    }

    @Test
    fun migrating2To3KeepsEveryRowAndDefaultsDaysToTheWeekdaySchedule() {
        helper.createDatabase(testDb, 2).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped, planSource, planCapturedAt) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0, 'CAMERA', 1000)")
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-15', NULL, NULL, 'MISSED', 1)")
            execSQL("INSERT INTO check_in (date, slotTime, photoPath, doneAt, status, snoozeCount, label) VALUES ('2026-12-14', '12:30', '/p/c.jpg', 2000, 'DONE', 0, 'Before lunch')")
            execSQL("INSERT INTO review (date, rating, wentWell, slipped, notes, savedAt) VALUES ('2026-12-14', 5, 'a', 'b', 'c', 3000)")
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 3, true, MIGRATION_2_3)

        db.query("SELECT date, planPhotoPath, planStatus, daySkipped, scheduleKind, scheduleSnapshot FROM day ORDER BY date").use {
            assertEquals(2, it.count)
            it.moveToFirst()
            assertEquals("2026-12-14", it.getString(0))
            assertEquals("/p/plan.jpg", it.getString(1))
            assertEquals("DONE", it.getString(2))
            assertEquals("WEEKDAY", it.getString(4))
            assertTrue(it.isNull(5)) // old days have no copy of the schedule
            it.moveToNext()
            assertEquals("MISSED", it.getString(2))
            assertEquals(1, it.getInt(3))
            assertEquals("WEEKDAY", it.getString(4))
        }
        db.query("SELECT slotTime, label, status FROM check_in").use {
            assertTrue(it.moveToFirst())
            assertEquals("12:30", it.getString(0))
            assertEquals("Before lunch", it.getString(1))
            assertEquals("DONE", it.getString(2))
        }
        db.query("SELECT rating FROM review").use {
            assertTrue(it.moveToFirst())
            assertEquals(5, it.getInt(0))
        }
    }

    @Test
    fun migratingAllTheWayFrom1To3Works() {
        helper.createDatabase(testDb, 1).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(testDb, 3, true, MIGRATION_1_2, MIGRATION_2_3)
        db.query("SELECT planSource, scheduleKind FROM day").use {
            assertTrue(it.moveToFirst())
            assertEquals("CAMERA", it.getString(0))
            assertEquals("WEEKDAY", it.getString(1))
        }
    }

    @Test
    fun aHolidayStatusCanBeStoredAfterTheMigration() {
        helper.createDatabase(testDb, 2).apply { close() }
        val db = helper.runMigrationsAndValidate(testDb, 3, true, MIGRATION_2_3)
        db.execSQL("INSERT INTO day (date, planStatus, daySkipped, scheduleKind) VALUES ('2026-12-20', 'HOLIDAY', 0, 'WEEKEND')")
        db.query("SELECT planStatus, scheduleKind FROM day").use {
            assertTrue(it.moveToFirst())
            assertEquals("HOLIDAY", it.getString(0))
            assertEquals("WEEKEND", it.getString(1))
        }
    }

    @Test
    fun migrating3To4AddsAnEmptyLedgerAndKeepsTheDays() {
        helper.createDatabase(testDb, 3).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped, scheduleKind) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0, 'WEEKDAY')")
            execSQL("INSERT INTO check_in (date, slotTime, photoPath, doneAt, status, snoozeCount, label) VALUES ('2026-12-14', '12:30', '/p/c.jpg', 2000, 'DONE', 0, 'Before lunch')")
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 4, true, MIGRATION_3_4)

        db.query("SELECT count(*) FROM diamond_ledger").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
        db.query("SELECT planStatus FROM day WHERE date = '2026-12-14'").use {
            assertTrue(it.moveToFirst())
            assertEquals("DONE", it.getString(0))
        }
        db.query("SELECT label FROM check_in").use {
            assertTrue(it.moveToFirst())
            assertEquals("Before lunch", it.getString(0))
        }
    }

    @Test
    fun theLedgerAllowsOneEarnedAndOneUsedRowPerDateOnly() {
        helper.createDatabase(testDb, 3).apply { close() }
        val db = helper.runMigrationsAndValidate(testDb, 4, true, MIGRATION_3_4)
        db.execSQL("INSERT INTO diamond_ledger (date, `change`, reason, createdAt) VALUES ('2026-12-10', 1, 'EARNED', 1)")
        db.execSQL("INSERT INTO diamond_ledger (date, `change`, reason, createdAt) VALUES ('2026-12-11', -1, 'USED', 2)")
        db.execSQL("INSERT OR IGNORE INTO diamond_ledger (date, `change`, reason, createdAt) VALUES ('2026-12-10', 1, 'EARNED', 3)")
        db.query("SELECT count(*), sum(`change`) FROM diamond_ledger").use {
            assertTrue(it.moveToFirst())
            assertEquals(2, it.getInt(0))
            assertEquals(0, it.getInt(1))
        }
    }

    @Test
    fun migratingAllTheWayFrom1To4Works() {
        helper.createDatabase(testDb, 1).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(testDb, 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        db.query("SELECT planSource, scheduleKind FROM day").use {
            assertTrue(it.moveToFirst())
            assertEquals("CAMERA", it.getString(0))
            assertEquals("WEEKDAY", it.getString(1))
        }
        db.query("SELECT count(*) FROM diamond_ledger").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrating4To5KeepsTheDaysAndAddsTheOcrTablesAndASearchIndex() {
        helper.createDatabase(testDb, 4).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped, scheduleKind) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0, 'WEEKDAY')")
            execSQL("INSERT INTO diamond_ledger (date, `change`, reason, createdAt) VALUES ('2026-12-10', 1, 'EARNED', 1)")
            close()
        }

        val db = helper.runMigrationsAndValidate(testDb, 5, true, MIGRATION_4_5)

        db.query("SELECT planStatus FROM day WHERE date = '2026-12-14'").use {
            assertTrue(it.moveToFirst())
            assertEquals("DONE", it.getString(0))
        }
        db.query("SELECT count(*) FROM diamond_ledger").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        // The new tables work: text goes in, the search index follows, a task can be stored.
        db.execSQL("INSERT INTO ocr_text (photoPath, date, isPlan, title, fullText, linesJson, recognizedAt) VALUES ('/p/plan.jpg', '2026-12-14', 1, 'Plan', 'Study DSA for two hours', '[\"Study DSA for two hours\"]', 5)")
        db.query("SELECT date FROM ocr_text WHERE rowid IN (SELECT rowid FROM ocr_text_fts WHERE ocr_text_fts MATCH 'dsa*')").use {
            assertTrue(it.moveToFirst())
            assertEquals("2026-12-14", it.getString(0))
        }
        db.execSQL("INSERT INTO plan_task (date, text, position, done, source) VALUES ('2026-12-14', 'Study DSA', 0, 0, 'OCR')")
        db.execSQL("PRAGMA foreign_keys = ON") // Room turns this on in the app; the test helper does not
        db.execSQL("DELETE FROM day WHERE date = '2026-12-14'")
        db.query("SELECT count(*) FROM plan_task").use { // deleting the day removes its tasks
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migratingAllTheWayFrom1To5Works() {
        helper.createDatabase(testDb, 1).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(testDb, 5, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
        db.query("SELECT planSource, scheduleKind FROM day").use {
            assertTrue(it.moveToFirst())
            assertEquals("CAMERA", it.getString(0))
            assertEquals("WEEKDAY", it.getString(1))
        }
        db.query("SELECT count(*) FROM ocr_text").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrating5To6KeepsEverythingAndAddsTheQuoteHistory() {
        helper.createDatabase(testDb, 5).apply {
            execSQL("INSERT INTO day (date, planPhotoPath, planSavedAt, planStatus, daySkipped, scheduleKind) VALUES ('2026-12-14', '/p/plan.jpg', 1000, 'DONE', 0, 'WEEKDAY')")
            close()
        }
        val db = helper.runMigrationsAndValidate(testDb, 6, true, MIGRATION_5_6)
        db.query("SELECT planStatus FROM day WHERE date = '2026-12-14'").use {
            assertTrue(it.moveToFirst())
            assertEquals("DONE", it.getString(0))
        }
        db.execSQL("INSERT INTO quote_history (quoteKey, shownOn) VALUES ('Seneca: x', '2026-12-16')")
        db.query("SELECT quoteKey, MAX(shownOn) FROM quote_history GROUP BY quoteKey").use {
            assertTrue(it.moveToFirst())
            assertEquals("2026-12-16", it.getString(1))
        }
    }
}
