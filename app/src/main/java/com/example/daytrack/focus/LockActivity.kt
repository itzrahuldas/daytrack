package com.example.daytrack.focus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.daytrack.R
import com.example.daytrack.ui.components.BuddyFace
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.components.PrimaryButton
import com.example.daytrack.ui.components.SecondaryTextButton
import com.example.daytrack.ui.theme.Dt
import com.example.daytrack.ui.theme.StrongBody
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.daytrack.AppContainer
import com.example.daytrack.DayTrackApp
import com.example.daytrack.MainActivity
import com.example.daytrack.alarm.AlarmLogger
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.util.toHHmm
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Shown on top of a locked app while a checkpoint is overdue. "Take photo now" opens the camera for that checkpoint;
 * "Emergency 10 minutes" lets the locked apps open for 10 minutes (at most 2 a day). Back goes to the home screen,
 * never back into the locked app. It closes by itself as soon as the lock ends (for example the photo is saved).
 */
class LockActivity : ComponentActivity() {

    private lateinit var container: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container = (application as DayTrackApp).container
        setContent {
            DayTrackTheme {
                BackHandler { goHome() }
                LockScreen(
                    container = container,
                    onTakePhoto = { checkpoint ->
                        val intent = if (checkpoint.isPlan) {
                            MainActivity.cameraIntent(this, Routes.MODE_PLAN)
                        } else {
                            MainActivity.cameraIntent(this, Routes.MODE_CHECKIN, checkpoint.checkInId ?: -1L)
                        }
                        startActivity(intent)
                        finish()
                    },
                    onEmergency = ::useEmergencyPass,
                    onHome = ::goHome,
                    onLockEnded = { finish() },
                )
            }
        }
    }

    /** A new locked app opened while this screen was already up: nothing to do, the screen is already showing. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    /** Leaving this screen any other way (recents, another app) closes it, so it never lingers. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        // No finish() here: the home screen takes over, and onStop() then closes this screen. Finishing first
        // would let Android reveal whatever task was underneath (the locked app) before the home screen arrives.
    }

    private fun useEmergencyPass() {
        lifecycleScope.launch {
            val now = ZonedDateTime.now(container.clock)
            val pass = container.settingsStore.useEmergencyPass(now, container.elapsed.millis())
            if (pass != null) {
                container.alarmLogger.event(
                    AlarmLogger.TYPE_ACTION,
                    "focus-lock",
                    "Emergency pass ${pass.count} of $MAX_EMERGENCY_PASSES_PER_DAY used at ${now.toLocalTime().toHHmm()}, " +
                        "locked apps open until ${pass.until!!.atZone(now.zone).toLocalTime().toHHmm()}",
                )
            }
            finish()
        }
    }
}

@Composable
private fun LockScreen(
    container: AppContainer,
    onTakePhoto: (OverdueCheckpoint) -> Unit,
    onEmergency: () -> Unit,
    onHome: () -> Unit,
    onLockEnded: () -> Unit,
) {
    // Re-read every few seconds: the lock ends the moment the photo is saved, and the overdue time grows.
    var view by remember { mutableStateOf<LockView?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = ZonedDateTime.now(container.clock)
            container.repository.ensureDay(now.toLocalDate())
            val state = container.repository.observeDay(now.toLocalDate()).first()
            val settings = container.settingsStore.settings.first()
            when (val lock = lockState(now, state, settings, container.elapsed.millis())) {
                is LockState.Locked -> view = overdueFor(now, lock.checkpoint).let { late ->
                    LockView(lock.checkpoint, formatOverdue(late), settings.emergency.left(now.toLocalDate()), container.moodEngine.current(now))
                }
                else -> {
                    onLockEnded()
                    return@LaunchedEffect
                }
            }
            delay(3_000)
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        val current = view
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Dt.screenPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (current != null) {
                // Buddy's mood is the same one as on Today and the widget (Phase 17).
                BuddyFace(mood = current.mood, size = 140.dp)
                Text("Focus lock", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                DtCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = DayTrackTheme.colors.overdue.background,
                    contentColor = DayTrackTheme.colors.overdue.text,
                    contentPadding = PaddingValues(20.dp),
                ) {
                    Text("OVERDUE CHECK-IN", style = MaterialTheme.typography.labelSmall)
                    Text(current.checkpoint.title, style = MaterialTheme.typography.headlineSmall)
                    Text("${current.overdue} late. One photo opens your apps again.", style = StrongBody)
                }
                PrimaryButton(
                    text = "Take photo now",
                    onClick = { onTakePhoto(current.checkpoint) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = R.drawable.ic_tile_camera,
                )
                OutlinedButton(
                    onClick = onEmergency,
                    enabled = current.passesLeft > 0,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text(
                        if (current.passesLeft > 0) "Emergency $EMERGENCY_PASS_MINUTES minutes (${current.passesLeft} left today)"
                        else "No emergency passes left today",
                    )
                }
                SecondaryTextButton("Go to home screen", onClick = onHome, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private data class LockView(val checkpoint: OverdueCheckpoint, val overdue: String, val passesLeft: Int, val mood: BuddyMood)
