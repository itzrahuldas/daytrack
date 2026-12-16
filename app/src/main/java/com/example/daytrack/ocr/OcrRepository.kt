package com.example.daytrack.ocr

import androidx.room.withTransaction
import com.example.daytrack.data.AppDatabase
import com.example.daytrack.data.OcrText
import com.example.daytrack.data.PlanTask
import com.example.daytrack.data.TaskSource
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.LocalDate

/** One line of the review's plan vs actual: an existing task ([id]) or a new one typed in the review ([id] null). */
data class TaskResult(val id: Long?, val text: String, val done: Boolean)

/** One search result: a photo whose text matches, with the line that matches. */
data class SearchHit(val date: LocalDate, val title: String, val line: String, val photoPath: String)

/**
 * The text read from diary photos, the search over it and the plan tasks. Everything stays in the app's database.
 * The recognized text is never logged.
 */
class OcrRepository(private val db: AppDatabase, private val clock: Clock) {
    private val ocrDao = db.ocrDao()
    private val taskDao = db.planTaskDao()
    private val dayDao = db.dayDao()
    private val checkInDao = db.checkInDao()

    /** Every saved diary photo that has no recognized text yet, newest first. */
    suspend fun photosToRead(): List<DiaryPhoto> {
        val done = ocrDao.allPaths().toSet()
        return latestPhotos(dayDao.latestWithPhoto(ALL), checkInDao.latestWithPhoto(ALL), ALL).filter { it.path !in done }
    }

    /**
     * Stores the text of [photo] (replacing an older reading of the same file) and, for a plan photo, rebuilds the day's
     * OCR tasks from the recognized [lines].
     */
    suspend fun save(photo: DiaryPhoto, text: String, lines: List<String>) {
        db.withTransaction {
            ocrDao.delete(photo.path)
            ocrDao.insert(
                OcrText(
                    photoPath = photo.path,
                    date = photo.date,
                    isPlan = photo.isPlan,
                    title = photo.title,
                    fullText = text,
                    linesJson = encodeLines(lines),
                    recognizedAt = clock.instant(),
                ),
            )
            if (photo.isPlan) rebuildOcrTasks(photo.date, lines)
        }
    }

    /**
     * Replaces the tasks read from the plan photo that are not done with the tasks in [lines]. Tasks typed or edited by
     * hand, and OCR tasks that are ticked, stay; a new task that repeats one of them (ignoring case) is not added again.
     */
    private suspend fun rebuildOcrTasks(date: LocalDate, lines: List<String>) {
        if (dayDao.get(date) == null) return
        taskDao.deleteOpenOcrTasks(date)
        val kept = taskDao.getForDate(date)
        val keptTexts = kept.map { it.text.lowercase() }.toSet()
        var position = (kept.maxOfOrNull { it.position } ?: -1) + 1
        for (task in splitPlanTasks(lines.joinToString("\n"))) {
            if (task.lowercase() in keptTexts) continue
            taskDao.insert(PlanTask(date = date, text = task, position = position++, source = TaskSource.OCR))
        }
    }

    /** Diary photos whose text matches [input], newest day first, each with its matching line. Empty for an empty entry. */
    suspend fun search(input: String, limit: Int = 100): List<SearchHit> {
        val query = ftsQuery(input) ?: return emptyList()
        return ocrDao.search(query, limit).map { row ->
            val lines = decodeLines(row.linesJson).ifEmpty { row.fullText.lines() }
            SearchHit(row.date, row.title, matchingLine(lines, input), row.photoPath)
        }
    }

    /** How many photos have recognized text. */
    fun observeTextCount(): Flow<Int> = ocrDao.observeCount()

    // ---- plan tasks

    fun observeTasks(date: LocalDate): Flow<List<PlanTask>> = taskDao.observe(date)

    /** Adds a task by hand at the end of [date]'s list. Blank text is ignored. */
    suspend fun addTask(date: LocalDate, text: String) {
        val clean = text.trim().take(MAX_TEXT)
        if (clean.isEmpty() || dayDao.get(date) == null) return
        db.withTransaction {
            val next = (taskDao.getForDate(date).maxOfOrNull { it.position } ?: -1) + 1
            taskDao.insert(PlanTask(date = date, text = clean, position = next, source = TaskSource.MANUAL))
        }
    }

    /** Changes a task's text. A task edited by hand becomes MANUAL, so a later re-reading of the photo keeps it. */
    suspend fun editTask(id: Long, text: String) {
        val clean = text.trim().take(MAX_TEXT)
        val task = taskDao.get(id) ?: return
        if (clean.isEmpty() || clean == task.text) return
        taskDao.update(task.copy(text = clean, source = TaskSource.MANUAL))
    }

    suspend fun setTaskDone(id: Long, done: Boolean) {
        val task = taskDao.get(id) ?: return
        taskDao.update(task.copy(done = done))
    }

    suspend fun deleteTask(id: Long) = taskDao.delete(id)

    /**
     * Saves the plan-vs-actual result of the evening review for [date]: a task with an id gets its done flag set, a task
     * without one is new (typed in the review) and is added as MANUAL with its flag. Blank new tasks are ignored.
     */
    suspend fun saveTaskResults(date: LocalDate, results: List<TaskResult>) {
        if (results.isEmpty() || dayDao.get(date) == null) return
        db.withTransaction {
            var next = (taskDao.getForDate(date).maxOfOrNull { it.position } ?: -1) + 1
            for (r in results) {
                if (r.id != null) {
                    val task = taskDao.get(r.id) ?: continue
                    if (task.done != r.done) taskDao.update(task.copy(done = r.done))
                } else {
                    val clean = r.text.trim().take(MAX_TEXT)
                    if (clean.isNotEmpty()) {
                        taskDao.insert(PlanTask(date = date, text = clean, position = next++, done = r.done, source = TaskSource.MANUAL))
                    }
                }
            }
        }
    }

    private companion object {
        const val ALL = 100_000
        const val MAX_TEXT = 200
    }
}
