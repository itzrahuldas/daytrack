package com.example.daytrack.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.daytrack.DayTrackApp
import com.example.daytrack.work.MidnightRolloverWorker
import com.example.daytrack.work.WidgetRefreshWorker
import android.util.Log
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Sets every alarm again after the phone restarts, the app is updated, or the clock or time zone changes.
 * Alarms are lost on reboot, and their absolute times are wrong after a clock change.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in HANDLED_ACTIONS) return // this receiver is exported: ignore anything unexpected

        AlarmVolumeKeeper.restoreIfOrphaned(context.applicationContext)
        val container = (context.applicationContext as DayTrackApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeout(HANDLER_TIMEOUT_MS) {
                    // First remove anything saved "in the future" (the clock was probably just moved), then plan.
                    val why = action.substringAfterLast('.')
                    runCatching { container.timeSanity.run(why) }
                        .onFailure { container.alarmLogger.error("time-sanity", "check after $why failed: ${it.message}") }
                    container.scheduler.rescheduleAll("BootReceiver: $why")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "$action timed out after $HANDLER_TIMEOUT_MS ms")
                container.alarmLogger.error("boot", "re-plan after ${action.substringAfterLast('.')} timed out")
            } catch (e: Exception) {
                Log.e(TAG, "$action failed", e)
                container.alarmLogger.error("boot", "re-plan after ${action.substringAfterLast('.')} failed: ${e.message}")
            } finally {
                try {
                    // A time-zone or clock change moves 00:05, so the rollover is planned again.
                    MidnightRolloverWorker.enqueue(context.applicationContext, container.clock)
                    WidgetRefreshWorker.enqueue(context.applicationContext)
                } catch (e: Exception) {
                    Log.e(TAG, "could not enqueue the workers", e)
                }
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "DayTrackBoot"
        const val HANDLER_TIMEOUT_MS = 8_000L
        val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
