package com.example.daytrack.focus

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An app with a launcher icon. */
data class LauncherApp(val packageName: String, val label: String)

/**
 * The installed apps that have a launcher icon, sorted by name, without DayTrack itself.
 * It asks for launcher activities only (the manifest has a matching <queries> element); it never needs
 * QUERY_ALL_PACKAGES.
 */
suspend fun loadLauncherApps(context: Context): List<LauncherApp> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    pm.queryIntentActivities(intent, 0)
        .map { LauncherApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}
