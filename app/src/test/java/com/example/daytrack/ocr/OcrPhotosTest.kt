package com.example.daytrack.ocr

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class OcrPhotosTest {
    private fun day(date: String, saved: String?, path: String? = "/p/$date/plan.jpg") =
        Day(date = LocalDate.parse(date), planPhotoPath = path, planSavedAt = saved?.let(Instant::parse), planStatus = Status.DONE)

    private fun checkIn(date: String, time: String, done: String?, path: String? = "/p/$date/c$time.jpg") = CheckIn(
        date = LocalDate.parse(date), slotTime = LocalTime.parse(time), label = "Before lunch",
        photoPath = path, doneAt = done?.let(Instant::parse), status = Status.DONE,
    )

    @Test
    fun plansAndCheckInsAreMergedNewestFirst() {
        val photos = latestPhotos(
            days = listOf(day("2026-12-14", "2026-12-14T04:00:00Z"), day("2026-12-15", "2026-12-15T04:00:00Z")),
            checkIns = listOf(checkIn("2026-12-14", "12:30", "2026-12-14T07:10:00Z"), checkIn("2026-12-15", "12:30", "2026-12-15T07:10:00Z")),
            limit = 10,
        )
        assertEquals(
            listOf("2026-12-15 12:30", "2026-12-15 plan", "2026-12-14 12:30", "2026-12-14 plan"),
            photos.map { "${it.date} " + if (it.isPlan) "plan" else "12:30" },
        )
    }

    @Test
    fun onlyTheNewestLimitAreKept() {
        val days = (1..15).map { day("2026-12-%02d".format(it), "2026-12-%02dT04:00:00Z".format(it)) }
        val photos = latestPhotos(days, emptyList(), 10)
        assertEquals(10, photos.size)
        assertEquals(LocalDate.parse("2026-12-15"), photos.first().date)
        assertEquals(LocalDate.parse("2026-12-06"), photos.last().date)
    }

    @Test
    fun rowsWithoutAPhotoAreIgnored() {
        val photos = latestPhotos(listOf(day("2026-12-14", null, path = null)), listOf(checkIn("2026-12-14", "12:30", null, path = null)), 10)
        assertTrue(photos.isEmpty())
    }

    @Test
    fun aPhotoWithNoSavedTimeSortsLast() {
        val photos = latestPhotos(listOf(day("2026-12-14", null), day("2026-12-10", "2026-12-10T04:00:00Z")), emptyList(), 10)
        assertEquals(LocalDate.parse("2026-12-10"), photos.first().date)
    }

    @Test
    fun theCheckInTitleCarriesItsNameAndTime() {
        val photos = latestPhotos(emptyList(), listOf(checkIn("2026-12-14", "12:30", "2026-12-14T07:10:00Z")), 10)
        assertEquals("Before lunch (12:30)", photos.single().title)
        assertEquals(0, latestPhotos(emptyList(), emptyList(), -3).size)
    }
}
