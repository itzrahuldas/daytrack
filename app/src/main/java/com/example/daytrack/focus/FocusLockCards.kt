package com.example.daytrack.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.collectAsState
import com.example.daytrack.DayTrackApp
import com.example.daytrack.ui.setup.openAppDetails

/**
 * The service health, read again every time the screen comes back to the front (also on every app start) and every
 * two seconds while it is showing. "Needs a restart" is reported only after it has lasted [RESTART_GRACE_MS], so a
 * service that Android is still connecting does not flash a warning; until then the last answer stays.
 */
@Composable
fun rememberLockServiceHealth(): LockServiceHealth {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var health by remember {
        FocusLockHealth.health(context).let { first ->
            mutableStateOf(if (first == LockServiceHealth.NEEDS_RESTART) LockServiceHealth.ON else first)
        }
    }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var brokenSince: Long? = null
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val raw = FocusLockHealth.health(context)
                if (raw == LockServiceHealth.NEEDS_RESTART) {
                    val since = brokenSince ?: now.also { brokenSince = it }
                    if (now - since >= RESTART_GRACE_MS) health = raw
                } else {
                    brokenSince = null
                    health = raw
                }
                delay(2_000)
            }
        }
    }
    return health
}

/** Warning for Today: shown only when the Focus lock has apps to lock but its service is not working. */
@Composable
fun FocusLockWarningCard() {
    val context = LocalContext.current
    val health = rememberLockServiceHealth()
    val container = (context.applicationContext as DayTrackApp).container
    val settings by container.settingsStore.settings.collectAsState(initial = null)
    val apps = settings?.lockedApps ?: return
    if (health == LockServiceHealth.ON || apps.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Warning, contentDescription = "Warning", tint = MaterialTheme.colorScheme.error)
                Text(if (health == LockServiceHealth.NEEDS_RESTART) "Focus lock needs a restart" else "Focus lock is not working", style = MaterialTheme.typography.titleMedium)
            }
            Text(lockHelpText(health), style = MaterialTheme.typography.bodyMedium)
            if (health == LockServiceHealth.OFF) {
                OutlinedButton(onClick = { FocusLockHealth.openAccessibilitySettings(context) }) { Text("Turn it on") }
            }
            if (health == LockServiceHealth.NEEDS_RESTART) {
                OutlinedButton(onClick = { FocusLockHealth.openAccessibilitySettings(context) }) { Text("Open accessibility settings") }
            }
        }
    }
}

/** The Setup card that walks through turning the service on. [Done] when it is on. */
@Composable
fun FocusLockSetupCard() {
    val context = LocalContext.current
    val health = rememberLockServiceHealth()
    val done = health == LockServiceHealth.ON
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (done) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (done) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = if (done) "Done" else "Not done",
                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Text("Focus lock (optional)", style = MaterialTheme.typography.titleMedium)
                Text(if (done) "Done" else "Not on", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            }
            Text(
                "While a diary photo is overdue, Instagram, Snapchat and YouTube (changeable in Settings) open a DayTrack " +
                    "screen instead. This needs DayTrack's accessibility service. It is not an accessibility tool: " +
                    "it only notices that one of those apps opened, and reads nothing on the screen.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!done) Text(lockHelpText(health), style = MaterialTheme.typography.bodyMedium)
            if (health == LockServiceHealth.NEEDS_RESTART) {
                OutlinedButton(onClick = { FocusLockHealth.openAccessibilitySettings(context) }) { Text("Open accessibility settings") }
            }
            if (health == LockServiceHealth.OFF) {
                OutlinedButton(onClick = { FocusLockHealth.openAccessibilitySettings(context) }) { Text("Open accessibility settings") }
                if (FocusLockHealth.isRestrictedSettingBlocking(context)) {
                    Text(
                        "Android says \"Restricted setting\" for this app. Open DayTrack's app info, tap the three dots at the " +
                            "top right, choose \"Allow restricted settings\", then turn the service on.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = { openAppDetails(context) }) { Text("Open app info") }
                }
            }
        }
    }
}

private fun lockHelpText(health: LockServiceHealth): String = when (health) {
    LockServiceHealth.ON -> "The Focus lock is on."
    LockServiceHealth.NEEDS_RESTART ->
        "DayTrack is listed as on, but Android has stopped its Focus lock service, so locked apps open normally. This " +
            "happens after DayTrack is reinstalled or updated. Open Accessibility > Installed apps (or Downloaded apps) > " +
            "DayTrack, switch it off and on again."
    LockServiceHealth.OFF ->
        "Open Accessibility > Installed apps (or Downloaded apps) > DayTrack and switch it on. Samsung can switch it off " +
            "again after an app update. If Android shows \"Restricted setting\", open DayTrack's app info, tap the three " +
            "dots, choose \"Allow restricted settings\", and try again."
    LockServiceHealth.BLOCKED_BY_ADVANCED_PROTECTION ->
        "Android's Advanced Protection mode is on. On Android 17 it blocks accessibility services like this one, so the " +
            "Focus lock cannot work while it is on. Everything else in DayTrack works normally."
}
