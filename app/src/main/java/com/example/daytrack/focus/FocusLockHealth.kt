package com.example.daytrack.focus

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager

/** What is wrong with the Focus lock service, if anything. */
enum class LockServiceHealth {
    /** The service is switched on and working. */
    ON,

    /** Listed as on, but Android is not running it (after a reinstall or a killed process). Switch it off and on. */
    NEEDS_RESTART,

    /** Switched off (never turned on, or Samsung turned it off, for example after an app update). */
    OFF,

    /** Android's Advanced Protection mode is on, and it blocks this kind of service. */
    BLOCKED_BY_ADVANCED_PROTECTION,
}

/**
 * What is wrong, from three facts. Listed as on and connected: fine. Listed as on but not connected: Android has stopped
 * it and it needs a restart (off and on). Not listed: off, or blocked when Advanced Protection is on.
 */
fun resolveLockHealth(enabled: Boolean, connected: Boolean, advancedProtection: Boolean): LockServiceHealth = when {
    enabled && connected -> LockServiceHealth.ON
    enabled -> LockServiceHealth.NEEDS_RESTART
    advancedProtection -> LockServiceHealth.BLOCKED_BY_ADVANCED_PROTECTION
    else -> LockServiceHealth.OFF
}

/**
 * How long "listed as on but not connected" must last before the app says so. Right after the app starts Android may
 * still be connecting the service, and a card that flashes for a second would be wrong.
 */
const val RESTART_GRACE_MS = 6_000L

/** Checks the accessibility service from code. Cheap; call it whenever a screen is shown. */
object FocusLockHealth {

    fun health(context: Context): LockServiceHealth = resolveLockHealth(
        enabled = isServiceEnabled(context),
        connected = DayTrackLockService.connected,
        advancedProtection = isAdvancedProtectionOn(context),
    )

    /** True if DayTrackLockService is in the system's list of enabled accessibility services. */
    fun isServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        if (!enabled) return false
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val mine = ComponentName(context, DayTrackLockService::class.java)
        return list.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    /** True if Android's Advanced Protection mode is on. Any failure to ask counts as "off". */
    fun isAdvancedProtectionOn(context: Context): Boolean = try {
        context.getSystemService(AdvancedProtectionManager::class.java)?.isAdvancedProtectionEnabled == true
    } catch (e: Throwable) {
        false
    }

    /**
     * True if Android currently blocks this app's access to restricted settings (the "Restricted setting" message when
     * switching the service on). The fix is in App info, three-dot menu, "Allow restricted settings".
     */
    fun isRestrictedSettingBlocking(context: Context): Boolean = try {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val mode = appOps.unsafeCheckOpNoThrow("android:access_restricted_settings", Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_IGNORED || mode == AppOpsManager.MODE_ERRORED
    } catch (e: Throwable) {
        false
    }

    /** Opens Android's accessibility settings, where the service is switched on. */
    fun openAccessibilitySettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // No such page on this phone: nothing more to try.
        }
    }
}
