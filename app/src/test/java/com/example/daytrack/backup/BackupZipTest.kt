package com.example.daytrack.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupZipTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val created = Instant.parse("2026-12-15T10:00:00Z")

    /** A file with a real SQLite header (100 bytes) and a body, with [version] as user_version. */
    private fun fakeDb(file: File, version: Int, body: String = "rows rows rows"): File {
        val header = ByteArray(100)
        "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1).copyInto(header)
        header[60] = (version shr 24).toByte(); header[61] = (version shr 16).toByte()
        header[62] = (version shr 8).toByte(); header[63] = version.toByte()
        file.writeBytes(header + body.toByteArray())
        return file
    }

    private fun manifest(dbVersion: Int = 2, days: Int = 1, photos: Int = 2) =
        BackupManifest("0.1.0", dbVersion, created, days, photos)

    private fun source(dbVersion: Int = 2): Triple<File, File, File> {
        val db = fakeDb(tmp.newFile("src.db"), dbVersion)
        val settings = tmp.newFile("settings.pb").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val photos = tmp.newFolder("photos-src")
        File(photos, "2026-12-15").mkdirs()
        File(photos, "2026-12-15/plan.jpg").writeBytes(byteArrayOf(9, 8, 7))
        File(photos, "2026-12-15/checkin-1230.jpg").writeBytes(ByteArray(5000) { it.toByte() })
        return Triple(db, settings, photos)
    }

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return out.toByteArray()
    }

    private fun validZipEntries(dbVersion: Int = 2): MutableList<Pair<String, ByteArray>> {
        val db = fakeDb(tmp.newFile(), dbVersion).readBytes()
        return mutableListOf(
            BackupZip.MANIFEST to manifest(dbVersion).toJson().toByteArray(),
            BackupZip.DATABASE to db,
        )
    }

    private fun extractError(bytes: ByteArray, max: Int = 2): String {
        try {
            BackupZip.extract(ByteArrayInputStream(bytes), tmp.newFolder(), max)
        } catch (e: BackupException) {
            return e.message ?: ""
        }
        fail("expected a BackupException")
        return ""
    }

    // --- round trip ---

    @Test
    fun exportThenRestoreGivesTheSameDatabaseSettingsAndPhotos() {
        val (db, settings, photos) = source()
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Pair<Int, Int>>()
        BackupZip.write(out, db, settings, photos, manifest()) { d, t -> progress += d to t }

        val target = tmp.newFolder("restored")
        val m = BackupZip.extract(ByteArrayInputStream(out.toByteArray()), target, maxDatabaseVersion = 2)

        assertEquals(manifest(), m)
        assertArrayEquals(db.readBytes(), File(target, "daytrack.db").readBytes())
        assertArrayEquals(settings.readBytes(), File(target, "settings.preferences_pb").readBytes())
        assertEquals(BackupZip.listPhotos(photos), BackupZip.listPhotos(File(target, "photos")))
        assertArrayEquals(
            File(photos, "2026-12-15/checkin-1230.jpg").readBytes(),
            File(target, "photos/2026-12-15/checkin-1230.jpg").readBytes(),
        )
        assertEquals(5 to 5, progress.last()) // manifest, db, settings, 2 photos
    }

    @Test
    fun aBackupWithoutPhotosOrSettingsStillRestores() {
        val db = fakeDb(tmp.newFile("a.db"), 2)
        val out = ByteArrayOutputStream()
        BackupZip.write(out, db, null, File(tmp.root, "no-such-folder"), manifest(photos = 0))
        val m = BackupZip.extract(ByteArrayInputStream(out.toByteArray()), tmp.newFolder(), 2)
        assertEquals(0, m.photos)
    }

    @Test
    fun theManifestSurvivesJson() {
        assertEquals(manifest(), BackupManifest.parse(manifest().toJson()))
    }

    // --- older and newer databases ---

    @Test
    fun aBackupFromAnOlderDatabaseVersionIsAccepted() {
        val entries = validZipEntries(dbVersion = 1)
        val m = BackupZip.extract(ByteArrayInputStream(zipOf(entries)), tmp.newFolder(), maxDatabaseVersion = 2)
        assertEquals(1, m.databaseVersion)
    }

    @Test
    fun aBackupFromANewerDatabaseVersionIsRefused() {
        val message = extractError(zipOf(validZipEntries(dbVersion = 3)), max = 2)
        assertTrue(message, message.contains("newer version"))
    }

    @Test
    fun aDatabaseThatDisagreesWithItsManifestIsRefused() {
        val entries = validZipEntries(dbVersion = 2)
        entries[0] = BackupZip.MANIFEST to manifest(dbVersion = 1).toJson().toByteArray()
        assertTrue(extractError(zipOf(entries)).contains("does not match"))
    }

    // --- corrupt files ---

    @Test
    fun aFileThatIsNotAZipIsRefused() {
        assertTrue(extractError("this is just text, not a zip".toByteArray()).isNotEmpty())
    }

    @Test
    fun anEmptyFileIsRefused() {
        assertTrue(extractError(ByteArray(0)).isNotEmpty())
    }

    @Test
    fun aTruncatedZipIsRefused() {
        val (db, settings, photos) = source()
        val out = ByteArrayOutputStream()
        BackupZip.write(out, db, settings, photos, manifest())
        val bytes = out.toByteArray()
        assertTrue(extractError(bytes.copyOf(bytes.size / 2)).isNotEmpty())
    }

    @Test
    fun aZipWithoutAManifestIsRefused() {
        val entries = validZipEntries().filter { it.first != BackupZip.MANIFEST }
        assertTrue(extractError(zipOf(entries)).contains("manifest"))
    }

    @Test
    fun aZipWithoutADatabaseIsRefused() {
        val entries = validZipEntries().filter { it.first != BackupZip.DATABASE }
        assertTrue(extractError(zipOf(entries)).contains("no database"))
    }

    @Test
    fun aDatabaseThatIsNotSqliteIsRefused() {
        val entries = validZipEntries()
        entries[1] = BackupZip.DATABASE to ByteArray(300) { 7 }
        assertTrue(extractError(zipOf(entries)).contains("damaged"))
    }

    @Test
    fun aGarbageManifestIsRefused() {
        val entries = validZipEntries()
        entries[0] = BackupZip.MANIFEST to "{ not json".toByteArray()
        assertTrue(extractError(zipOf(entries)).isNotEmpty())
    }

    // --- path traversal ---

    @Test
    fun anEntryWithDotDotIsRefusedAndNothingIsWrittenOutside() {
        val outside = tmp.newFolder("outside")
        val target = File(outside, "inner")
        val entries = validZipEntries()
        entries += "photos/../../evil.txt" to "x".toByteArray()
        try {
            BackupZip.extract(ByteArrayInputStream(zipOf(entries)), target, 2)
            fail("expected a refusal")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("unsafe"))
        }
        assertFalse(File(outside, "evil.txt").exists())
    }

    @Test
    fun anAbsolutePathEntryIsRefused() {
        val entries = validZipEntries()
        entries += "/etc/evil" to "x".toByteArray()
        assertTrue(extractError(zipOf(entries)).contains("unsafe"))
    }

    @Test
    fun aWindowsStylePathEntryIsRefused() {
        val entries = validZipEntries()
        entries += "photos\\..\\evil" to "x".toByteArray()
        assertTrue(extractError(zipOf(entries)).contains("unsafe"))
        val again = validZipEntries()
        again += "C:/evil" to "x".toByteArray()
        assertTrue(extractError(zipOf(again)).contains("unsafe"))
    }

    @Test
    fun anUnknownTopLevelFileIsRefused() {
        val entries = validZipEntries()
        entries += "scripts/run.sh" to "x".toByteArray()
        assertTrue(extractError(zipOf(entries)).contains("unsafe or unknown"))
    }

    @Test
    fun nameChecksAcceptOnlyTheBackupLayout() {
        assertTrue(BackupZip.isAcceptedName("manifest.json"))
        assertTrue(BackupZip.isAcceptedName("daytrack.db"))
        assertTrue(BackupZip.isAcceptedName("settings.preferences_pb"))
        assertTrue(BackupZip.isAcceptedName("photos/2026-12-15/plan.jpg"))
        assertFalse(BackupZip.isAcceptedName("photos/../x"))
        assertFalse(BackupZip.isAcceptedName("photos//x"))
        assertFalse(BackupZip.isAcceptedName("./daytrack.db"))
        assertFalse(BackupZip.isAcceptedName(""))
    }
}
