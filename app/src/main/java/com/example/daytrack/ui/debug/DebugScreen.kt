package com.example.daytrack.ui.debug

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.daytrack.alarm.AlarmScheduler
import com.example.daytrack.alarm.AlarmType
import com.example.daytrack.alarm.PlannedAlarm
import com.example.daytrack.data.AlarmLog
import com.example.daytrack.data.AlarmLogDao
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.MAX_FAKE_DAYS
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.util.today
import java.time.Clock
import kotlinx.coroutines.flow.map
import com.example.daytrack.data.formatAlarmLog
import com.example.daytrack.ui.AppViewModelProvider
import com.example.daytrack.ui.components.DayTrackTopBar
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class DebugViewModel(
    private val alarmLogDao: AlarmLogDao,
    private val scheduler: AlarmScheduler,
    private val repository: DayRepository,
    private val clock: Clock,
    private val settingsStore: SettingsStore,
    private val nudges: com.example.daytrack.nudge.NudgeScheduler,
) : ViewModel() {

    /** Posts a Buddy nudge right now (the same code a nudge alarm runs) and plans the next one. */
    fun nudgeNow() {
        viewModelScope.launch { nudges.fire() }
    }

    /** Shows the milestone celebration on Today again. */
    fun showCelebration() {
        viewModelScope.launch { settingsStore.setPendingCelebration("streak:7") }
    }

    /** How many fake history days exist right now. */
    val fakeDayCount: StateFlow<Int> = settingsStore.settings.map { it.fakeDays.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** The diamonds in hand. */
    val diamonds: StateFlow<Int> = repository.observeDiamonds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Writes fake history days (see [parseFakePattern]) ending yesterday and re-plans. Says what happened. */
    fun addFakeDays(pattern: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val written = repository.addFakeDays(pattern, clock.today())
            scheduler.rescheduleAll("Debug screen: fake days")
            onResult(
                when (written) {
                    null -> "The pattern is not valid. Use C, X, S, H and . only (at most $MAX_FAKE_DAYS letters)."
                    0 -> "Nothing written: every date already has a real record."
                    else -> "Wrote $written fake days."
                },
            )
        }
    }

    /** Deletes every fake history day and re-plans. */
    fun removeFakeDays(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val removed = repository.removeFakeDays(clock.today())
            scheduler.rescheduleAll("Debug screen: fake days removed")
            onResult("Removed $removed fake days.")
        }
    }

    /** The alarms that are planned right now, soonest first (recomputed whenever the log changes). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val planned: StateFlow<List<PlannedAlarm>> = alarmLogDao.observeLatest(1)
        .mapLatest { scheduler.plannedAlarms() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The newest [LOG_ROWS] AlarmLog rows, newest first. */
    val log: StateFlow<List<AlarmLog>> = alarmLogDao.observeLatest(LOG_ROWS)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun sendTestAlarm(type: AlarmType, onScheduled: (Instant) -> Unit) {
        viewModelScope.launch { onScheduled(scheduler.scheduleTestAlarm(type)) }
    }

    /** The newest [COPY_ROWS] rows as text for pasting, under the [header] lines. */
    suspend fun logText(header: List<String>): String =
        formatAlarmLog(alarmLogDao.latest(COPY_ROWS), ZoneId.systemDefault(), header)

    fun rescheduleAll() {
        viewModelScope.launch { scheduler.rescheduleAll("Debug screen: manual") }
    }

    private companion object {
        const val LOG_ROWS = 50
        const val COPY_ROWS = 200
    }
}

/** The facts that decide whether alarms can work on this phone, as the first lines of a copied log. */
private fun deviceInfo(context: Context): List<String> {
    val alarms = context.getSystemService(AlarmManager::class.java)
    val power = context.getSystemService(PowerManager::class.java)
    val notifications = context.getSystemService(NotificationManager::class.java)
    val zone = ZoneId.systemDefault()
    val now = Instant.now().atZone(zone)
    fun yesNo(value: Boolean) = if (value) "yes" else "NO"
    return listOf(
        "DayTrack alarm log, copied ${now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))} ($zone, UTC${now.offset})",
        "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Exact alarms allowed: ${yesNo(alarms.canScheduleExactAlarms())}",
        "Notifications on: ${yesNo(notifications.areNotificationsEnabled())}",
        "Full-screen alarms allowed: ${yesNo(notifications.canUseFullScreenIntent())}",
        "Battery optimisation off for DayTrack: ${yesNo(power.isIgnoringBatteryOptimizations(context.packageName))}",
        "Power saving mode on: ${if (power.isPowerSaveMode) "YES" else "no"}",
    )
}

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM HH:mm:ss")

private fun Instant.local(): String = atZone(ZoneId.systemDefault()).format(TIME_FORMAT)

