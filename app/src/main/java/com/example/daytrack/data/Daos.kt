package com.example.daytrack.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

@Dao
interface DayDao {
    @Query("SELECT * FROM day WHERE date = :date")
    fun observe(date: LocalDate): Flow<Day?>

    @Query("SELECT * FROM day WHERE date = :date")
    suspend fun get(date: LocalDate): Day?

    /** Returns the new row id, or -1 if the day already existed. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(day: Day): Long

    @Update
    suspend fun update(day: Day)

    @Query("UPDATE day SET planStatus = 'MISSED' WHERE date < :today AND planStatus = 'PENDING'")
    suspend fun markPastPlansMissed(today: LocalDate): Int

    @Query("SELECT * FROM day WHERE date BETWEEN :start AND :end")
    fun observeBetween(start: LocalDate, end: LocalDate): Flow<List<Day>>

    /** The [limit] days with a plan photo that was saved most recently. */
    @Query("SELECT * FROM day WHERE planPhotoPath IS NOT NULL ORDER BY planSavedAt DESC LIMIT :limit")
    suspend fun latestWithPhoto(limit: Int): List<Day>

    /** Deletes a day; its check-ins and review go with it (foreign keys cascade). */
    @Query("DELETE FROM day WHERE date = :date")
    suspend fun delete(date: LocalDate)

    /** Days after [today]: none exist unless the phone's clock was ahead once (see TimeSanityRunner). */
    @Query("SELECT date FROM day WHERE date > :today ORDER BY date")
    suspend fun datesAfter(today: LocalDate): List<LocalDate>

    @Query("UPDATE day SET planSavedAt = :now WHERE planSavedAt > :now")
    suspend fun clampPlanSavedAt(now: Instant): Int

    @Query("UPDATE day SET planCapturedAt = :now WHERE planCapturedAt > :now")
    suspend fun clampPlanCapturedAt(now: Instant): Int

    /** The oldest recorded date, or null when there are no days. */
    @Query("SELECT MIN(date) FROM day")
    suspend fun firstDate(): LocalDate?

    /** All days up to and including [date], newest first. */
    @Query("SELECT * FROM day WHERE date <= :date ORDER BY date DESC")
    suspend fun getUpTo(date: LocalDate): List<Day>
}

@Dao
interface CheckInDao {
    @Query("SELECT * FROM check_in WHERE date = :date ORDER BY slotTime")
    fun observeForDate(date: LocalDate): Flow<List<CheckIn>>

    @Query("SELECT * FROM check_in WHERE date = :date ORDER BY slotTime")
    suspend fun getForDate(date: LocalDate): List<CheckIn>

    @Query("SELECT * FROM check_in WHERE id = :id")
    suspend fun get(id: Long): CheckIn?

    /** Rows that clash with the unique (date, slotTime) index are silently skipped. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<CheckIn>)

    @Update
    suspend fun update(item: CheckIn)

    @Query("DELETE FROM check_in WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE check_in SET status = 'MISSED' WHERE date < :today AND status = 'PENDING'")
    suspend fun markPastMissed(today: LocalDate): Int

    @Query("UPDATE check_in SET status = 'SKIPPED' WHERE date = :date AND status = 'PENDING'")
    suspend fun skipPending(date: LocalDate): Int

    @Query("UPDATE check_in SET doneAt = :now WHERE doneAt > :now")
    suspend fun clampDoneAt(now: Instant): Int

    @Query("UPDATE check_in SET photoCapturedAt = :now WHERE photoCapturedAt > :now")
    suspend fun clampPhotoCapturedAt(now: Instant): Int

    @Query("SELECT * FROM check_in WHERE date BETWEEN :start AND :end ORDER BY date, slotTime")
    fun observeBetween(start: LocalDate, end: LocalDate): Flow<List<CheckIn>>

    @Query("SELECT * FROM check_in WHERE date BETWEEN :start AND :end ORDER BY date, slotTime")
    suspend fun getBetween(start: LocalDate, end: LocalDate): List<CheckIn>

    @Query("SELECT * FROM check_in WHERE date <= :date")
    suspend fun getUpTo(date: LocalDate): List<CheckIn>

    /** The [limit] check-ins with a photo that was saved most recently. */
    @Query("SELECT * FROM check_in WHERE photoPath IS NOT NULL ORDER BY doneAt DESC LIMIT :limit")
    suspend fun latestWithPhoto(limit: Int): List<CheckIn>
}

@Dao
interface ReviewDao {
    @Query("SELECT * FROM review WHERE date = :date")
    fun observe(date: LocalDate): Flow<Review?>

    @Query("SELECT * FROM review WHERE date = :date")
    suspend fun get(date: LocalDate): Review?

