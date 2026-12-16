package com.example.daytrack.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** State of a plan photo or a check-in. Stored as text (the enum name). */
enum class Status {
    PENDING, DONE, MISSED, SKIPPED,

    /** The day is inside a holiday (Phase 11): nothing is asked, nothing can be missed. */
    HOLIDAY,
}

/** Where a saved photo came from. Stored as text (the enum name). */
enum class PhotoSource { CAMERA, GALLERY }

/** One row per calendar date; everything else hangs off it. */
@Entity(tableName = "day")
data class Day(
    @PrimaryKey val date: LocalDate,
    val planPhotoPath: String? = null,
    val planSavedAt: Instant? = null,
    val planStatus: Status = Status.PENDING,
    val daySkipped: Boolean = false,
    /** Where the plan photo came from, and when it was taken (camera: when it was saved). Null with no photo. */
    val planSource: PhotoSource? = null,
    val planCapturedAt: Instant? = null,
    /** Which schedule this day uses (Phase 11), and a copy of it, so a later settings change cannot rewrite the day. */
    @ColumnInfo(defaultValue = "WEEKDAY") val scheduleKind: ScheduleKind = ScheduleKind.WEEKDAY,
    val scheduleSnapshot: String? = null,
)

/** One diary-photo slot (e.g. 12:30 "Before lunch") on one day. */
@Entity(
    tableName = "check_in",
    foreignKeys = [
        ForeignKey(
            entity = Day::class,
            parentColumns = ["date"],
            childColumns = ["date"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["date", "slotTime"], unique = true)],
)
data class CheckIn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val slotTime: LocalTime,
    val photoPath: String? = null,
    val doneAt: Instant? = null,
    val status: Status = Status.PENDING,
    val snoozeCount: Int = 0,
    /** The slot's name when the row was created ("Before lunch"), or empty for rows from before labels existed. */
    @ColumnInfo(defaultValue = "''") val label: String = "",
    val photoSource: PhotoSource? = null,
    val photoCapturedAt: Instant? = null,
) {
    /** "Before lunch" or, with no label, "12:30". */
    fun displayName(): String = checkpointName(label, slotTime)

    /** "Before lunch (12:30)", or with no label "Check-in 12:30". For titles of notifications, photos and screens. */
    fun title(): String = checkpointTitle(label, slotTime)
}

/** The evening review; at most one per day. */
@Entity(
    tableName = "review",
    foreignKeys = [
        ForeignKey(
            entity = Day::class,
            parentColumns = ["date"],
            childColumns = ["date"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class Review(
    @PrimaryKey val date: LocalDate,
    /** 1 to 5. */
    val rating: Int,
    val wentWell: String,
    val slipped: String,
    val notes: String,
    val savedAt: Instant,
)

/** Debug trail that proves alarms were set and actually fired. */
@Entity(tableName = "alarm_log")
data class AlarmLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val key: String,
    val scheduledFor: Instant,
    val firedAt: Instant? = null,
    val note: String? = null,
)

/** A quote shown on [shownOn] (Phase 17), so it is not shown again within 30 days. [quoteKey] is "author: text". */
@Entity(tableName = "quote_history", indices = [Index(value = ["shownOn"])])
data class QuoteHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val quoteKey: String,
    val shownOn: LocalDate,
)

/** Why a [DiamondEntry] exists: a diamond was earned (+1) or used to save a streak (-1). */
enum class DiamondReason { EARNED, USED }

/**
 * One line of the diamond ledger. The balance is the sum of [change]. There is at most one EARNED and one USED row
 * per [date] (unique index), so writing the same row twice changes nothing.
 */
@Entity(
    tableName = "diamond_ledger",
    indices = [Index(value = ["date", "reason"], unique = true)],
)
data class DiamondEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The day that earned the diamond (its 10th, 20th ... complete day) or that the diamond saved. */
    val date: LocalDate,
    /** +1 for EARNED, -1 for USED. */
    val change: Int,
    val reason: DiamondReason,
    val createdAt: Instant,
)

/**
 * The text read from one diary photo (Phase 13). One row per photo, keyed by the photo's path. [linesJson] is the
 * list of recognized lines as a JSON array of strings. The full text is also searchable through [OcrTextFts].
 */
@Entity(tableName = "ocr_text")
data class OcrText(
    @PrimaryKey val photoPath: String,
    val date: LocalDate,
    /** True for the morning plan photo, false for a check-in photo. */
    val isPlan: Boolean,
    /** "Plan" or the check-in's name, for example "Before lunch (12:30)". */
    val title: String,
    val fullText: String,
    val linesJson: String,
    val recognizedAt: Instant,
)

/** Full-text index over [OcrText.fullText]. Room keeps it in step with the ocr_text table through triggers. */
@Fts4(contentEntity = OcrText::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "ocr_text_fts")
data class OcrTextFts(val fullText: String)

/** Where a plan task came from: read from the plan photo, or typed or edited by hand. */
enum class TaskSource { OCR, MANUAL }

/** One task of a day's plan (Phase 13). An OCR task that is edited by hand becomes MANUAL. */
@Entity(
    tableName = "plan_task",
    foreignKeys = [
        ForeignKey(
            entity = Day::class,
            parentColumns = ["date"],
            childColumns = ["date"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["date"])],
)
data class PlanTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val text: String,
    /** Order within the day, from 0. */
    val position: Int,
    val done: Boolean = false,
    val source: TaskSource,
)
