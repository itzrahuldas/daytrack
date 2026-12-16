package com.example.daytrack.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.daytrack.DayTrackApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Rings the morning alarm at full alarm volume. A foreground service of type systemExempted: that type is allowed
 * because the app holds USE_EXACT_ALARM, and the service is started from the exact alarm itself.
 *
 * Its notification is the morning alarm notification. It saves the current STREAM_ALARM volume, raises only that
 * stream to its maximum, plays the alarm sound looping (USAGE_ALARM) and vibrates, for at most ringMinutes.
 * Everything stops, and the saved volume comes back, when the plan photo is saved, on "Later", when the time runs out,
 * and in [onDestroy]. If the service is killed, [AlarmVolumeKeeper.restoreIfOrphaned] restores the volume next time.
 * Ring, media and notification volume, and Do Not Disturb, are never touched.
 */
class MorningAlarmService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val stopWhenTimeIsUp = Runnable { finishRinging() }
    private var player: MediaPlayer? = null
    private var keeper: AlarmVolumeKeeper? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val test = intent?.getBooleanExtra(EXTRA_TEST, false) ?: false
        val notificationId = if (test) RequestCodes.TEST_MORNING else RequestCodes.MORNING
        // Must happen within seconds of the start; everything else follows.
        startForeground(
            notificationId,
            Notifications.buildMorning(this, notificationId, test),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        isRunning = true

        val container = (application as DayTrackApp).container
        container.appScope.launch {
            val ringMinutes = try {
                container.settingsStore.settings.first().ringMinutes
            } catch (e: Exception) {
                Log.e(TAG, "could not read ringMinutes, using the default", e)
                DEFAULT_RING_MINUTES
            }
            handler.post { startRinging(ringMinutes) }
        }
        return START_NOT_STICKY
    }

    private fun startRinging(ringMinutes: Int) {
        if (!isRunning) return // stopped while the settings were being read
        stopSound()
        handler.removeCallbacks(stopWhenTimeIsUp)

        val keeper = AlarmVolumeKeeper.forDevice(this).also { this.keeper = it }
        keeper.raiseToMax()

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(this@MorningAlarmService, alarmSound())
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "could not play the alarm sound", e)
            player?.release()
            player = null
        }
        try {
            @Suppress("DEPRECATION")
            getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
                VibrationEffect.createWaveform(VIBRATION, 0),
                attributes,
            )
        } catch (e: Exception) {
            Log.e(TAG, "could not vibrate", e)
        }
        handler.postDelayed(stopWhenTimeIsUp, ringDuration(ringMinutes).toMillis())
    }

    /** The user's alarm sound, or the phone's default alarm, or any ringtone. */
    private fun alarmSound(): Uri =
        RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    /** The ring time is up: go quiet and give the volume back, but keep the notification (the next alarm is coming). */
    private fun finishRinging() {
        stopSound()
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun stopSound() {
        handler.removeCallbacks(stopWhenTimeIsUp)
        player?.let {
            try {
                it.stop()
            } catch (e: IllegalStateException) {
                // already stopped
            }
            it.release()
        }
        player = null
        try {
            getSystemService(VibratorManager::class.java).defaultVibrator.cancel()
        } catch (e: Exception) {
            Log.e(TAG, "could not stop vibrating", e)
        }
        (keeper ?: AlarmVolumeKeeper.forDevice(this)).restore()
    }

    override fun onDestroy() {
        stopSound()
        isRunning = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TEST = "test"
        private const val TAG = "DayTrackMorning"
        private const val DEFAULT_RING_MINUTES = 2
        private val VIBRATION = longArrayOf(0, 600, 300, 600, 300, 600)

        /** True while the service is alive in this process. */
        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Starts the ringing alarm. Returns null on success, or the reason it could not start (the caller then
         * falls back to a silent notification).
         */
        fun start(context: Context, test: Boolean): String? = try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MorningAlarmService::class.java).putExtra(EXTRA_TEST, test),
            )
            null
        } catch (e: Exception) {
            Log.e(TAG, "could not start the morning alarm service", e)
            e.javaClass.simpleName + ": " + e.message
        }

        /** Stops the sound, gives the volume back and removes the notification. Safe to call when nothing rings. */
        fun stop(context: Context) {
            context.stopService(Intent(context, MorningAlarmService::class.java))
        }
    }
}
