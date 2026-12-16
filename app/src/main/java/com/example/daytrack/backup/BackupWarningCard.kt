package com.example.daytrack.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.daytrack.DayTrackApp
import java.time.Instant

/** Warning for Today: shown when the last backup is older than 14 days (or there never was one for 14 days). */
@Composable
fun BackupWarningCard(onOpenSettings: () -> Unit) {
    val container = (LocalContext.current.applicationContext as DayTrackApp).container
    val settings by container.settingsStore.settings.collectAsState(initial = null)
    val s = settings ?: return
    if (!isBackupOverdue(Instant.now(container.clock), s.lastBackupAt, s.backupTrackingStart)) return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Warning, contentDescription = "Warning")
                Text("Time for a backup", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "Your last backup is more than $BACKUP_WARNING_DAYS days old. If this phone is lost, the diary goes with it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = onOpenSettings) { Text("Open Settings > Backup") }
        }
    }
}
