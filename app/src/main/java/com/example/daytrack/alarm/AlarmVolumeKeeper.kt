package com.example.daytrack.alarm

import android.content.Context
import android.media.AudioManager
import android.util.Log
import java.time.Duration
import java.time.Instant

/*
 * The morning alarm raises only the ALARM stream to full volume and must always put it back.
 * [AlarmVolumeKeeper] holds that rule with no Android in it, so it can be unit-tested with fakes.
 */

/** The alarm stream's volume, as a number from 0 to [maxVolume]. */
interface AlarmStream {
    var volume: Int
    val maxVolume: Int
}

/** Somewhere that survives the process being killed, holding the volume to go back to (null: nothing to restore). */
interface SavedVolume {
    fun get(): Int?
    fun set(value: Int?)
}

/**
 * Raises the alarm stream to its maximum and restores it later.
 * The original volume is saved first, and kept (not overwritten) if the stream is raised again before a restore,
 * so a second raise can never make the "old" level the maximum.
 */
class AlarmVolumeKeeper(private val stream: AlarmStream, private val saved: SavedVolume) {

    /** True while a volume is saved, that is, the stream may still be raised. */
    fun isRaised(): Boolean = saved.get() != null

    /** Saves the current volume (unless one is already saved), then sets the stream to its maximum. */
    fun raiseToMax() {
        if (saved.get() == null) saved.set(stream.volume)
        stream.volume = stream.maxVolume
    }

    /** Puts the stream back to the saved volume and forgets it. Does nothing if nothing is saved. */
    fun restore() {
        val original = saved.get() ?: return
        stream.volume = original.coerceIn(0, stream.maxVolume)
        saved.set(null)
    }

    companion object {
        private const val PREFS = "alarm_volume"
        private const val KEY = "saved_volume"
        private const val TAG = "DayTrackVolume"

        /** The real thing: the phone's STREAM_ALARM, with the saved volume in SharedPreferences. */
        fun forDevice(context: Context): AlarmVolumeKeeper {
            val audio = context.getSystemService(AudioManager::class.java)
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val stream = object : AlarmStream {
                override var volume: Int
                    get() = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                    set(value) {
                        try {
                            audio.setStreamVolume(AudioManager.STREAM_ALARM, value, 0)
                        } catch (e: SecurityException) {
                            Log.e(TAG, "could not set the alarm volume", e)
                        }
                    }
                override val maxVolume: Int get() = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            }
            val saved = object : SavedVolume {
                override fun get(): Int? = if (prefs.contains(KEY)) prefs.getInt(KEY, 0) else null

                // commit(), not apply(): the value must be on disk before the volume goes up.
                override fun set(value: Int?) {
                    prefs.edit().apply { if (value == null) remove(KEY) else putInt(KEY, value) }.commit()
                }
            }
            return AlarmVolumeKeeper(stream, saved)
        }

        /**
         * If the alarm service was killed while ringing, the volume is still at maximum. Call this when the app or any
         * receiver starts: it restores the saved volume unless the service is running right now.
         */
        fun restoreIfOrphaned(context: Context) {
            if (MorningAlarmService.isRunning) return
            val keeper = forDevice(context)
            if (keeper.isRaised()) {
                Log.w(TAG, "restoring the alarm volume left raised by a stopped alarm service")
                keeper.restore()
            }
        }
    }
}

/** The longest one morning alarm may ring, whatever the setting says. */
const val MAX_RING_MINUTES = 10

/** How long one morning alarm rings for the setting [ringMinutes] (at least 1 minute, at most [MAX_RING_MINUTES]). */
fun ringDuration(ringMinutes: Int): Duration = Duration.ofMinutes(ringMinutes.coerceIn(1, MAX_RING_MINUTES).toLong())

/** True once an alarm that started ringing at [startedAt] has rung for its full [ringMinutes]. */
fun ringTimeIsUp(startedAt: Instant, now: Instant, ringMinutes: Int): Boolean =
    !now.isBefore(startedAt.plus(ringDuration(ringMinutes)))
