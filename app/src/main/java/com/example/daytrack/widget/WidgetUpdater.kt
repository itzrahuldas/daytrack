package com.example.daytrack.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException

/** Redraws every DayTrack widget on the home screen from the current database. */
object WidgetUpdater {
    private const val TAG = "DayTrackWidget"

    /**
     * Re-reads today's state and redraws all [TodayWidget] instances (a no-op when none is placed).
     * Never throws: a failed redraw must not break the alarm, receiver or worker that asked for it.
     */
    suspend fun refresh(context: Context) {
        try {
            TodayWidget().updateAll(context.applicationContext)
            com.example.daytrack.tile.CheckInTileService.requestRefresh(context.applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Widget refresh failed", e)
        }
    }
}
