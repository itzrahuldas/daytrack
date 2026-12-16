package com.example.daytrack.stats

import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.widget.buildWidgetModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZonedDateTime

/**
 * Buddy's mood (Phase 17), the same everywhere: Today, the widget, nudges and the focus lock screen. It reads the week score
 * and the overdue checkpoint, asks the pure rules ([targetMood], [smoothMood]) and remembers the result in the settings
 * so Buddy moves at most one step every 30 minutes.
 */
class BuddyMoodEngine(
    private val repository: DayRepository,
    private val settingsStore: SettingsStore,
    private val clock: Clock,
) {
    private val lock = Mutex()

    /** The week score as of [now], or null while nothing is scored yet. */
    suspend fun weekScore(now: ZonedDateTime = ZonedDateTime.now(clock)): Int? {
        val settings = settingsStore.settings.first()
        return weekScore(repository.scoredWeek(now.toLocalDate(), settings), clock.zone)
    }

    /** Buddy's mood right now. Safe to call from several places at once. */
    suspend fun current(now: ZonedDateTime = ZonedDateTime.now(clock)): BuddyMood = lock.withLock {
        val date = now.toLocalDate()
        repository.ensureDay(date)
        val settings = settingsStore.settings.first()
        val state = repository.observeDay(date).first()
        // The widget rules already know what is overdue, which day is skipped or a holiday.
        val rules = buildWidgetModel(now, state, settings, streak = 0, diamonds = 0, elapsedNow = com.example.daytrack.util.SystemElapsedClock.millis())
        val overdue = if (rules.overdue) rules.overdueMinutes else null
        val schedule = state.day.scheduleIn(settings)
        val quiet = inQuietHours(now.toLocalTime(), settings.quietStart, schedule.morningStart)
        val week = weekScore(repository.scoredWeek(date, settings), clock.zone)
        val target = targetMood(week, overdue, rules.holiday, rules.daySkipped, quiet)
        val smoothed = smoothMood(settings.moodMemory, target, now.toInstant(), overdueNow = rules.overdue)
        if (smoothed.memory != settings.moodMemory) settingsStore.setMoodMemory(smoothed.memory)
        smoothed.shown
    }
}
