package com.example.daytrack.backup

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * The backup file format, with no Android in it so it can be unit-tested on the JVM.
 *
 *   manifest.json             app version, database version, created time, days and photos
 *   daytrack.db               the Room database (complete: written after a WAL checkpoint)
 *   settings.preferences_pb   the DataStore settings file (optional)
 *   photos/yyyy-MM-dd/NAME.jpg   the photos folder
 */

/** A backup could not be made, or a file is not a usable DayTrack backup. The message is meant for the user. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What manifest.json says. */
data class BackupManifest(
    val appVersion: String,
    val databaseVersion: Int,
    val createdAt: Instant,
    val days: Int,
    val photos: Int,
) {
    /** The manifest as JSON text. */
    fun toJson(): String = buildString {
        append("{\n")
        append("  \"format\": 1,\n")
        append("  \"appVersion\": \"").append(appVersion.replace("\\", "").replace("\"", "")).append("\",\n")
        append("  \"databaseVersion\": ").append(databaseVersion).append(",\n")
        append("  \"createdAt\": \"").append(createdAt).append("\",\n")
        append("  \"days\": ").append(days).append(",\n")
        append("  \"photos\": ").append(photos).append("\n")
        append("}\n")
    }

    companion object {
        /** Reads text made by [toJson]. Throws [BackupException] when a field is missing or unreadable. */
        fun parse(json: String): BackupManifest {
            fun text(key: String) = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)
            fun number(key: String) = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull()
            try {
                return BackupManifest(
                    appVersion = text("appVersion") ?: throw BackupException("The backup's manifest has no app version."),
                    databaseVersion = number("databaseVersion") ?: throw BackupException("The backup's manifest has no database version."),
                    createdAt = Instant.parse(text("createdAt") ?: throw BackupException("The backup's manifest has no date.")),
                    days = number("days") ?: 0,
                    photos = number("photos") ?: 0,
                )
            } catch (e: BackupException) {
                throw e
            } catch (e: Exception) {
                throw BackupException("The backup's manifest cannot be read.", e)
            }
        }
    }
}

object BackupZip {
    const val MANIFEST = "manifest.json"
    const val DATABASE = "daytrack.db"
    const val SETTINGS = "settings.preferences_pb"
    const val PHOTOS = "photos/"

    /** A real backup has at least a manifest and a database; this many bytes is far more than a diary ever needs. */
    private const val MAX_UNPACKED_BYTES = 8L * 1024 * 1024 * 1024

    /** The photos inside [photosDir], as relative paths using "/" (for example "2026-12-15/plan.jpg"). */
    fun listPhotos(photosDir: File): List<String> {
        if (!photosDir.isDirectory) return emptyList()
        return photosDir.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".tmp") }
            .map { it.relativeTo(photosDir).path.replace(File.separatorChar, '/') }
            .sorted()
            .toList()
    }

    /**
     * Writes the backup ZIP to [out]. [dbFile] must already be complete (checkpointed). [onProgress] gets
     * (files written, files in total) after each file. The stream is left open.
     */
    fun write(
        out: OutputStream,
        dbFile: File,
        settingsFile: File?,
        photosDir: File,
        manifest: BackupManifest,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ) {
        val photos = listPhotos(photosDir)
        val total = 2 + (if (settingsFile?.isFile == true) 1 else 0) + photos.size
        var done = 0
        val zip = ZipOutputStream(out)
        fun put(name: String, body: (ZipOutputStream) -> Unit) {
            zip.putNextEntry(ZipEntry(name))
            body(zip)
            zip.closeEntry()
            onProgress(++done, total)
        }
        put(MANIFEST) { it.write(manifest.toJson().toByteArray(Charsets.UTF_8)) }
        put(DATABASE) { z -> dbFile.inputStream().use { it.copyTo(z) } }
        if (settingsFile?.isFile == true) put(SETTINGS) { z -> settingsFile.inputStream().use { it.copyTo(z) } }
        for (relative in photos) put(PHOTOS + relative) { z -> File(photosDir, relative).inputStream().use { it.copyTo(z) } }
        zip.finish()
    }

    /** True for a ZIP entry name that is safe and expected. Rejects "..", absolute paths, drive letters and backslashes. */
    fun isAcceptedName(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || name.contains('\\') || name.contains('\u0000')) return false
        if (name.length >= 2 && name[1] == ':') return false
        val parts = name.trimEnd('/').split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return false
        return name == MANIFEST || name == DATABASE || name == SETTINGS || name.startsWith(PHOTOS)
    }

    /**
     * Unpacks a backup from [input] into the empty folder [target] and checks it: every entry name must be safe,
     * the manifest and a real SQLite database must be there, and the backup must not come from a newer database
     * than [maxDatabaseVersion]. Anything wrong throws [BackupException] and nothing from the backup is to be used.
     */
    fun extract(input: InputStream, target: File, maxDatabaseVersion: Int): BackupManifest {
        target.mkdirs()
        val root = target.canonicalFile
        var unpacked = 0L
        try {
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                var any = false
                while (entry != null) {
                    any = true
                    val name = entry.name
                    if (!isAcceptedName(name)) throw BackupException("The backup contains an unsafe or unknown file ($name), so it was refused.")
                    if (!entry.isDirectory) {
                        val file = File(root, name).canonicalFile
                        if (!file.path.startsWith(root.path + File.separator)) {
                            throw BackupException("The backup contains an unsafe path ($name), so it was refused.")
                        }
                        file.parentFile?.mkdirs()
                        file.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                unpacked += n
                                if (unpacked > MAX_UNPACKED_BYTES) throw BackupException("The backup is too large to be a DayTrack backup.")
                                out.write(buffer, 0, n)
                            }
                        }
                    }
                    entry = zip.nextEntry
                }
                if (!any) throw BackupException("This file is not a DayTrack backup.")
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: ZipException) {
            throw BackupException("This file is damaged or is not a ZIP file.", e)
        } catch (e: IOException) {
            throw BackupException("This backup could not be read (${e.message}).", e)
        }

        val manifestFile = File(root, MANIFEST)
        if (!manifestFile.isFile) throw BackupException("This ZIP has no manifest.json, so it is not a DayTrack backup.")
        val manifest = BackupManifest.parse(manifestFile.readText(Charsets.UTF_8))
        val dbFile = File(root, DATABASE)
        if (!dbFile.isFile) throw BackupException("The backup has no database.")
        val dbVersion = sqliteUserVersion(dbFile) ?: throw BackupException("The backup's database is damaged.")
        if (dbVersion != manifest.databaseVersion) throw BackupException("The backup's database does not match its manifest.")
        if (manifest.databaseVersion > maxDatabaseVersion) {
            throw BackupException(
                "This backup was made by a newer version of DayTrack (database version ${manifest.databaseVersion}). " +
                    "Update the app first.",
            )
        }
        if (manifest.databaseVersion < 1) throw BackupException("The backup's database version is not valid.")
        return manifest
    }

    /** The database version stored in a SQLite file's header (user_version), or null if it is not a SQLite file. */
    fun sqliteUserVersion(file: File): Int? {
        val header = ByteArray(100)
        val read = file.inputStream().use { it.read(header) }
        if (read < 100) return null
        val magic = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)
        if (!header.copyOfRange(0, 16).contentEquals(magic)) return null
        return ((header[60].toInt() and 0xFF) shl 24) or ((header[61].toInt() and 0xFF) shl 16) or
            ((header[62].toInt() and 0xFF) shl 8) or (header[63].toInt() and 0xFF)
    }
}
