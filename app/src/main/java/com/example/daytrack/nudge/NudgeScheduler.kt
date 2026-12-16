package com.example.daytrack.nudge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.daytrack.alarm.AlarmLogger
import com.example.daytrack.alarm.Notifications
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.NudgeFrequency
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.Status
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.quotes.QuoteKeeper
import com.example.daytrack.quotes.momentTags
import com.example.daytrack.stats.BuddyMoodEngine
import com.example.daytrack.stats.inQuietHours
import com.example.daytrack.ui.today.buildTodayModel
import com.example.daytrack.widget.buildWidgetModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.random.Random

/**
 * Plans and posts Buddy's nudges (Phase 17). One nudge is planned at a time with AlarmManager.setWindow and a 10-minute
 * window (inexact, so no exact-alarm permission is needed); when it fires the next one is planned. The rules for
 * *when* are the pure [nextNudge]; the words are [nudgeText].
 */
class NudgeScheduler(
    private val context: Context,
    private val clock: Clock,
    private val settingsStore: SettingsStore,
    private val repository: DayRepository,
    private val moodEngine: BuddyMoodEngine,
    private val quotes: QuoteKeeper,
    private val logger: AlarmLogger,
) {
    private val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)
    private val mutex = Mutex()

    /**
     * Makes sure exactly one nudge is planned. A nudge that is already planned and still valid keeps its time (so asking
     * again and again does not move it); otherwise a new random one is planned. With nudges Off nothing is planned.
     */
    suspend fun ensurePlanned(reason: String) = mutex.withLock {
        val now = ZonedDateTime.now(clock)
        val settings = settingsStore.settings.first()
        val planned = settings.nudgeAt
        val date = planned?.atZone(clock.zone)?.toLocalDate()
        val valid = planned != null && planned.isAfter(now.toInstant()) && settings.nudgeFrequency != NudgeFrequency.OFF &&
            date != null && !settings.isHoliday(date) && !settings.isSkipToday(date)
        if (valid) setAlarm(planned!!) else planNext(now, reason)
    }

    /** Called by the receiver when the alarm window opens: post a nudge if the moment is right, then plan the next. */
    suspend fun fire() = mutex.withLock {
        val now = ZonedDateTime.now(clock)
        val today = now.toLocalDate()
        repository.ensureDay(today)
        val settings = settingsStore.settings.first()
        val state = repository.observeDay(today).first()
        val schedule = state.day.scheduleIn(settings)
        val paused = settings.isSkipToday(today) || state.day.daySkipped || settings.isHoliday(today)
        val quiet = inQuietHours(now.toLocalTime(), settings.quietStart, schedule.morningStart)
        val sameDay = settings.nudgeDate == today
        val sent = if (sameDay) settings.nudgeCount else 0
        val dismissed = if (sameDay) settings.nudgeDismissedInRow else 0

        val note = when {
            settings.nudgeFrequency == NudgeFrequency.OFF -> "ignored: nudges are off"
            paused -> "ignored: holiday or skip today"
            quiet -> "ignored: quiet hours"
            sent >= MAX_NUDGES_PER_DAY -> "ignored: $MAX_NUDGES_PER_DAY nudges already sent today"
            else -> {
                val streak = repository.streakInfo(today)
                val mood = moodEngine.current(now)
                val model = buildTodayModel(now, state, settings, streak.streak, streak.diamonds, mood, com.example.daytrack.util.SystemElapsedClock.millis())
                val widget = buildWidgetModel(now, state, settings, streak.streak, streak.diamonds, mood, com.example.daytrack.util.SystemElapsedClock.millis())
                val nextPending = state.checkIns.filter { it.status == Status.PENDING }
                    .map { it to today.atTime(it.slotTime).atZone(now.zone) }
                    .firstOrNull { it.second.isAfter(now) }
                val facts = NudgeFacts(
                    mood = mood,
                    done = model.hero.done,
                    total = model.hero.total,
                    overdueTitle = if (widget.overdue) widget.title else null,
                    overdueMinutes = widget.overdueMinutes,
                    nextTitle = nextPending?.first?.label?.ifBlank { "Check-in" },
                    nextInMinutes = nextPending?.let { Duration.between(now, it.second).toMinutes().toInt() },
                    streak = streak.streak,
                    diamonds = streak.diamonds,
                )
                val text = nudgeText(facts, sent)
                val quote = if (settings.includeQuotes) {
                    quotes.next(momentTags(mood, widget.overdue, state.day.planStatus == Status.PENDING, now.hour, streak.streak), true)
                } else {
                    null
                }
                val posted = Notifications.postNudge(context, text.title, text.body, quote?.let { "${it.text}\u201D \u2014 ${it.credit}" }, mood)
                settingsStore.setNudgeCounters(today, sent + 1, dismissed)
                if (posted) "posted: ${text.title}" else "ignored: notifications are off"
            }
        }
        logger.event(NUDGE_TYPE, "fire", note)
        planNext(now, "after nudge")
    }

    /** A nudge was swiped away without opening the app. */
    suspend fun dismissed() = mutex.withLock {
        val today = LocalDate.now(clock)
        val settings = settingsStore.settings.first()
        val sameDay = settings.nudgeDate == today
        settingsStore.setNudgeCounters(today, if (sameDay) settings.nudgeCount else 0, (if (sameDay) settings.nudgeDismissedInRow else 0) + 1)
    }

    /** The app was opened: the nudges are being noticed, so the dismissed count starts again. */
    suspend fun opened() {
        val today = LocalDate.now(clock)
        val settings = settingsStore.settings.first()
        if (settings.nudgeDismissedInRow == 0) return
        settingsStore.setNudgeCounters(today, if (settings.nudgeDate == today) settings.nudgeCount else 0, 0)
    }

    private suspend fun planNext(now: ZonedDateTime, reason: String) {
        val today = now.toLocalDate()
        val settings = settingsStore.settings.first()
        if (settings.nudgeFrequency == NudgeFrequency.OFF) {
            cancelAlarm()
            settingsStore.setNudgeAt(null)
            return
        }
        repository.ensureDay(today)
        val state = repository.observeDay(today).first()
        val days = ArrayList<NudgeDay>()
        val paused = settings.isSkipToday(today) || state.day.daySkipped || settings.isHoliday(today)
        if (!paused) {
            val s = state.day.scheduleIn(settings)
            val start = if (state.day.planStatus == Status.PENDING) s.morningCutoff else s.morningStart
            days += NudgeDay(today, start, s.reviewTime, s.morningStart, s.normalizedSlots().map { it.time } + s.reviewTime)
        }
        val nextDate = settings.firstWorkingDateFrom(today.plusDays(1))
        val n = settings.scheduleFor(nextDate)
        days += NudgeDay(nextDate, n.morningCutoff, n.reviewTime, n.morningStart, n.normalizedSlots().map { it.time } + n.reviewTime)

        val sameDay = settings.nudgeDate == today
        val sent = if (sameDay) settings.nudgeCount else 0
        val backedOff = sameDay && settings.nudgeDismissedInRow >= BACKOFF_AFTER_DISMISSED
        val at = nextNudge(now, days, settings.nudgeFrequency, sent, backedOff, settings.quietStart, Random.Default)
        if (at == null) {
            cancelAlarm()
            settingsStore.setNudgeAt(null)
            logger.event(NUDGE_TYPE, "plan", "no nudge planned ($reason)")
        } else {
            settingsStore.setNudgeAt(at.toInstant())
            setAlarm(at.toInstant())
            logger.event(NUDGE_TYPE, "plan", "next nudge about ${at.toLocalDate()} ${at.toLocalTime()} ($reason${if (backedOff) ", backed off" else ""})")
        }
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, NudgeReceiver::class.java).setAction(NudgeReceiver.ACTION_FIRE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** An inexact alarm within a 10-minute window starting at [at]: Android picks the moment inside it. */
    private fun setAlarm(at: Instant) {
        alarmManager.setWindow(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), NUDGE_WINDOW_MINUTES * 60_000L, pendingIntent())
    }

    private fun cancelAlarm() = alarmManager.cancel(pendingIntent())

    companion object {
        const val REQUEST_CODE = 500
        const val NUDGE_TYPE = "NUDGE"
    }
}
