package com.example.daytrack.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.daytrack.MainActivity
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.Status
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.widget.WidgetUpdater
import com.example.daytrack.util.toHHmm
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

/**
 * Sets and cancels every AlarmManager alarm. Only the *next* alarm of each kind is ever set;
 * when one fires, the receiver calls [rescheduleAll] to set the one after it.
 */
class AlarmScheduler(
    private val context: Context,
    private val clock: Clock,
    private val settingsStore: SettingsStore,
    private val repository: DayRepository,
    private val logger: AlarmLogger,
) {
    /** Runs after every reschedule (set by the container): keeps Buddy's next nudge planned. */
    var afterReschedule: (suspend (String) -> Unit)? = null

    private val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)

    /** Receivers, the UI and workers may call at the same time; this keeps them from interleaving. */
    private val mutex = Mutex()

    /**
     * Brings every alarm in line with the current settings and database. Idempotent: it can be called
     * as often as needed, because it only sets or replaces one alarm per reminder (same request code).
     *
     * Call it on app start, after boot, app update, time or time-zone change, after every alarm fires,
     * and after every state change (photo saved, skip, review saved, settings changed).
     *
     * @param reason who asked, shown in the AlarmLog (for example "BootReceiver: BOOT_COMPLETED").
     */
    suspend fun rescheduleAll(reason: String) {
        mutex.withLock { planAndSetAlarms(reason) }
        try {
            afterReschedule?.invoke(reason)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("nudge", "Planning the next nudge failed: ${e.message}")
        }
        // Every state change ends up here, so the widget is redrawn after each one.
        WidgetUpdater.refresh(context)
    }

    private suspend fun planAndSetAlarms(reason: String) {
        val now = ZonedDateTime.now(clock)
        val today = now.toLocalDate()
        // Today's rows must exist before expireOverdue(): on a new day (late boot, first app start) there is nothing
        // to expire until they are created, and an overdue plan or check-in would stay PENDING.
        repository.ensureDay(today)
        repository.finalizePastDays(today)
        repository.materializeHolidays(today)
        expireOverdue()
        val settings = settingsStore.settings.first()
        val state = repository.observeDay(today).first()
        clearStaleNotifications(now, settings, state)

        val planned = planAlarms(now, settings, state)
        planned.forEach { set(it) }

        // Anything that is no longer planned must not linger: a removed slot, or the snooze chain of a slot
        // that is now DONE, SKIPPED or MISSED.
        val plannedCodes = planned.map { it.requestCode }.toSet()
        // The morning alarm is absent when wake time is not before the cut-off.
        if (RequestCodes.MORNING !in plannedCodes) cancelRequestCode(RequestCodes.MORNING)
        for (index in 0 until RequestCodes.MAX_SLOTS) {
            val first = RequestCodes.checkIn(index)
            val snooze = RequestCodes.snooze(index)
            if (first !in plannedCodes) cancelRequestCode(first)
            if (snooze !in plannedCodes) cancelRequestCode(snooze)
        }

        val next = planned.minByOrNull { it.triggerAt }
        val summary = if (next == null) "no alarms" else
            "${planned.size} alarms, next ${next.type} ${next.key} at ${next.triggerAt.atZone(clock.zone).toLocalTime().withNano(0)}"
        logger.event(AlarmLogger.TYPE_RESCHEDULE, reason, summary)
        logger.trim()
    }

    /**
     * The alarms that are set right now (or would be set by [rescheduleAll]), soonest first, without setting anything.
     * Shown on the Debug screen: after the last alarm of the day these are tomorrow's alarms.
     */
    suspend fun plannedAlarms(): List<PlannedAlarm> {
        val now = ZonedDateTime.now(clock)
        repository.ensureDay(now.toLocalDate())
        val settings = settingsStore.settings.first()
        val state = repository.observeDay(now.toLocalDate()).first()
        return planAlarms(now, settings, state).sortedBy { it.triggerAt }
    }

    /**
     * Removes notifications that no longer make sense: a check-in that is not PENDING, the morning alarm once the
     * plan is not PENDING, the review once it is saved, and anything left from before "Skip today" or from yesterday.
     * Test notifications (ids 900 and up) are left alone.
     */
    private fun clearStaleNotifications(now: ZonedDateTime, settings: Settings, state: DayState) {
        val skip = settings.isSkipToday(now.toLocalDate()) || state.day.daySkipped || settings.isHoliday(now.toLocalDate())
        val reviewTime = state.day.scheduleIn(settings).reviewTime
        val liveCheckIns = state.checkIns
            .filter { it.status == Status.PENDING && !skip }
            .map { RequestCodes.notificationId(AlarmType.CHECK_IN, it.slotTime.toHHmm()) }
            .toSet()
        val manager = context.getSystemService(NotificationManager::class.java)
        for (active in manager.activeNotifications) {
            val id = active.id
            val stale = when (id) {
                RequestCodes.MORNING -> skip || state.day.planStatus != Status.PENDING
                // Before the review time of a new day, an unsaved review notification is yesterday's.
                RequestCodes.REVIEW -> skip || state.review != null || now.toLocalTime().isBefore(reviewTime)
                in CHECK_IN_ID_RANGE -> id !in liveCheckIns
                else -> false
            }
            if (stale) Notifications.cancel(context, id)
        }
    }

    /**
     * Marks today's check-ins MISSED once their MISSED moment has passed and removes their notifications.
     * [rescheduleAll] does this first; receivers call it before deciding what to do with an alarm.
     */
    suspend fun expireOverdue() {
        val now = ZonedDateTime.now(clock)
        if (repository.expireOverduePlan(now)) {
            Notifications.cancel(context, RequestCodes.MORNING)
            logger.event(AlarmLogger.TYPE_ACTION, "plan", "plan became MISSED (morning cut-off passed)")
        }
        repository.expireOverdueCheckIns(ZonedDateTime.now(clock)).forEach {
            Notifications.cancel(context, RequestCodes.notificationId(AlarmType.CHECK_IN, it.slotTime.toHHmm()))
            logger.event(AlarmLogger.TYPE_ACTION, it.slotTime.toHHmm(), "check-in became MISSED (time ran out)")
        }
    }

    /**
     * Sets a test alarm that fires in one minute and returns its fire time.
     * Test alarms use request codes 900 and up, ignore the database, and are not touched by [rescheduleAll].
     */
    suspend fun scheduleTestAlarm(type: AlarmType, delay: Duration = Duration.ofMinutes(1)): Instant {
        require(type.isTest) { "$type is not a test alarm" }
        val planned = PlannedAlarm(type, RequestCodes.test(type), "test", clock.instant().plus(delay))
        mutex.withLock { set(planned) }
        return planned.triggerAt
    }

    /** Cancels one alarm by its request code. Does nothing if it is not set. */
    fun cancelRequestCode(requestCode: Int) {
        val existing = PendingIntent.getBroadcast(context, requestCode, baseIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private suspend fun set(alarm: PlannedAlarm) {
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.requestCode,
            baseIntent()
                .putExtra(EXTRA_TYPE, alarm.type.name)
                .putExtra(EXTRA_KEY, alarm.key)
                .putExtra(EXTRA_TRIGGER_AT, alarm.triggerAt.toEpochMilli()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val triggerMillis = alarm.triggerAt.toEpochMilli()
        var note = AlarmLogger.NOTE_SCHEDULED
        when {
            // Alarm-clock alarms also show the alarm icon in the status bar.
            alarm.type.isMorning -> alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerMillis, showAppIntent()),
                pendingIntent,
            )
            alarmManager.canScheduleExactAlarms() ->
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            else -> {
                // Should not happen with USE_EXACT_ALARM. Fall back to an inexact alarm and say so in the log.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
                note = "scheduled INEXACT: canScheduleExactAlarms() is false"
            }
        }
        logger.scheduled(alarm.type, alarm.key, alarm.triggerAt, note)
    }

    private fun baseIntent(): Intent = Intent(context, AlarmReceiver::class.java).setAction(ACTION_ALARM)

    private fun showAppIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        /** Check-in notification ids are 1000 + minute of day. */
        private val CHECK_IN_ID_RANGE = 1000..(1000 + 24 * 60 - 1)

        const val ACTION_ALARM = "com.example.daytrack.ALARM"
        const val EXTRA_TYPE = "type"
        const val EXTRA_KEY = "key"
        const val EXTRA_TRIGGER_AT = "triggerAt"
    }
}
