package com.example.daytrack.util

import androidx.room.withTransaction
import com.example.daytrack.alarm.AlarmLogger
import com.example.daytrack.data.AppDatabase
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.Status
import com.example.daytrack.data.TaskSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZonedDateTime

/**
 * The clock sanity check. If the phone's date or time was moved ahead, the app may have saved times and days that lie
 * in the future; when the clock is right again they would block things for hours or days (an emergency pass that
 * keeps the focus lock off, a "recent" quote that cannot be shown, a day that never rolls over). This finds them and
 * corrects them, and writes one AlarmLog row (type TIME_SANITY) for every correction.
 *
 * Runs on every app start and after TIME_SET, TIMEZONE_CHANGED and a restart (BootReceiver). The rules for settings
 * are pure ([settingsFixes]); this class applies them and does the same for the database:
 * - a Day row after today is deleted only if it holds nothing of mine (no photo, no review, nothing done or typed);
 *   otherwise it is kept and the log says so;
 * - saved-at times (plan, check-in, review) and AlarmLog fired-at times after now are set to now;
 * - quote history rows after today are deleted.
 */
class TimeSanityRunner(
    private val db: AppDatabase,
    private val settingsStore: SettingsStore,
    private val logger: AlarmLogger,
    private val clock: Clock,
    private val elapsed: ElapsedClock,
) {
    private val mutex = Mutex()

    /** Runs the check; [reason] ("app start", "TIME_SET", ...) goes into every log row. Returns the corrections made. */
    suspend fun run(reason: String): Int = mutex.withLock {
        val now = ZonedDateTime.now(clock)
        // The log rows are written at the end: written earlier they would be "fired after now" themselves (the clock keeps
        // moving) and the AlarmLog clamp below would correct them.
        val notes = mutableListOf<Pair<String, String>>()
        fun corrected(key: String, note: String) {
            notes += key to "$reason: $note"
        }

        for (fix in settingsFixes(settingsStore.settings.first(), now, elapsed.millis())) {
            settingsStore.applyTimeFix(fix)
            corrected("settings", fix.note)
        }

        val today = now.toLocalDate()
        val nowInstant = now.toInstant()
        val dayDao = db.dayDao()
        val checkInDao = db.checkInDao()
        val reviewDao = db.reviewDao()
        val planTaskDao = db.planTaskDao()

        for (date in dayDao.datesAfter(today)) {
            val day = dayDao.get(date) ?: continue
            val checkIns = checkInDao.getForDate(date)
            val untouched = setOf(Status.PENDING, Status.HOLIDAY)
            val holdsMyData = day.planPhotoPath != null || day.daySkipped || day.planStatus !in untouched ||
                checkIns.any { it.photoPath != null || it.status !in untouched } ||
                reviewDao.get(date) != null || planTaskDao.getForDate(date).any { it.source == TaskSource.MANUAL }
            if (holdsMyData) {
                corrected("day $date", "day after today holds photos, a review or typed data, so it was KEPT (check it by hand)")
            } else {
                db.withTransaction { dayDao.delete(date) } // check-ins, review and plan tasks follow (cascade)
                corrected("day $date", "empty day after today deleted")
            }
        }

        val clamped = dayDao.clampPlanSavedAt(nowInstant) + dayDao.clampPlanCapturedAt(nowInstant) +
            checkInDao.clampDoneAt(nowInstant) + checkInDao.clampPhotoCapturedAt(nowInstant) + reviewDao.clampSavedAt(nowInstant)
        if (clamped > 0) corrected("timestamps", "$clamped saved-at time(s) in the future set to now")

        val logRows = db.alarmLogDao().clampFiredAt(nowInstant, " [time corrected: it was after now]")
        if (logRows > 0) corrected("alarm log", "$logRows log row(s) that 'fired' in the future set to now")

        val quoteRows = db.quoteHistoryDao().deleteAfter(today)
        if (quoteRows > 0) corrected("quote history", "$quoteRows quote row(s) dated after today deleted")

        notes.forEach { (key, note) -> logger.event(AlarmLogger.TYPE_TIME_SANITY, key, note) }
        notes.size
    }
}
