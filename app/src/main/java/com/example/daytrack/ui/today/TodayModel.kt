package com.example.daytrack.ui.today

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.DayOutcome
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.dayOutcome
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.components.CheckpointState
import com.example.daytrack.util.toHHmm
import com.example.daytrack.widget.WidgetTarget
import com.example.daytrack.widget.buildWidgetModel
import com.example.daytrack.widget.durationWords
import com.example.daytrack.widget.minutesUntil
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/*
 * Pure functions: no Android, no database. They decide what the Today screen shows (Phase 16) and are unit-tested on the
 * JVM with a fixed time. Buddy's mood and the overdue minutes come from the same rule as the widget.
 */

/** Up to this many minutes late still counts as "on time". */
const val ON_TIME_MINUTES = 10

/** What tapping a checkpoint row does. */
sealed interface RowAction {
    data object None : RowAction
    /** A saved photo; [retake] opens the camera for the same checkpoint again. */
    data class Photo(val title: String, val path: String, val retake: WidgetTarget) : RowAction
    data class Open(val target: WidgetTarget) : RowAction
}

/** One line of "Today's checkpoints". */
data class TodayRow(
    val title: String,
    val subtitle: String,
    val state: CheckpointState,
    val badge: String,
    val action: RowAction,
)

/** The big card for what to do next. [overdue] gives it the coral style. */
data class NextAction(
    val label: String,
    val title: String,
    val subtitle: String,
    val overdue: Boolean,
    val target: WidgetTarget,
)

/** The card at the top: Buddy in a ring, a mood chip and the one line that matters now. */
data class TodayHero(
    val mood: BuddyMood,
    val done: Int,
    val total: Int,
    val chip: String,
    val line: String,
) {
    val progress: Float get() = if (total <= 0) 0f else done.toFloat() / total
}

/** Everything the Today screen draws for one moment. */
data class TodayModel(
    val greeting: String,
    val hero: TodayHero,
    val next: NextAction?,
    val rows: List<TodayRow>,
    val overdue: Boolean,
    val focusLocked: Boolean,
)

/** "Good morning" until 12:00, "Good afternoon" until 17:00, then "Good evening". */
fun greetingFor(now: ZonedDateTime): String = when {
    now.hour < 12 -> "Good morning"
    now.hour < 17 -> "Good afternoon"
    else -> "Good evening"
}

/** How [doneAt] compares to [due]: 0 for on time (up to [ON_TIME_MINUTES] late), else the minutes late. */
internal fun minutesLate(due: ZonedDateTime, doneAt: Instant, zone: ZoneId): Int {
    val late = Duration.between(due, doneAt.atZone(zone)).toMinutes().toInt()
    return if (late <= ON_TIME_MINUTES) 0 else late
}

/**
 * Works out the Today screen for [now].
 *
 * On a holiday there are no rows and no next action. The next action follows the widget's order: the morning plan, then
 * a check-in whose time has passed, then the review once it is due, then the next check-in, then the review.
 */
