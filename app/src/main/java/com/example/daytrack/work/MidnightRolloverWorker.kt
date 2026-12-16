package com.example.daytrack.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.daytrack.DayTrackApp
import com.example.daytrack.util.today
import com.example.daytrack.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/** When the rollover runs, a little after midnight. */
val ROLLOVER_TIME: LocalTime = LocalTime.of(0, 5)

/** How long from [now] until the next rollover: the next 00:05 strictly after [now]. */
fun delayUntilRollover(now: ZonedDateTime): Duration {
    val today = now.toLocalDate().atTime(ROLLOVER_TIME).atZone(now.zone)
    val next = if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(ROLLOVER_TIME).atZone(now.zone)
    return Duration.between(now, next)
}

/**
 * Midnight housekeeping, at about 00:05 every night: marks yesterday's unfinished items MISSED,
 * creates today's rows, and re-plans the alarms (which also clears stale notifications).
 * Then it enqueues itself for the next night.
 *
 * This is housekeeping only: alarms never depend on it, because [com.example.daytrack.alarm.AlarmScheduler.rescheduleAll]
 * always plans the next day's alarms itself. WorkManager is not exact, so the run may be a bit late.
 */
class MidnightRolloverWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as DayTrackApp).container
        try {
            val today = container.clock.today()
            container.repository.finalizePastDays(today)
            container.repository.ensureDay(today)
            container.scheduler.rescheduleAll("MidnightRolloverWorker")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never let one bad night break the chain: log it and still plan the next run.
            Log.e(TAG, "Midnight rollover failed", e)
        }
        WidgetUpdater.refresh(applicationContext) // shows the new day even if the re-plan above failed
        // Last on purpose: REPLACE cancels the running work, which is this very run.
        enqueue(applicationContext, container.clock)
        return Result.success()
    }

    companion object {
        private const val TAG = "DayTrackRollover"
        const val UNIQUE_NAME = "midnight-rollover"

        /** Schedules the next rollover, replacing any earlier one. Safe to call as often as needed. */
        fun enqueue(context: Context, clock: Clock) {
            val delay = delayUntilRollover(ZonedDateTime.now(clock))
            val request = OneTimeWorkRequestBuilder<MidnightRolloverWorker>()
                .setInitialDelay(delay)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
