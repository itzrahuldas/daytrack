package com.example.daytrack.util

import com.example.daytrack.data.Settings
import com.example.daytrack.focus.EMERGENCY_PASS_MINUTES
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/*
 * Pure rules for the clock sanity check. The phone's date and time can be moved (by hand, by a bad network time, by a
 * dead battery), and anything the app saved while the clock was ahead then sits in the future. The functions here
 * look at the saved settings and say which values cannot be true at [now]. Nothing here touches Android or the
 * database; TimeSanityRunner applies the answer and writes it to the AlarmLog.
 */

/** The next nudge is planned at most about a night plus a day ahead: quiet hours, a skipped day, then the 1-3 h gap. */
const val MAX_NUDGE_AHEAD_HOURS = 30L

/** The quote on Today is kept for 3 hours (QuoteKeeper). */
private const val QUOTE_KEEP_HOURS = 3L

/** One correction to a saved setting. [note] is what the AlarmLog says about it. */
sealed interface SettingsFix {
    val note: String

    /** The emergency pass record (date, count, end, elapsed start) is removed. */
    data class ClearEmergency(override val note: String) : SettingsFix

    /** The planned nudge time is removed, so the next one is planned again. */
    data class ClearNudgeAt(override val note: String) : SettingsFix

    /** The nudge counters (count today, dismissed in a row = the back-off) start again. */
    data class ResetNudgeCounters(override val note: String) : SettingsFix

    /** Buddy's remembered mood keeps its mood, but "since" moves back to [to]. */
    data class ClampMoodSince(val to: Instant, override val note: String) : SettingsFix

    /** The quote kept on Today is dropped, so a new one is picked. */
    data class ClearQuote(override val note: String) : SettingsFix

    /** "Skip today" was switched on for a date that has not come. */
    data class ClearSkipToday(override val note: String) : SettingsFix

    /** The diamond notices count as posted through [to] at most. */
    data class ClampDiamondNotice(val to: LocalDate, override val note: String) : SettingsFix

    /** Celebrations "recorded" on dates that have not come are forgotten. */
    data class DropCelebrated(val entries: Set<String>, override val note: String) : SettingsFix

    /** The last backup time is in the future, so it is forgotten (the backup warning then counts from the start). */
    data class ClearLastBackup(override val note: String) : SettingsFix

    /** The date backups were first looked at is in the future; it becomes [to]. */
    data class ClampBackupStart(val to: Instant, override val note: String) : SettingsFix
}

/**
 * Every saved setting that cannot be true at [now]. A value that is only far ahead because the clock was moved while a
 * span was running (an emergency pass that the elapsed-time clock still says is running) is left alone.
 * [elapsedNow] is SystemClock.elapsedRealtime(), or null when unknown.
 */
fun settingsFixes(settings: Settings, now: ZonedDateTime, elapsedNow: Long? = null): List<SettingsFix> {
    val fixes = mutableListOf<SettingsFix>()
    val today = now.toLocalDate()
    val nowInstant = now.toInstant()

    val pass = settings.emergency
    val passUntil = pass.until
    val passFromFuture = pass.date?.isAfter(today) == true
    val passTooLong = passUntil != null && passUntil.isAfter(nowInstant.plus(Duration.ofMinutes(EMERGENCY_PASS_MINUTES)))
    if ((passFromFuture || passTooLong) && pass.runningUntil(now, elapsedNow) == null) {
        fixes += SettingsFix.ClearEmergency(
            "emergency pass from ${pass.date} ending ${passUntil?.atZone(now.zone)?.toLocalDateTime()} cannot be real " +
                "(a pass lasts $EMERGENCY_PASS_MINUTES min): removed",
        )
    }

    val nudgeAt = settings.nudgeAt
    if (nudgeAt != null && nudgeAt.isAfter(nowInstant.plus(Duration.ofHours(MAX_NUDGE_AHEAD_HOURS)))) {
        fixes += SettingsFix.ClearNudgeAt("planned nudge at ${nudgeAt.atZone(now.zone).toLocalDateTime()} is too far ahead: planned again")
    }

    if (settings.nudgeDate?.isAfter(today) == true) {
        fixes += SettingsFix.ResetNudgeCounters(
            "nudge counters belong to ${settings.nudgeDate}, which has not come: count and back-off reset",
        )
    }

    val memory = settings.moodMemory
    if (memory != null && memory.since.isAfter(nowInstant)) {
        fixes += SettingsFix.ClampMoodSince(nowInstant, "Buddy's mood was changed 'in the future': since set to now")
    }

    val quotePickedAt = settings.currentQuote?.split('|')?.let { if (it.size >= 3) it[it.size - 2].toLongOrNull() else null }
    if (quotePickedAt != null && Instant.ofEpochMilli(quotePickedAt).isAfter(nowInstant)) {
        fixes += SettingsFix.ClearQuote("the quote on Today was picked 'in the future' (kept for $QUOTE_KEEP_HOURS h): dropped")
    }

    if (settings.skipTodayDate?.isAfter(today) == true) {
        fixes += SettingsFix.ClearSkipToday("'Skip today' was set for ${settings.skipTodayDate}, which has not come: cleared")
    }

    val noticed = settings.diamondNoticeThrough
    if (noticed != null && noticed.isAfter(today)) {
        fixes += SettingsFix.ClampDiamondNotice(today, "diamond notices were marked done through $noticed: set to $today")
    }

    val futureCelebrations = settings.celebrated.filter { entry ->
        val on = runCatching { LocalDate.parse(entry.substringAfter('@')) }.getOrNull()
        on != null && on.isAfter(today)
    }.toSet()
    if (futureCelebrations.isNotEmpty()) {
        fixes += SettingsFix.DropCelebrated(futureCelebrations, "${futureCelebrations.size} celebration record(s) dated after today: forgotten")
    }

    if (settings.lastBackupAt?.isAfter(nowInstant) == true) {
        fixes += SettingsFix.ClearLastBackup("last backup time ${settings.lastBackupAt} is in the future: forgotten")
    }
    if (settings.backupTrackingStart?.isAfter(nowInstant) == true) {
        fixes += SettingsFix.ClampBackupStart(nowInstant, "backup tracking start is in the future: set to now")
    }
    return fixes
}
