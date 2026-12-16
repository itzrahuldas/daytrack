package com.example.daytrack.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import com.example.daytrack.data.foldersToDelete
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Saves and loads diary photos. Photos live in the app's private storage (filesDir/photos/yyyy-MM-dd/),
 * never in the shared gallery.
 */
class PhotoStore(private val filesDir: File) {

    /** filesDir/photos/yyyy-MM-dd/plan.jpg */
    fun planFile(date: LocalDate): File = File(dayDir(date), "plan.jpg")

    /** filesDir/photos/yyyy-MM-dd/checkin-HHmm.jpg */
    fun checkInFile(date: LocalDate, slot: LocalTime): File =
        File(dayDir(date), "checkin-${slot.format(SLOT_NAME)}.jpg")

    /**
     * Turns the raw camera file [source] into the final photo at [destination]: rotated upright,
     * long side at most [PHOTO_MAX_SIDE] px, JPEG quality [PHOTO_JPEG_QUALITY]. Returns the saved file's path.
     * The old photo at [destination] (a retake) is only replaced once the new one is fully written.
     */
    suspend fun save(source: File, destination: File): String = withContext(Dispatchers.IO) {
        val bitmap = decodeUpright(source.absolutePath, PHOTO_MAX_SIDE)
        try {
            val folder = checkNotNull(destination.parentFile)
            if (!folder.exists() && !folder.mkdirs()) throw IOException("Could not create $folder")
            val temp = File(folder, destination.name + ".tmp")
            FileOutputStream(temp).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, PHOTO_JPEG_QUALITY, out)) {
                    throw IOException("Could not write the JPEG")
                }
            }
            if (destination.exists() && !destination.delete()) throw IOException("Could not replace $destination")
            if (!temp.renameTo(destination)) throw IOException("Could not move the photo into place")
        } finally {
            bitmap.recycle()
        }
        destination.absolutePath
    }

    /** Loads a photo upright and shrunk to at most [maxSide] px on its long side, or null if it cannot be read. */
    suspend fun load(path: String, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (!File(path).exists()) null else runCatching { decodeUpright(path, maxSide) }.getOrNull()
    }

    /**
     * Deletes the photo folders of days older than [keepDays] days before [today] (see [foldersToDelete]).
     * Only the files go: the database keeps every record, and the screens show "Photo removed" for them.
     */
    suspend fun deleteOlderThan(today: LocalDate, keepDays: Int): CleanupResult = withContext(Dispatchers.IO) {
        val root = File(filesDir, "photos")
        val folders = root.listFiles { file -> file.isDirectory }?.map { it.name }.orEmpty()
        var files = 0
        var bytes = 0L
        var days = 0
        for (name in foldersToDelete(folders, today, keepDays)) {
            val folder = File(root, name)
            folder.walkBottomUp().forEach { entry ->
                if (entry.isFile) {
                    files++
                    bytes += entry.length()
                }
                entry.delete()
            }
            if (!folder.exists()) days++
        }
        CleanupResult(days = days, files = files, bytes = bytes)
    }

    private fun dayDir(date: LocalDate) = File(filesDir, "photos/$date")

    /** Decodes with the EXIF rotation applied and scaled so the long side is at most [maxSide]. */
    private fun decodeUpright(path: String, maxSide: Int): Bitmap {
        val degrees = exifRotationDegrees(
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
        )
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not an image: $path")

        val sideways = degrees == 90 || degrees == 270
        val uprightWidth = if (sideways) bounds.outHeight else bounds.outWidth
        val uprightHeight = if (sideways) bounds.outWidth else bounds.outHeight
        val (targetWidth, _) = scaledSize(uprightWidth, uprightHeight, maxSide)

        val decoded = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply { inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), maxSide) },
        ) ?: throw IOException("Could not decode $path")

        val decodedUprightWidth = if (sideways) decoded.height else decoded.width
        val scale = targetWidth.toFloat() / decodedUprightWidth
        if (degrees == 0 && scale >= 0.999f && scale <= 1.001f) return decoded

        val matrix = Matrix().apply {
            postRotate(degrees.toFloat())
            postScale(scale, scale)
        }
        val result = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (result !== decoded) decoded.recycle()
        return result
    }

    private companion object {
        val SLOT_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("HHmm")
    }
}

/** What a photo clean-up removed: [days] folders, [files] photos, [bytes] in total. */
data class CleanupResult(val days: Int, val files: Int, val bytes: Long)
