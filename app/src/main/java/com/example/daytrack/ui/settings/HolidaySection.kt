package com.example.daytrack.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.daytrack.data.Settings
import com.example.daytrack.data.holidayHeadline
import com.example.daytrack.tile.CheckInTileService
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

/** Settings > Holiday: a date range and a note. Holiday days have no reminders and do not touch the streak. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HolidaySection(settings: Settings, viewModel: SettingsViewModel) {
    val holiday = settings.holiday
    val today = LocalDate.now()
    var choosing by remember { mutableStateOf(false) }
    var note by remember(holiday?.note) { mutableStateOf(holiday?.note.orEmpty()) }
    val active = holiday != null && today in holiday
    val upcoming = holiday != null && holiday.start.isAfter(today)
    val ended = holiday != null && holiday.end.isBefore(today)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Holiday", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            "No alarms, no notifications and no focus lock on holiday days, nothing counts as missed, and your streak " +
                "is neither raised nor broken.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            when {
                holiday == null -> "No holiday set."
                active -> holidayHeadline(holiday.end) + " (started ${holiday.start.format(SHORT_DATE)})."
                upcoming -> "Holiday from ${holiday.start.format(SHORT_DATE)} to ${holiday.end.format(SHORT_DATE)}."
                else -> "Last holiday: ${holiday!!.start.format(SHORT_DATE)} to ${holiday.end.format(SHORT_DATE)} (over)."
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedTextField(
            value = note,
            onValueChange = { note = it.take(80) },
            label = { Text("Note (optional), for example: Goa trip") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { choosing = true }) { Text(if (holiday == null || ended) "Choose dates" else "Change dates") }
            if (holiday != null && !ended && note.trim() != holiday.note) {
                OutlinedButton(onClick = { viewModel.setHolidayNote(note) }) { Text("Save note") }
            }
        }
        if (active) {
            OutlinedButton(onClick = viewModel::endHolidayNow) { Text("End holiday now") }
        } else if (upcoming) {
            OutlinedButton(onClick = viewModel::removeHoliday) { Text("Cancel holiday") }
        }
    }

    if (choosing) {
        val todayMillis = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = holiday?.takeIf { !ended }?.start?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
            initialSelectedEndDateMillis = holiday?.takeIf { !ended }?.end?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
            selectableDates = object : SelectableDates {
                // Past days are never changed, so a holiday cannot start before today.
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayMillis
            },
        )
        val start = state.selectedStartDateMillis
        val end = state.selectedEndDateMillis ?: start
        DatePickerDialog(
            onDismissRequest = { choosing = false },
            confirmButton = {
                TextButton(
                    enabled = start != null,
                    onClick = {
                        val first = java.time.Instant.ofEpochMilli(start!!).atZone(ZoneOffset.UTC).toLocalDate()
                        val last = java.time.Instant.ofEpochMilli(end!!).atZone(ZoneOffset.UTC).toLocalDate()
                        viewModel.setHoliday(first, last, note)
                        choosing = false
                    },
                ) { Text("Save holiday") }
            },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        ) {
            DateRangePicker(
                state = state,
                modifier = Modifier.height(500.dp).padding(top = 8.dp),
                title = { Text("Pick the first and the last day", modifier = Modifier.padding(16.dp)) },
            )
        }
    }
}

/** Settings > Quick Settings tile: asks Android to add the "Check in now" tile. */
@Composable
fun TileSection() {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Quick Settings tile", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            "A tile in the swipe-down panel that opens the camera for the check-in that is due now, or the next one.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = { CheckInTileService.requestAdd(context) { message = it } }) { Text("Add tile") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
