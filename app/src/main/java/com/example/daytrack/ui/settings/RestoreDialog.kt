package com.example.daytrack.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** The "Replace all data?" question after a backup was picked: shows what is in it and asks for a final yes. */
@Composable
fun RestoreDialog(state: BackupUiState, viewModel: BackupViewModel) {
    state.pending?.let { pending ->
        val m = pending.manifest
        AlertDialog(
            onDismissRequest = viewModel::cancelRestore,
            title = { Text("Replace all data?") },
            text = {
                Text(
                    "This backup was made on " +
                        java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
                            .format(m.createdAt.atZone(java.time.ZoneId.systemDefault())) +
                        " and holds ${m.days} day(s) and ${m.photos} photo(s).\n\n" +
                        "Restoring REPLACES ALL current data (days, check-ins, reviews, photos and settings) and " +
                        "restarts the app. This cannot be undone.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::confirmRestore) { Text("Replace and restore") } },
            dismissButton = { TextButton(onClick = viewModel::cancelRestore) { Text("Cancel") } },
        )
    }
}