/** Test alarms and the last 50 AlarmLog rows: the place to check that alarms were set and really fired. */
@Composable
fun DebugScreen(
    onBack: () -> Unit,
    onOpenOcrTest: () -> Unit,
    onOpenGallery: () -> Unit,
    viewModel: DebugViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val rows by viewModel.log.collectAsStateWithLifecycle()
    val planned by viewModel.planned.collectAsStateWithLifecycle()
    val fakeCount by viewModel.fakeDayCount.collectAsStateWithLifecycle()
    val diamonds by viewModel.diamonds.collectAsStateWithLifecycle()
    var pattern by remember { mutableStateOf("CCCCCCCCCCX") }
    var fakeMessage by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onScheduled: (Instant) -> Unit = { message = "Test alarm set for ${it.local()}" }

    Scaffold(topBar = { DayTrackTopBar(title = "Debug", onBack = onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedButton(onClick = onOpenOcrTest, modifier = Modifier.fillMaxWidth()) { Text("OCR test (read my last 10 photos)") }
            }
            item {
                OutlinedButton(onClick = onOpenGallery, modifier = Modifier.fillMaxWidth()) { Text("Design gallery") }
            }
            item {
                OutlinedButton(onClick = { viewModel.nudgeNow() }, modifier = Modifier.fillMaxWidth()) { Text("Buddy: nudge me now") }
            }
            item {
                OutlinedButton(onClick = { viewModel.showCelebration() }, modifier = Modifier.fillMaxWidth()) { Text("Buddy: show a celebration on Today") }
            }
            item { HorizontalDivider() }
            item { Text("Test alarms (fire in 1 minute)", style = MaterialTheme.typography.titleMedium) }
            item {
                Button(
                    onClick = { viewModel.sendTestAlarm(AlarmType.TEST_MORNING, onScheduled) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Test morning alarm") }
            }
            item {
                Button(
                    onClick = { viewModel.sendTestAlarm(AlarmType.TEST_CHECK_IN, onScheduled) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Test check-in") }
            }
            item {
                Button(
                    onClick = { viewModel.sendTestAlarm(AlarmType.TEST_REVIEW, onScheduled) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Test review") }
            }
            item {
                OutlinedButton(onClick = { viewModel.rescheduleAll() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Reschedule all")
                }
            }
            item {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val text = viewModel.logText(deviceInfo(context))
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard.setPrimaryClip(ClipData.newPlainText("DayTrack alarm log", text))
                            message = "Copied ${text.lines().size} lines. Paste them into your message."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Copy log") }
            }
            message?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium) } }
            item { HorizontalDivider() }
            item { Text("Fake history days", style = MaterialTheme.typography.titleMedium) }
            item {
                Text(
                    "One letter per day, oldest first, the last letter is yesterday: C complete, X bad day, S skipped, " +
                        "H holiday, . no record. Days that already have a real record are left alone.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text("Pattern") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.addFakeDays(pattern) { fakeMessage = it } },
                        modifier = Modifier.weight(1f),
                    ) { Text("Add fake days") }
                    OutlinedButton(
                        onClick = { viewModel.removeFakeDays { fakeMessage = it } },
                        modifier = Modifier.weight(1f),
                    ) { Text("Remove fake days") }
                }
            }
            item { Text("Fake days now: $fakeCount. Diamonds in hand: $diamonds.", style = MaterialTheme.typography.bodyMedium) }
            fakeMessage?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium) } }
            item { HorizontalDivider() }
            item { Text("Planned alarms (soonest first)", style = MaterialTheme.typography.titleMedium) }
            if (planned.isEmpty()) item { Text("No alarms planned.") }
            items(planned, key = { "${it.requestCode}-${it.triggerAt}" }) {
                Text(
                    "${it.triggerAt.local()}  ${it.type} ${it.key}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item { HorizontalDivider() }
            item { Text("Alarm log (newest first, last 50)", style = MaterialTheme.typography.titleMedium) }
            if (rows.isEmpty()) item { Text("Nothing logged yet.") }
            items(rows, key = { it.id }) { LogRow(it) }
        }
    }
}

@Composable
private fun LogRow(row: AlarmLog) {
    val reschedule = row.type == "RESCHEDULE" || row.type == "ACTION" || row.type == "ERROR"
    Text(
        text = buildString {
            append(if (reschedule) "${row.type}: ${row.key}" else "${row.type} ${row.key}")
            if (!reschedule) {
                append("\n  set for ${row.scheduledFor.local()}")
                append(if (row.firedAt != null) "\n  fired at ${row.firedAt.local()}" else "\n  not fired")
            } else {
                append("\n  at ${row.scheduledFor.local()}")
            }
            row.note?.let { append("\n  $it") }
        },
        style = MaterialTheme.typography.bodySmall,
    )
}
