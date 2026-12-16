package com.example.daytrack.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.daytrack.alarm.AlarmScheduler
import com.example.daytrack.alarm.RequestCodes
import com.example.daytrack.data.CheckInSlot
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.Holiday
import com.example.daytrack.data.Schedule
import com.example.daytrack.data.ScheduleKind
import com.example.daytrack.data.NudgeFrequency
import com.example.daytrack.data.Settings
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.util.PhotoStore
import com.example.daytrack.util.today
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Every function saves immediately and then re-plans the alarms; there is no Save button. */
class SettingsViewModel(
    private val store: SettingsStore,
    private val repository: DayRepository,
    private val scheduler: AlarmScheduler,
    private val clock: Clock,
    private val photoStore: PhotoStore,
) : ViewModel() {

    val settings: StateFlow<Settings> = store.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val skipToday: StateFlow<Boolean> = store.settings
        .map { it.isSkipToday(clock.today()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setWakeTime(kind: ScheduleKind, time: LocalTime) = changeSchedule(kind) { it.copy(morningStart = time) }
    fun setMorningInterval(kind: ScheduleKind, minutes: Int) = changeSchedule(kind) { it.copy(morningIntervalMinutes = minutes) }
    fun setMorningCutoff(kind: ScheduleKind, time: LocalTime) = changeSchedule(kind) { it.copy(morningCutoff = time) }
    fun setReviewTime(kind: ScheduleKind, time: LocalTime) = changeSchedule(kind) { it.copy(reviewTime = time) }
    fun setSnoozeMinutes(minutes: Int) = change { store.setSnoozeMinutes(minutes) }
    fun setMaxSnoozes(count: Int) = change { store.setMaxSnoozes(count) }

    /** Nudge frequency: the planned nudge is dropped so the next one follows the new range. */
    fun setNudgeFrequency(value: NudgeFrequency) = change {
        store.setNudgeFrequency(value)
        store.setNudgeAt(null)
    }

    fun setQuietStart(time: LocalTime) = change {
        store.setQuietStart(time)
        store.setNudgeAt(null)
    }

    fun setIncludeQuotes(value: Boolean) {
        viewModelScope.launch { store.setIncludeQuotes(value) }
    }

    fun setRingMinutes(minutes: Int) = change { store.setRingMinutes(minutes) }

    /** The apps the Focus lock covers. The lock service reads this list live, so nothing needs re-planning. */
    fun setLockedApps(packages: Set<String>) {
        viewModelScope.launch { store.setLockedApps(packages) }
    }

    private fun slots(kind: ScheduleKind): List<CheckInSlot> = settings.value.scheduleOf(kind).normalizedSlots()

    fun addSlot(kind: ScheduleKind, time: LocalTime) = saveSlots(kind, slots(kind) + CheckInSlot(time))

    /** Moves a check-in to a new time and keeps its name. */
    fun updateSlot(kind: ScheduleKind, old: LocalTime, new: LocalTime) =
        saveSlots(kind, slots(kind).map { if (it.time == old) it.copy(time = new) else it })

    /** Renames a check-in ("Before lunch"). An empty name shows the time instead. */
    fun setSlotLabel(kind: ScheduleKind, time: LocalTime, label: String) =
        saveSlots(kind, slots(kind).map { if (it.time == time) it.copy(label = label) else it })

    fun removeSlot(kind: ScheduleKind, time: LocalTime) = saveSlots(kind, slots(kind).filterNot { it.time == time })

    /** Turns [day] on or off as a weekend day. */
    fun setWeekendDay(day: DayOfWeek, weekend: Boolean) = change {
        val days = settings.value.weekendDays
        store.setWeekendDays(if (weekend) days + day else days - day)
        repository.ensureDay(clock.today())
    }

    /** Starts (or changes) the holiday from [start] to [end], both included. */
    fun setHoliday(start: LocalDate, end: LocalDate, note: String) = change {
        repository.setHoliday(Holiday(start, end, note.trim()), clock.today())
    }

    /** Changes only the note of the current holiday. */
    fun setHolidayNote(note: String) = change {
        settings.value.holiday?.let { repository.setHoliday(it.copy(note = note.trim()), clock.today()) }
    }

    fun endHolidayNow() = change { repository.endHolidayNow(clock.today()) }

    /** Removes a holiday that has not started yet or has already ended. */
    fun removeHoliday() = change { repository.setHoliday(null, clock.today()) }

    private val _cleanupMessage = MutableStateFlow<String?>(null)

    /** What the last "Delete old photos" did, or null before it ran. */
    val cleanupMessage: StateFlow<String?> = _cleanupMessage.asStateFlow()

    /** Deletes the photos of days older than [PHOTO_KEEP_DAYS] days. The records stay. */
    fun deleteOldPhotos() {
        viewModelScope.launch {
            val result = photoStore.deleteOlderThan(clock.today(), PHOTO_KEEP_DAYS)
            _cleanupMessage.value = if (result.files == 0) {
                "No photos older than $PHOTO_KEEP_DAYS days."
            } else {
                "Deleted ${result.files} ${if (result.files == 1) "photo" else "photos"} " +
                    "(%.1f MB) from ${result.days} ${if (result.days == 1) "day" else "days"}. Your records are kept."
                        .format(result.bytes / 1_048_576.0)
            }
        }
    }

    /** Turns reading diary photos on or off. Text already read is kept either way. */
    fun setOcrEnabled(enabled: Boolean) {
        viewModelScope.launch { store.setOcrEnabled(enabled) }
    }

    /** Turns Settings > Advanced > Labs on or off (OCR and Search are parked behind it). */
    fun setLabsEnabled(enabled: Boolean) {
        viewModelScope.launch { store.setLabsEnabled(enabled) }
    }

    /** Turns "Use wallpaper colours" on or off; the theme reads it live, so nothing needs re-planning. */
    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { store.setDynamicColor(enabled) }
    }

    fun setSkipToday(enabled: Boolean) = change { repository.setSkipToday(clock.today(), enabled) }

    /**
     * Saves the slots (at most [RequestCodes.MAX_SLOTS]) of one schedule, then brings today's check-ins in line with
     * them. Today changes only if nothing has rung yet; future days always follow.
     */
    private fun saveSlots(kind: ScheduleKind, slots: List<CheckInSlot>) = changeSchedule(kind) {
        it.copy(slots = Schedule(slots = slots).normalizedSlots().take(RequestCodes.MAX_SLOTS))
    }

    private fun changeSchedule(kind: ScheduleKind, edit: (Schedule) -> Schedule) = change {
        store.updateSchedule(kind, edit)
        repository.ensureDay(clock.today())
    }

    /** Runs [block], then re-plans every alarm so it matches the new settings. */
    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            scheduler.rescheduleAll("settings changed")
        }
    }

    companion object {
        /** Photos older than this many days can be deleted from Settings. */
        const val PHOTO_KEEP_DAYS = 90
    }
}
