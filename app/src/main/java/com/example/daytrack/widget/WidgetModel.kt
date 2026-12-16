package com.example.daytrack.widget

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.DayOutcome
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.dayOutcome
import com.example.daytrack.data.holidayHeadline
import com.example.daytrack.data.streakText
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.focus.blocksApps
import com.example.daytrack.focus.lockState
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.util.toHHmm
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Pure functions: no Android, no database. They decide what the home-screen widget shows and are
 * unit-tested on the JVM with a fixed time.
 */

/** How the headline line is coloured. */
enum class WidgetTone { NORMAL, ACCENT, WARNING }

/** The screen the widget button opens. */
sealed interface WidgetTarget {
    data object Today : WidgetTarget
    data object PlanCamera : WidgetTarget
    data class CheckInCamera(val checkInId: Long) : WidgetTarget
    data object Review : WidgetTarget
}

/** Everything the widget layouts need, already worked out. */
data class WidgetModel(
    /** For example "Tue 15 Dec". */
    val dateLabel: String,
    val streak: Int,
    /** Diamonds in hand (Phase 12). */
    val diamonds: Int = 0,
    /** The next-action line, for example "Check-in 13:00". */
    val headline: String,
    val tone: WidgetTone,
    val buttonLabel: String,
    val target: WidgetTarget,
    val planStatus: Status,
    /** One status per check-in, in time order. */
    val checkInStatuses: List<Status>,
    val checkInsDone: Int,
    val reviewSaved: Boolean,
    val daySkipped: Boolean,
    /** True on a holiday day: the headline says "Holiday until ...". */
    val holiday: Boolean = false,
    /** True while the Focus lock is covering the locked apps (a checkpoint is overdue). Shows a small lock icon. */
    val focusLocked: Boolean = false,
    /** Buddy's mood on the widget (Phase 15/16 rule, see [widgetMood]). */
    val mood: BuddyMood = BuddyMood.HAPPY,
    /** True while a checkpoint (the plan or a check-in) has rung and has no photo yet. Turns the camera button coral. */
    val overdue: Boolean = false,
    /** Minutes since that checkpoint was due; 0 when nothing is overdue. */
    val overdueMinutes: Int = 0,
    /** The name of what comes next, for example "After lunch" or "Morning plan". */
    val title: String = headline,
    /** One line under the title, for example "15:00 \u00B7 46 min late" or "15:00 \u00B7 in 2 h 20 min". */
    val subtitle: String = "",
    /** The time of that checkpoint for the small widget, for example "15:00"; empty when there is none. */
    val timeLabel: String = "",
    /** The big line of the small widget: the time of the checkpoint, or a short title when there is no time ("Day done"). */
    val smallTitle: String = timeLabel.ifEmpty { title },
    /** The short line under [smallTitle] on the small widget: "46 min late", the title, or "Rated 4/5". */
    val caption: String = title,
    /** One status per checkpoint of the day: the plan, each check-in, the review (DONE once saved, else PENDING). Empty on a holiday. */
    val progress: List<Status> = emptyList(),
) {
    /** How many checkpoints are DONE. */
    val progressDone: Int get() = progress.count { it == Status.DONE }

    /** For example "3 of 5 done"; empty when there are no checkpoints. */
    val progressText: String get() = if (progress.isEmpty()) "" else "$progressDone of ${progress.size} done"

    /** The ring fill in twelfths (0 to 12), see [ringSteps]. */
    val ringSteps: Int get() = ringSteps(progressDone, progress.size)

    /** The label of the pill button on the large widget: shorter than [buttonLabel] so the progress dots keep their room. */
    val widgetButtonLabel: String get() = when (target) {
        WidgetTarget.PlanCamera -> "Plan photo"
        is WidgetTarget.CheckInCamera -> "Take photo"
        WidgetTarget.Review -> "Review"
        WidgetTarget.Today -> "Open"
    }

    /** True when the button opens a camera (the small widget then shows a round camera button). */
    val opensCamera: Boolean get() = target is WidgetTarget.PlanCamera || target is WidgetTarget.CheckInCamera

    /** For example "12 days, 2 diamonds". */
    val streakText: String get() = streakText(streak, diamonds)
}

