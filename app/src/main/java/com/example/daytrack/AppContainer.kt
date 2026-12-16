package com.example.daytrack

import android.app.Application
import android.content.Context
import com.example.daytrack.alarm.AlarmLogger
import com.example.daytrack.alarm.AlarmScheduler
import com.example.daytrack.alarm.AlarmVolumeKeeper
import com.example.daytrack.alarm.Notifications
import com.example.daytrack.alarm.ReminderActions
import com.example.daytrack.backup.BackupManager
import com.example.daytrack.data.AppDatabase
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.settingsDataStore
import com.example.daytrack.util.DeviceClock
import com.example.daytrack.util.GalleryPhotoReader
import com.example.daytrack.util.PhotoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Clock

/** Manual dependency injection: builds the app's shared objects once. Receivers and workers reach it via [DayTrackApp]. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val clock: Clock = DeviceClock()

    /** Time spans (emergency pass, snooze gap) are measured with this, never with the wall clock. */
    val elapsed: com.example.daytrack.util.ElapsedClock = com.example.daytrack.util.SystemElapsedClock
    val database: AppDatabase = AppDatabase.build(appContext)
    val settingsStore: SettingsStore = SettingsStore(appContext.settingsDataStore)
    val repository: DayRepository = DayRepository(database, settingsStore, clock)
    val ocrRepository: com.example.daytrack.ocr.OcrRepository = com.example.daytrack.ocr.OcrRepository(database, clock)

    /** For work that must outlive a screen, such as a receiver finishing its job. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val alarmLogDao = database.alarmLogDao()
    val alarmLogger = AlarmLogger(alarmLogDao, clock)
    val scheduler = AlarmScheduler(appContext, clock, settingsStore, repository, alarmLogger)

    /** Photo, skip and plan actions shared by the camera screen and notification buttons. */
    val reminders = ReminderActions(appContext, repository, scheduler, alarmLogger)
    val photoStore = PhotoStore(appContext.filesDir)
    val appLockState = com.example.daytrack.lock.AppLockState()
    val backupManager = BackupManager(appContext, database, settingsStore, clock)
    val quoteKeeper = com.example.daytrack.quotes.QuoteKeeper(appContext, database.quoteHistoryDao(), settingsStore, clock)
    val moodEngine = com.example.daytrack.stats.BuddyMoodEngine(repository, settingsStore, clock)
    val nudges = com.example.daytrack.nudge.NudgeScheduler(appContext, clock, settingsStore, repository, moodEngine, quoteKeeper, alarmLogger)
    val timeSanity = com.example.daytrack.util.TimeSanityRunner(database, settingsStore, alarmLogger, clock, elapsed)

    init {
        scheduler.afterReschedule = { reason -> nudges.ensurePlanned(reason) }
    }

    val galleryReader = GalleryPhotoReader(appContext.contentResolver, appContext.cacheDir)
}

class DayTrackApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // A killed alarm service may have left the alarm volume at maximum.
        AlarmVolumeKeeper.restoreIfOrphaned(this)
        // Idempotent. Runs in every process start, including one started by an alarm.
        Notifications.createChannels(this)
        // Saved times that lie in the future (the clock was ahead once) are corrected at every start.
        container.appScope.launch {
            try {
                if (container.timeSanity.run("app start") > 0) container.scheduler.rescheduleAll("time sanity corrections")
            } catch (e: Exception) {
                container.alarmLogger.error("time-sanity", "check at app start failed: ${e.message}")
            }
        }
    }
}