fun buildTodayModel(
    now: ZonedDateTime,
    state: DayState,
    settings: Settings,
    streak: Int,
    diamonds: Int,
    mood: BuddyMood? = null,
    elapsedNow: Long? = null,
): TodayModel {
    val widget = buildWidgetModel(now, state, settings, streak, diamonds, mood, elapsedNow)
    val date = state.day.date
    val zone = now.zone
    val schedule = state.day.scheduleIn(settings)
    val holiday = widget.holiday
    val skipped = widget.daySkipped
    val planStart = date.atTime(schedule.morningStart).atZone(zone)
    val planCutoff = date.atTime(schedule.morningCutoff).atZone(zone)
    val reviewAt = date.atTime(schedule.reviewTime).atZone(zone)
    val slotAt = { check: CheckIn -> date.atTime(check.slotTime).atZone(zone) }

    // The rows, with every PENDING item not yet due marked LATER; the first of them becomes NEXT below.
    val rows = mutableListOf<TodayRow>()
    if (!holiday) {
        rows += planRow(state, now, planStart, zone)
        state.checkIns.forEach { rows += checkInRow(it, now, slotAt(it), zone) }
        rows += reviewRow(state, now, reviewAt)
    }
    val firstLater = rows.indexOfFirst { it.state == CheckpointState.LATER && it.badge == LATER_BADGE }
    if (firstLater >= 0) rows[firstLater] = rows[firstLater].copy(state = CheckpointState.NEXT)

    val pending = state.checkIns.filter { it.status == Status.PENDING }
    val duePending = pending.firstOrNull { !now.isBefore(slotAt(it)) }
    val nextPending = pending.firstOrNull { now.isBefore(slotAt(it)) }
    val reviewDue = !now.isBefore(reviewAt)

    val next: NextAction? = when {
        holiday || skipped -> null
        state.day.planStatus == Status.PENDING && now.isBefore(planCutoff) -> {
            val late = !now.isBefore(planStart)
            NextAction(
                label = if (late) "OVERDUE PLAN" else "MORNING PLAN",
                title = "Morning plan",
                subtitle = if (late) "${schedule.morningStart.toHHmm()} · ${durationWords(minutesSince(planStart, now))} late"
                else "${schedule.morningStart.toHHmm()} · in ${durationWords(minutesUntil(now, planStart))}",
                overdue = late,
                target = WidgetTarget.PlanCamera,
            )
        }
        duePending != null -> NextAction(
            label = "OVERDUE CHECK-IN",
            title = "${duePending.displayName()} · ${duePending.slotTime.toHHmm()}",
            subtitle = "${durationWords(minutesSince(slotAt(duePending), now))} late · photo needed",
            overdue = true,
            target = WidgetTarget.CheckInCamera(duePending.id),
        )
        reviewDue && state.review == null -> NextAction(
            label = "EVENING REVIEW",
            title = "Evening review · ${schedule.reviewTime.toHHmm()}",
            subtitle = "Rate your day",
            overdue = false,
            target = WidgetTarget.Review,
        )
        nextPending != null -> NextAction(
            label = "NEXT CHECK-IN",
            title = "${nextPending.displayName()} · ${nextPending.slotTime.toHHmm()}",
            subtitle = "in ${durationWords(minutesUntil(now, slotAt(nextPending)))}",
            overdue = false,
            target = WidgetTarget.CheckInCamera(nextPending.id),
        )
        state.review == null -> NextAction(
            label = "EVENING REVIEW",
            title = "Evening review · ${schedule.reviewTime.toHHmm()}",
            subtitle = "in ${durationWords(minutesUntil(now, reviewAt))}",
            overdue = false,
            target = WidgetTarget.Review,
        )
        else -> null
    }

    // An unnamed check-in is called by its time ("Check-in 16:00") so the line says which one is late.
    val lateName = if (widget.title == "Check-in" && duePending != null) "Check-in ${duePending.slotTime.toHHmm()}" else widget.title
    val total = widget.progress.size
    val done = widget.progressDone
    val complete = dayOutcome(state.day, state.checkIns, state.review) == DayOutcome.COMPLETE
    val line = when {
        holiday -> widget.headline
        skipped -> "Today is skipped. Reminders are off until midnight."
        widget.overdue && widget.overdueMinutes > 0 ->
            "$lateName is ${durationWords(widget.overdueMinutes)} late. " +
                (if (widget.overdueMinutes > com.example.daytrack.widget.ANGRY_AFTER_MINUTES) "Let's fix it!" else "A photo fixes it.")
        widget.overdue -> "$lateName is due now. A photo is all it takes."
        complete -> "Day complete. Great work!"
        state.review != null -> "Review saved. See you tomorrow."
        reviewDue && state.review == null && pending.isEmpty() -> "All check-ins done. Write your review."
        done == 0 -> "$total checkpoints today. Let's start!"
        widget.mood == BuddyMood.ANGRY || widget.mood == BuddyMood.ANNOYED -> "$done of $total done today. Let's pick up the pace."
        widget.mood == BuddyMood.OKAY -> "$done of $total done today. Keep going."
        else -> "$done of $total done today. You're on a roll!"
    }

    return TodayModel(
        greeting = greetingFor(now),
        hero = TodayHero(widget.mood, done, total, "Buddy is ${widget.mood.word}", line),
        next = next,
        rows = rows,
        overdue = widget.overdue,
        focusLocked = widget.focusLocked,
    )
}

private const val LATER_BADGE = "Later"

private fun minutesSince(from: ZonedDateTime, now: ZonedDateTime): Int =
    Duration.between(from, now).toMinutes().toInt().coerceAtLeast(0)

