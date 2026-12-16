package com.example.daytrack

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.example.daytrack.backup.BackupManager
import com.example.daytrack.lock.Gate
import com.example.daytrack.lock.LockScreen
import com.example.daytrack.lock.mustUnlock
import com.example.daytrack.lock.promptUnlock
import com.example.daytrack.ui.camera.CameraScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.daytrack.ui.navigation.LaunchRequest
import com.example.daytrack.work.MidnightRolloverWorker
import com.example.daytrack.work.WidgetRefreshWorker
import com.example.daytrack.ui.navigation.DayTrackNavHost
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.ui.theme.DayTrackTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    /** Set when a notification asked for a screen (camera or review); the navigation host consumes it. */
    private var launchRequest by mutableStateOf<LaunchRequest?>(null)

    /** Whether the app lock covers the app right now. */
    private var gate by mutableStateOf(Gate.CHECKING)
    private var promptShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as DayTrackApp).container

        // Opening the app re-plans every alarm: a force-stop or a battery manager may have cleared them.
        // A recreated activity (rotation) keeps its old intent, so its request must not be handled twice.
        if (savedInstanceState == null) {
            container.appScope.launch {
                container.settingsStore.ensureBackupTrackingStart(Instant.now(container.clock))
                // After a restore the settings may say "weekly backup on": make the job match.
                com.example.daytrack.backup.WeeklyBackupWorker.sync(
                    applicationContext, container.settingsStore.settings.first().let { it.autoBackupEnabled && it.autoBackupFolder != null },
                )
            }
            container.appScope.launch {
                // Photos taken before OCR existed (or while it was off) are read once.
                val settings = container.settingsStore.settings.first()
                if (settings.ocrActive && !settings.ocrBackfillDone) com.example.daytrack.ocr.OcrWorker.enqueueBackfill(applicationContext)
            }
            val reason = if (BackupManager.consumeJustRestored(applicationContext)) "restore finished" else "app start"
            container.appScope.launch { container.scheduler.rescheduleAll(reason) }
            MidnightRolloverWorker.enqueue(applicationContext, container.clock)
            WidgetRefreshWorker.enqueue(applicationContext)
            readLaunchRequest(intent)
        }

        // Recents shows no picture of the app while the app lock is on.
        lifecycleScope.launch {
            container.settingsStore.settings.map { it.appLockEnabled }.distinctUntilChanged().collect { enabled ->
                setRecentsScreenshotEnabled(!enabled)
                if (!enabled) {
                    // Switching the lock on while using the app must not lock it at once.
                    container.appLockState.unlocked = true
                    container.appLockState.backgroundedAt = null
                    if (gate == Gate.LOCKED) gate = Gate.OPEN
                }
            }
        }

        setContent {
            DayTrackTheme {
                val request = launchRequest
                val camera = if (gate == Gate.LOCKED && request != null) parseCameraRoute(request.route) else null
                when {
                    gate == Gate.CHECKING -> Box(Modifier.fillMaxSize())
                    camera != null -> {
                        // A check-in photo from a notification or the widget needs no unlock. When it is saved
                        // (or the user goes back) the lock screen takes over; nothing else of the app is reachable.
                        CameraScreen(mode = camera.first, checkInId = camera.second, onBack = { launchRequest = null })
                    }
                    gate == Gate.LOCKED -> LockScreen(onUnlock = ::askToUnlock)
                    else -> AppContent(container)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val container = (application as DayTrackApp).container
        // Opening the app means the nudges are being noticed (back-off counter).
        lifecycleScope.launch { container.nudges.opened() }
        lifecycleScope.launch {
            val settings = container.settingsStore.settings.first()
            val lock = container.appLockState
            val locked = mustUnlock(
                settings.appLockEnabled, lock.unlocked, lock.backgroundedAt, Instant.now(container.clock), settings.appLockTimeoutMinutes,
            )
            if (locked) {
                lock.unlocked = false
                gate = Gate.LOCKED
                if (!promptShown && parseCameraRoute(launchRequest?.route) == null) askToUnlock()
            } else {
                if (!settings.appLockEnabled) lock.unlocked = true
                lock.backgroundedAt = null
                gate = Gate.OPEN
            }
        }
    }

    override fun onStop() {
        super.onStop()
        val container = (application as DayTrackApp).container
        if (!isChangingConfigurations) container.appLockState.backgroundedAt = Instant.now(container.clock)
        promptShown = false
    }

    /** Opens the system fingerprint / PIN prompt. */
    private fun askToUnlock() {
        promptShown = true
        val container = (application as DayTrackApp).container
        promptUnlock(this) {
            container.appLockState.unlocked = true
            container.appLockState.backgroundedAt = null
            gate = Gate.OPEN
        }
    }

    /** The normal app: Setup or Today and everything behind them. */
    @androidx.compose.runtime.Composable
    private fun AppContent(container: AppContainer) {
        // Start on Setup until it has been finished once, then on Today.
        val setupDone by produceState<Boolean?>(initialValue = null) {
            value = container.settingsStore.settings.first().setupDone
        }
        when (val done = setupDone) {
            null -> Box(Modifier.fillMaxSize())
            else -> DayTrackNavHost(
                startDestination = if (done) Routes.TODAY else Routes.WELCOME,
                launchRequest = launchRequest,
                onLaunchRequestHandled = { launchRequest = null },
            )
        }
    }

    /** The activity is singleTop: a notification tapped while the app is open arrives here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readLaunchRequest(intent)
    }

    private fun readLaunchRequest(intent: Intent) {
        val route = intent.getStringExtra(EXTRA_ROUTE) ?: return
        // Remove the extra so the same request is never handled twice.
        intent.removeExtra(EXTRA_ROUTE)
        launchRequest = LaunchRequest(route)
    }

    companion object {
        private const val EXTRA_ROUTE = "route"

        private val CAMERA_ROUTE = Regex("^camera/(\\w+)\\?checkInId=(-?\\d+)$")

        /** (mode, check-in id) when [route] is a camera route, otherwise null. */
        internal fun parseCameraRoute(route: String?): Pair<String, Long>? {
            val match = route?.let { CAMERA_ROUTE.find(it) } ?: return null
            return match.groupValues[1] to match.groupValues[2].toLong()
        }

        /** An intent that opens the app on [route] (a [Routes] route), on top of Today. */
        private fun routeIntent(context: Context, route: String): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_ROUTE, route)

        /**
         * Opens the camera: [mode] is [Routes.MODE_PLAN] or [Routes.MODE_CHECKIN] (with [checkInId]).
         * Used by notification buttons via PendingIntent.getActivity.
         */
        fun cameraIntent(context: Context, mode: String, checkInId: Long = -1L): Intent =
            routeIntent(context, Routes.camera(mode, checkInId))

        /** Opens the Diamonds screen. */
        fun diamondsIntent(context: Context): Intent = routeIntent(context, Routes.DIAMONDS)

        /** Opens the Review screen for [date]. */
        fun reviewIntent(context: Context, date: java.time.LocalDate): Intent =
            routeIntent(context, Routes.review(date.toString()))
    }
}
