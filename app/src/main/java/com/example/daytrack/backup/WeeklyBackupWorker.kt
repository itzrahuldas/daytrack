package com.example.daytrack.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.daytrack.DayTrackApp
import com.example.daytrack.alarm.AlarmLogger
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * The optional weekly backup: writes a new DayTrack-backup-yyyy-MM-dd.zip into the folder the user picked once,
 * then deletes all but the newest [BACKUPS_TO_KEEP] backups there (other files in that folder are never touched).
 * WorkManager is not exact, so "weekly" means roughly every seven days.
 */
class WeeklyBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as DayTrackApp).container
        val settings = container.settingsStore.settings.first()
        if (!settings.autoBackupEnabled) return Result.success()
        val folderUri = settings.autoBackupFolder ?: return Result.success()
        return try {
            val folder = DocumentFile.fromTreeUri(applicationContext, Uri.parse(folderUri))
            if (folder == null || !folder.canWrite()) throw BackupException("The backup folder is not available any more.")
            val name = backupFileName(LocalDate.now(container.clock))
            folder.findFile(name)?.delete() // a second backup on the same day replaces the first, not "name (1)"
            val file = folder.createFile("application/zip", name.removeSuffix(".zip"))
                ?: throw BackupException("Could not create a file in the backup folder.")
            try {
                val out = applicationContext.contentResolver.openOutputStream(file.uri, "wt")
                    ?: throw BackupException("Could not write to the backup folder.")
                out.use { container.backupManager.createBackup(it) }
            } catch (e: Exception) {
                file.delete() // never leave a half-written backup that could count as one of the newest
                throw e
            }
            container.settingsStore.setLastBackupAt(container.clock.instant())
            val names = folder.listFiles().mapNotNull { it.name }
            for (old in backupsToDelete(names)) folder.findFile(old)?.delete()
            container.alarmLogger.event(AlarmLogger.TYPE_ACTION, "backup", "Weekly backup saved as ${file.name}")
            Result.success()
        } catch (e: Exception) {
            container.alarmLogger.error("backup", "Weekly backup failed: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_NAME = "weekly-backup"

        /** Writes one backup as soon as possible (after the switch is turned on or the folder is changed). */
        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "weekly-backup-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WeeklyBackupWorker>().build(),
            )
        }

        /** Starts or stops the weekly job to match the switch in Settings. Safe to call as often as needed. */
        fun sync(context: Context, enabled: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (enabled) {
                val request = PeriodicWorkRequestBuilder<WeeklyBackupWorker>(7, TimeUnit.DAYS)
                    .setInitialDelay(7, TimeUnit.DAYS) // the first backup is made by runNow()
                    .build()
                manager.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            } else {
                manager.cancelUniqueWork(UNIQUE_NAME)
            }
        }
    }
}
