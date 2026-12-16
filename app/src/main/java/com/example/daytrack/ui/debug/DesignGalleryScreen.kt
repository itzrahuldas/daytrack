package com.example.daytrack.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.daytrack.R
import com.example.daytrack.data.Status
import com.example.daytrack.ui.components.BadgeChip
import com.example.daytrack.ui.components.BottomBarItem
import com.example.daytrack.ui.components.BuddyFace
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.components.CheckpointRow
import com.example.daytrack.ui.components.CheckpointState
import com.example.daytrack.ui.components.ChipIcon
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.DiamondChip
import com.example.daytrack.ui.components.DtBottomBar
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.components.NextActionCard
import com.example.daytrack.ui.components.PrimaryButton
import com.example.daytrack.ui.components.ProgressRing
import com.example.daytrack.ui.components.QuoteCard
import com.example.daytrack.ui.components.SecondaryTextButton
import com.example.daytrack.ui.components.StatusChip
import com.example.daytrack.ui.components.StreakChip
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.ui.theme.Dt

/**
 * Debug > Design gallery: every component and all seven Buddy moods, in light and dark, side by side. The two panels
 * are as wide as the screen (at most 400dp), so scroll sideways to compare them. Wallpaper colours are forced off here.
 */
@Composable
fun DesignGalleryScreen(onBack: () -> Unit) {
    Scaffold(topBar = { DayTrackTopBar(title = "Design gallery", onBack = onBack) }) { padding ->
        BoxWithConstraints(modifier = Modifier.padding(padding).fillMaxWidth()) {
            val panelWidth = minOf(maxWidth, 400.dp)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GalleryPanel(dark = false, width = panelWidth)
                GalleryPanel(dark = true, width = panelWidth)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalleryPanel(dark: Boolean, width: Dp) {
    DayTrackTheme(darkTheme = dark, dynamicColor = false) {
        Surface(modifier = Modifier.width(width), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(Dt.screenPadding),
                verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
            ) {
                Text(if (dark) "Dark" else "Light", style = MaterialTheme.typography.headlineMedium)

                Section("Buddy, try a mood")
                var mood by remember { mutableStateOf(BuddyMood.HAPPY) }
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        BuddyFace(mood = mood, size = 140.dp)
                        Text("Buddy is ${mood.word}. Tap Buddy.", style = MaterialTheme.typography.bodySmall)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BuddyMood.entries.forEach { m ->
                            FilterChip(selected = m == mood, onClick = { mood = m }, label = { Text(m.name.lowercase()) })
                        }
                    }
                }

                Section("All seven moods")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BuddyMood.entries.forEach { m ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                BuddyFace(mood = m, size = 72.dp)
                                Text(m.name.lowercase(), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                Section("App icon (as the launcher masks it)")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIconPreview(shape = RoundedCornerShape(24.dp))
                        AppIconPreview(shape = CircleShape)
                    }
                }

                Section("Type")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Display 32", style = MaterialTheme.typography.displaySmall)
                    Text("Headline 26", style = MaterialTheme.typography.headlineMedium)
                    Text("Title 20", style = MaterialTheme.typography.titleLarge)
                    Text("Title 18", style = MaterialTheme.typography.titleMedium)
                    Text("Body 15 regular text for sentences", style = MaterialTheme.typography.bodyMedium)
                    Text("Strong body 15", style = MaterialTheme.typography.titleSmall)
                    Text("LABEL 13", style = MaterialTheme.typography.labelMedium)
                }

                Section("Chips")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StreakChip(12)
                        DiamondChip(2)
                        Status.entries.forEach { StatusChip(it) }
                        BadgeChip("27 min late", DayTrackTheme.colors.late, ChipIcon.Res(R.drawable.ic_clock))
                    }
                }

                Section("Buttons")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    PrimaryButton("Take photo", onClick = {}, modifier = Modifier.fillMaxWidth(), icon = R.drawable.ic_tile_camera)
                    SecondaryTextButton("Not now", onClick = {})
                }

                Section("Progress ring")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProgressRing(progress = 0.6f, color = DayTrackTheme.colors.done.text, size = 96.dp) {
                            BuddyFace(mood = BuddyMood.HAPPY, size = 64.dp, shadow = false)
                        }
                        ProgressRing(progress = 0.4f, color = DayTrackTheme.colors.missed.text, size = 96.dp) {
                            BuddyFace(mood = BuddyMood.ANGRY, size = 64.dp, shadow = false)
                        }
                    }
                }

                Section("Checkpoints")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    CheckpointRow("Morning plan", "09:00 \u00B7 sent 09:04", CheckpointState.DONE)
                    CheckpointRow("Before lunch", "12:30 \u00B7 sent 12:57", CheckpointState.LATE, badge = "27 min late")
                    CheckpointRow("After lunch", "15:00 \u00B7 not sent yet", CheckpointState.OVERDUE, badge = "46 min late")
                    CheckpointRow("Evening snacks", "19:00", CheckpointState.NEXT, badge = "In 2 h")
                    CheckpointRow("Final review", "22:00", CheckpointState.LATER)
                }

                Section("Next action")
                NextActionCard("NEXT CHECK-IN", "Evening snacks", "19:00 \u00B7 due in 2 h 20 min", overdue = false, onCamera = {})
                NextActionCard("OVERDUE CHECK-IN", "After lunch", "15:00 \u00B7 46 min late", overdue = true, onCamera = {})

                Section("Quote")
                QuoteCard("Lost time is never found again.", "Benjamin Franklin")

                Section("Card")
                DtCard(modifier = Modifier.fillMaxWidth()) {
                    Text("A plain card", style = MaterialTheme.typography.titleMedium)
                    Text("Soft shadow in light, a 1dp border in dark.", style = MaterialTheme.typography.bodyMedium)
                }

                Section("Home-screen widget (the real one, 4x2 and 2x2)")
                WidgetPreviewSection(dark = dark)

                Section("Bottom bar")
                var tab by remember { mutableIntStateOf(0) }
                DtBottomBar(
                    items = listOf(
                        BottomBarItem("Today") { Icon(Icons.Default.Home, contentDescription = null) },
                        BottomBarItem("History") { Icon(Icons.Default.DateRange, contentDescription = null) },
                        BottomBarItem("Stats") { Icon(painterResource(R.drawable.ic_stats), contentDescription = null) },
                        BottomBarItem("Settings") { Icon(Icons.Default.Settings, contentDescription = null) },
                    ),
                    selectedIndex = tab,
                    onSelect = { tab = it },
                )
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

/** The adaptive launcher icon, clipped to [shape] like a launcher shows it (the drawable already crops its own 18dp bleed). */
@Composable
private fun AppIconPreview(shape: Shape) {
    AndroidView(
        modifier = Modifier.size(84.dp).clip(shape),
        factory = { context ->
            android.widget.ImageView(context).apply {
                setImageResource(com.example.daytrack.R.mipmap.ic_launcher)
                scaleType = android.widget.ImageView.ScaleType.FIT_XY
            }
        },
    )
}
