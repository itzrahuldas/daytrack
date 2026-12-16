package com.example.daytrack.focus

import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.checkpointTitle
import com.example.daytrack.data.isHolidayDay
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.data.missedMoment
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/*
 * Pure functions for the focus lock: no Android, no database, no clock. They decide whether a locked app must be
 * covered by DayTrack's lock screen right now, and they count the emergency passes. Unit-tested with fixed times.
 */

/** The apps locked on a fresh install. */
val DEFAULT_LOCKED_APPS: Set<String> = setOf(
    "com.instagram.android",
    "com.snapchat.android",
    "com.google.android.youtube",
)

const val MAX_EMERGENCY_PASSES_PER_DAY = 2
const val EMERGENCY_PASS_MINUTES = 10L

/** The checkpoint that is overdue: the morning plan ([checkInId] null) or one check-in. */
data class OverdueCheckpoint(
    val isPlan: Boolean,
    val checkInId: Long?,
    /** For example "Today's plan" or "Before lunch (12:30)". */
    val title: String,
    /** When its alarm first fired. */
    val since: ZonedDateTime,
)

/** What the lock does right now. */
sealed interface LockState {
    /** Nothing is overdue, or the lock does not apply right now. Locked apps open normally. */
    data object Inactive : LockState

    /** [checkpoint] is overdue: locked apps are covered. */
    data class Locked(val checkpoint: OverdueCheckpoint) : LockState

    /** A checkpoint is overdue but an emergency pass is running until [until]. Locked apps open normally. */
    data class OnPass(val checkpoint: OverdueCheckpoint, val until: ZonedDateTime) : LockState
}

/** True only for [LockState.Locked]. */
val LockState.blocksApps: Boolean get() = this is LockState.Locked

/**
 * The lock state at [now] for the day in [state].
 *
 * A checkpoint is overdue from its alarm until its photo is saved, or until it becomes MISSED or SKIPPED:
 * - the morning plan: PENDING, from the morning start until the cut-off;
 * - a check-in: PENDING, from its time until slot + (maxSnoozes + 1) x snoozeMinutes.
 * The review never locks anything. Nothing locks while Skip today is on, before the morning start,
 * or from the review time on (the night, until the next morning alarm).
 * With several overdue checkpoints the earliest is the one shown.
 * [elapsedNow] is SystemClock.elapsedRealtime(): the emergency pass is measured with it, so changing the phone's clock
 * cannot stretch or shorten the pass (see [EmergencyPass.runningUntil]).
 */
fun lockState(now: ZonedDateTime, state: DayState, settings: Settings, elapsedNow: Long? = null): LockState {
    val today = now.toLocalDate()
    if (state.day.date != today) return LockState.Inactive
    if (state.day.daySkipped || settings.isSkipToday(today)) return LockState.Inactive
    if (settings.isHoliday(today) || isHolidayDay(state.day, state.checkIns)) return LockState.Inactive

    val zone = now.zone
    val schedule = state.day.scheduleIn(settings)
    val morningStart = today.atTime(schedule.morningStart).atZone(zone)
    val reviewStart = today.atTime(schedule.reviewTime).atZone(zone)
    if (now.isBefore(morningStart) || !now.isBefore(reviewStart)) return LockState.Inactive

    val overdue = mutableListOf<OverdueCheckpoint>()
    val planEnd = today.atTime(schedule.morningCutoff).atZone(zone)
    if (state.day.planStatus == Status.PENDING && now.isBefore(planEnd)) {
        overdue += OverdueCheckpoint(isPlan = true, checkInId = null, title = "Today's plan", since = morningStart)
    }
    for (item in state.checkIns) {
        if (item.status != Status.PENDING) continue
        val start = today.atTime(item.slotTime).atZone(zone)
        if (now.isBefore(start)) continue
        if (!now.isBefore(missedMoment(start, settings.snoozeMinutes, settings.maxSnoozes))) continue
        overdue += OverdueCheckpoint(false, item.id, checkpointTitle(item.label, item.slotTime), start)
    }
    val first = overdue.minByOrNull { it.since } ?: return LockState.Inactive

    val passUntil = settings.emergency.runningUntil(now, elapsedNow)
    return if (passUntil != null) LockState.OnPass(first, passUntil) else LockState.Locked(first)
}

/** How long [checkpoint] has been overdue at [now], never negative. */
fun overdueFor(now: ZonedDateTime, checkpoint: OverdueCheckpoint): Duration =
    Duration.between(checkpoint.since, now).let { if (it.isNegative) Duration.ZERO else it }

/** "12 min", "1 h 05 min" or "less than a minute". */
fun formatOverdue(duration: Duration): String {
    val minutes = duration.toMinutes()
    return when {
        minutes < 1 -> "less than a minute"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${"%02d".format(minutes % 60)} min"
    }
}

/**
 * The emergency passes used today. [count] belongs to [date]; on any other date it is worth nothing.
 * [until] is when the running pass ends (null: none ever used).
 */
data class EmergencyPass(
    val date: LocalDate? = null,
    val count: Int = 0,
    val until: Instant? = null,
    /** SystemClock.elapsedRealtime() when the running pass started; null for a pass saved before this was kept. */
    val startedElapsedMs: Long? = null,
) {
    /** Passes still available on [today]. */
    fun left(today: LocalDate): Int =
        if (date == today) (MAX_EMERGENCY_PASSES_PER_DAY - count).coerceAtLeast(0) else MAX_EMERGENCY_PASSES_PER_DAY

    /**
     * When the pass running at [now] ends, or null if none runs.
     *
     * A pass lasts [EMERGENCY_PASS_MINUTES] and is measured with the elapsed-time clock ([elapsedNow] and
     * [startedElapsedMs], which keep counting whatever the phone's date and time are set to), so a clock change
     * can neither stretch nor shorten it. If [elapsedNow] is lower than [startedElapsedMs] the phone has restarted
     * since the pass began (that clock starts again from zero), and the wall clock decides instead: the saved end
     * counts only if it is in the future and no further away than a pass can last. An end further ahead than that was
     * written while the phone's clock was wrong, and must not switch the lock off.
     */
    fun runningUntil(now: ZonedDateTime, elapsedNow: Long? = null): ZonedDateTime? {
        val end = until ?: return null
        val started = startedElapsedMs
        if (started != null && elapsedNow != null && elapsedNow >= started) {
            val left = EMERGENCY_PASS_MINUTES * 60_000L - (elapsedNow - started)
            return if (left > 0) now.plus(Duration.ofMillis(left)) else null
        }
        val endZoned = end.atZone(now.zone)
        val latest = now.plusMinutes(EMERGENCY_PASS_MINUTES)
        return if (now.isBefore(endZoned) && !endZoned.isAfter(latest)) endZoned else null
    }

    /** The record after using one pass at [now], or null if none is left today. */
    fun use(now: ZonedDateTime, elapsedNow: Long? = null): EmergencyPass? {
        val today = now.toLocalDate()
        if (left(today) <= 0) return null
        val used = if (date == today) count else 0
        return EmergencyPass(today, used + 1, now.toInstant().plus(Duration.ofMinutes(EMERGENCY_PASS_MINUTES)), elapsedNow)
    }
}
