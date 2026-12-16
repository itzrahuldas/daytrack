package com.example.daytrack.backup

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Process
import com.example.daytrack.MainActivity
import com.example.daytrack.data.AppDatabase
import com.example.daytrack.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

/** A backup that was unpacked and checked, waiting for the user's confirmation. */
class PreparedRestore(val manifest: BackupManifest, internal val folder: File)

/**
 * Makes backups and restores them. Everything heavy runs on the IO dispatcher.
 * The ZIP is the only way data leaves the app: it goes to a place the user picked with the system file picker.
 */
class BackupManager(
    context: Context,
    private val database: AppDatabase,
    private val settingsStore: SettingsStore,
    private val clock: Clock,
) {
    private val appContext = context.applicationContext
    private val dbFile: File get() = appContext.getDatabasePath(DB_NAME)
    private val settingsFile: File get() = File(appContext.filesDir, "datastore/settings.preferences_pb")
    private val photosDir: File get() = File(appContext.filesDir, "photos")

    /** Writes a backup into [out] and returns its manifest. [onProgress] gets (files done, files total). */
    suspend fun createBackup(out: OutputStream, onProgress: (Int, Int) -> Unit = { _, _ -> }): BackupManifest =
        withContext(Dispatchers.IO) {
            val db = database.openHelper.writableDatabase
            // Fold the write-ahead log into the main file, so the .db file alone holds everything.
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            val days = db.query("SELECT COUNT(*) FROM day").use { if (it.moveToFirst()) it.getInt(0) else 0 }
            val snapshot = File(appContext.cacheDir, "backup-snapshot.db")
            try {
                dbFile.copyTo(snapshot, overwrite = true)
                val manifest = BackupManifest(
                    appVersion = appVersion(),
                    databaseVersion = AppDatabase.VERSION,
                    createdAt = clock.instant(),
                    days = days,
                    photos = BackupZip.listPhotos(photosDir).size,
                )
                BackupZip.write(out, snapshot, settingsFile, photosDir, manifest, onProgress)
                out.flush()
                manifest
            } finally {
                snapshot.delete()
            }
        }

    /** Writes a backup to the place [uri] (made by the system "create document" picker). Returns the size in bytes. */
    suspend fun exportTo(uri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }): Long {
        val written = AtomicLong(0)
        val stream = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: throw BackupException("Could not open the place you chose.")
        try {
            stream.use { raw ->
                val counting = object : FilterOutputStream(raw) {
                    override fun write(b: Int) { out.write(b); written.incrementAndGet() }
                    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); written.addAndGet(len.toLong()) }
                }
                createBackup(counting, onProgress)
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: IOException) {
            throw BackupException("The backup could not be written (${e.message}).", e)
        }
        settingsStore.setLastBackupAt(clock.instant())
        return written.get()
    }

    /** Unpacks the ZIP at [uri] into a temporary folder and checks it. Nothing of the current data is touched. */
    suspend fun prepareRestore(uri: Uri): PreparedRestore = withContext(Dispatchers.IO) {
        val folder = File(appContext.cacheDir, "restore-tmp")
        folder.deleteRecursively()
        try {
            val input = appContext.contentResolver.openInputStream(uri) ?: throw BackupException("Could not open that file.")
            val manifest = input.use { BackupZip.extract(it, folder, AppDatabase.VERSION) }
            rewritePhotoPaths(File(folder, BackupZip.DATABASE))
            PreparedRestore(manifest, folder)
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
    }

    /** Throws away a prepared restore that the user cancelled. */
    suspend fun discard(prepared: PreparedRestore) = withContext(Dispatchers.IO) { prepared.folder.deleteRecursively(); Unit }

    /**
     * Replaces the database, settings and photos with the prepared backup, then restarts the app.
     * The old files are kept aside until every new one is in place, and put back if anything fails.
     * Room opens the old-version database on the next start and migrates it; the app start re-plans every alarm.
     */
    suspend fun applyRestore(prepared: PreparedRestore) {
        withContext(Dispatchers.IO) {
            database.close()
            val aside = File(appContext.cacheDir, "restore-old")
            aside.deleteRecursively()
            aside.mkdirs()
            val db = dbFile
            val dbSiblings = listOf(db, File(db.path + "-wal"), File(db.path + "-shm"), File(db.path + "-journal"))
            val moved = mutableListOf<Pair<File, File>>()
            try {
                for (f in dbSiblings + settingsFile + photosDir) {
                    if (f.exists()) {
                        val target = File(aside, "${moved.size}-${f.name}")
                        move(f, target)
                        moved += f to target
                    }
                }
                move(File(prepared.folder, BackupZip.DATABASE), db)
                File(prepared.folder, BackupZip.SETTINGS).takeIf { it.isFile }?.let {
                    settingsFile.parentFile?.mkdirs()
                    move(it, settingsFile)
                }
                File(prepared.folder, "photos").takeIf { it.isDirectory }?.let { move(it, photosDir) } ?: photosDir.mkdirs()
            } catch (e: Exception) {
                // Put everything back the way it was.
                for (f in dbSiblings + settingsFile + photosDir) f.deleteRecursively()
                for ((original, saved) in moved) move(saved, original)
                throw BackupException("The restore failed and nothing was changed (${e.message}). Restart the app.", e)
            }
            aside.deleteRecursively()
            prepared.folder.deleteRecursively()
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_JUST_RESTORED, true).commit()
        }
        restartApp()
    }

    /** Starts the app fresh and ends this process, so nothing keeps using the old files. */
    private fun restartApp() {
        appContext.startActivity(
            Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        Process.killProcess(Process.myPid())
    }

    /**
     * Photo paths in the database are absolute. A backup from another phone (or user profile) has another prefix,
     * so every path is pointed at this app's own photos folder.
     */
    private fun rewritePhotoPaths(dbFile: File) {
        val prefix = appContext.filesDir.absolutePath
        val sql = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            for ((table, column) in listOf("day" to "planPhotoPath", "check_in" to "photoPath")) {
                sql.execSQL(
                    "UPDATE `$table` SET `$column` = ? || substr(`$column`, instr(`$column`, '/photos/')) " +
                        "WHERE `$column` LIKE '%/photos/%'",
                    arrayOf(prefix),
                )
            }
            // Leave the file complete on its own, with no write-ahead log beside it.
            sql.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } finally {
            sql.close()
        }
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
    }

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (to.exists()) to.deleteRecursively()
        if (!from.renameTo(to)) {
            // Different file systems (cache and files folders): copy, then delete.
            from.copyRecursively(to, overwrite = true)
            from.deleteRecursively()
        }
    }

    private fun appVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "unknown"
    } catch (e: Exception) {
        "unknown"
    }

    companion object {
        const val DB_NAME = "daytrack.db"
        private const val PREFS = "restore"
        private const val KEY_JUST_RESTORED = "just_restored"

        /** True once after a restore, so the app start can say why it re-planned the alarms. */
        fun consumeJustRestored(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val value = prefs.getBoolean(KEY_JUST_RESTORED, false)
            if (value) prefs.edit().remove(KEY_JUST_RESTORED).commit()
            return value
        }
    }
}

/** A short size text such as "4.2 MB". */
fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
