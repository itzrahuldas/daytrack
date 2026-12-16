package com.example.daytrack.ui.welcome

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.daytrack.R
import com.example.daytrack.data.ScheduleKind
import com.example.daytrack.ui.AppViewModelProvider
import com.example.daytrack.ui.components.BadgeChip
import com.example.daytrack.ui.components.BuddyFace
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.components.ChipIcon
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.components.PrimaryButton
import com.example.daytrack.ui.components.SecondaryTextButton
import com.example.daytrack.ui.settings.BackupViewModel
import com.example.daytrack.ui.settings.RestoreDialog
import com.example.daytrack.ui.settings.SettingsViewModel
import com.example.daytrack.ui.settings.TimeDialog
import com.example.daytrack.ui.setup.SetupViewModel
import com.example.daytrack.ui.setup.findActivity
import com.example.daytrack.ui.setup.openAppDetails
import com.example.daytrack.ui.setup.openAppNotificationSettings
import com.example.daytrack.ui.setup.openFullScreenIntentSettings
import com.example.daytrack.ui.setup.openNeverSleepingApps
import com.example.daytrack.ui.setup.readSetupStatus
import com.example.daytrack.ui.setup.requestIgnoreBatteryOptimizations
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.ui.theme.Dt
import com.example.daytrack.ui.theme.LocalReduceMotion
import com.example.daytrack.ui.theme.StrongBody
import com.example.daytrack.util.toHHmm
import java.time.LocalTime

private const val PAGES = 3

/** What the time-picker on the "Your day" page is changing. */
private sealed interface DayTime {
    data object Plan : DayTime
    data object Review : DayTime
    data class Slot(val time: LocalTime) : DayTime
}

/**
 * The first-run flow (Phase 16), in place of the technical Setup screen: "Meet Buddy", "Your day" (the checkpoint times on a
 * timeline) and "Permissions" (one friendly card each). "Restore from a backup" on the first page uses the Phase 10 restore.
 * [onFinished] runs once setup is saved and the alarms are planned.
 */
@Composable
fun WelcomeScreen(
    onFinished: () -> Unit,
    settingsViewModel: SettingsViewModel = viewModel(factory = AppViewModelProvider.Factory),
    setupViewModel: SetupViewModel = viewModel(factory = AppViewModelProvider.Factory),
    backupViewModel: BackupViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = page > 0) { page -= 1 }
    val reduce = LocalReduceMotion.current
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Crossfade(
            targetState = page,
            animationSpec = if (reduce) snap() else tween(250),
            label = "welcome page",
        ) { current ->
            when (current) {
                0 -> MeetBuddyPage(onStart = { page = 1 }, backupViewModel = backupViewModel)
                1 -> YourDayPage(viewModel = settingsViewModel, onBack = { page = 0 }, onNext = { page = 2 })
                else -> PermissionsPage(viewModel = setupViewModel, onBack = { page = 1 }, onFinish = { setupViewModel.finish(onFinished) })
            }
        }
    }
}

/** Three dots, the current one a wider pill. */
@Composable
private fun PageDots(selected: Int, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.semantics { contentDescription = "Page ${selected + 1} of $PAGES" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(PAGES) { index ->
            Box(
                Modifier
                    .height(8.dp)
                    .width(if (index == selected) 28.dp else 8.dp)
                    .background(if (index == selected) scheme.primary else scheme.outline, CircleShape),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Page 1: Meet Buddy

@Composable
private fun MeetBuddyPage(onStart: () -> Unit, backupViewModel: BackupViewModel) {
    val scheme = MaterialTheme.colorScheme
    val state by backupViewModel.state.collectAsStateWithLifecycle()
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backupViewModel.prepareRestore(uri)
    }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // The purple top: Buddy, with two little badges and some soft circles behind.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp))
                .background(scheme.primary),
        ) {
            Box(
                Modifier.matchParentSize().drawSoftCircles(scheme.onPrimary.copy(alpha = 0.10f)),
            )
            Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
                BuddyFace(mood = BuddyMood.PROUD, size = 170.dp)
            }
            WelcomeBadge("On time", withCheck = true, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 24.dp, end = Dt.screenPadding))
            WelcomeBadge("Your streak starts today", withCheck = false, modifier = Modifier.align(Alignment.BottomStart).padding(start = Dt.screenPadding, bottom = 32.dp))
        }

        Column(
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PageDots(selected = 0)
            Text("Meet Buddy", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
            Text(
                "Buddy keeps your diary habit honest. Snap your plan in the morning and one photo at each checkpoint. " +
                    "Stay on time and Buddy cheers. Slip, and Buddy gets grumpy.",
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1 · Plan", "2 · Check in", "3 · Review").forEach { text ->
                    BadgeChip(text, com.example.daytrack.ui.theme.StatusColors(scheme.onPrimaryContainer, scheme.primaryContainer))
                }
            }
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Set up my day", onClick = onStart, modifier = Modifier.fillMaxWidth())
            SecondaryTextButton(
                text = "Restore from a backup",
                onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.busy == null,
            )
            state.busy?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.primary) }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
    RestoreDialog(state = state, viewModel = backupViewModel)
}

