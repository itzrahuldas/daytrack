package com.example.daytrack.util

import android.content.ContentResolver
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import com.example.daytrack.data.parseExifDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/** A photo picked from the gallery, copied to a private temporary [file], with the time it was taken (or null). */
data class GalleryPhoto(val file: File, val capturedAt: Instant?)

/**
 * Reads a photo chosen with the Android Photo Picker. The picker needs no storage permission: it hands over a
 * one-photo content address. The photo is copied into the app's cache folder, and its capture time is read from
 * MediaStore (PickerMediaColumns.DATE_TAKEN), falling back to the EXIF DateTimeOriginal tag.
 */
class GalleryPhotoReader(private val resolver: ContentResolver, private val cacheDir: File) {

    suspend fun read(uri: Uri, zone: ZoneId): GalleryPhoto = withContext(Dispatchers.IO) {
        val file = File(cacheDir, "gallery-pick.jpg")
        file.delete()
        val input = resolver.openInputStream(uri) ?: throw IOException("Could not open the photo")
        input.use { source -> file.outputStream().use { source.copyTo(it) } }
        GalleryPhoto(file, dateTaken(uri) ?: exifDateTaken(file, zone))
    }

    /** MediaStore's capture time for a picker address, or null if it is missing or zero. */
    private fun dateTaken(uri: Uri): Instant? = try {
        resolver.query(uri, arrayOf(MediaStore.PickerMediaColumns.DATE_TAKEN), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it > 0 }?.let(Instant::ofEpochMilli) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun exifDateTaken(file: File, zone: ZoneId): Instant? = try {
        val exif = ExifInterface(file.absolutePath)
        parseExifDateTime(
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
            zone,
        )
    } catch (e: Exception) {
        null
    }
}
