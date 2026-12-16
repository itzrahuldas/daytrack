package com.example.daytrack.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.daytrack.alarm.MAX_RING_MINUTES
import com.example.daytrack.alarm.RequestCodes
import com.example.daytrack.data.MAX_LABEL_LENGTH
import com.example.daytrack.data.NudgeFrequency
import com.example.daytrack.data.ScheduleKind
import com.example.daytrack.focus.LauncherApp
import com.example.daytrack.focus.loadLauncherApps
import com.example.daytrack.ui.AppViewModelProvider
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.theme.Dt
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.daytrack.util.toHHmm
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/** What the time-picker dialog is currently editing. */
private sealed interface PickerTarget {
    data object Wake : PickerTarget
    data object Cutoff : PickerTarget
    data object Review : PickerTarget
    data object NewSlot : PickerTarget
    data class Slot(val time: LocalTime) : PickerTarget
}

/** The check-in whose name is being edited. */
private data class LabelTarget(val time: LocalTime, val label: String)

@Composable
fun SettingsScreen(
    onOpenDebug: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLicences: () -> Unit,
    onRunSetup: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val skipToday by viewModel.skipToday.collectAsStateWithLifecycle()
    val cleanupMessage by viewModel.cleanupMessage.collectAsStateWithLifecycle()
    var picker by remember { mutableStateOf<PickerTarget?>(null) }
    var labelTarget by remember { mutableStateOf<LabelTarget?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var choosingApps by remember { mutableStateOf(false) }
    var pickingQuiet by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(ScheduleKind.WEEKDAY) }
    val schedule = settings.scheduleOf(kind)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dt.screenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })

        SettingsGroup("Schedule") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in ScheduleKind.entries) {
                    FilterChip(
                        selected = kind == option,
                        onClick = { kind = option },
                        label = { Text(if (option == ScheduleKind.WEEKDAY) "Weekday" else "Weekend") },
                    )
                }
            }
            Text(
                "The times below belong to the ${if (kind == ScheduleKind.WEEKDAY) "Weekday" else "Weekend"} schedule. " +
                    "A change applies to today only if nothing has rung yet today, and to every future day. Past days never change.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Days that use the Weekend schedule", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (day in DayOfWeek.entries) {
                    FilterChip(
                        selected = day in settings.weekendDays,
                        onClick = { viewModel.setWeekendDay(day, day !in settings.weekendDays) },
                        label = { Text(day.getDisplayName(TextStyle.NARROW, Locale.ENGLISH)) },
                        modifier = Modifier.weight(1f).semantics { contentDescription = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) },
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Morning plan (strict)")
            TimeRow("Morning alarm starts", schedule.morningStart) { picker = PickerTarget.Wake }
            StepperRow(
                label = "Repeat every",
                value = schedule.morningIntervalMinutes,
                unit = "min",
                range = 1..120,
                onChange = { viewModel.setMorningInterval(kind, it) },
            )
            TimeRow("Morning cut-off", schedule.morningCutoff) { picker = PickerTarget.Cutoff }
            StepperRow(
                label = "Ring for",
                value = settings.ringMinutes,
                unit = "min",
                range = 1..MAX_RING_MINUTES,
                onChange = viewModel::setRingMinutes,
            )
            Text(
                "Each morning alarm rings at full alarm volume for this long, then goes quiet until the next repeat. " +
                    "It stops when the plan photo is saved.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Check-in times")
            if (schedule.slots.isEmpty()) {
                Text("No check-ins. Add a time below.", style = MaterialTheme.typography.bodyMedium)
            }
            schedule.normalizedSlots().forEach { slot ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = { labelTarget = LabelTarget(slot.time, slot.label) }, modifier = Modifier.weight(1f)) {
                        Text(
                            slot.label.ifBlank { "Add a name" },
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { picker = PickerTarget.Slot(slot.time) }) {
                            Text(slot.time.toHHmm(), style = MaterialTheme.typography.titleSmall)
                        }
                        IconButton(onClick = { viewModel.removeSlot(kind, slot.time) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove ${slot.displayName()} check-in")
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { picker = PickerTarget.NewSlot },
                enabled = schedule.normalizedSlots().size < RequestCodes.MAX_SLOTS,
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text("Add check-in time", modifier = Modifier.padding(start = 8.dp))
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Evening")
            TimeRow("Review time", schedule.reviewTime) { picker = PickerTarget.Review }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Skip today", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Silences all reminders until midnight. Use it for sick days and travel.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = skipToday, onCheckedChange = viewModel::setSkipToday, modifier = Modifier.semantics { contentDescription = "Skip today" })
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            HolidaySection(settings = settings, viewModel = viewModel)
        }

        SettingsGroup("Buddy and nudges") {
            SectionTitle("Reminders")
            StepperRow(
                label = "Snooze length",
                value = settings.snoozeMinutes,
                unit = "min",
                range = 1..60,
                onChange = viewModel::setSnoozeMinutes,
            )
            StepperRow(
                label = "Maximum snoozes",
                value = settings.maxSnoozes,
                unit = "",
                range = 0..10,
                onChange = viewModel::setMaxSnoozes,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Buddy's nudges")
            Text(
                "Buddy sends a friendly nudge now and then between your morning plan and the evening review, never close to a " +
                    "checkpoint and never in quiet hours. Switch the \"Buddy's nudges\" notification channel off in the phone's settings to silence only them.",
                style = MaterialTheme.typography.bodySmall,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (option in NudgeFrequency.entries) {
                    FilterChip(
                        selected = settings.nudgeFrequency == option,
                        onClick = { viewModel.setNudgeFrequency(option) },
                        label = { Text(option.label) },
                    )
                }
            }
            TimeRow("Quiet hours start", settings.quietStart) { pickingQuiet = true }
            Text(
                "Quiet hours run until the morning alarm (${settings.schedule.morningStart.toHHmm()} on weekdays). Buddy sleeps then.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Include quotes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.includeQuotes,
                    onCheckedChange = viewModel::setIncludeQuotes,
                    modifier = Modifier.semantics { contentDescription = "Include quotes" },
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TileSection()
        }

        SettingsGroup("Focus lock") {
            Text(
                "While a diary photo is overdue, these apps open a DayTrack screen instead. " +
                    "${settings.lockedApps.size} app(s) locked.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { choosingApps = true }) { Text("Choose locked apps") }
        }

        SettingsGroup("Backup and privacy") {
            BackupSection(settings = settings)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            AppLockSection(settings = settings)
        }

        SettingsGroup("Appearance") {
            AppearanceSection(settings = settings, viewModel = viewModel, onOpenLicences = onOpenLicences)
        }

        SettingsGroup("Advanced") {
            SectionTitle("Setup and data")
            TextButton(onClick = onRunSetup) { Text("Run setup again") }
            Text(
                "Checks the notification, full-screen alarm, camera and battery settings again.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { confirmDelete = true }) {
                Text("Delete photos older than ${SettingsViewModel.PHOTO_KEEP_DAYS} days")
            }
            Text(
                cleanupMessage ?: "Frees space. The days, check-ins and reviews stay in History; only the photos go.",
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            LabsSection(settings = settings, viewModel = viewModel, onOpenSearch = onOpenSearch)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TextButton(onClick = onOpenDebug) { Text("Debug") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete old photos?") },
            text = {
                Text(
                    "Photos from days older than ${SettingsViewModel.PHOTO_KEEP_DAYS} days will be deleted " +
                        "from this phone. Their records stay in History. This cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteOldPhotos()
                }) { Text("Delete photos") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }

    if (choosingApps) {
        LockedAppsDialog(
            locked = settings.lockedApps,
            onChange = viewModel::setLockedApps,
            onClose = { choosingApps = false },
        )
    }

    labelTarget?.let { target ->
        var text by remember(target) { mutableStateOf(target.label) }
        AlertDialog(
            onDismissRequest = { labelTarget = null },
            title = { Text("Name for ${target.time.toHHmm()}") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(MAX_LABEL_LENGTH) },
                    label = { Text("For example: Before lunch") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setSlotLabel(kind, target.time, text)
                    labelTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { labelTarget = null }) { Text("Cancel") } },
        )
    }

    if (pickingQuiet) {
        TimeDialog(
            title = "Quiet hours start",
            initial = settings.quietStart,
            onDismiss = { pickingQuiet = false },
            onConfirm = { time ->
                viewModel.setQuietStart(time)
                pickingQuiet = false
            },
        )
    }

    picker?.let { target ->
        val (title, initial) = when (target) {
            PickerTarget.Wake -> "Morning alarm starts" to schedule.morningStart
            PickerTarget.Cutoff -> "Morning cut-off" to schedule.morningCutoff
            PickerTarget.Review -> "Review time" to schedule.reviewTime
            PickerTarget.NewSlot -> "New check-in time" to LocalTime.of(12, 0)
            is PickerTarget.Slot -> "Check-in time" to target.time
        }
        TimeDialog(
            title = title,
            initial = initial,
            onDismiss = { picker = null },
            onConfirm = { time ->
                when (target) {
                    PickerTarget.Wake -> viewModel.setWakeTime(kind, time)
                    PickerTarget.Cutoff -> viewModel.setMorningCutoff(kind, time)
                    PickerTarget.Review -> viewModel.setReviewTime(kind, time)
                    PickerTarget.NewSlot -> viewModel.addSlot(kind, time)
                    is PickerTarget.Slot -> viewModel.updateSlot(kind, target.time, time)
                }
                picker = null
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun TimeRow(label: String, time: LocalTime, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(time.toHHmm(), style = MaterialTheme.typography.titleMedium)
    }
}

/** A number with minus and plus buttons, clamped to [range]. */
@Composable
private fun StepperRow(label: String, value: Int, unit: String, range: IntRange, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { onChange((value - 1).coerceIn(range)) },
                enabled = value > range.first,
                modifier = Modifier.semantics { contentDescription = "Decrease $label" },
            ) {
                Text("-")
            }
            Text(
                if (unit.isEmpty()) "$value" else "$value $unit",
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(
                onClick = { onChange((value + 1).coerceIn(range)) },
                enabled = value < range.last,
                modifier = Modifier.semantics { contentDescription = "Increase $label" },
            ) {
                Text("+")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A list of the installed launcher apps with a checkbox each. Every tick is saved at once. */
@Composable
private fun LockedAppsDialog(locked: Set<String>, onChange: (Set<String>) -> Unit, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val apps by androidx.compose.runtime.produceState<List<LauncherApp>?>(initialValue = null) {
        value = loadLauncherApps(context)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Locked apps") },
        text = {
            val list = apps
            if (list == null) {
                Text("Loading apps...")
            } else {
                androidx.compose.foundation.lazy.LazyColumn {
                    items(list.size) { index ->
                        val app = list[index]
                        val checked = app.packageName in locked
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onChange(if (checked) locked - app.packageName else locked + app.packageName) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = checked,
                                onCheckedChange = { onChange(if (checked) locked - app.packageName else locked + app.packageName) },
                            )
                            Text(app.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

/** Backup now, the weekly automatic backup, and restore. */
@Composable
private fun BackupSection(settings: com.example.daytrack.data.Settings) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewModel: BackupViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> if (uri != null) viewModel.export(uri) }
    val folderLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            viewModel.setAutoBackupFolder(uri)
        }
    }
    val restoreLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.prepareRestore(uri) }

    SectionTitle("Backup")
    Text(
        "One ZIP with your database, settings and photos. You choose where it is saved (Downloads, Google Drive, a PC). " +
            "DayTrack itself never goes online.",
        style = MaterialTheme.typography.bodySmall,
    )
    val last = settings.lastBackupAt
    Text(
        if (last == null) "Last backup: none yet"
        else "Last backup: " + java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
            .format(last.atZone(java.time.ZoneId.systemDefault())),
        style = MaterialTheme.typography.bodyMedium,
    )
    OutlinedButton(
        onClick = { exportLauncher.launch(com.example.daytrack.backup.backupFileName(java.time.LocalDate.now())) },
        enabled = state.busy == null,
    ) { Text("Back up now") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Weekly backup", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (settings.autoBackupFolder == null) "Choose a folder first. The newest 4 backups are kept there."
                else "Saved to your chosen folder about once a week. The newest 4 are kept.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            modifier = Modifier.semantics { contentDescription = "Weekly backup" },
            checked = settings.autoBackupEnabled && settings.autoBackupFolder != null,
            onCheckedChange = { on ->
                if (on && settings.autoBackupFolder == null) folderLauncher.launch(null) else viewModel.setAutoBackup(on)
            },
        )
    }
    TextButton(onClick = { folderLauncher.launch(null) }) { Text(if (settings.autoBackupFolder == null) "Choose backup folder" else "Change backup folder") }

    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    OutlinedButton(
        onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
        enabled = state.busy == null,
    ) { Text("Restore from backup") }
    Text(
        "Restoring replaces everything now in the app with what is in the backup.",
        style = MaterialTheme.typography.bodySmall,
    )

    state.busy?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.LinearProgressIndicator(
            progress = { state.progress },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    state.message?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }

    RestoreDialog(state = state, viewModel = viewModel)
}

/** The optional fingerprint / PIN lock. */
@Composable
private fun AppLockSection(settings: com.example.daytrack.data.Settings) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewModel: BackupViewModel = viewModel(factory = AppViewModelProvider.Factory)
    var noScreenLock by remember { mutableStateOf(false) }

    SectionTitle("App lock")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Lock DayTrack", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Asks for your fingerprint or phone PIN when the app opens. Photos from a check-in notification or the " +
                    "widget need no unlock; Today, History, Review and Settings do.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            modifier = Modifier.semantics { contentDescription = "Lock DayTrack" },
            checked = settings.appLockEnabled,
            onCheckedChange = { on ->
                if (on && !com.example.daytrack.lock.canAuthenticate(context)) {
                    noScreenLock = true
                } else {
                    noScreenLock = false
                    viewModel.setAppLock(on)
                }
            },
        )
    }
    if (noScreenLock) {
        Text(
            "This phone has no screen lock yet. Set a PIN, pattern or fingerprint in Android Settings first.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (settings.appLockEnabled) {
        Text("Lock again", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (minutes in com.example.daytrack.lock.LOCK_TIMEOUT_CHOICES) {
                androidx.compose.material3.FilterChip(
                    selected = settings.appLockTimeoutMinutes == minutes,
                    onClick = { viewModel.setAppLockTimeout(minutes) },
                    label = { Text(com.example.daytrack.lock.lockTimeoutLabel(minutes).removePrefix("After ")) },
                )
            }
        }
        Text("after the app has been in the background.", style = MaterialTheme.typography.bodySmall)
    }
}


/**
 * Settings > Advanced > Labs (Phase 16): parked features. The Labs switch is off by default; only while it is on do the
 * OCR switch and the Search screen show. Text already read stays in the database either way.
 */
@Composable
private fun LabsSection(settings: com.example.daytrack.data.Settings, viewModel: SettingsViewModel, onOpenSearch: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    SectionTitle("Labs")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Labs", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Features that are parked for now: reading your diary photos on the phone, and searching that text.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = settings.labsEnabled, onCheckedChange = viewModel::setLabsEnabled, modifier = Modifier.semantics { contentDescription = "Labs" })
    }
    if (settings.labsEnabled) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Read diary photos (OCR)", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Reads the handwriting in your plan and check-in photos on the phone, for Search. " +
                        "Nothing leaves the phone. Switching it off keeps the text already read.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                modifier = Modifier.semantics { contentDescription = "Read diary photos (OCR)" },
                checked = settings.ocrEnabled,
                onCheckedChange = { on ->
                    viewModel.setOcrEnabled(on)
                    // Photos taken while it was off are read when it is switched on again.
                    if (on) com.example.daytrack.ocr.OcrWorker.enqueueBackfill(context)
                },
            )
        }
        TextButton(onClick = onOpenSearch) { Text("Search diary text") }
    }
}

/** A titled group of settings in one card. */
@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() },
    )
    DtCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** Appearance (Phase 15): the wallpaper-colours switch and the licences page. */
@Composable
private fun AppearanceSection(settings: com.example.daytrack.data.Settings, viewModel: SettingsViewModel, onOpenLicences: () -> Unit) {
    SectionTitle("Appearance")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Use wallpaper colours", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Takes the colours from your phone's wallpaper instead of DayTrack's purple. Light and dark still follow the phone.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = settings.dynamicColor, onCheckedChange = viewModel::setDynamicColor, modifier = Modifier.semantics { contentDescription = "Use wallpaper colours" })
    }
    TextButton(onClick = onOpenLicences) { Text("Licences") }
}
