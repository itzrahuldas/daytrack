package com.example.daytrack.ui.setup

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.daytrack.alarm.AlarmScheduler
import com.example.daytrack.alarm.AlarmType
import com.example.daytrack.data.AlarmLogDao
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.focus.FocusLockSetupCard
import com.example.daytrack.ui.AppViewModelProvider
import com.example.daytrack.ui.components.DayTrackTopBar
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class SetupViewModel(
    private val settingsStore: SettingsStore,
    private val scheduler: AlarmScheduler,
    alarmLogDao: AlarmLogDao,
) : ViewModel() {

    val samsungConfirmed: StateFlow<Boolean> = settingsStore.settings
        .map { it.samsungNeverSleepingConfirmed }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** True once any test alarm has really fired on this phone. */
    val testAlarmWorked: StateFlow<Boolean> = alarmLogDao.observeFiredTestCount()
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setSamsungConfirmed(value: Boolean) {
        viewModelScope.launch { settingsStore.setSamsungNeverSleepingConfirmed(value) }
    }

    /** Sets a test check-in alarm one minute from now and reports when it will fire. */
    fun sendTestAlarm(onScheduled: (Instant) -> Unit) {
        viewModelScope.launch { onScheduled(scheduler.scheduleTestAlarm(AlarmType.TEST_CHECK_IN)) }
    }

    /** Remembers that setup is done, plans the alarms, then calls [onDone]. */
    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            settingsStore.setSetupDone(true)
            scheduler.rescheduleAll("setup finished")
            onDone()
        }
    }
}

/** First-launch checklist: permissions, Samsung battery settings and a test alarm. Every card re-checks on resume. */
@Composable
fun SetupScreen(
    onFinished: () -> Unit,
    viewModel: SetupViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Bumped every time the screen resumes, so the statuses below are read again.
    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val status = remember(refresh) { readSetupStatus(context) }

    val samsungConfirmed by viewModel.samsungConfirmed.collectAsStateWithLifecycle()
    val testAlarmWorked by viewModel.testAlarmWorked.collectAsStateWithLifecycle()
    var testScheduledFor by remember { mutableStateOf<String?>(null) }

    // After a denied permission: if the system will not show its dialog again, open Settings instead.
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val activity = context.findActivity()
        if (!granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            openAppNotificationSettings(context)
        }
        refresh++
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val activity = context.findActivity()
        if (!granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        ) {
            openAppDetails(context)
        }
        refresh++
    }

    Scaffold(topBar = { DayTrackTopBar(title = "Setup") }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "DayTrack only works if the phone lets it ring on time. Work through these steps once.",
                style = MaterialTheme.typography.bodyLarge,
            )

            SetupCard(
                title = "Notifications",
                description = "Needed for every reminder.",
                done = status.notifications,
                buttonLabel = "Allow notifications",
                onClick = {
                    if (!status.notifications) {
                        if (androidx.core.content.ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS,
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            openAppNotificationSettings(context) // permission is granted but notifications are switched off
                        } else {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                },
            )
            SetupCard(
                title = "Full-screen alarms",
                description = "Lets the morning alarm light up the screen over the lock screen.",
                done = status.fullScreen,
                buttonLabel = "Open full-screen setting",
                onClick = { openFullScreenIntentSettings(context) },
            )
            SetupCard(
                title = "Camera",
                description = "Needed to photograph your diary page.",
                done = status.camera,
                buttonLabel = "Allow camera",
                onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) },
            )
            SetupCard(
                title = "Battery: unrestricted",
                description = "Stops the phone from putting DayTrack to sleep. " +
                    "Currently: ${if (status.battery) "not restricted" else "restricted"}.",
                done = status.battery,
                buttonLabel = "Stop battery limits",
                onClick = { requestIgnoreBatteryOptimizations(context) },
            )
            SetupCard(
                title = "Samsung: Never sleeping apps",
                description = "Samsung can still stop alarms. Open the list, add DayTrack, and also make sure " +
                    "\"Put unused apps to sleep\" cannot sleep it. The phone cannot tell us if you did, so tick the box yourself.",
                done = samsungConfirmed,
                buttonLabel = "Open Never sleeping apps",
                onClick = { openNeverSleepingApps(context) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = samsungConfirmed, onCheckedChange = viewModel::setSamsungConfirmed)
                    Text("I added DayTrack to Never sleeping apps")
                }
            }
            FocusLockSetupCard()
            SetupCard(
                title = "Test alarm",
                description = "Sends a test check-in reminder in 1 minute. Lock the phone and swipe the app away " +
                    "to prove it still arrives.",
                done = testAlarmWorked,
                buttonLabel = "Send a test alarm in 1 minute",
                onClick = {
                    viewModel.sendTestAlarm { at ->
                        testScheduledFor = at.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    }
                },
            ) {
                testScheduledFor?.let { Text("Test alarm set for $it", style = MaterialTheme.typography.bodyMedium) }
                if (testAlarmWorked) Text("A test alarm has fired on this phone.", style = MaterialTheme.typography.bodyMedium)
            }

            Button(onClick = { viewModel.finish(onFinished) }, modifier = Modifier.fillMaxWidth()) {
                Text("Finish setup")
            }
        }
    }
}

@Composable
private fun SetupCard(
    title: String,
    description: String,
    done: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (done) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (done) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = if (done) "Done" else "Not done",
                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (done) "Done" else "Not done",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(description, style = MaterialTheme.typography.bodyMedium)
            extra()
            OutlinedButton(onClick = onClick) { Text(buttonLabel) }
        }
    }
}
