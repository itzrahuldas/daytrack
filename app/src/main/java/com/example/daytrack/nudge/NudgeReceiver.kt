package com.example.daytrack.nudge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.daytrack.DayTrackApp
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Receives the nudge alarm ([ACTION_FIRE]) and the swipe-away of a nudge ([ACTION_DISMISSED]). */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val container = (context.applicationContext as DayTrackApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeout(TIMEOUT_MS) {
                    when (action) {
                        ACTION_FIRE -> container.nudges.fire()
                        ACTION_DISMISSED -> container.nudges.dismissed()
                    }
                }
            } catch (e: TimeoutCancellationException) {
                container.alarmLogger.error("nudge", "Nudge handler timed out")
            } catch (e: Exception) {
                Log.e(TAG, "nudge $action failed", e)
                container.alarmLogger.error("nudge", "Nudge handler failed: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.example.daytrack.NUDGE_FIRE"
        const val ACTION_DISMISSED = "com.example.daytrack.NUDGE_DISMISSED"
        private const val TIMEOUT_MS = 8_000L
        private const val TAG = "DayTrackNudge"
    }
}