    /** Insert or overwrite the review for its date. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(review: Review)

    @Query("SELECT * FROM review WHERE date BETWEEN :start AND :end")
    fun observeBetween(start: LocalDate, end: LocalDate): Flow<List<Review>>

    @Query("SELECT * FROM review WHERE date <= :date")
    suspend fun getUpTo(date: LocalDate): List<Review>

    @Query("UPDATE review SET savedAt = :now WHERE savedAt > :now")
    suspend fun clampSavedAt(now: Instant): Int
}

@Dao
interface AlarmLogDao {
    @Insert
    suspend fun insert(log: AlarmLog): Long

    @Update
    suspend fun update(log: AlarmLog)

    @Query("SELECT * FROM alarm_log ORDER BY id DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<AlarmLog>>

    /** The newest [limit] rows, newest first, read once (for "Copy log"). */
    @Query("SELECT * FROM alarm_log ORDER BY id DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<AlarmLog>

    /** The newest row for exactly this alarm, or null. */
    @Query("SELECT * FROM alarm_log WHERE type = :type AND `key` = :key AND scheduledFor = :scheduledFor ORDER BY id DESC LIMIT 1")
    suspend fun find(type: String, key: String, scheduledFor: Instant): AlarmLog?

    /** Marks older, never-fired schedule rows for the same alarm as replaced by a new trigger time. */
    @Query(
        "UPDATE alarm_log SET note = 'replaced' WHERE type = :type AND `key` = :key " +
            "AND firedAt IS NULL AND note LIKE 'scheduled%' AND scheduledFor != :keep",
    )
    suspend fun markReplaced(type: String, key: String, keep: Instant): Int

    /** Keeps only the newest [keep] rows. */
    @Query("DELETE FROM alarm_log WHERE id NOT IN (SELECT id FROM alarm_log ORDER BY id DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    /** A row cannot have fired after now. [mark] is added to its note so the correction stays visible. */
    @Query("UPDATE alarm_log SET firedAt = :now, note = COALESCE(note, '') || :mark WHERE firedAt > :now")
    suspend fun clampFiredAt(now: Instant, mark: String): Int

    /** How many test alarms have actually fired (proves alarms and notifications work on this phone). */
    @Query("SELECT COUNT(*) FROM alarm_log WHERE type IN ('TEST_MORNING', 'TEST_CHECK_IN', 'TEST_REVIEW') AND firedAt IS NOT NULL")
    fun observeFiredTestCount(): Flow<Int>
}

/** The most recent day a quote was shown. */
data class QuoteLastShown(val quoteKey: String, val lastShown: LocalDate)

@Dao
interface QuoteHistoryDao {
    @Insert
    suspend fun insert(row: QuoteHistory)

    @Query("SELECT quoteKey, MAX(shownOn) AS lastShown FROM quote_history GROUP BY quoteKey")
    suspend fun lastShown(): List<QuoteLastShown>

    /** Rows older than [before] are no longer needed once the 30 days have passed. */
    @Query("DELETE FROM quote_history WHERE shownOn < :before")
    suspend fun deleteBefore(before: LocalDate)

    /** A quote cannot have been shown after today; such rows would keep it out of the pool for a month. */
    @Query("DELETE FROM quote_history WHERE shownOn > :today")
    suspend fun deleteAfter(today: LocalDate): Int
}

@Dao
interface DiamondDao {
    /** The whole ledger, oldest first. */
    @Query("SELECT * FROM diamond_ledger ORDER BY date, id")
    suspend fun all(): List<DiamondEntry>

    /** The whole ledger, newest first (for the Diamonds screen). */
    @Query("SELECT * FROM diamond_ledger ORDER BY date DESC, id DESC")
    fun observeAll(): Flow<List<DiamondEntry>>

    /** The diamonds in hand: the sum of the ledger. */
    @Query("SELECT COALESCE(SUM(`change`), 0) FROM diamond_ledger")
    fun observeBalance(): Flow<Int>

    @Query("SELECT COALESCE(SUM(`change`), 0) FROM diamond_ledger")
    suspend fun balance(): Int

    /** Dates between [start] and [end] that a diamond saved. */
    @Query("SELECT date FROM diamond_ledger WHERE reason = 'USED' AND date BETWEEN :start AND :end")
    fun observeUsedBetween(start: LocalDate, end: LocalDate): Flow<List<LocalDate>>

    /** A row that clashes with the unique (date, reason) index is skipped. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entry: DiamondEntry): Long

    @Query("DELETE FROM diamond_ledger WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface OcrDao {
    @Query("SELECT * FROM ocr_text WHERE photoPath = :path")
    suspend fun get(path: String): OcrText?

    @Query("SELECT photoPath FROM ocr_text")
    suspend fun allPaths(): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(text: OcrText)

    /** Delete before insert: a REPLACE would not fire the triggers that keep the search index in step. */
    @Query("DELETE FROM ocr_text WHERE photoPath = :path")
    suspend fun delete(path: String)

    /** Rows whose text matches the full-text [query] (see ftsQuery), newest day first. */
    @Query(
        "SELECT * FROM ocr_text WHERE rowid IN (SELECT rowid FROM ocr_text_fts WHERE ocr_text_fts MATCH :query) " +
            "ORDER BY date DESC, recognizedAt DESC LIMIT :limit",
    )
    suspend fun search(query: String, limit: Int): List<OcrText>

    @Query("SELECT COUNT(*) FROM ocr_text")
    fun observeCount(): Flow<Int>
}

@Dao
interface PlanTaskDao {
    @Query("SELECT * FROM plan_task WHERE date = :date ORDER BY position, id")
    fun observe(date: LocalDate): Flow<List<PlanTask>>

    @Query("SELECT * FROM plan_task WHERE date = :date ORDER BY position, id")
    suspend fun getForDate(date: LocalDate): List<PlanTask>

    @Query("SELECT * FROM plan_task WHERE id = :id")
    suspend fun get(id: Long): PlanTask?

    @Insert
    suspend fun insert(task: PlanTask): Long

    @Update
    suspend fun update(task: PlanTask)

    @Query("DELETE FROM plan_task WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM plan_task WHERE date BETWEEN :start AND :end ORDER BY date, position, id")
    suspend fun getBetween(start: LocalDate, end: LocalDate): List<PlanTask>

    /** Removes the tasks read from the photo that are not done yet (a retaken photo is read again). */
    @Query("DELETE FROM plan_task WHERE date = :date AND source = 'OCR' AND done = 0")
    suspend fun deleteOpenOcrTasks(date: LocalDate)
}
