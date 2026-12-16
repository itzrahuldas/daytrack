package com.example.daytrack.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/*
 * Pure functions: no Android. They decide whether a photo picked from the gallery may count for a checkpoint.
 */

/** A gallery photo for the morning plan must be taken after this time of day (and today). */
val PLAN_PHOTO_EARLIEST: LocalTime = LocalTime.of(5, 0)

/** Why a gallery photo was refused. */
enum class GalleryRefusal(val message: String) {
    /** Taken on another day, or before the previous checkpoint. */
    TOO_OLD("This photo is too old for this checkpoint"),

    /** No capture time in the photo's data, so it cannot be checked. */
    UNKNOWN_TIME("This photo has no capture time, so it cannot be checked"),
}

/** The result of [checkGalleryPhoto]: refused with a reason, or accepted (null). */
fun checkGalleryPhoto(capturedAt: Instant?, date: LocalDate, earliest: LocalTime, zone: ZoneId): GalleryRefusal? {
    if (capturedAt == null) return GalleryRefusal.UNKNOWN_TIME
    val taken = capturedAt.atZone(zone)
    val limit = date.atTime(earliest).atZone(zone)
    return if (taken.toLocalDate() == date && taken.isAfter(limit)) null else GalleryRefusal.TOO_OLD
}

/**
 * The earliest time of day a gallery photo for the check-in at [slot] may have been taken: the time of the previous
 * checkpoint, which is the previous check-in of the day, or the start of the morning plan for the first one.
 * [slots] are all the check-in times of that day.
 */
fun previousCheckpoint(slot: LocalTime, slots: List<LocalTime>, morningStart: LocalTime): LocalTime =
    slots.filter { it < slot }.maxOrNull() ?: morningStart

private val EXIF_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

/**
 * Reads an EXIF date such as "2026:12:15 13:05:09" (DateTimeOriginal). EXIF has no time zone, so the optional
 * [offset] tag ("+05:30", OffsetTimeOriginal) is used when present, otherwise the phone's [zone]. Null if unreadable.
 */
fun parseExifDateTime(value: String?, offset: String?, zone: ZoneId): Instant? {
    val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val local = runCatching { LocalDateTime.parse(text, EXIF_DATE_TIME) }.getOrNull() ?: return null
    val zoneOffset = offset?.trim()?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
    return if (zoneOffset != null) local.toInstant(zoneOffset) else local.atZone(zone).toInstant()
}
