package com.example.daytrack.ocr

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.daytrack.data.AppDatabase
import com.example.daytrack.data.Day
import com.example.daytrack.data.Status
import com.example.daytrack.data.TaskSource
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Runs on the phone against an in-memory database: search through the real FTS4 index, and the plan tasks. */
class OcrRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: OcrRepository
    private val clock = Clock.fixed(Instant.parse("2026-12-15T05:00:00Z"), ZoneOffset.UTC)
    private val d14 = LocalDate.of(2026, 12, 14)
    private val d15 = LocalDate.of(2026, 12, 15)

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repo = OcrRepository(db, clock)
        runBlocking {
            db.dayDao().insertIgnore(Day(date = d14, planStatus = Status.DONE, planPhotoPath = "/p/2026-12-14/plan.jpg"))
            db.dayDao().insertIgnore(Day(date = d15, planStatus = Status.DONE, planPhotoPath = "/p/2026-12-15/plan.jpg"))
        }
    }

    @After
    fun close() = db.close()

    private fun plan(date: LocalDate) = DiaryPhoto(true, date, "Plan", Instant.EPOCH, "/p/$date/plan.jpg")
    private fun checkIn(date: LocalDate) = DiaryPhoto(false, date, "Before lunch (12:30)", Instant.EPOCH, "/p/$date/c1230.jpg")

    private suspend fun read(photo: DiaryPhoto, vararg lines: String) = repo.save(photo, lines.joinToString("\n"), lines.toList())

    @Test
    fun searchFindsTheRightDayWithTheMatchingLine() = runBlocking {
        read(plan(d14), "Morning", "Study DSA for two hours", "Gym")
        read(plan(d15), "Read a novel", "Cook dinner")
        val hits = repo.search("dsa")
        assertEquals(1, hits.size)
        assertEquals(d14, hits[0].date)
        assertEquals("Study DSA for two hours", hits[0].line)
        assertEquals("Plan", hits[0].title)
    }

    @Test
    fun searchIgnoresCaseMatchesPrefixesAndNeedsEveryWord() = runBlocking {
        read(plan(d14), "Study DSA graphs")
        read(checkIn(d14), "Finished DSA arrays")
        assertEquals(2, repo.search("DSA").size)
        assertEquals(1, repo.search("fini dsa").size) // "fini" is a prefix of "Finished"; both words are needed
        assertEquals(1, repo.search("dsa graphs").size)
        assertEquals(1, repo.search("stud").size)
        assertTrue(repo.search("zebra").isEmpty())
        assertTrue(repo.search("   ").isEmpty())
    }

    @Test
    fun aPhotoReadAgainReplacesItsOldTextInTheIndex() = runBlocking {
        read(plan(d14), "Study DSA")
        read(plan(d14), "Cook dinner")
        assertTrue(repo.search("dsa").isEmpty()) // the old words are gone from the index
        assertEquals(1, repo.search("dinner").size)
        assertEquals(1, repo.observeTextCount().first())
    }

    @Test
    fun theTasksComeFromThePlanPhotoLines() = runBlocking {
        read(plan(d14), "9:00", "Study DSA", "", "- Gym", "Study DSA")
        val tasks = repo.observeTasks(d14).first()
        assertEquals(listOf("Study DSA", "Gym"), tasks.map { it.text })
        assertEquals(listOf(0, 1), tasks.map { it.position })
        assertTrue(tasks.all { it.source == TaskSource.OCR && !it.done })
    }

    @Test
    fun aCheckInPhotoMakesNoTasks() = runBlocking {
        read(checkIn(d14), "Did the reading", "Gym done")
        assertTrue(repo.observeTasks(d14).first().isEmpty())
        assertEquals(1, repo.search("gym").size)
    }

    @Test
    fun readingARetakenPhotoKeepsDoneAndHandMadeTasks() = runBlocking {
        read(plan(d14), "Study DSA", "Gym", "Read")
        val first = repo.observeTasks(d14).first()
        repo.setTaskDone(first[0].id, true)           // ticked: stays
        repo.editTask(first[1].id, "Gym and swim")    // edited: becomes MANUAL and stays
        repo.addTask(d14, "Call mom")                 // typed: stays
        read(plan(d14), "Study DSA", "Read", "Laundry")
        val tasks = repo.observeTasks(d14).first()
        // Kept tasks first (by position), then the new ones.
        assertEquals(listOf("Study DSA", "Gym and swim", "Call mom", "Read", "Laundry"), tasks.map { it.text })
        assertEquals(1, tasks.count { it.text == "Study DSA" }) // not added twice
        assertEquals(TaskSource.MANUAL, tasks.first { it.text == "Gym and swim" }.source)
        assertTrue(tasks.first { it.text == "Study DSA" }.done)
    }

    @Test
    fun tasksCanBeAddedEditedTickedAndDeleted() = runBlocking {
        repo.addTask(d15, "  Pay rent  ")
        repo.addTask(d15, "   ") // blank: ignored
        var tasks = repo.observeTasks(d15).first()
        assertEquals(listOf("Pay rent"), tasks.map { it.text })
        assertEquals(TaskSource.MANUAL, tasks[0].source)
        repo.editTask(tasks[0].id, "Pay the rent")
        repo.setTaskDone(tasks[0].id, true)
        tasks = repo.observeTasks(d15).first()
        assertEquals("Pay the rent", tasks[0].text)
        assertTrue(tasks[0].done)
        repo.deleteTask(tasks[0].id)
        assertTrue(repo.observeTasks(d15).first().isEmpty())
    }

    @Test
    fun photosWithoutTextAreListedForReading() = runBlocking {
        db.checkInDao().insertIgnore(
            listOf(
                com.example.daytrack.data.CheckIn(
                    date = d14, slotTime = java.time.LocalTime.of(12, 30), label = "Before lunch",
                    photoPath = "/p/$d14/c1230.jpg", doneAt = Instant.EPOCH, status = Status.DONE,
                ),
            ),
        )
        assertEquals(3, repo.photosToRead().size)
        read(plan(d14), "Study")
        assertEquals(2, repo.photosToRead().size)
    }

    @Test
    fun theReviewSavesDoneAndNotDoneAndNewTypedTasks() = runBlocking {
        read(plan(d14), "Study DSA", "Gym", "Read")
        val tasks = repo.observeTasks(d14).first()
        repo.saveTaskResults(
            d14,
            listOf(
                TaskResult(tasks[0].id, tasks[0].text, true),
                TaskResult(tasks[1].id, tasks[1].text, false),
                TaskResult(tasks[2].id, tasks[2].text, true),
                TaskResult(null, "  Call mom ", true),
                TaskResult(null, "   ", true), // blank: ignored
            ),
        )
        val saved = repo.observeTasks(d14).first()
        assertEquals(listOf("Study DSA", "Gym", "Read", "Call mom"), saved.map { it.text })
        assertEquals(listOf(true, false, true, true), saved.map { it.done })
        assertEquals(TaskSource.MANUAL, saved[3].source)
        assertEquals(TaskSource.OCR, saved[0].source) // ticking in the review does not make it a hand-made task
    }

    @Test
    fun theReviewCanTypeTasksForADayWithNone() = runBlocking {
        repo.saveTaskResults(d15, listOf(TaskResult(null, "Pay rent", false), TaskResult(null, "Cook", true)))
        assertEquals(listOf("Pay rent", "Cook"), repo.observeTasks(d15).first().map { it.text })
        assertEquals(listOf(0, 1), repo.observeTasks(d15).first().map { it.position })
    }
}
