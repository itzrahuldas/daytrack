package com.example.daytrack.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.daytrack.DayTrackApp
import com.example.daytrack.util.today
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Handles notification buttons that need no screen. Today that is "Skip" on a check-in reminder.
 * (Buttons that open a screen use PendingIntent.getActivity directly instead.)
 */
class ActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SKIP) return
        val checkInId = intent.getLongExtra(EXTRA_CHECK_IN_ID, -1L)
        if (checkInId < 0) return

        val container = (context.applicationContext as DayTrackApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeout(HANDLER_TIMEOUT_MS) {
                    // Like every receiver: bring the database up to date before acting on it.
                    val today = container.clock.today()
                    container.repository.ensureDay(today)
                    container.repository.finalizePastDays(today)
                    container.reminders.skipCheckIn(checkInId)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "skip $checkInId timed out after $HANDLER_TIMEOUT_MS ms")
                container.alarmLogger.error("skip", "Skip button timed out")
            } catch (e: Exception) {
                Log.e(TAG, "skip $checkInId failed", e)
                container.alarmLogger.error("skip", "Skip button failed: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SKIP = "com.example.daytrack.SKIP_CHECK_IN"
        const val EXTRA_CHECK_IN_ID = "checkInId"
        private const val HANDLER_TIMEOUT_MS = 8_000L
        private const val TAG = "DayTrackAction"
    }
}
