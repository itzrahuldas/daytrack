package com.example.daytrack.alarm

import android.content.Context
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.PhotoSource
import com.example.daytrack.ocr.DiaryPhoto
import com.example.daytrack.ocr.OcrWorker
import com.example.daytrack.util.toHHmm
import java.time.Instant
import java.time.LocalDate

/**
 * What happens after the user answers a reminder: save the photo or skip.
 * The camera screen and the notification's Skip button both go through here, so they behave the same:
 * update the database, remove the notification, re-plan the alarms (which cancels the slot's snooze alarm).
 */
class ReminderActions(
    private val context: Context,
    private val repository: DayRepository,
    private val scheduler: AlarmScheduler,
    private val logger: AlarmLogger,
) {
    /** Saves a check-in photo path, marks the slot DONE, removes its notification and stops its reminders. */
    suspend fun saveCheckInPhoto(
        checkInId: Long,
        photoPath: String,
        source: PhotoSource = PhotoSource.CAMERA,
        capturedAt: Instant? = null,
    ) {
        val item = repository.checkIn(checkInId) ?: return
        repository.saveCheckInPhoto(checkInId, photoPath, source, capturedAt)
        OcrWorker.enqueuePhoto(context, DiaryPhoto(false, item.date, item.title(), Instant.now(), photoPath))
        val slot = item.slotTime.toHHmm()
        Notifications.cancel(context, RequestCodes.notificationId(AlarmType.CHECK_IN, slot))
        logger.event(AlarmLogger.TYPE_ACTION, slot, "check-in photo saved")
        scheduler.rescheduleAll("photo saved: check-in $slot")
    }

    /** Marks a check-in SKIPPED, removes its notification and stops its reminders. */
    suspend fun skipCheckIn(checkInId: Long) {
        val item = repository.checkIn(checkInId) ?: return
        val slot = item.slotTime.toHHmm()
        val changed = repository.skipCheckIn(checkInId)
        Notifications.cancel(context, RequestCodes.notificationId(AlarmType.CHECK_IN, slot))
        logger.event(AlarmLogger.TYPE_ACTION, slot, if (changed) "check-in skipped" else "skip ignored: already ${item.status}")
        scheduler.rescheduleAll("check-in skipped: $slot")
    }

    /** Saves (or overwrites) the evening review, removes its notification and re-plans the alarms. */
    suspend fun saveReview(date: LocalDate, rating: Int, wentWell: String, slipped: String, notes: String) {
        repository.saveReview(date, rating, wentWell, slipped, notes)
        Notifications.cancel(context, RequestCodes.REVIEW)
        logger.event(AlarmLogger.TYPE_ACTION, "review", "review saved")
        scheduler.rescheduleAll("review saved")
    }

    /** Saves the plan photo path and marks the plan DONE, removes the morning notification and stops the morning loop. */
    suspend fun savePlanPhoto(
        date: LocalDate,
        photoPath: String,
        source: PhotoSource = PhotoSource.CAMERA,
        capturedAt: Instant? = null,
    ) {
        repository.savePlanPhoto(date, photoPath, source, capturedAt)
        OcrWorker.enqueuePhoto(context, DiaryPhoto(true, date, "Plan", Instant.now(), photoPath))
        Notifications.cancelMorning(context)
        logger.event(AlarmLogger.TYPE_ACTION, "plan", "plan photo saved")
        scheduler.rescheduleAll("photo saved: plan")
    }
}
