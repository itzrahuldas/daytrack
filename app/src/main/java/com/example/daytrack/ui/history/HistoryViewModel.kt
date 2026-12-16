package com.example.daytrack.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.daytrack.data.DayCategory
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.DayState
import com.example.daytrack.util.today
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/** The month being shown in the History calendar and the colour of each recorded day in it. */
class HistoryViewModel(repository: DayRepository, private val clock: Clock) : ViewModel() {
    /** Read each time, so a screen left open past midnight still outlines the right day. */
    val today: LocalDate get() = clock.today()
    private val currentMonth = YearMonth.from(clock.today())

    private val _month = MutableStateFlow(currentMonth)
    val month: StateFlow<YearMonth> = _month.asStateFlow()

    /** The categories of the shown month, live. Days with no record are absent. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val categories: StateFlow<Map<LocalDate, DayCategory>> = _month
        .flatMapLatest { repository.observeMonth(it, clock.today()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** There is nothing to see after the current month. */
    val canGoForward: StateFlow<Boolean> = _month
        .map { it < currentMonth }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun previousMonth() = _month.update { it.minusMonths(1) }
    fun nextMonth() = _month.update { if (it < currentMonth) it.plusMonths(1) else it }
}

/** What the day-detail screen shows: not loaded yet, a day, or no record. */
data class DayDetailUi(val loaded: Boolean = false, val state: DayState? = null, val category: DayCategory? = null)

/** One recorded day, live, for the day-detail screen. Never creates a record. */
class DayDetailViewModel(
    val date: LocalDate,
    repository: DayRepository,
    today: LocalDate,
    ocr: com.example.daytrack.ocr.OcrRepository,
) : ViewModel() {
    /** The plan tasks of the day (read-only here; edit them on Today). */
    val tasks: StateFlow<List<com.example.daytrack.data.PlanTask>> = ocr.observeTasks(date)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val ui: StateFlow<DayDetailUi> = kotlinx.coroutines.flow.combine(
        repository.observeExistingDay(date),
        repository.observeFrozen(date),
    ) { state, frozen ->
            DayDetailUi(
                loaded = true,
                state = state,
                category = when {
                    state != null -> com.example.daytrack.data.dayCategory(state.day, state.checkIns, state.review, today, frozen)
                    frozen -> DayCategory.FROZEN
                    else -> null
                },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DayDetailUi())
}
