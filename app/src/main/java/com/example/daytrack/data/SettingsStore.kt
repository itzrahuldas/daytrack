package com.example.daytrack.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.daytrack.focus.DEFAULT_LOCKED_APPS
import com.example.daytrack.focus.EmergencyPass
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.LocalTime

/** User-editable settings. The reminder times are in [schedule]; the defaults come from the project brief. */
data class Settings(
    val schedule: Schedule = Schedule(),
    val snoozeMinutes: Int = 15,
    val maxSnoozes: Int = 3,
    /** How long one morning alarm rings before it goes quiet (the next one comes after the repeat interval). */
    val ringMinutes: Int = 2,
    /** The date "Skip today" was switched on for, or null. It only applies on that date. */
    val skipTodayDate: LocalDate? = null,
    val setupDone: Boolean = false,
    /** The user says they added the app to Samsung's "Never sleeping apps" (it cannot be checked from code). */
    val samsungNeverSleepingConfirmed: Boolean = false,
    /** Package names of the apps the focus lock covers while a checkpoint is overdue. */
    val lockedApps: Set<String> = DEFAULT_LOCKED_APPS,
    /** The emergency passes used today and the running one. */
    val emergency: EmergencyPass = EmergencyPass(),
    /** Weekly automatic backup (Phase 10): on/off, the folder chosen once (a content address), the last backup time. */
    val autoBackupEnabled: Boolean = false,
    val autoBackupFolder: String? = null,
    val lastBackupAt: Instant? = null,
    /** When the app first looked at backups; "no backup yet" counts the 14 warning days from here. */
    val backupTrackingStart: Instant? = null,
    /** App lock (Phase 10): off by default. Minutes in the background before it locks (0 = immediately). */
    val appLockEnabled: Boolean = false,
    val appLockTimeoutMinutes: Int = 1,
    /** The Weekend schedule (Phase 11); [schedule] above is the Weekday one. */
    val weekendSchedule: Schedule = DEFAULT_WEEKEND_SCHEDULE,
    /** The days of the week that use [weekendSchedule]. */
    val weekendDays: Set<DayOfWeek> = DEFAULT_WEEKEND_DAYS,
    /** The holiday, or null. After its end date it stays here as a record and simply no longer matches today. */
    val holiday: Holiday? = null,
    /** Dates of fake history days made on the Debug screen (Phase 12), so they can be removed again. */
    val fakeDays: Set<LocalDate> = emptySet(),
    /** The last day the diamond notifications were posted for (they are posted once, at the first alarm of the next day). */
    val diamondNoticeThrough: LocalDate? = null,
    /** Read the text in diary photos (Phase 13). Off: no new recognition; text already read stays and stays searchable. */
    val ocrEnabled: Boolean = true,
    /** The one-time job that reads the photos taken before OCR existed has finished. */
    val ocrBackfillDone: Boolean = false,
    /** "Use wallpaper colours" (Phase 15): dynamic colour. Off by default, so the brand colours show. */
    val dynamicColor: Boolean = false,
    /** Settings > Advanced > Labs (Phase 16): parked features (OCR and Search). Off by default. */
    val labsEnabled: Boolean = false,
    /** Buddy's random nudges (Phase 17). */
    val nudgeFrequency: NudgeFrequency = NudgeFrequency.NORMAL,
    /** Quiet hours run from here to the morning alarm of the day: no nudges, Buddy sleeps. */
    val quietStart: LocalTime = LocalTime.of(22, 30),
    /** A quote may follow a nudge. */
    val includeQuotes: Boolean = true,
    /** The mood shown last, kept so Buddy moves at most one step every 30 minutes. */
    val moodMemory: com.example.daytrack.stats.MoodMemory? = null,
    /** How many nudges were planned for [nudgeDate], and how many in a row were dismissed without opening the app. */
    val nudgeDate: LocalDate? = null,
    val nudgeCount: Int = 0,
    val nudgeDismissedInRow: Int = 0,
    /** Milestone celebrations already shown, as "streakStartDate:7". */
    val celebrated: Set<String> = emptySet(),
    /** A celebration the app should show on Today ("streak:7" or "diamond"), until it is seen. */
    val pendingCelebration: String? = null,
    /** The quote on Today: "key|pickedAtMillis|tags". It changes after 3 hours or when the moment changes. */
    val currentQuote: String? = null,
    /** When the next Buddy nudge is planned (the middle of its 10-minute window), or null. */
    val nudgeAt: Instant? = null,
    /** The last check-in reminder shown, with the elapsed-time clock at that moment (guards the snooze gap). */
    val lastReminder: ReminderMark? = null,
) {
    /** Recognition runs only while Labs and "Read diary photos" are both on. */
    val ocrActive: Boolean get() = labsEnabled && ocrEnabled

    fun scheduleOf(kind: ScheduleKind): Schedule = if (kind == ScheduleKind.WEEKEND) weekendSchedule else schedule

    fun kindFor(date: LocalDate): ScheduleKind = scheduleKindFor(date, weekendDays)

    /** The schedule [date] would use if it started now. */
    fun scheduleFor(date: LocalDate): Schedule = scheduleOf(kindFor(date))

    fun isSkipToday(today: LocalDate): Boolean = skipTodayDate == today

    fun isHoliday(date: LocalDate): Boolean = holiday?.contains(date) == true

    /** The first date from [from] on that is not a holiday. */
    fun firstWorkingDateFrom(from: LocalDate): LocalDate {
        var date = from
        val h = holiday ?: return date
        if (date in h) date = h.end.plusDays(1)
        return date
    }
}

