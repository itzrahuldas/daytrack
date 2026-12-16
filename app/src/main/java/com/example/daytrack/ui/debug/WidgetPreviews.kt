package com.example.daytrack.ui.debug

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayState
import com.example.daytrack.data.Holiday
import com.example.daytrack.data.Review
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.widget.WidgetContent
import com.example.daytrack.widget.WidgetModel
import com.example.daytrack.widget.buildWidgetModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** One example of the widget, with the time it pretends it is. */
private class WidgetExample(val name: String, val model: WidgetModel)

private fun examples(): List<WidgetExample> {
    val date = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val settings = Settings()
    fun at(h: Int, m: Int) = ZonedDateTime.of(date, LocalTime.of(h, m), zone)
    fun slots(vararg statuses: Status) = settings.schedule.slots.zip(statuses.toList()).mapIndexed { i, (slot, status) ->
        CheckIn(id = i + 1L, date = date, slotTime = slot.time, label = slot.label, status = status)
    }
    fun day(plan: Status, checks: List<CheckIn>, review: Review? = null) = DayState(Day(date, planStatus = plan), checks, review)
    val rated = Review(date, 4, "", "", "", Instant.EPOCH)
    fun model(now: ZonedDateTime, state: DayState, s: Settings = settings) = buildWidgetModel(now, state, s, streak = 12, diamonds = 2)

    val holidaySettings = Settings(holiday = Holiday(date.minusDays(1), date.plusDays(5)))
    val holidayDay = DayState(
        Day(date, planStatus = Status.HOLIDAY),
        settings.schedule.slots.mapIndexed { i, s -> CheckIn(id = i + 1L, date = date, slotTime = s.time, label = s.label, status = Status.HOLIDAY) },
        null,
    )
    return listOf(
        WidgetExample("Next check-in", model(at(10, 0), day(Status.DONE, slots(Status.PENDING, Status.PENDING, Status.PENDING)))),
        WidgetExample("Overdue 12 min", model(at(12, 42), day(Status.DONE, slots(Status.PENDING, Status.PENDING, Status.PENDING)))),
        WidgetExample("Overdue 46 min", model(at(15, 46), day(Status.DONE, slots(Status.DONE, Status.PENDING, Status.PENDING)))),
        WidgetExample("Review time", model(at(22, 30), day(Status.DONE, slots(Status.DONE, Status.DONE, Status.DONE)))),
        WidgetExample("Day done", model(at(22, 40), day(Status.DONE, slots(Status.DONE, Status.DONE, Status.DONE), rated))),
        WidgetExample("Holiday", buildWidgetModel(at(13, 0), holidayDay, holidaySettings, streak = 12, diamonds = 2)),
    )
}

/** The real home-screen widget (Glance output turned into views) for six example moments, in the 4x2 and the 2x2 size. */
@Composable
fun WidgetPreviewSection(dark: Boolean) {
    val items = remember { examples() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { example ->
            Text(example.name, style = MaterialTheme.typography.labelMedium)
            GlanceWidgetPreview(example.model, DpSize(320.dp, 130.dp), dark)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlanceWidgetPreview(example.model, DpSize(110.dp, 110.dp), dark)
            }
        }
    }
}

/** Renders [model] with the widget's own composable at [size], using the light or the dark resources. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
private fun GlanceWidgetPreview(model: WidgetModel, size: DpSize, dark: Boolean) {
    val base = LocalContext.current
    var view by remember { mutableStateOf<View?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model, size, dark) {
        try {
            val context = themed(base, dark)
            val result = GlanceRemoteViews().compose(context, size) { WidgetContent(context, LocalDate.now(), model) }
            view = result.remoteViews.apply(context, FrameLayout(context))
            failure = null
        } catch (e: Exception) {
            failure = e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }
    failure?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    AndroidView(
        modifier = Modifier.size(size.width, size.height),
        factory = { FrameLayout(it) },
        update = { frame ->
            frame.removeAllViews()
            view?.let { frame.addView(it) }
        },
    )
}

/** A context whose resources answer "night" or "day", so the widget's day/night colours and drawables pick the right set. */
private fun themed(base: Context, dark: Boolean): Context {
    val config = Configuration(base.resources.configuration)
    val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
    return base.createConfigurationContext(config)
}
