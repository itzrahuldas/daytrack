package com.example.daytrack.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.theme.Dt

/** The licences of what DayTrack ships: the Plus Jakarta Sans font (full SIL Open Font License text) and the code libraries. */
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val fontLicence = remember {
        runCatching { context.assets.open("OFL-PlusJakartaSans.txt").bufferedReader().use { it.readText() } }
            .getOrDefault("The licence text could not be read.")
    }
    Scaffold(topBar = { DayTrackTopBar(title = "Licences", onBack = onBack) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(Dt.screenPadding),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Dt.cardGap),
        ) {
            DtCard(modifier = Modifier.fillMaxWidth()) {
                Text("Plus Jakarta Sans", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The font of the app. Licensed under the SIL Open Font License, Version 1.1 (full text below).",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            DtCard(modifier = Modifier.fillMaxWidth()) {
                Text("Code libraries", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Kotlin, AndroidX (Compose, Room, WorkManager, CameraX, Glance, DataStore, Navigation, Biometric) and Google ML Kit " +
                        "text recognition are used under the Apache License 2.0.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            DtCard(modifier = Modifier.fillMaxWidth()) {
                Text("SIL Open Font License 1.1", style = MaterialTheme.typography.titleMedium)
                Text(fontLicence, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
