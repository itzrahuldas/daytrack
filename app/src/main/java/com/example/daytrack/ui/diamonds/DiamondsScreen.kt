package com.example.daytrack.ui.diamonds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.daytrack.DayTrackApp
import com.example.daytrack.R
import com.example.daytrack.data.DAYS_PER_DIAMOND
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.DiamondEntry
import com.example.daytrack.data.DiamondReason
import com.example.daytrack.data.MAX_USES_PER_MONTH
import com.example.daytrack.data.StreakInfo
import com.example.daytrack.data.daysToNextDiamond
import com.example.daytrack.data.diamondBalance
import com.example.daytrack.data.diamondsText
import com.example.daytrack.data.usesLeftInMonth
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.util.today
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The diamond ledger (newest first) and the streak, live. */
class DiamondsViewModel(private val repository: DayRepository, private val clock: Clock) : ViewModel() {
    val today: LocalDate get() = clock.today()

    val ledger: StateFlow<List<DiamondEntry>> = repository.observeLedger()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val streak: StateFlow<StreakInfo> = repository.observeLedger()
        .mapLatest { repository.streakInfo(today) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StreakInfo(0, 0))
}

/** Lists when each diamond was earned and used, with the balance, the way to the next one and the monthly limit. */
@Composable
fun DiamondsScreen(onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as DayTrackApp).container
    val viewModel: DiamondsViewModel = viewModel(
        factory = viewModelFactory { initializer { DiamondsViewModel(container.repository, container.clock) } },
    )
    val ledger by viewModel.ledger.collectAsStateWithLifecycle()
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val today = viewModel.today
    val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())

    Scaffold(topBar = { DayTrackTopBar(title = "Diamonds", onBack = onBack) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(painterResource(R.drawable.ic_diamond), contentDescription = null, modifier = Modifier.size(28.dp))
                        Text(diamondsText(diamondBalance(ledger)), style = MaterialTheme.typography.headlineMedium)
                    }
                    Text("Streak: ${streak.text}", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Next diamond: ${daysToNextDiamond(streak.streak)} more complete days in a row.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Uses left this month: ${usesLeftInMonth(ledger, today)} of $MAX_USES_PER_MONTH.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Text(
                "Every $DAYS_PER_DIAMOND complete days in a row earn a diamond. When a day is not complete, a diamond is used " +
                    "by itself and the streak goes on without counting that day. At most $MAX_USES_PER_MONTH diamonds are used " +
                    "per month. Skipped, holiday and saved days do not count towards the $DAYS_PER_DIAMOND.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("History", style = MaterialTheme.typography.titleMedium)
            if (ledger.isEmpty()) {
                Text("No diamonds yet.", style = MaterialTheme.typography.bodyMedium)
            }
            ledger.forEach { entry ->
                val earned = entry.reason == DiamondReason.EARNED
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_diamond), contentDescription = null, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                if (earned) "Earned, +1" else "Used, -1",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                entry.date.format(dateFormat) +
                                    if (earned) ": $DAYS_PER_DIAMOND complete days in a row" else ": saved the streak",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}