internal val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Reads and writes [Settings] in DataStore Preferences. Every setter saves immediately. */
class SettingsStore(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<Settings> = dataStore.data.map { it.toSettings() }

    suspend fun setSnoozeMinutes(value: Int) = put(SNOOZE_MINUTES, value)
    suspend fun setMaxSnoozes(value: Int) = put(MAX_SNOOZES, value)
    suspend fun setRingMinutes(value: Int) = put(RING_MINUTES, value)
    suspend fun setSetupDone(value: Boolean) = put(SETUP_DONE, value)
    suspend fun setSamsungNeverSleepingConfirmed(value: Boolean) = put(SAMSUNG_CONFIRMED, value)

    /**
     * Changes one of the two schedules. [change] gets the current one and returns the new one; slots are saved sorted,
     * without duplicate times and with cleaned labels. Reading and writing happen in one DataStore transaction.
     */
    suspend fun updateSchedule(kind: ScheduleKind, change: (Schedule) -> Schedule) {
        dataStore.edit { prefs ->
            val current = prefs.toSettings().scheduleOf(kind)
            val next = change(current).let { it.copy(slots = it.normalizedSlots()) }
            if (kind == ScheduleKind.WEEKEND) {
                prefs[WEEKEND_SCHEDULE] = encodeSchedule(next)
            } else {
                prefs[MORNING_START] = next.morningStart.toString()
                prefs[MORNING_INTERVAL] = next.morningIntervalMinutes
                prefs[MORNING_CUTOFF] = next.morningCutoff.toString()
                prefs[CHECK_IN_SLOTS] = encodeSlots(next.slots)
                prefs[REVIEW_TIME] = next.reviewTime.toString()
            }
        }
    }

    suspend fun setWeekendDays(days: Set<DayOfWeek>) = put(WEEKEND_DAYS, days.map { it.name }.toSet())

    suspend fun setFakeDays(dates: Set<LocalDate>) {
        dataStore.edit { prefs ->
            if (dates.isEmpty()) prefs.remove(FAKE_DAYS) else prefs[FAKE_DAYS] = dates.map { it.toString() }.toSet()
        }
    }

    /** Switching OCR on again also asks for another pass over photos taken while it was off. */
    suspend fun setOcrEnabled(value: Boolean) {
        dataStore.edit { prefs ->
            prefs[OCR_ENABLED] = value
            if (value) prefs[OCR_BACKFILL_DONE] = false
        }
    }

    suspend fun setOcrBackfillDone(value: Boolean) = put(OCR_BACKFILL_DONE, value)

    suspend fun setDynamicColor(value: Boolean) = put(DYNAMIC_COLOR, value)

    suspend fun setLabsEnabled(value: Boolean) {
        dataStore.edit { prefs ->
            prefs[LABS_ENABLED] = value
            // Switching Labs on while OCR is on asks for a pass over the photos taken meanwhile.
            if (value) prefs[OCR_BACKFILL_DONE] = false
        }
    }

    suspend fun setDiamondNoticeThrough(date: LocalDate) = put(DIAMOND_NOTICE_THROUGH, date.toString())

    suspend fun setNudgeFrequency(value: NudgeFrequency) = put(NUDGE_FREQUENCY, value.name)
    suspend fun setQuietStart(value: LocalTime) = put(QUIET_START, value.toString())
    suspend fun setIncludeQuotes(value: Boolean) = put(INCLUDE_QUOTES, value)

    suspend fun setMoodMemory(memory: com.example.daytrack.stats.MoodMemory) =
        put(MOOD_MEMORY, "${memory.mood.name}|${memory.since.toEpochMilli()}|${if (memory.overdue) 1 else 0}")

    /** Applies one correction found by the clock sanity check (see util/TimeSanity.kt). */
    suspend fun applyTimeFix(fix: com.example.daytrack.util.SettingsFix) {
        dataStore.edit { prefs ->
            when (fix) {
                is com.example.daytrack.util.SettingsFix.ClearEmergency -> {
                    prefs.remove(EMERGENCY_DATE); prefs.remove(EMERGENCY_COUNT); prefs.remove(EMERGENCY_UNTIL); prefs.remove(EMERGENCY_ELAPSED)
                }
                is com.example.daytrack.util.SettingsFix.ClearNudgeAt -> prefs.remove(NUDGE_AT)
                is com.example.daytrack.util.SettingsFix.ResetNudgeCounters -> {
                    prefs.remove(NUDGE_DATE); prefs[NUDGE_COUNT] = 0; prefs[NUDGE_DISMISSED] = 0
                }
                is com.example.daytrack.util.SettingsFix.ClampMoodSince ->
                    prefs[MOOD_MEMORY]?.let(::decodeMoodMemory)?.let {
                        prefs[MOOD_MEMORY] = "${it.mood.name}|${fix.to.toEpochMilli()}|${if (it.overdue) 1 else 0}"
                    }
                is com.example.daytrack.util.SettingsFix.ClearQuote -> prefs.remove(CURRENT_QUOTE)
                is com.example.daytrack.util.SettingsFix.ClearSkipToday -> prefs.remove(SKIP_TODAY_DATE)
                is com.example.daytrack.util.SettingsFix.ClampDiamondNotice -> prefs[DIAMOND_NOTICE_THROUGH] = fix.to.toString()
                is com.example.daytrack.util.SettingsFix.DropCelebrated -> prefs[CELEBRATED] = (prefs[CELEBRATED] ?: emptySet()) - fix.entries
                is com.example.daytrack.util.SettingsFix.ClearLastBackup -> prefs.remove(LAST_BACKUP)
                is com.example.daytrack.util.SettingsFix.ClampBackupStart -> prefs[BACKUP_TRACKING_START] = fix.to.toEpochMilli()
            }
        }
    }

    /** Remembers that a reminder for [checkInId] was shown at [elapsedMs] (SystemClock.elapsedRealtime()). */
    suspend fun setLastReminder(checkInId: Long, elapsedMs: Long) = put(LAST_REMINDER, "$checkInId|$elapsedMs")

    /** Saves the nudge counters of [date]. */
    suspend fun setNudgeCounters(date: LocalDate, count: Int, dismissedInRow: Int) {
        dataStore.edit { prefs ->
            prefs[NUDGE_DATE] = date.toString()
            prefs[NUDGE_COUNT] = count
            prefs[NUDGE_DISMISSED] = dismissedInRow
        }
    }

    suspend fun setNudgeAt(value: Instant?) {
        dataStore.edit { prefs -> if (value == null) prefs.remove(NUDGE_AT) else prefs[NUDGE_AT] = value.toEpochMilli() }
    }

    suspend fun setCurrentQuote(value: String) = put(CURRENT_QUOTE, value)

    suspend fun setCelebrated(value: Set<String>) = put(CELEBRATED, value)

    suspend fun setPendingCelebration(value: String?) {
        dataStore.edit { prefs -> if (value == null) prefs.remove(PENDING_CELEBRATION) else prefs[PENDING_CELEBRATION] = value }
    }

    /** Saves the holiday, or removes it when [holiday] is null. */
    suspend fun setHoliday(holiday: Holiday?) {
        dataStore.edit { prefs ->
            if (holiday == null) {
                prefs.remove(HOLIDAY_START); prefs.remove(HOLIDAY_END); prefs.remove(HOLIDAY_NOTE)
            } else {
                prefs[HOLIDAY_START] = holiday.start.toString()
                prefs[HOLIDAY_END] = holiday.end.toString()
                prefs[HOLIDAY_NOTE] = holiday.note
            }
        }
    }

    suspend fun setSkipTodayDate(date: LocalDate?) {
        dataStore.edit { prefs ->
            if (date == null) prefs.remove(SKIP_TODAY_DATE) else prefs[SKIP_TODAY_DATE] = date.toString()
        }
    }

    suspend fun setAutoBackupEnabled(value: Boolean) = put(AUTO_BACKUP, value)
    suspend fun setAutoBackupFolder(uri: String?) {
        dataStore.edit { if (uri == null) it.remove(AUTO_BACKUP_FOLDER) else it[AUTO_BACKUP_FOLDER] = uri }
    }
    suspend fun setLastBackupAt(value: Instant) = put(LAST_BACKUP, value.toEpochMilli())

    /** Remembers when backups were first looked at, once. */
    suspend fun ensureBackupTrackingStart(now: Instant) {
        dataStore.edit { if (it[BACKUP_TRACKING_START] == null) it[BACKUP_TRACKING_START] = now.toEpochMilli() }
    }

    suspend fun setAppLockEnabled(value: Boolean) = put(APP_LOCK, value)
    suspend fun setAppLockTimeoutMinutes(value: Int) = put(APP_LOCK_TIMEOUT, value)

    suspend fun setLockedApps(packages: Set<String>) = put(LOCKED_APPS, packages)

    /**
     * Uses one emergency pass at [now] if one is left today. Reading and writing happen in one DataStore transaction,
     * so two taps cannot use the same pass twice. Returns the new record, or null when none was left.
     */
    suspend fun useEmergencyPass(now: ZonedDateTime, elapsedNow: Long? = null): EmergencyPass? {
        var result: EmergencyPass? = null
        dataStore.edit { prefs ->
            val current = prefs.toEmergency()
            val next = current.use(now, elapsedNow) ?: return@edit
            prefs[EMERGENCY_DATE] = next.date.toString()
            prefs[EMERGENCY_COUNT] = next.count
            prefs[EMERGENCY_UNTIL] = next.until!!.toEpochMilli()
            if (elapsedNow != null) prefs[EMERGENCY_ELAPSED] = elapsedNow else prefs.remove(EMERGENCY_ELAPSED)
            result = next
        }
        return result
    }

    private fun Preferences.toEmergency() = EmergencyPass(
        date = this[EMERGENCY_DATE]?.let(LocalDate::parse),
        count = this[EMERGENCY_COUNT] ?: 0,
        until = this[EMERGENCY_UNTIL]?.let(Instant::ofEpochMilli),
        startedElapsedMs = this[EMERGENCY_ELAPSED],
    )

    private fun Preferences.toHoliday(): Holiday? {
        val start = this[HOLIDAY_START]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val end = this[HOLIDAY_END]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        return Holiday(start, end, this[HOLIDAY_NOTE].orEmpty())
    }

    private suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        val ds = d.schedule
        return Settings(
            schedule = Schedule(
                morningStart = this[MORNING_START]?.let(LocalTime::parse) ?: ds.morningStart,
                morningIntervalMinutes = this[MORNING_INTERVAL] ?: ds.morningIntervalMinutes,
                morningCutoff = this[MORNING_CUTOFF]?.let(LocalTime::parse) ?: ds.morningCutoff,
                slots = this[CHECK_IN_SLOTS]?.let(::decodeSlots) ?: ds.slots,
                reviewTime = this[REVIEW_TIME]?.let(LocalTime::parse) ?: ds.reviewTime,
            ),
            snoozeMinutes = this[SNOOZE_MINUTES] ?: d.snoozeMinutes,
            maxSnoozes = this[MAX_SNOOZES] ?: d.maxSnoozes,
            ringMinutes = this[RING_MINUTES] ?: d.ringMinutes,
            skipTodayDate = this[SKIP_TODAY_DATE]?.let(LocalDate::parse),
            setupDone = this[SETUP_DONE] ?: d.setupDone,
            samsungNeverSleepingConfirmed = this[SAMSUNG_CONFIRMED] ?: d.samsungNeverSleepingConfirmed,
            lockedApps = this[LOCKED_APPS] ?: d.lockedApps,
            emergency = toEmergency(),
            autoBackupEnabled = this[AUTO_BACKUP] ?: d.autoBackupEnabled,
            autoBackupFolder = this[AUTO_BACKUP_FOLDER],
            lastBackupAt = this[LAST_BACKUP]?.let(Instant::ofEpochMilli),
            backupTrackingStart = this[BACKUP_TRACKING_START]?.let(Instant::ofEpochMilli),
            appLockEnabled = this[APP_LOCK] ?: d.appLockEnabled,
            appLockTimeoutMinutes = this[APP_LOCK_TIMEOUT] ?: d.appLockTimeoutMinutes,
            weekendSchedule = this[WEEKEND_SCHEDULE]?.let(::decodeSchedule) ?: d.weekendSchedule,
            weekendDays = this[WEEKEND_DAYS]?.mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }?.toSet()
                ?: d.weekendDays,
            holiday = toHoliday(),
            ocrEnabled = this[OCR_ENABLED] ?: d.ocrEnabled,
            ocrBackfillDone = this[OCR_BACKFILL_DONE] ?: d.ocrBackfillDone,
            dynamicColor = this[DYNAMIC_COLOR] ?: d.dynamicColor,
            labsEnabled = this[LABS_ENABLED] ?: d.labsEnabled,
            fakeDays = this[FAKE_DAYS]?.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }?.toSet() ?: emptySet(),
            diamondNoticeThrough = this[DIAMOND_NOTICE_THROUGH]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            nudgeFrequency = this[NUDGE_FREQUENCY]?.let { runCatching { NudgeFrequency.valueOf(it) }.getOrNull() } ?: d.nudgeFrequency,
            quietStart = this[QUIET_START]?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: d.quietStart,
            includeQuotes = this[INCLUDE_QUOTES] ?: d.includeQuotes,
            moodMemory = this[MOOD_MEMORY]?.let(::decodeMoodMemory),
            nudgeDate = this[NUDGE_DATE]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            nudgeCount = this[NUDGE_COUNT] ?: 0,
            nudgeDismissedInRow = this[NUDGE_DISMISSED] ?: 0,
            celebrated = this[CELEBRATED] ?: emptySet(),
            pendingCelebration = this[PENDING_CELEBRATION],
            currentQuote = this[CURRENT_QUOTE],
            lastReminder = this[LAST_REMINDER]?.let(::decodeReminderMark),
            nudgeAt = this[NUDGE_AT]?.let(Instant::ofEpochMilli),
        )
    }

    private companion object {
        // Phase 8 moved the schedule to new keys (the "_v2" ones), so the older 07:00 / four-slot values are ignored once
        // and the new defaults apply. The old keys ("wake_time", "morning_interval_minutes", "morning_cutoff",
        // "check_in_slots") are simply never read again.
        val MORNING_START = stringPreferencesKey("morning_start_v2")
        val MORNING_INTERVAL = intPreferencesKey("morning_interval_minutes_v2")
        val MORNING_CUTOFF = stringPreferencesKey("morning_cutoff_v2")
        val CHECK_IN_SLOTS = stringPreferencesKey("check_in_slots_v2")
        val SNOOZE_MINUTES = intPreferencesKey("snooze_minutes")
        val MAX_SNOOZES = intPreferencesKey("max_snoozes")
        val RING_MINUTES = intPreferencesKey("ring_minutes")
        val REVIEW_TIME = stringPreferencesKey("review_time")
        val SKIP_TODAY_DATE = stringPreferencesKey("skip_today_date")
        val SETUP_DONE = booleanPreferencesKey("setup_done")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup")
        val AUTO_BACKUP_FOLDER = stringPreferencesKey("auto_backup_folder")
        val LAST_BACKUP = longPreferencesKey("last_backup_at")
        val BACKUP_TRACKING_START = longPreferencesKey("backup_tracking_start")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val APP_LOCK_TIMEOUT = intPreferencesKey("app_lock_timeout_minutes")
        val WEEKEND_SCHEDULE = stringPreferencesKey("weekend_schedule_v1")
        val WEEKEND_DAYS = stringSetPreferencesKey("weekend_days")
        val HOLIDAY_START = stringPreferencesKey("holiday_start")
        val HOLIDAY_END = stringPreferencesKey("holiday_end")
        val HOLIDAY_NOTE = stringPreferencesKey("holiday_note")
        val OCR_ENABLED = booleanPreferencesKey("ocr_enabled")
        val OCR_BACKFILL_DONE = booleanPreferencesKey("ocr_backfill_done")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val LABS_ENABLED = booleanPreferencesKey("labs_enabled")
        val FAKE_DAYS = stringSetPreferencesKey("debug_fake_days")
        val DIAMOND_NOTICE_THROUGH = stringPreferencesKey("diamond_notice_through")
        val LOCKED_APPS = stringSetPreferencesKey("locked_apps")
        val EMERGENCY_DATE = stringPreferencesKey("emergency_date")
        val EMERGENCY_COUNT = intPreferencesKey("emergency_count")
        val EMERGENCY_UNTIL = longPreferencesKey("emergency_until")
        val EMERGENCY_ELAPSED = longPreferencesKey("emergency_elapsed")
        val LAST_REMINDER = stringPreferencesKey("last_reminder")
        val NUDGE_FREQUENCY = stringPreferencesKey("nudge_frequency")
        val QUIET_START = stringPreferencesKey("quiet_start")
        val INCLUDE_QUOTES = booleanPreferencesKey("include_quotes")
        val MOOD_MEMORY = stringPreferencesKey("mood_memory")
        val NUDGE_DATE = stringPreferencesKey("nudge_date")
        val NUDGE_COUNT = intPreferencesKey("nudge_count")
        val NUDGE_DISMISSED = intPreferencesKey("nudge_dismissed_in_row")
        val CELEBRATED = stringSetPreferencesKey("celebrated")
        val NUDGE_AT = longPreferencesKey("nudge_at")
        val CURRENT_QUOTE = stringPreferencesKey("current_quote")
        val PENDING_CELEBRATION = stringPreferencesKey("pending_celebration")
        val SAMSUNG_CONFIRMED = booleanPreferencesKey("samsung_never_sleeping_confirmed")
    }
}

/** How often Buddy nudges: Off, Relaxed (every 2 to 3 hours) or Normal (every 1 to 2 hours). */
enum class NudgeFrequency(val label: String, val minMinutes: Int, val maxMinutes: Int) {
    OFF("Off", 0, 0),
    RELAXED("Relaxed (every 2 to 3 h)", 120, 180),
    NORMAL("Normal (every 1 to 2 h)", 60, 120),
}

private fun decodeReminderMark(text: String): ReminderMark? = runCatching {
    val (id, elapsed) = text.split('|')
    ReminderMark(id.toLong(), elapsed.toLong())
}.getOrNull()

private fun decodeMoodMemory(text: String): com.example.daytrack.stats.MoodMemory? = runCatching {
    val (mood, since, overdue) = text.split('|')
    com.example.daytrack.stats.MoodMemory(
        com.example.daytrack.ui.components.BuddyMood.valueOf(mood), Instant.ofEpochMilli(since.toLong()), overdue == "1",
    )
}.getOrNull()
