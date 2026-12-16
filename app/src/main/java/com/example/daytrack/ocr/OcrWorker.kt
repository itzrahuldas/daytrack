package com.example.daytrack.ocr

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.daytrack.DayTrackApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate

/**
 * Reads the text in diary photos (Phase 13). Two kinds of run:
 * - one photo: started right after a plan or check-in photo is saved;
 * - all photos that have no text yet: the one-time job for photos taken before OCR existed (also run again when the
 *   Settings switch is turned back on).
 * Does nothing while the Settings switch is off. Photos and recognized text never leave the phone and are never logged.
 */
class OcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as DayTrackApp).container
        val settings = container.settingsStore.settings.first()
        if (!settings.ocrActive) return Result.success()

        val engine = OcrEngine()
        try {
            val path = inputData.getString(KEY_PATH)
            if (path != null) {
                val photo = DiaryPhoto(
                    isPlan = inputData.getBoolean(KEY_IS_PLAN, false),
                    date = LocalDate.parse(inputData.getString(KEY_DATE)),
                    title = inputData.getString(KEY_TITLE).orEmpty(),
                    savedAt = Instant.now(),
                    path = path,
                )
                read(container, engine, photo)
            } else {
                var failures = 0
                for (photo in container.ocrRepository.photosToRead()) {
                    try {
                        read(container, engine, photo)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures++
                        Log.e(TAG, "could not read a photo of ${photo.date}", e)
                    }
                }
                if (failures == 0) container.settingsStore.setOcrBackfillDone(true)
            }
            return Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "OCR run failed", e)
            return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } finally {
            engine.close()
        }
    }

    /** Reads one photo and stores the text. A photo file that is gone (old photos are cleaned up) is skipped. */
    private suspend fun read(container: com.example.daytrack.AppContainer, engine: OcrEngine, photo: DiaryPhoto) {
        val bitmap = container.photoStore.load(photo.path, OCR_SIDE) ?: return
        try {
            val result = engine.recognize(bitmap)
            container.ocrRepository.save(photo, result.text, result.lines)
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        private const val TAG = "DayTrackOcr"
        private const val KEY_PATH = "path"
        private const val KEY_DATE = "date"
        private const val KEY_IS_PLAN = "isPlan"
        private const val KEY_TITLE = "title"
        private const val OCR_SIDE = 1080
        private const val MAX_ATTEMPTS = 3
        const val BACKFILL_NAME = "ocr-backfill"

        /** Reads one newly saved photo. A second request for the same photo replaces the first. */
        fun enqueuePhoto(context: Context, photo: DiaryPhoto) {
            val data = Data.Builder()
                .putString(KEY_PATH, photo.path)
                .putString(KEY_DATE, photo.date.toString())
                .putBoolean(KEY_IS_PLAN, photo.isPlan)
                .putString(KEY_TITLE, photo.title)
                .build()
            val request = OneTimeWorkRequestBuilder<OcrWorker>().setInputData(data).build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("ocr-photo-${photo.path.hashCode()}", ExistingWorkPolicy.REPLACE, request)
        }

        /** Reads every photo that has no text yet. Does nothing extra if that job is already waiting or running. */
        fun enqueueBackfill(context: Context) {
            val request = OneTimeWorkRequestBuilder<OcrWorker>().build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(BACKFILL_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
