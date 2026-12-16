package com.example.daytrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class GalleryWindowTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 12, 15)

    private fun at(h: Int, m: Int = 0, day: LocalDate = date): Instant = ZonedDateTime.of(day, LocalTime.of(h, m), zone).toInstant()

    private fun check(taken: Instant?, earliest: LocalTime) = checkGalleryPhoto(taken, date, earliest, zone)

    @Test
    fun aPhotoTakenAfterThePreviousCheckpointIsAccepted() {
        assertNull(check(at(13, 5), LocalTime.of(12, 30)))
    }

    @Test
    fun aPhotoTakenBeforeThePreviousCheckpointIsRefused() {
        assertEquals(GalleryRefusal.TOO_OLD, check(at(12, 29), LocalTime.of(12, 30)))
    }

    @Test
    fun aPhotoFromYesterdayIsRefusedEvenAtALateHour() {
        assertEquals(GalleryRefusal.TOO_OLD, check(at(23, 0, date.minusDays(1)), LocalTime.of(5, 0)))
    }

    @Test
    fun aPhotoFromTomorrowIsRefused() {
        assertEquals(GalleryRefusal.TOO_OLD, check(at(8, 0, date.plusDays(1)), LocalTime.of(5, 0)))
    }

    @Test
    fun theMorningPlanWindowOpensAtFiveInTheMorning() {
        assertEquals(GalleryRefusal.TOO_OLD, check(at(4, 59), PLAN_PHOTO_EARLIEST))
        assertNull(check(at(5, 1), PLAN_PHOTO_EARLIEST))
        assertNull(check(at(9, 20), PLAN_PHOTO_EARLIEST))
    }

    @Test
    fun exactlyAtTheLimitIsNotAfterIt() {
        assertEquals(GalleryRefusal.TOO_OLD, check(at(12, 30), LocalTime.of(12, 30)))
    }

    @Test
    fun aPhotoWithNoCaptureTimeCannotBeChecked() {
        assertEquals(GalleryRefusal.UNKNOWN_TIME, check(null, LocalTime.of(5, 0)))
    }

    @Test
    fun theDateIsJudgedInThePhonesZone() {
        // 23:30 UTC on the 14th is 05:00 on the 15th in Kolkata: today, but not after 05:00.
        val taken = Instant.parse("2026-12-14T23:30:00Z")
        assertEquals(GalleryRefusal.TOO_OLD, check(taken, LocalTime.of(5, 0)))
        assertNull(check(Instant.parse("2026-12-15T00:00:00Z"), LocalTime.of(5, 0))) // 05:30 in Kolkata
    }

    @Test
    fun theRefusalSaysWhy() {
        assertEquals("This photo is too old for this checkpoint", GalleryRefusal.TOO_OLD.message)
    }

    @Test
    fun theFirstCheckInFollowsTheMorningPlan() {
        val slots = listOf(LocalTime.of(12, 30), LocalTime.of(15, 0), LocalTime.of(19, 0))
        assertEquals(LocalTime.of(9, 0), previousCheckpoint(LocalTime.of(12, 30), slots, LocalTime.of(9, 0)))
    }

    @Test
    fun laterCheckInsFollowThePreviousCheckIn() {
        val slots = listOf(LocalTime.of(12, 30), LocalTime.of(15, 0), LocalTime.of(19, 0))
        assertEquals(LocalTime.of(12, 30), previousCheckpoint(LocalTime.of(15, 0), slots, LocalTime.of(9, 0)))
        assertEquals(LocalTime.of(15, 0), previousCheckpoint(LocalTime.of(19, 0), slots, LocalTime.of(9, 0)))
    }

    @Test
    fun exifTimesUseTheOffsetTagWhenThereIsOne() {
        assertEquals(Instant.parse("2026-12-15T07:35:09Z"), parseExifDateTime("2026:12:15 13:05:09", "+05:30", ZoneId.of("UTC")))
    }

    @Test
    fun exifTimesWithoutAnOffsetUseThePhonesZone() {
        assertEquals(Instant.parse("2026-12-15T07:35:09Z"), parseExifDateTime("2026:12:15 13:05:09", null, zone))
    }

    @Test
    fun unreadableExifTimesGiveNull() {
        assertNull(parseExifDateTime(null, null, zone))
        assertNull(parseExifDateTime("", null, zone))
        assertNull(parseExifDateTime("not a date", null, zone))
        assertNull(parseExifDateTime("0000:00:00 00:00:00", null, zone))
    }
}
