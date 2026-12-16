package com.example.daytrack.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.daytrack.AppContainer
import com.example.daytrack.DayTrackApp
import com.example.daytrack.data.Status
import com.example.daytrack.data.snoozeFiredTooEarly
import com.example.daytrack.util.toHHmm
import com.example.daytrack.util.today
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.time.Instant

/**
 * Receives every AlarmManager alarm. It logs the fire, re-checks the database (an alarm for a slot that is
 * already DONE does nothing), posts the notification, and then sets the next alarm.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra(AlarmScheduler.EXTRA_TYPE)
            ?.let { name -> AlarmType.entries.firstOrNull { it.name == name } }
            ?: return
        val key = intent.getStringExtra(AlarmScheduler.EXTRA_KEY).orEmpty()
        val triggerAt = Instant.ofEpochMilli(intent.getLongExtra(AlarmScheduler.EXTRA_TRIGGER_AT, 0L))

        val appContext = context.applicationContext
        AlarmVolumeKeeper.restoreIfOrphaned(appContext)
        val container = (appContext as DayTrackApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                // A receiver has about 10 seconds; stop well before that, and leave time for recover().
                withTimeout(HANDLER_TIMEOUT_MS) { handle(appContext, container, type, key, triggerAt) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "alarm $type $key timed out after $HANDLER_TIMEOUT_MS ms at step '$step'")
                recover(container, type, key, triggerAt, "timed out at step '$step'")
            } catch (e: Exception) {
                Log.e(TAG, "alarm $type $key failed at step '$step'", e)
                recover(container, type, key, triggerAt, "failed at step '$step': ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * Only the *next* alarm of each kind is ever set, so an alarm whose handler died before [AlarmScheduler.rescheduleAll]
     * would end its chain (no more morning repeats, no more snoozes). Write the failure to the AlarmLog and make one
     * short, last attempt to set the next alarms. Uses what is left of the receiver's time, so it is capped.
     */
    private suspend fun recover(container: AppContainer, type: AlarmType, key: String, triggerAt: Instant, why: String) {
        withContext(NonCancellable) {
            container.alarmLogger.error("$type $key", "alarm handler $why")
            // The alarm did fire, so its row must not say "not fired".
            try {
                container.alarmLogger.fired(type, key, triggerAt, "FIRED but the handler $why")
            } catch (e: Exception) {
                Log.e(TAG, "could not mark the log row as fired", e)
            }
            try {
                withTimeout(RECOVERY_TIMEOUT_MS) { container.scheduler.rescheduleAll("recovery after a failed $type $key") }
            } catch (e: Exception) {
                Log.e(TAG, "recovery re-plan failed", e)
                container.alarmLogger.error("$type $key", "recovery re-plan failed: ${e.message}")
            }
        }
    }

    /** The step the handler is on, so a timeout or crash can say where it stopped. */
    @Volatile private var step = "start"

    private suspend fun handle(
        context: Context,
        container: AppContainer,
        type: AlarmType,
        key: String,
        triggerAt: Instant,
    ) {
        val repository = container.repository
        val today = container.clock.today()
        step = "ensureDay"
        repository.ensureDay(today)
        step = "finalizePastDays"
        repository.finalizePastDays(today)
        // The first alarm of a day announces the diamonds earned or used by the day that just finished.
        if (!type.isTest) {
            step = "diamond notices"
            DiamondNotices.postDue(context, repository, container.settingsStore, today)
        }
        // A check-in whose time has run out is MISSED now, even if this alarm was late.
        step = "expireOverdue"
        container.scheduler.expireOverdue()

        step = "read state"
        val state = repository.observeDay(today).first()
        val settings = container.settingsStore.settings.first()
        val skipToday = settings.isSkipToday(today) || state.day.daySkipped || settings.isHoliday(today)
        val notificationId = RequestCodes.notificationId(type, key)
        // Buddy's face on the notification: the same mood as Today and the widget (Phase 17).
        val mood = runCatching { container.moodEngine.current() }.getOrNull()

        // An alarm that fires on a later date than it was meant for is stale (for example after a long Doze).
        val firedForDate = triggerAt.atZone(container.clock.zone).toLocalDate()
        val stale = !type.isTest && firedForDate != today

        // "13:00" is the slot itself; "13:00#2" is snooze reminder number 2 of that slot.
        val slotKey = key.substringBefore('#')
        val snoozeNumber = key.substringAfter('#', "0").toIntOrNull() ?: 0
        val item = state.checkIns.firstOrNull { it.slotTime.toHHmm() == slotKey }

        val note: String = when (type) {
            AlarmType.CHECK_IN, AlarmType.CHECK_IN_SNOOZE -> when {
                stale -> "ignored: stale alarm for $firedForDate"
                skipToday -> if (settings.isHoliday(today)) "ignored: holiday" else "ignored: skip today is on"
                item == null -> "ignored: no check-in at $slotKey today"
                item.status != Status.PENDING -> "ignored: already ${item.status}"
                type == AlarmType.CHECK_IN_SNOOZE &&
                    snoozeFiredTooEarly(settings.lastReminder, item.id, container.elapsed.millis(), settings.snoozeMinutes) ->
                    // The alarm is set for a wall-clock time, so moving the phone's clock forward makes it fire early.
                    "ignored: too soon after the last reminder (the phone's clock was probably changed)"
                else -> {
                    if (type == AlarmType.CHECK_IN_SNOOZE) repository.recordSnooze(item.id, snoozeNumber)
                    container.settingsStore.setLastReminder(item.id, container.elapsed.millis())
                    report(
                        Notifications.postCheckIn(
                            context, notificationId, item.title(), item.id,
                            reminder = snoozeNumber, maxReminders = settings.maxSnoozes, test = false, mood = mood,
                        ),
                    )
                }
            }
            AlarmType.CHECK_IN_MISSED -> when {
                stale -> "ignored: stale alarm for $firedForDate"
                item == null -> "ignored: no check-in at $slotKey today"
                item.status != Status.PENDING -> "ignored: already ${item.status}"
                else -> {
                    repository.markCheckInMissed(item.id)
                    Notifications.cancel(context, notificationId)
                    "check-in marked MISSED"
                }
            }
            AlarmType.REVIEW -> when {
                stale -> "ignored: stale alarm for $firedForDate"
                skipToday -> if (settings.isHoliday(today)) "ignored: holiday" else "ignored: skip today is on"
                state.review != null -> "ignored: review already saved"
                else -> report(Notifications.postReview(context, notificationId, today, test = false, mood = mood))
            }
            AlarmType.MORNING -> when {
                stale -> "ignored: stale alarm for $firedForDate"
                skipToday -> if (settings.isHoliday(today)) "ignored: holiday" else "ignored: skip today is on"
                state.day.planStatus != Status.PENDING -> "ignored: plan already ${state.day.planStatus}"
                else -> startMorning(context, test = false)
            }
            AlarmType.MORNING_CUTOFF -> when {
                stale -> "ignored: stale alarm for $firedForDate"
                skipToday -> if (settings.isHoliday(today)) "ignored: holiday" else "ignored: skip today is on"
                state.day.planStatus != Status.PENDING -> "ignored: plan already ${state.day.planStatus}"
                else -> {
                    repository.markPlanMissed(today)
                    Notifications.cancel(context, notificationId)
                    "plan marked MISSED (morning cut-off)"
                }
            }
            AlarmType.TEST_CHECK_IN -> report(
                Notifications.postCheckIn(context, notificationId, "Test check-in", checkInId = null, reminder = 0, maxReminders = 0, test = true),
            )
            AlarmType.TEST_REVIEW -> report(Notifications.postReview(context, notificationId, today, test = true))
            AlarmType.TEST_MORNING -> startMorning(context, test = true)
        }

        step = "log fired"
        container.alarmLogger.fired(type, key, triggerAt, note)
        step = "rescheduleAll"
        container.scheduler.rescheduleAll("alarm fired: $type $key")
        step = "done"
    }

    /** Starts the ringing alarm service; if Android refuses, falls back to a silent notification and says so. */
    private fun startMorning(context: Context, test: Boolean): String {
        val failure = MorningAlarmService.start(context, test)
        if (failure == null) return "alarm ringing (MorningAlarmService started)"
        val id = if (test) RequestCodes.TEST_MORNING else RequestCodes.MORNING
        val posted = Notifications.postMorning(context, id, test)
        return "NO SOUND: the alarm service could not start ($failure); " + if (posted) "silent notification shown" else "notifications are off too"
    }

    private fun report(posted: Boolean): String =
        if (posted) "notified" else "NOT shown: notifications are turned off for this app"

    private companion object {
        const val HANDLER_TIMEOUT_MS = 7_000L
        const val RECOVERY_TIMEOUT_MS = 1_800L
        const val TAG = "DayTrackAlarm"
    }
}
