package com.example.daytrack.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.daytrack.stats.PeriodStats
import com.example.daytrack.stats.StatsPeriod
import com.example.daytrack.stats.WeekdayStat
import com.example.daytrack.stats.percentText
import com.example.daytrack.stats.RatingPoint
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/** One row of [HorizontalBars]. [fraction] is 0..1, or null when there is nothing to show (an empty bar). */
data class BarRow(val label: String, val fraction: Double?, val valueText: String, val highlight: Boolean = false)

/**
 * Horizontal bars drawn on a Canvas: the name and the value above, the bar under them. A highlighted bar uses the
 * error colour (the most-missed checkpoint) and its value text says so too, so colour is never the only signal.
 */
@Composable
fun HorizontalBars(rows: List<BarRow>) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    val warn = MaterialTheme.colorScheme.error
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(row.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(row.valueText, style = MaterialTheme.typography.bodyMedium)
                }
                Canvas(modifier = Modifier.fillMaxWidth().height(12.dp)) {
                    val radius = CornerRadius(size.height / 2f)
                    drawRoundRect(track, size = size, cornerRadius = radius)
                    val f = (row.fraction ?: 0.0).coerceIn(0.0, 1.0).toFloat()
                    if (f > 0f) {
                        drawRoundRect(
                            if (row.highlight) warn else fill,
                            size = Size(maxOf(size.height, size.width * f), size.height),
                            cornerRadius = radius,
                        )
                    }
                }
            }
        }
    }
}

private val DAY_LABEL: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

private fun pointLabel(period: StatsPeriod, point: RatingPoint): String =
    if (period == StatsPeriod.WEEK) point.to.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.getDefault())
    else point.to.format(DAY_LABEL)

/**
 * The rating trend as a line on a Canvas: ratings 1 to 5 up the side, one point per day (Week) or per 7 days (Month).
 * A point with no review leaves a gap in the line.
 */
@Composable
fun RatingTrendChart(period: StatsPeriod, points: List<RatingPoint>) {
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.primary
    val labelStyle = TextStyle(color = labelColor, fontSize = 11.sp)
    Canvas(modifier = Modifier.fillMaxWidth().height(170.dp)) {
        val left = 22.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - 24.dp.toPx()
        val right = size.width - 8.dp.toPx()
        fun y(rating: Double) = (bottom - (rating - 1.0) / 4.0 * (bottom - top)).toFloat()
        for (r in 1..5) {
            drawLine(grid, Offset(left, y(r.toDouble())), Offset(right, y(r.toDouble())), strokeWidth = 1.dp.toPx())
            val t = measurer.measure(r.toString(), labelStyle)
            drawText(t, topLeft = Offset(left - 6.dp.toPx() - t.size.width, y(r.toDouble()) - t.size.height / 2f))
        }
        if (points.isEmpty()) return@Canvas
        val step = if (points.size > 1) (right - left - 24.dp.toPx()) / (points.size - 1) else 0f
        val x0 = left + 12.dp.toPx()
        fun x(i: Int) = x0 + step * i
        val path = Path()
        var open = false
        points.forEachIndexed { i, p ->
            val avg = p.average
            if (avg == null) {
                open = false
            } else {
                if (!open) path.moveTo(x(i), y(avg)) else path.lineTo(x(i), y(avg))
                open = true
            }
        }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
        points.forEachIndexed { i, p ->
            p.average?.let { drawCircle(line, radius = 4.dp.toPx(), center = Offset(x(i), y(it))) }
        }
        // Labels under the line: every point when there are few, else about every other one.
        val every = if (points.size <= 7) 1 else 2
        points.forEachIndexed { i, p ->
            if (i % every == 0 || i == points.lastIndex) {
                val t = measurer.measure(pointLabel(period, p), labelStyle)
                val tx = (x(i) - t.size.width / 2f).coerceIn(0f, size.width - t.size.width)
                drawText(t, topLeft = Offset(tx, bottom + 6.dp.toPx()))
            }
        }
    }
}

/**
 * Seven bars, Monday to Sunday, each the share of complete days on that weekday. The best bar is green-ish (tertiary),
 * the worst the error colour; the percent is written above every bar, so colour is never the only signal.
 */
@Composable
fun WeekdayBars(weekdays: List<WeekdayStat>, best: WeekdayStat?, worst: WeekdayStat?) {
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.surfaceVariant
    val normal = MaterialTheme.colorScheme.primary
    val good = MaterialTheme.colorScheme.tertiary
    val bad = MaterialTheme.colorScheme.error
    val labelStyle = TextStyle(color = labelColor, fontSize = 11.sp)
    Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
        val bottom = size.height - 20.dp.toPx()
        val top = 18.dp.toPx()
        val slot = size.width / 7f
        val barWidth = slot * 0.55f
        weekdays.forEachIndexed { i, w ->
            val cx = slot * i + slot / 2f
            val left = cx - barWidth / 2f
            drawRoundRect(track, topLeft = Offset(left, top), size = Size(barWidth, bottom - top), cornerRadius = CornerRadius(4.dp.toPx()))
            val rate = w.rate
            if (rate != null && rate > 0.0) {
                val h = maxOf(4.dp.toPx(), (bottom - top) * rate.toFloat())
                val color: Color = when {
                    best != null && w.weekday == best.weekday -> good
                    worst != null && w.weekday == worst.weekday -> bad
                    else -> normal
                }
                drawRoundRect(color, topLeft = Offset(left, bottom - h), size = Size(barWidth, h), cornerRadius = CornerRadius(4.dp.toPx()))
            }
            val value = measurer.measure(if (rate == null) "-" else percentText(rate), labelStyle)
            drawText(value, topLeft = Offset(cx - value.size.width / 2f, 0f))
            val name = measurer.measure(w.weekday.getDisplayName(DateTextStyle.SHORT, Locale.getDefault()), labelStyle)
            drawText(name, topLeft = Offset(cx - name.size.width / 2f, bottom + 4.dp.toPx()))
        }
    }
}

/** A sentence under the weekday chart naming the best and worst day. */
fun weekdaySummary(stats: PeriodStats): String {
    val best = stats.bestWeekday
    val worst = stats.worstWeekday
    if (best == null || worst == null) return "Not enough difference between weekdays yet."
    fun name(w: WeekdayStat) = w.weekday.getDisplayName(DateTextStyle.FULL, Locale.getDefault())
    return "Best: ${name(best)} (${best.complete} of ${best.days} complete). Worst: ${name(worst)} (${worst.complete} of ${worst.days})."
}
