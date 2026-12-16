package com.example.daytrack.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import com.example.daytrack.R
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.ui.theme.StatusColors
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.daytrack.data.DayCategory
import com.example.daytrack.data.Status

/** Background and text colour for a calendar day or a day chip, from the brand status pairs so they mean the same on every wallpaper. */
@Composable
fun categoryColors(category: DayCategory): Pair<Color, Color> {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    return when (category) {
        DayCategory.COMPLETE -> brand.done.background to brand.done.text
        DayCategory.PARTIAL -> brand.late.background to brand.late.text
        DayCategory.MISSED -> brand.missed.background to brand.missed.text
        DayCategory.SKIPPED -> scheme.surfaceVariant to scheme.onSurfaceVariant
        DayCategory.HOLIDAY -> scheme.primaryContainer to scheme.onPrimaryContainer
        DayCategory.FROZEN -> brand.diamond.background to brand.diamond.text
        DayCategory.OPEN -> Color.Transparent to scheme.onSurface
    }
}

/** The words for a [DayCategory], for example "Complete". */
fun DayCategory.label(): String = when (this) {
    DayCategory.COMPLETE -> "Complete"
    DayCategory.PARTIAL -> "Partly done"
    DayCategory.MISSED -> "Missed"
    DayCategory.SKIPPED -> "Skipped"
    DayCategory.HOLIDAY -> "Holiday"
    DayCategory.FROZEN -> "Saved with a diamond"
    DayCategory.OPEN -> "Open"
}

/** A small fully rounded label such as DONE or MISSED, with an icon and a word (colour is never the only signal). [label] overrides the status name. */
@Composable
fun StatusChip(status: Status, label: String = status.name) {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    val (colors, icon) = when (status) {
        Status.DONE -> brand.done to ChipIcon.Vector(Icons.Default.Check)
        Status.PENDING -> StatusColors(scheme.onSurfaceVariant, scheme.surfaceVariant) to ChipIcon.Res(R.drawable.ic_clock)
        Status.MISSED -> brand.missed to ChipIcon.Vector(Icons.Default.Close)
        Status.SKIPPED -> StatusColors(scheme.onSurfaceVariant, scheme.surfaceVariant) to ChipIcon.Vector(Icons.AutoMirrored.Filled.ArrowForward)
        Status.HOLIDAY -> brand.late to ChipIcon.Vector(Icons.Default.Star)
    }
    DtChip(text = label, colors = colors, icon = icon)
}

/** The colour of a timeline dot for a status. */
@Composable
fun statusDotColor(status: Status): Color = when (status) {
    Status.DONE -> MaterialTheme.colorScheme.primary
    Status.PENDING -> MaterialTheme.colorScheme.outline
    Status.MISSED -> MaterialTheme.colorScheme.error
    Status.SKIPPED -> MaterialTheme.colorScheme.tertiary
    Status.HOLIDAY -> MaterialTheme.colorScheme.tertiary
}
