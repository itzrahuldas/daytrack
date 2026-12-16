package com.example.daytrack.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.daytrack.DayTrackApp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.daytrack.ui.components.ConfettiBurst
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.components.PrimaryButton
import com.example.daytrack.ui.components.rememberCelebration
import com.example.daytrack.ui.theme.Dt
import com.example.daytrack.ui.components.FullScreenPhoto
import com.example.daytrack.ui.components.PhotoBanner
import com.example.daytrack.ui.components.PhotoThumbnail
import com.example.daytrack.stats.tasksDoneText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The evening review: rating 1 to 5, what went well, what slipped, notes, and a strip of the day's photos.
 * Opening a day that already has a review shows it for editing. [date] is an ISO date such as 2026-12-15.
 */
@Composable
fun ReviewScreen(date: String, onBack: () -> Unit) {
    val parsed = remember(date) { runCatching { LocalDate.parse(date) }.getOrNull() }
    if (parsed == null) {
        Scaffold(topBar = { DayTrackTopBar("Review", onBack) }) { padding ->
            Text("This is not a valid date: $date", modifier = Modifier.padding(padding).padding(16.dp))
        }
        return
    }

    val container = (LocalContext.current.applicationContext as DayTrackApp).container
    val viewModel: ReviewViewModel = viewModel(
        key = "review-$parsed",
        factory = remember(parsed) {
            viewModelFactory { initializer { ReviewViewModel(parsed, container.repository, container.reminders, container.ocrRepository) } }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var viewing by remember { mutableStateOf<DayPhoto?>(null) }
    val haptic = LocalHapticFeedback.current
    // A saved review ends with a short confetti burst (none with "Remove animations"), then the screen closes.
    val celebration = rememberCelebration()

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(topBar = { DayTrackTopBar(title = "Review", onBack = onBack) }) { padding ->
        if (!state.loaded) return@Scaffold
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dt.screenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
        ) {
            Text(
                parsed.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault())),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            if (state.editing) Text("You already saved this review. Change it and save again.", style = MaterialTheme.typography.bodyMedium)

            if (state.photos.isNotEmpty()) DtCard(modifier = Modifier.fillMaxWidth()) {
                Text("Today's photos", style = MaterialTheme.typography.titleMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.photos, key = { it.path }) { photo ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PhotoThumbnail(path = photo.path, size = 88.dp, onClick = { viewing = photo })
                            Text(photo.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            DtCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlanVsActual(state, viewModel, onOpenPhoto = { viewing = DayPhoto("Today's plan", it) })
                }
            }

            DtCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("How did the day go?", style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..5).forEach { value ->
                    FilterChip(
                        selected = state.rating == value,
                        onClick = { viewModel.setRating(value) },
                        label = { Text("$value") },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("1 = bad", style = MaterialTheme.typography.labelSmall)
                Text("5 = great", style = MaterialTheme.typography.labelSmall)
            }

            OutlinedTextField(
                value = state.wentWell,
                onValueChange = viewModel::setWentWell,
                label = { Text("What went well") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            OutlinedTextField(
                value = state.slipped,
                onValueChange = viewModel::setSlipped,
                label = { Text("What slipped") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            OutlinedTextField(
                value = state.notes,
                onValueChange = viewModel::setNotes,
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
            )
            }
            }

            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.rating == 0) Text("Pick a rating from 1 to 5 to save.", style = MaterialTheme.typography.bodySmall)
            PrimaryButton(
                text = if (state.saving) "Saving..." else if (state.editing) "Save changes" else "Save review",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    viewModel.save(onSaved = { celebration.play(onBack) })
                },
                enabled = state.canSave,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    ConfettiBurst(celebration)
    }

    viewing?.let { FullScreenPhoto(title = it.label, path = it.path, onClose = { viewing = null }) }
}


/**
 * Plan vs actual: the morning plan photo, then each task of the day with Done / Not done. A task can be typed here
 * when there are none (for example when reading photos is off). Everything is saved with the review.
 */
@Composable
private fun PlanVsActual(state: ReviewUiState, viewModel: ReviewViewModel, onOpenPhoto: (String) -> Unit) {
    Text("Plan vs actual", style = MaterialTheme.typography.titleMedium)
    state.planPhoto?.let { PhotoBanner(path = it, height = 200.dp, description = "Today's plan photo", onClick = { onOpenPhoto(it) }) }
    if (state.tasks.isEmpty()) {
        Text(
            "No tasks for this day. Type what you planned below, one task per line, then mark each one.",
            style = MaterialTheme.typography.bodySmall,
        )
    } else {
        Text(
            tasksDoneText(state.tasks.count { it.done }, state.tasks.size),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    state.tasks.forEach { task ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(task.text, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = task.done, onClick = { viewModel.setTaskDone(task.key, true) }, label = { Text("Done") })
                FilterChip(selected = !task.done, onClick = { viewModel.setTaskDone(task.key, false) }, label = { Text("Not done") })
                if (task.id == null) {
                    androidx.compose.material3.TextButton(onClick = { viewModel.removeNewTask(task.key) }) { Text("Remove") }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = state.newTask,
            onValueChange = viewModel::setNewTask,
            label = { Text("Add a task") },
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.OutlinedButton(onClick = viewModel::addTasks, enabled = state.newTask.isNotBlank()) { Text("Add") }
    }
}
