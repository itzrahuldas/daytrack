package com.example.daytrack.focus

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.example.daytrack.DayTrackApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * The Focus lock. It is an AccessibilityService only because that is how an app can learn that another app came to
 * the front; it is not an accessibility tool. It receives window-change events of the locked apps only (the package
 * list is set at run time), reads nothing from the screen and keeps no record of what it sees.
 * When a locked app opens while a checkpoint is overdue, it opens [LockActivity] on top.
 */
class DayTrackLockService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lockedApps: Set<String> = emptySet()
    private var checking: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
        val container = (application as DayTrackApp).container
        // Keep the event filter equal to the locked-apps list, also when it changes in Settings.
        scope.launch {
            container.settingsStore.settings.map { it.lockedApps }.distinctUntilChanged().collect { apps ->
                lockedApps = apps
                applyPackageFilter(apps)
            }
        }
    }

    /** Only events of [apps] reach the service. An empty list is not "all apps": it listens to this app only. */
    private fun applyPackageFilter(apps: Set<String>) {
        val info = serviceInfo ?: return
        info.packageNames = if (apps.isEmpty()) arrayOf(packageName) else apps.toTypedArray()
        serviceInfo = info
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in lockedApps) return
        if (checking?.isActive == true) return
        checking = scope.launch { coverIfOverdue() }
    }

    private suspend fun coverIfOverdue() {
        val container = (application as DayTrackApp).container
        try {
            val now = ZonedDateTime.now(container.clock)
            container.repository.ensureDay(now.toLocalDate())
            val state = container.repository.observeDay(now.toLocalDate()).first()
            val settings = container.settingsStore.settings.first()
            if (lockState(now, state, settings, com.example.daytrack.util.SystemElapsedClock.millis()).blocksApps) {
                startActivity(
                    Intent(this, LockActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
        } catch (e: Exception) {
            container.alarmLogger.error("focus-lock", "lock check failed: ${e.message}")
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connected = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /**
         * True while Android has this service connected in this process. The settings list can say "enabled" while the
         * service is not running (Android marks it crashed after the app is reinstalled or its process is killed, and
         * does not start it again until it is switched off and on); FocusLockHealth uses this to notice that.
         */
        @Volatile
        var connected: Boolean = false
            private set
    }
}
