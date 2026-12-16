package com.example.daytrack.ui.setup

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** What the Setup screen can check from code. The Samsung "Never sleeping apps" step cannot be checked. */
data class SetupStatus(
    val notifications: Boolean,
    val fullScreen: Boolean,
    val camera: Boolean,
    val battery: Boolean,
)

fun readSetupStatus(context: Context): SetupStatus {
    val notificationManager = context.getSystemService(NotificationManager::class.java)
    val powerManager = context.getSystemService(PowerManager::class.java)
    return SetupStatus(
        notifications = granted(context, Manifest.permission.POST_NOTIFICATIONS) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled(),
        fullScreen = notificationManager.canUseFullScreenIntent(),
        camera = granted(context, Manifest.permission.CAMERA),
        battery = powerManager.isIgnoringBatteryOptimizations(context.packageName),
    )
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** The Activity behind a Compose context, needed to ask whether the permission dialog can still be shown. */
fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

fun openAppNotificationSettings(context: Context) = startSafely(
    context,
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
)

/** Android 14+ lets the user switch full-screen notifications off per app; this opens that switch. */
fun openFullScreenIntentSettings(context: Context) = startSafely(
    context,
    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")),
)

fun openAppDetails(context: Context) = startSafely(
    context,
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
)

/** Asks the system to stop battery-optimising this app. Fine for a personal app that is not on Google Play. */
@SuppressLint("BatteryLife")
fun requestIgnoreBatteryOptimizations(context: Context) = startSafely(
    context,
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
)

/**
 * Opens Samsung's "Never sleeping apps" list using Samsung's documented deep link.
 * Menu names and the link can differ between One UI versions, so on any failure it opens this app's
 * details page in Settings instead.
 */
fun openNeverSleepingApps(context: Context) {
    try {
        val intent = Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
            .setPackage("com.samsung.android.lool")
            .putExtra("activity_type", 2)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (e: Exception) {
        openAppDetails(context)
    }
}

private fun startSafely(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        // A settings page that does not exist on this phone: fall back to the app's details page.
        if (intent.action != Settings.ACTION_APPLICATION_DETAILS_SETTINGS) openAppDetails(context)
    }
}