/** A white-ish pill on the purple top, for example "On time". */
@Composable
private fun WelcomeBadge(text: String, withCheck: Boolean, modifier: Modifier = Modifier) {
    val brand = DayTrackTheme.colors
    Surface(modifier = modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surface, contentColor = brand.done.text, shadowElevation = 4.dp) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (withCheck) Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            else Icon(painterResource(R.drawable.ic_flame), contentDescription = null, modifier = Modifier.size(16.dp), tint = brand.late.text)
            Text(text, style = MaterialTheme.typography.labelMedium, color = if (withCheck) brand.done.text else brand.late.text)
        }
    }
}

/** Two big soft circles, as in the mockup. */
private fun Modifier.drawSoftCircles(color: androidx.compose.ui.graphics.Color): Modifier = this.then(
    Modifier.drawBehind {
        drawCircle(color, radius = size.width * 0.55f, center = Offset(size.width * 0.95f, size.height * 0.05f))
        drawCircle(color, radius = size.width * 0.40f, center = Offset(size.width * 0.05f, size.height * 0.95f))
    },
)

// ---------------------------------------------------------------------------------------------------------------------
// Page 2: Your day

@Composable
private fun YourDayPage(viewModel: SettingsViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val schedule = settings.schedule
    var picking by remember { mutableStateOf<DayTime?>(null) }

    WizardPage(
        title = "Your day",
        intro = "Five moments a day. Tap a time to change it. These are your weekday times; weekends have their own in Settings.",
        selected = 1,
        primaryText = "Next",
        onPrimary = onNext,
        onBack = onBack,
    ) {
        DtCard(modifier = Modifier.fillMaxWidth()) {
            val slots = schedule.normalizedSlots()
            TimelineRow("Morning plan", "Photo of today's plan", schedule.morningStart, first = true, last = false) { picking = DayTime.Plan }
            slots.forEach { slot ->
                TimelineRow(slot.displayName(), "One photo of your diary page", slot.time, first = false, last = false) { picking = DayTime.Slot(slot.time) }
            }
            TimelineRow("Evening review", "Rate your day", schedule.reviewTime, first = false, last = true) { picking = DayTime.Review }
        }
    }

    picking?.let { target ->
        val (title, initial) = when (target) {
            DayTime.Plan -> "Morning plan" to schedule.morningStart
            DayTime.Review -> "Evening review" to schedule.reviewTime
            is DayTime.Slot -> "Check-in time" to target.time
        }
        TimeDialog(
            title = title,
            initial = initial,
            onDismiss = { picking = null },
            onConfirm = { time ->
                when (target) {
                    DayTime.Plan -> viewModel.setWakeTime(ScheduleKind.WEEKDAY, time)
                    DayTime.Review -> viewModel.setReviewTime(ScheduleKind.WEEKDAY, time)
                    is DayTime.Slot -> viewModel.updateSlot(ScheduleKind.WEEKDAY, target.time, time)
                }
                picking = null
            },
        )
    }
}

