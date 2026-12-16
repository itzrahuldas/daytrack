package com.example.daytrack.ocr

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import java.time.Instant
import java.time.LocalDate

/** A saved diary photo: the morning plan or one check-in. */
data class DiaryPhoto(
    val isPlan: Boolean,
    val date: LocalDate,
    /** "Plan", or the check-in's name such as "Before lunch (12:30)". */
    val title: String,
    /** When the photo was saved. */
    val savedAt: Instant,
    val path: String,
)

/**
 * The newest [limit] photos among the plan photos of [days] and the check-in photos of [checkIns], newest first.
 * Rows without a photo path are ignored. A photo with no saved time sorts as the oldest.
 * Pure: no Android, no database.
 */
fun latestPhotos(days: List<Day>, checkIns: List<CheckIn>, limit: Int): List<DiaryPhoto> {
    val plans = days.mapNotNull { day ->
        day.planPhotoPath?.let { DiaryPhoto(true, day.date, "Plan", day.planSavedAt ?: Instant.EPOCH, it) }
    }
    val items = checkIns.mapNotNull { item ->
        item.photoPath?.let { DiaryPhoto(false, item.date, item.title(), item.doneAt ?: item.photoCapturedAt ?: Instant.EPOCH, it) }
    }
    return (plans + items).sortedByDescending { it.savedAt }.take(limit.coerceAtLeast(0))
}
