package com.example.daytrack.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.daytrack.DayTrackApp
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.PhotoSource
import com.example.daytrack.data.Review
import com.example.daytrack.data.Status
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.FullScreenPhoto
import com.example.daytrack.ui.components.PhotoBanner
import com.example.daytrack.ui.components.PhotoThumbnail
import com.example.daytrack.ui.components.StatusChip
import com.example.daytrack.data.DayCategory
import com.example.daytrack.ui.components.categoryColors
import com.example.daytrack.ui.components.label
import com.example.daytrack.util.toHHmm
import com.example.daytrack.util.today
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class OpenPhoto(val title: String, val path: String)

/** One past (or present) day, read-only: its plan photo, check-in photos and review. [date] is an ISO date. */
@Composable
fun DayDetailScreen(date: String, onBack: () -> Unit) {
    val parsed = remember(date) { runCatching { LocalDate.parse(date) }.getOrNull() }
    if (parsed == null) {
        Scaffold(topBar = { DayTrackTopBar("Day", onBack) }) { padding ->
            Text("This is not a valid date: $date", modifier = Modifier.padding(padding).padding(16.dp))
        }
        return
    }

    val container = (LocalContext.current.applicationContext as DayTrackApp).container
    val viewModel: DayDetailViewModel = viewModel(
        key = "day-$parsed",
        factory = remember(parsed) {
            viewModelFactory { initializer { DayDetailViewModel(parsed, container.repository, container.clock.today(), container.ocrRepository) } }
        },
    )
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val zone = container.clock.zone
    var viewing by remember { mutableStateOf<OpenPhoto?>(null) }
    val title = parsed.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault()))

    Scaffold(topBar = { DayTrackTopBar(title = "Day", onBack = onBack) }) { padding ->
        if (!ui.loaded) return@Scaffold
        val state = ui.state
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (state == null) {
                Text("There is no record for this day.", style = MaterialTheme.typography.bodyLarge)
                if (ui.category == DayCategory.FROZEN) {
                    Text("A diamond saved this day: the streak went on.", style = MaterialTheme.typography.bodyMedium)
                }
                return@Column
            }
            ui.category?.let { category ->
                val (container2, content) = categoryColors(category)
                Surface(color = container2, contentColor = content, shape = RoundedCornerShape(50)) {
                    Text(
                        category.label(),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            if (ui.category == DayCategory.FROZEN) {
                Text(
                    "This day was not complete. A diamond saved it, so the streak went on without counting this day.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (tasks.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Plan tasks: " + com.example.daytrack.stats.tasksDoneText(tasks.count { it.done }, tasks.size), style = MaterialTheme.typography.titleMedium)
                        tasks.forEach { task ->
                            Text(
                                (if (task.done) "[x] " else "[ ] ") + task.text,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            // Plan
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Plan", style = MaterialTheme.typography.titleMedium)
                        StatusChip(state.day.planStatus)
                    }
                    val planPath = state.day.planPhotoPath
                    if (planPath != null) {
                        PhotoBanner(planPath, 200.dp, "Plan photo", fromGallery = state.day.planSource == PhotoSource.GALLERY) { viewing = OpenPhoto("Plan, $title", planPath) }
                        state.day.planSavedAt?.let { Text("Saved at ${it.timeOfDay(zone)}", style = MaterialTheme.typography.bodySmall) }
                    } else {
                        Text("No plan photo.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Check-ins
            Text("Check-ins", style = MaterialTheme.typography.titleMedium)
            if (state.checkIns.isEmpty()) {
                Text("No check-ins were set for this day.", style = MaterialTheme.typography.bodyMedium)
            }
            state.checkIns.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PhotoThumbnail(item.photoPath, 72.dp, fromGallery = item.photoSource == PhotoSource.GALLERY) {
                            item.photoPath?.let { viewing = OpenPhoto("${item.title()}, $title", it) }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.title(), style = MaterialTheme.typography.titleMedium)
                            StatusChip(item.status)
                            item.detail(zone)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }

            // Review
            Text("Evening review", style = MaterialTheme.typography.titleMedium)
            ReviewCard(state.review)
        }
    }

    viewing?.let { FullScreenPhoto(title = it.title, path = it.path, onClose = { viewing = null }) }
}

@Composable
private fun ReviewCard(review: Review?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (review == null) {
                Text("No review was written.", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Text("Rated ${review.rating} out of 5", style = MaterialTheme.typography.titleSmall)
            ReviewField("What went well", review.wentWell)
            ReviewField("What slipped", review.slipped)
            ReviewField("Notes", review.notes)
        }
    }
}

@Composable
private fun ReviewField(label: String, text: String) {
    if (text.isBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun CheckIn.detail(zone: ZoneId): String? = when (status) {
    Status.DONE -> doneAt?.let { "Done at ${it.timeOfDay(zone)}" }
    Status.MISSED -> "No photo in time."
    Status.PENDING -> null
    Status.SKIPPED -> "Skipped."
    Status.HOLIDAY -> "Holiday."
}

private fun Instant.timeOfDay(zone: ZoneId): String = atZone(zone).toLocalTime().toHHmm()