private fun planRow(state: DayState, now: ZonedDateTime, start: ZonedDateTime, zone: ZoneId): TodayRow {
    val day = state.day
    val time = start.toLocalTime().toHHmm()
    val photo = day.planPhotoPath
    return when (day.planStatus) {
        Status.DONE -> {
            val saved = day.planSavedAt
            val late = if (saved != null) minutesLate(start, saved, zone) else 0
            TodayRow(
                title = "Morning plan",
                subtitle = if (saved != null) "$time · sent ${saved.atZone(zone).toLocalTime().toHHmm()}" else time,
                state = if (late == 0) CheckpointState.DONE else CheckpointState.LATE,
                badge = if (late == 0) CheckpointState.DONE.word else "${durationWords(late)} late",
                action = if (photo != null) RowAction.Photo("Today's plan", photo, WidgetTarget.PlanCamera) else RowAction.None,
            )
        }
        Status.PENDING ->
            if (!now.isBefore(start)) {
                TodayRow("Morning plan", "$time · not sent yet", CheckpointState.OVERDUE,
                    "${durationWords(minutesSince(start, now))} late", RowAction.Open(WidgetTarget.PlanCamera))
            } else {
                TodayRow("Morning plan", "$time · not sent yet", CheckpointState.LATER, LATER_BADGE, RowAction.Open(WidgetTarget.PlanCamera))
            }
        Status.MISSED ->
            TodayRow("Morning plan", "$time · no plan in time. Tap to add it", CheckpointState.OVERDUE, "Missed", RowAction.Open(WidgetTarget.PlanCamera))
        Status.SKIPPED -> TodayRow("Morning plan", "$time · skipped", CheckpointState.LATER, "Skipped", RowAction.None)
        Status.HOLIDAY -> TodayRow("Morning plan", "$time · holiday", CheckpointState.LATER, "Holiday", RowAction.None)
    }
}

private fun checkInRow(item: CheckIn, now: ZonedDateTime, due: ZonedDateTime, zone: ZoneId): TodayRow {
    val time = item.slotTime.toHHmm()
    val title = item.displayName()
    val open = RowAction.Open(WidgetTarget.CheckInCamera(item.id))
    return when (item.status) {
        Status.DONE -> {
            val at = item.doneAt
            val late = if (at != null) minutesLate(due, at, zone) else 0
            TodayRow(
                title = title,
                subtitle = if (at != null) "$time · sent ${at.atZone(zone).toLocalTime().toHHmm()}" else time,
                state = if (late == 0) CheckpointState.DONE else CheckpointState.LATE,
                badge = if (late == 0) CheckpointState.DONE.word else "${durationWords(late)} late",
                action = item.photoPath?.let { RowAction.Photo(title, it, WidgetTarget.CheckInCamera(item.id)) } ?: RowAction.None,
            )
        }
        Status.PENDING ->
            if (!now.isBefore(due)) {
                TodayRow(title, "$time · not sent yet", CheckpointState.OVERDUE, "${durationWords(minutesSince(due, now))} late", open)
            } else {
                TodayRow(title, time, CheckpointState.LATER, LATER_BADGE, open)
            }
        Status.MISSED -> TodayRow(title, "$time · no photo in time. Tap to add one", CheckpointState.OVERDUE, "Missed", open)
        Status.SKIPPED -> TodayRow(title, "$time · skipped", CheckpointState.LATER, "Skipped", RowAction.None)
        Status.HOLIDAY -> TodayRow(title, "$time · holiday", CheckpointState.LATER, "Holiday", RowAction.None)
    }
}

private fun reviewRow(state: DayState, now: ZonedDateTime, at: ZonedDateTime): TodayRow {
    val time = at.toLocalTime().toHHmm()
    val review = state.review
    val open = RowAction.Open(WidgetTarget.Review)
    return when {
        review != null -> TodayRow("Evening review", "$time · rated ${review.rating} out of 5", CheckpointState.DONE, "Saved", open)
        state.day.daySkipped -> TodayRow("Evening review", "$time · skipped", CheckpointState.LATER, "Skipped", RowAction.None)
        !now.isBefore(at) -> TodayRow("Evening review", "$time · not written yet", CheckpointState.OVERDUE, "Due", open)
        else -> TodayRow("Evening review", time, CheckpointState.LATER, LATER_BADGE, open)
    }
}
