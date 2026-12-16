package com.example.daytrack.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.semantics.heading
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.theme.Dt
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.daytrack.R
import com.example.daytrack.data.DayCategory
import com.example.daytrack.data.monthGrid
import com.example.daytrack.data.weekdayOrder
import com.example.daytrack.ui.AppViewModelProvider
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.categoryColors
import com.example.daytrack.ui.components.label
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * A month calendar. Each recorded day is coloured: complete, partly done, missed or skipped.
 * Tapping a recorded day opens its detail ([onOpenDay] gets an ISO date such as 2026-12-15).
 */
@Composable
fun HistoryScreen(
    onOpenDay: (String) -> Unit,
    viewModel: HistoryViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val canGoForward by viewModel.canGoForward.collectAsStateWithLifecycle()

    run {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dt.screenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
        ) {
            Text("History", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            DtCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = viewModel::previousMonth) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text(
                    month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = viewModel::nextMonth, enabled = canGoForward) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                weekdayOrder().forEach { day ->
                    Text(
                        day.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            monthGrid(month).chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { date ->
                        Box(modifier = Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                            if (date != null) {
                                DayCell(
                                    date = date,
                                    category = categories[date],
                                    isToday = date == viewModel.today,
                                    onClick = { onOpenDay(date.toString()) },
                                )
                            }
                        }
                    }
                }
            }

            if (categories.isEmpty()) {
                Text(
                    "No days were recorded in this month.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            }
            }
            DtCard(modifier = Modifier.fillMaxWidth()) { Legend() }
        }
    }
}

/** One calendar day: a coloured circle with the day number. Only recorded days can be tapped. */
@Composable
private fun DayCell(date: LocalDate, category: DayCategory?, isToday: Boolean, onClick: () -> Unit) {
    val (container, content) = categoryColors(category ?: DayCategory.OPEN)
    val spoken = buildString {
        append(date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())))
        append(", ")
        append(category?.label() ?: "no record")
        if (isToday) append(", today")
    }
    Box(
        modifier = Modifier
            .padding(3.dp)
            .aspectRatio(1f)
            .clip(CircleShape)
            .background(if (category == null) androidx.compose.ui.graphics.Color.Transparent else container)
            .then(
                if (isToday) Modifier.border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), CircleShape) else Modifier,
            )
            .then(if (category != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${date.dayOfMonth}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (category == null) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else content,
        )
        if (category == DayCategory.FROZEN) {
            Icon(
                painter = painterResource(R.drawable.ic_diamond),
                contentDescription = null,
                tint = content,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 3.dp, bottom = 3.dp).size(11.dp),
            )
        }
    }
}

@Composable
private fun Legend() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Key", style = MaterialTheme.typography.titleSmall)
        listOf(
            DayCategory.COMPLETE to "Complete: plan, every check-in and the review",
            DayCategory.PARTIAL to "Partly done: something was done",
            DayCategory.MISSED to "Missed: nothing was done",
            DayCategory.SKIPPED to "Skipped: Skip today was on",
            DayCategory.HOLIDAY to "Holiday: nothing was asked",
            DayCategory.FROZEN to "Saved with a diamond: the streak went on",
        ).forEach { (category, text) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(categoryColors(category).first), contentAlignment = Alignment.Center) {
                    if (category == DayCategory.FROZEN) {
                        Icon(
                            painter = painterResource(R.drawable.ic_diamond),
                            contentDescription = null,
                            tint = categoryColors(category).second,
                            modifier = Modifier.size(9.dp),
                        )
                    }
                }
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
