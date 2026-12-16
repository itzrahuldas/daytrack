package com.example.daytrack.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.daytrack.alarm.ReminderActions
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.Status
import com.example.daytrack.ocr.OcrRepository
import com.example.daytrack.ocr.TaskResult
import com.example.daytrack.ocr.splitPlanTasks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** A saved photo of the day with a label, for the strip at the top of the Review screen. */
data class DayPhoto(val label: String, val path: String)

/** One task in the review's plan vs actual. [id] is null for a task typed in the review (not saved yet). */
data class ReviewTask(val key: Int, val id: Long?, val text: String, val done: Boolean)

data class ReviewUiState(
    /** The morning plan photo, if there is one. */
    val planPhoto: String? = null,
    val tasks: List<ReviewTask> = emptyList(),
    /** The text in the "add a task" box. */
    val newTask: String = "",
    val loaded: Boolean = false,
    /** True when a review for this day was already saved, so the screen edits it. */
    val editing: Boolean = false,
    /** 1 to 5, or 0 while nothing is chosen. */
    val rating: Int = 0,
    val wentWell: String = "",
    val slipped: String = "",
    val notes: String = "",
    val photos: List<DayPhoto> = emptyList(),
    val saving: Boolean = false,
    val error: String? = null,
) {
    val canSave: Boolean get() = rating in 1..5 && !saving
}

/** The evening review of [date]: loads the saved review if there is one, and saves it. */
class ReviewViewModel(
    private val date: LocalDate,
    private val repository: DayRepository,
    private val reminders: ReminderActions,
    private val ocr: OcrRepository,
) : ViewModel() {
    private var nextKey = 0

    private val _state = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val day = repository.observeDay(date).first()
            val photos = buildList {
                day.day.planPhotoPath?.let { add(DayPhoto("Today's plan", it)) }
                day.checkIns
                    .filter { it.status == Status.DONE && it.photoPath != null }
                    .forEach { add(DayPhoto(it.title(), it.photoPath!!)) }
            }
            val review = day.review
            val tasks = ocr.observeTasks(date).first().map { ReviewTask(nextKey++, it.id, it.text, it.done) }
            _state.value = ReviewUiState(
                planPhoto = day.day.planPhotoPath,
                tasks = tasks,
                loaded = true,
                editing = review != null,
                rating = review?.rating ?: 0,
                wentWell = review?.wentWell.orEmpty(),
                slipped = review?.slipped.orEmpty(),
                notes = review?.notes.orEmpty(),
                photos = photos,
            )
        }
    }

    fun setRating(value: Int) = _state.update { it.copy(rating = value, error = null) }
    fun setWentWell(value: String) = _state.update { it.copy(wentWell = value) }
    fun setSlipped(value: String) = _state.update { it.copy(slipped = value) }
    fun setNotes(value: String) = _state.update { it.copy(notes = value) }
    fun setNewTask(value: String) = _state.update { it.copy(newTask = value) }

    /** Sets one task to Done or Not done. */
    fun setTaskDone(key: Int, done: Boolean) =
        _state.update { s -> s.copy(tasks = s.tasks.map { if (it.key == key) it.copy(done = done) else it }) }

    /** Adds the typed text as tasks, one per line (a pasted list works too). They start as Not done. */
    fun addTasks() {
        val lines = splitPlanTasks(_state.value.newTask)
        if (lines.isEmpty()) return
        _state.update { s -> s.copy(tasks = s.tasks + lines.map { ReviewTask(nextKey++, null, it, false) }, newTask = "") }
    }

    /** Removes a task that was typed in this review and not saved yet. */
    fun removeNewTask(key: Int) =
        _state.update { s -> s.copy(tasks = s.tasks.filterNot { it.key == key && it.id == null }) }

    /** Saves the review, removes its notification, re-plans alarms, then calls [onSaved]. */
    fun save(onSaved: () -> Unit) {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                reminders.saveReview(date, s.rating, s.wentWell.trim(), s.slipped.trim(), s.notes.trim())
                ocr.saveTaskResults(date, s.tasks.map { TaskResult(it.id, it.text, it.done) })
                _state.update { it.copy(saving = false, editing = true) }
                onSaved()
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = "Could not save the review: ${e.message}") }
            }
        }
    }
}
