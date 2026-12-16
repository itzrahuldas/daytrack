package com.example.daytrack.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.daytrack.widget.WidgetUpdater
import java.util.concurrent.TimeUnit

/**
 * Safety net only: redraws the widget every 30 minutes in case an event refresh was missed.
 * Every real change refreshes the widget straight away, so this is not what keeps it up to date.
 */
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        WidgetUpdater.refresh(applicationContext)
        return Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "widget-refresh"

        /** Starts the periodic refresh if it is not already running. Safe to call as often as needed. */
        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(30, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