/** One stop on the timeline: a dot joined by a line to the next, the name, and the time as a tappable pill. */
@Composable
private fun TimelineRow(title: String, subtitle: String, time: LocalTime, first: Boolean, last: Boolean, onChange: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(scheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(12.dp).background(scheme.primary, CircleShape))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = StrongBody, maxLines = 2)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Surface(
            onClick = onChange,
            shape = CircleShape,
            color = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            modifier = Modifier
                .heightIn48()
                .semantics { contentDescription = "$title at ${time.toHHmm()}. Tap to change." },
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(time.toHHmm(), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

private fun Modifier.heightIn48(): Modifier = this.then(Modifier.height(48.dp))

// ---------------------------------------------------------------------------------------------------------------------
// Page 3: Permissions

@Composable
private fun PermissionsPage(viewModel: SetupViewModel, onBack: () -> Unit, onFinish: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Bumped every time the page resumes (the user comes back from a system screen), so the statuses are read again.
    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val status = remember(refresh) { readSetupStatus(context) }
    val samsungConfirmed by viewModel.samsungConfirmed.collectAsStateWithLifecycle()

    // After a denied permission: if the system will not show its dialog again, open the app's own settings instead.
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

    WizardPage(
        title = "Permissions",
        intro = "Buddy can only keep you on time if the phone lets it. Each one takes a few seconds.",
        selected = 2,
        primaryText = "Finish",
        onPrimary = onFinish,
        onBack = onBack,
    ) {
        PermissionCard(
            icon = R.drawable.ic_bell,
            title = "Notifications",
            why = "So Buddy can remind you at every checkpoint.",
            done = status.notifications,
            buttonLabel = "Allow notifications",
            onClick = {
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    openAppNotificationSettings(context) // allowed, but switched off in the phone's settings
                } else {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
        PermissionCard(
            icon = R.drawable.ic_fullscreen,
            title = "Full-screen alarms",
            why = "So the morning alarm can light up the screen even when the phone is locked.",
            done = status.fullScreen,
            buttonLabel = "Open the setting",
            onClick = { openFullScreenIntentSettings(context) },
        )
        PermissionCard(
            icon = R.drawable.ic_tile_camera,
            title = "Camera",
            why = "To photograph your diary page. Photos never leave the phone.",
            done = status.camera,
            buttonLabel = "Allow camera",
            onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) },
        )
        PermissionCard(
            icon = R.drawable.ic_battery,
            title = "No battery limits",
            why = "So the phone does not put DayTrack to sleep and silence its alarms.",
            done = status.battery,
            buttonLabel = "Stop battery limits",
            onClick = { requestIgnoreBatteryOptimizations(context) },
        )
        PermissionCard(
            icon = R.drawable.ic_clock,
            title = "Samsung: Never sleeping apps",
            why = "Samsung can still stop alarms. Add DayTrack to the list, then tick the box (the phone cannot tell us).",
            done = samsungConfirmed,
            buttonLabel = "Open Never sleeping apps",
            onClick = { openNeverSleepingApps(context) },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = samsungConfirmed, onCheckedChange = viewModel::setSamsungConfirmed)
                Text("I added DayTrack", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            "The focus lock and a test alarm are in Settings > Advanced > Run setup again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One permission: an icon, what it is for, a "Done" chip or a button to the right system screen. */
@Composable
private fun PermissionCard(
    icon: Int,
    title: String,
    why: String,
    done: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val brand = DayTrackTheme.colors
    DtCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).background(scheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(24.dp))
                }
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (done) BadgeChip("Done", brand.done, ChipIcon.Vector(Icons.Default.Check))
            }
            Text(why, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            extra()
            if (!done) {
                FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn48()) { Text(buttonLabel) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The shell of pages 2 and 3

/** A page with a Buddy and a title at the top, scrolling content, and Back / primary buttons that stay at the bottom. */
@Composable
private fun WizardPage(
    title: String,
    intro: String,
    selected: Int,
    primaryText: String,
    onPrimary: () -> Unit,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dt.screenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
        ) {
            PageDots(selected = selected)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BuddyFace(mood = BuddyMood.HAPPY, size = 56.dp, shadow = false)
                Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).semantics { heading() })
            }
            Text(intro, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Dt.screenPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SecondaryTextButton("Back", onClick = onBack)
            PrimaryButton(primaryText, onClick = onPrimary, modifier = Modifier.weight(1f))
        }
    }
}
