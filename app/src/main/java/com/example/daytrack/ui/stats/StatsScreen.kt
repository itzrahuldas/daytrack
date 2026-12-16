package com.example.daytrack.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.theme.Dt
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.daytrack.DayTrackApp
import com.example.daytrack.data.DayRepository
import com.example.daytrack.stats.PeriodStats
import com.example.daytrack.stats.StatsPeriod
import com.example.daytrack.stats.insightLine
import com.example.daytrack.stats.percentText
import com.example.daytrack.stats.ratingText
import com.example.daytrack.ui.components.DayTrackTopBar
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Stats screen: the chosen period and its numbers, read from the finished days. */
class StatsViewModel(private val repository: DayRepository, private val clock: Clock) : ViewModel() {
    val period = MutableStateFlow(StatsPeriod.WEEK)

    @OptIn(ExperimentalCoroutinesApi::class)
    val stats: StateFlow<PeriodStats?> = period
        .flatMapLatest { p -> flow { emit(repository.stats(p, LocalDate.now(clock))) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(value: StatsPeriod) { period.value = value }
}

private val SPAN_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    DtCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

/**
 * Stats with Week and Month tabs: the insight line, completion per checkpoint, the rating and its trend, best and worst
 * weekdays, plan task completion, streaks and diamonds, and the holiday, skipped and no-record days counted apart.
 */
@Composable
fun StatsScreen() {
    val container = (LocalContext.current.applicationContext as com.example.daytrack.DayTrackApp).container
    val viewModel: StatsViewModel = viewModel(
        factory = viewModelFactory { initializer { StatsViewModel(container.repository, container.clock) } },
    )
    val period by viewModel.period.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()

    run {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dt.screenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
        ) {
            Text("Stats", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            TabRow(selectedTabIndex = period.ordinal) {
                StatsPeriod.entries.forEach { p ->
                    Tab(selected = p == period, onClick = { viewModel.select(p) }, text = { Text(p.label) })
                }
            }
            val s = stats
            if (s == null || s.period != period) {
                Text("Loading...", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            StatsBody(s)
        }
    }
}

@Composable
private fun StatsBody(s: PeriodStats) {
    DtCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(insightLine(s), style = MaterialTheme.typography.titleMedium)
    }

    SectionCard("Days, ${s.span.start.format(SPAN_FORMAT)} to ${s.span.end.format(SPAN_FORMAT)}") {
        Text(
            "${s.activeDays} ordinary days, ${s.completeDays} complete (${percentText(if (s.activeDays == 0) null else s.completeDays.toDouble() / s.activeDays)}).",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Not counted as misses: ${s.holidayDays} holiday, ${s.skippedDays} skipped, ${s.noRecordDays} with no record.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SectionCard("Checkpoints done") {
        if (s.checkpoints.isEmpty()) {
            Text("Nothing recorded in this period.", style = MaterialTheme.typography.bodyMedium)
        } else {
            HorizontalBars(
                s.checkpoints.map { c ->
                    val most = c == s.mostMissed
                    BarRow(
                        label = c.name,
                        fraction = c.rate,
                        valueText = "${percentText(c.rate)}  (${c.done} of ${c.asked})" + if (most) "  most missed" else "",
                        highlight = most,
                    )
                },
            )
            Text(
                "A skipped check-in is not a miss and is left out.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionCard("Review rating") {
        Text(
            if (s.averageRating == null) "No reviews in this period."
            else "Average ${ratingText(s.averageRating)} from ${s.ratingCount} review${if (s.ratingCount == 1) "" else "s"}.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (s.averageRating != null) {
            RatingTrendChart(s.period, s.ratingTrend)
            Text(
                if (s.period == StatsPeriod.WEEK) "One point per day." else "One point per 7 days, ending on the date shown.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionCard("Weekdays (complete days)") {
        WeekdayBars(s.weekdays, s.bestWeekday, s.worstWeekday)
        Text(weekdaySummary(s), style = MaterialTheme.typography.bodyMedium)
    }

    SectionCard("Plan tasks") {
        Text(
            if (s.tasksTotal == 0) "No plan tasks recorded in this period."
            else "${s.tasksDone} of ${s.tasksTotal} tasks done (${percentText(s.taskRate)}).",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (s.ratingPlanDone != null && s.ratingPlanNotDone != null) {
            Text(
                "Average rating when the whole plan was done: ${ratingText(s.ratingPlanDone)} (${s.daysPlanDone} days). " +
                    "When it was not: ${ratingText(s.ratingPlanNotDone)} (${s.daysPlanNotDone} days).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionCard("Streak and diamonds") {
        Text("Current streak: ${s.currentStreak} days. Longest streak: ${s.longestStreak} days.", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Diamonds in this period: ${s.diamondsEarned} earned, ${s.diamondsUsed} used. In hand now: ${s.diamondBalance}.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