/** "46 min", "1 h", "2 h 20 min". */
fun durationWords(minutes: Int): String {
    val m = minutes.coerceAtLeast(0)
    return when {
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}

/** Whole minutes from [from] to [to], rounded up (so "in 3 h" at exactly three hours, "in 1 min" with 10 seconds left). */
fun minutesUntil(from: ZonedDateTime, to: ZonedDateTime): Int {
    val seconds = java.time.Duration.between(from, to).seconds
    return if (seconds <= 0) 0 else ((seconds + 59) / 60).toInt()
}

/** How full the widget ring is, in twelfths: 0 only when nothing is done, 12 only when everything is, else 1 to 11. */
fun ringSteps(done: Int, total: Int): Int = when {
    total <= 0 || done <= 0 -> 0
    done >= total -> 12
    else -> Math.round(12f * done / total).coerceIn(1, 11)
}

/** More than this many minutes overdue and Buddy is angry instead of annoyed. */
const val ANGRY_AFTER_MINUTES = 30

/**
 * Buddy's mood on the widget. A holiday is HOLIDAY; a skipped day is SLEEPING; an overdue checkpoint is ANNOYED, and
 * ANGRY once it is more than [ANGRY_AFTER_MINUTES] late; from the review time on Buddy sleeps; otherwise HAPPY.
 */
fun widgetMood(holiday: Boolean, skipped: Boolean, overdueMinutes: Int?, afterReviewTime: Boolean): BuddyMood = when {
    holiday -> BuddyMood.HOLIDAY
    skipped -> BuddyMood.SLEEPING
    overdueMinutes != null && overdueMinutes > ANGRY_AFTER_MINUTES -> BuddyMood.ANGRY
    overdueMinutes != null -> BuddyMood.ANNOYED
    afterReviewTime -> BuddyMood.SLEEPING
    else -> BuddyMood.HAPPY
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/**
 * Works out the widget content for [now].
 *
 * The headline and button follow this order:
 * 0. A holiday: "Holiday until 24 Dec", opens Today.
 * 1. "Skip today" on: "Day skipped", opens Today.
 * 2. Plan PENDING before the morning cut-off: "Write today's plan", opens the camera in plan mode.
 * 3. A check-in whose time has passed and is still PENDING (the earliest one): "Check-in 13:00", opens its camera.
 * 4. Review time passed and no review saved: "Review your day", opens Review.
 * 5. Everything done: "Day done, rated 4/5", opens Today.
 * 6. Otherwise "Next check-in 16:00" (or "Review at 22:00" when no check-in is left), opens Today.
 */
fun buildWidgetModel(
    now: ZonedDateTime,
    state: DayState,
    settings: Settings,
    streak: Int,
    diamonds: Int = 0,
    mood: BuddyMood? = null,
    /** SystemClock.elapsedRealtime(), for the emergency pass; null: the pass is judged by the wall clock alone. */
    elapsedNow: Long? = null,
): WidgetModel {
    val date = state.day.date
    val skipped = state.day.daySkipped || settings.isSkipToday(date)
    val schedule = state.day.scheduleIn(settings)
    val holidayEnd = settings.holiday?.takeIf { date in it }?.end
    val atSlot = { check: CheckIn -> date.atTime(check.slotTime).atZone(now.zone) }
    val pending = state.checkIns.filter { it.status == Status.PENDING }
    val duePending = pending.firstOrNull { !now.isBefore(atSlot(it)) }
    val nextPending = pending.firstOrNull { now.isBefore(atSlot(it)) }
    val reviewDue = !now.isBefore(date.atTime(schedule.reviewTime).atZone(now.zone))
    val rating = state.review?.rating

    val headline: String
    val tone: WidgetTone
    val button: String
    val target: WidgetTarget
    when {
        holidayEnd != null -> {
            headline = holidayHeadline(holidayEnd); tone = WidgetTone.NORMAL; button = "Open"; target = WidgetTarget.Today
        }
        skipped -> {
            headline = "Day skipped"; tone = WidgetTone.NORMAL; button = "Open"; target = WidgetTarget.Today
        }
        state.day.planStatus == Status.PENDING &&
            now.isBefore(date.atTime(schedule.morningCutoff).atZone(now.zone)) -> {
            headline = "Write today's plan"; tone = WidgetTone.ACCENT; button = "Take plan photo"
            target = WidgetTarget.PlanCamera
        }
        duePending != null -> {
            headline = duePending.title(); tone = WidgetTone.WARNING; button = "Take photo"
            target = WidgetTarget.CheckInCamera(duePending.id)
        }
        reviewDue && state.review == null -> {
            headline = "Review your day"; tone = WidgetTone.ACCENT; button = "Write review"
            target = WidgetTarget.Review
        }
        dayOutcome(state.day, state.checkIns, state.review) == DayOutcome.COMPLETE -> {
            headline = "Day done, rated $rating/5"; tone = WidgetTone.NORMAL; button = "Open"
            target = WidgetTarget.Today
        }
        nextPending != null -> {
            headline = if (nextPending.label.isBlank()) "Next check-in ${nextPending.slotTime.toHHmm()}"
            else "Next: ${nextPending.label} ${nextPending.slotTime.toHHmm()}"
            tone = WidgetTone.NORMAL; button = "Open"
            target = WidgetTarget.Today
        }
        state.review == null -> {
            headline = "Review at ${schedule.reviewTime.toHHmm()}"; tone = WidgetTone.NORMAL; button = "Open"
            target = WidgetTarget.Today
        }
        else -> {
            // The review is saved but something was missed, so the day cannot be "done".
            headline = "Day over, rated $rating/5"; tone = WidgetTone.NORMAL; button = "Open"
            target = WidgetTarget.Today
        }
    }

    // Overdue: the plan after its first alarm and before the cut-off, or a check-in whose time has passed.
    val planStart = date.atTime(schedule.morningStart).atZone(now.zone)
    val planOverdue = state.day.planStatus == Status.PENDING && !now.isBefore(planStart) &&
        now.isBefore(date.atTime(schedule.morningCutoff).atZone(now.zone))
    val overdueSince = when {
        holidayEnd != null || skipped -> null
        planOverdue -> planStart
        duePending != null -> atSlot(duePending)
        else -> null
    }
    val overdueMinutes = overdueSince?.let { java.time.Duration.between(it, now).toMinutes().toInt().coerceAtLeast(0) }
    val late = overdueMinutes?.let { "${durationWords(it)} late" }

    val title: String
    val subtitle: String
    val timeLabel: String
    when {
        holidayEnd != null -> { title = headline; subtitle = "No reminders today"; timeLabel = "" }
        skipped -> { title = "Day skipped"; subtitle = "Reminders are off until midnight"; timeLabel = "" }
        target == WidgetTarget.PlanCamera -> {
            title = "Morning plan"
            timeLabel = schedule.morningStart.toHHmm()
            subtitle = late?.let { "${timeLabel} \u00B7 $it" } ?: "Starts at $timeLabel"
        }
        duePending != null && target is WidgetTarget.CheckInCamera -> {
            title = duePending.label.ifBlank { "Check-in" }
            timeLabel = duePending.slotTime.toHHmm()
            subtitle = "$timeLabel \u00B7 $late"
        }
        target == WidgetTarget.Review -> {
            title = "Evening review"; timeLabel = schedule.reviewTime.toHHmm(); subtitle = "Rate your day"
        }
        headline.startsWith("Day done") || headline.startsWith("Day over") -> {
            title = headline.substringBefore(","); timeLabel = ""; subtitle = "Rated $rating/5"
        }
        nextPending != null -> {
            title = nextPending.label.ifBlank { "Check-in" }
            timeLabel = nextPending.slotTime.toHHmm()
            val wait = minutesUntil(now, atSlot(nextPending))
            subtitle = "$timeLabel \u00B7 in ${durationWords(wait)}"
        }
        else -> {
            title = "Evening review"; timeLabel = schedule.reviewTime.toHHmm()
            val wait = minutesUntil(now, date.atTime(schedule.reviewTime).atZone(now.zone))
            subtitle = "$timeLabel \u00B7 in ${durationWords(wait)}"
        }
    }
    val progress = if (holidayEnd != null) emptyList()
    else listOf(state.day.planStatus) + state.checkIns.map { it.status } + (if (state.review != null) Status.DONE else Status.PENDING)

    return WidgetModel(
        dateLabel = date.format(DATE_FORMAT),
        streak = streak,
        diamonds = diamonds,
        headline = headline,
        tone = tone,
        buttonLabel = button,
        target = target,
        planStatus = state.day.planStatus,
        checkInStatuses = state.checkIns.map { it.status },
        checkInsDone = state.checkIns.count { it.status == Status.DONE },
        reviewSaved = state.review != null,
        daySkipped = skipped,
        holiday = holidayEnd != null,
        focusLocked = lockState(now, state, settings, elapsedNow).blocksApps && settings.lockedApps.isNotEmpty(),
        mood = mood ?: widgetMood(holidayEnd != null, skipped, overdueMinutes, reviewDue),
        overdue = overdueMinutes != null,
        overdueMinutes = overdueMinutes ?: 0,
        title = title,
        subtitle = subtitle,
        timeLabel = timeLabel,
        smallTitle = when {
            holidayEnd != null -> "Holiday"
            else -> timeLabel.ifEmpty { title }
        },
        caption = when {
            holidayEnd != null -> headline.removePrefix("Holiday ")
            skipped -> "Reminders off"
            late != null -> late
            timeLabel.isEmpty() -> subtitle
            target == WidgetTarget.Review -> "Evening review"
            else -> title
        },
        progress = progress,
    )
}
