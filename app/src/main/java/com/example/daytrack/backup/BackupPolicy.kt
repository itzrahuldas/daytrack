package com.example.daytrack.backup

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/* Pure rules about backup files and when a backup is overdue. No Android. */

const val BACKUPS_TO_KEEP = 4
const val BACKUP_WARNING_DAYS = 14L
private const val BACKUP_PREFIX = "DayTrack-backup-"

/** "DayTrack-backup-2026-12-15.zip" */
fun backupFileName(date: LocalDate): String = "$BACKUP_PREFIX$date.zip"

private val NAME_DATE = Regex("^${Regex.escape(BACKUP_PREFIX)}(\\d{4}-\\d{2}-\\d{2})(?: \\(\\d+\\))?\\.zip$")

/** The date in a backup file name, or null if the name is not one of ours. */
fun backupDateOf(name: String): LocalDate? =
    NAME_DATE.find(name)?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * Which of the [names] in the backup folder to delete so only the newest [keep] backups stay.
 * Only files named like DayTrack backups are ever considered; anything else in the folder is never touched.
 * Newest first by the date in the name; for the same date the name that sorts last counts as newer.
 */
fun backupsToDelete(names: List<String>, keep: Int = BACKUPS_TO_KEEP): List<String> =
    names.filter { backupDateOf(it) != null }
        .sortedWith(compareByDescending<String> { backupDateOf(it) }.thenByDescending { it })
        .drop(keep.coerceAtLeast(1))

/**
 * True when the last backup is older than [BACKUP_WARNING_DAYS]. With no backup yet, the days count from
 * [trackingStart] (when the app first looked), so a new install is not nagged at once.
 */
fun isBackupOverdue(now: Instant, lastBackup: Instant?, trackingStart: Instant?): Boolean {
    val since = lastBackup ?: trackingStart ?: return false
    return Duration.between(since, now) > Duration.ofDays(BACKUP_WARNING_DAYS)
}
