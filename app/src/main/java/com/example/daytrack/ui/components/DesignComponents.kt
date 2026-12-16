package com.example.daytrack.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.daytrack.R
import com.example.daytrack.ui.theme.Dt
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.ui.theme.LocalReduceMotion
import com.example.daytrack.ui.theme.StatusColors
import com.example.daytrack.ui.theme.StrongBody

/*
 * The DayTrack design system components (Phase 15). Surfaces, text and the primary colour come from the Material scheme
 * (which is the brand palette, or the wallpaper palette when "Use wallpaper colours" is on); statuses, diamonds, the
 * overdue card and the dark-mode border always come from DayTrackColors.
 */

/**
 * A card: [Dt.cardCorner] corners, a soft shadow in light mode and a 1dp border in dark mode. With [onClick] the whole
 * card is tappable.
 */
@Composable
fun DtCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val brand = DayTrackTheme.colors
    val shape = RoundedCornerShape(Dt.cardCorner)
    val lift = if (brand.isDark) Modifier else Modifier.shadow(
        elevation = 8.dp,
        shape = shape,
        ambientColor = brand.text.copy(alpha = 0.08f),
        spotColor = brand.text.copy(alpha = 0.14f),
    )
    val border = if (brand.isDark) BorderStroke(1.dp, brand.cardBorder) else null
    val inner: @Composable () -> Unit = { Column(modifier = Modifier.padding(contentPadding), content = content) }
    if (onClick == null) {
        Surface(modifier = modifier.then(lift), shape = shape, color = containerColor, contentColor = contentColor, border = border, content = inner)
    } else {
        Surface(onClick = onClick, modifier = modifier.then(lift), shape = shape, color = containerColor, contentColor = contentColor, border = border, content = inner)
    }
}

/** What a chip shows in front of its text. */
sealed interface ChipIcon {
    data class Vector(val image: ImageVector) : ChipIcon
    data class Res(val id: Int) : ChipIcon
}

/** The shared look of every chip: fully rounded, an icon, a word. */
@Composable
internal fun DtChip(text: String, colors: StatusColors, icon: ChipIcon?, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = colors.background, contentColor = colors.text, shape = CircleShape) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (icon) {
                is ChipIcon.Vector -> Icon(icon.image, contentDescription = null, modifier = Modifier.size(14.dp))
                is ChipIcon.Res -> Icon(painterResource(icon.id), contentDescription = null, modifier = Modifier.size(14.dp))
                null -> Unit
            }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** A chip with a free text, in one of the status colour pairs, for example "27 min late". */
@Composable
fun BadgeChip(text: String, colors: StatusColors, icon: ChipIcon? = null, modifier: Modifier = Modifier) =
    DtChip(text, colors, icon, modifier)

/** The streak, for example a flame and "12". */
@Composable
fun StreakChip(days: Int, modifier: Modifier = Modifier) {
    DtChip(
        text = days.toString(),
        colors = DayTrackTheme.colors.late,
        icon = ChipIcon.Res(R.drawable.ic_flame),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = if (days == 1) "Streak: 1 day" else "Streak: $days days"
        },
    )
}

/** The diamonds in hand, for example a diamond and "2". */
@Composable
fun DiamondChip(count: Int, modifier: Modifier = Modifier) {
    DtChip(
        text = count.toString(),
        colors = DayTrackTheme.colors.diamond,
        icon = ChipIcon.Res(R.drawable.ic_diamond),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = if (count == 1) "1 diamond" else "$count diamonds"
        },
    )
}

/**
 * A ring that fills clockwise from the top to [progress] (0 to 1) in [color], with [content] in the middle. The fill
 * animates to a new value, unless "Remove animations" is on.
 */
@Composable
fun ProgressRing(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    strokeWidth: Dp = 9.dp,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val target = progress.coerceIn(0f, 1f)
    val shown by animateFloatAsState(target, animationSpec = if (LocalReduceMotion.current) tween(0) else tween(600), label = "ring")
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(trackColor, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
            if (shown > 0f) {
                drawArc(color, -90f, 360f * shown, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

/** How a checkpoint stands. DONE on time, LATE done after its time, OVERDUE not done and past its time, NEXT coming up, LATER further away. */
enum class CheckpointState(val word: String) {
    DONE("On time"), LATE("Late"), OVERDUE("Overdue"), NEXT("Next"), LATER("Later"),
}

/**
 * One line of the day's checkpoints: a round marker, the name and its time, and a chip. [badge] replaces the default
 * word of the chip (for example "27 min late"). The marker has an icon or a sign as well as a colour.
 */
@Composable
fun CheckpointRow(
    title: String,
    subtitle: String,
    state: CheckpointState,
    modifier: Modifier = Modifier,
    badge: String = state.word,
    /** Makes the whole row tappable (for example to take the photo); [onClickLabel] says what a tap does. */
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    val spoken = "$title, $subtitle, " + if (badge == state.word) state.word else "${state.word}: $badge"
    val chip = when (state) {
        CheckpointState.DONE -> brand.done to ChipIcon.Vector(Icons.Default.Check)
        CheckpointState.LATE -> brand.late to ChipIcon.Res(R.drawable.ic_clock)
        CheckpointState.OVERDUE -> brand.missed to ChipIcon.Res(R.drawable.ic_clock)
        CheckpointState.NEXT -> StatusColors(scheme.onPrimaryContainer, scheme.primaryContainer) to ChipIcon.Res(R.drawable.ic_clock)
        CheckpointState.LATER -> StatusColors(scheme.onSurfaceVariant, scheme.surfaceVariant) to null
    }
    // With a big font the chip would squeeze the title into one word per line, so it moves under the text.
    val stacked = LocalDensity.current.fontScale > 1.15f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Dt.touchTarget)
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CheckpointMarker(state)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = StrongBody, maxLines = 2)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (stacked) DtChip(text = badge, colors = chip.first, icon = chip.second, modifier = Modifier.padding(top = 4.dp))
        }
        if (!stacked) DtChip(text = badge, colors = chip.first, icon = chip.second)
    }
}

@Composable
private fun CheckpointMarker(state: CheckpointState) {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    val size = 36.dp
    when (state) {
        CheckpointState.DONE, CheckpointState.LATE ->
            Box(Modifier.size(size).background(brand.done.text, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = null, tint = brand.done.background, modifier = Modifier.size(20.dp))
            }
        CheckpointState.OVERDUE ->
            Box(Modifier.size(size).background(brand.missed.background, CircleShape).border(2.dp, brand.missed.text, CircleShape), contentAlignment = Alignment.Center) {
                Text("!", style = MaterialTheme.typography.titleMedium, color = brand.missed.text)
            }
        CheckpointState.NEXT ->
            Box(Modifier.size(size).background(scheme.primaryContainer, CircleShape).border(2.dp, scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size(10.dp).background(scheme.primary, CircleShape))
            }
        CheckpointState.LATER -> Box(Modifier.size(size).border(2.dp, scheme.outline, CircleShape))
    }
}

/**
 * The card for the next checkpoint, with a big round camera button. In the overdue style it is coral with dark text
 * and a dark button; [label] is the small caps line above the title (for example "NEXT CHECK-IN" or "OVERDUE CHECK-IN").
 */
@Composable
fun NextActionCard(
    label: String,
    title: String,
    subtitle: String,
    overdue: Boolean,
    onCamera: () -> Unit,
    modifier: Modifier = Modifier,
    cameraDescription: String = "Take photo",
    /** The drawable on the round button: the camera, or for example a star for the review. */
    icon: Int = R.drawable.ic_tile_camera,
) {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    val container = if (overdue) brand.overdue.background else scheme.primaryContainer
    val content = if (overdue) brand.overdue.text else scheme.onPrimaryContainer
    val button = if (overdue) brand.overdue.text else scheme.primary
    val onButton = if (overdue) brand.overdue.background else scheme.onPrimary
    DtCard(modifier = modifier.fillMaxWidth(), containerColor = container, contentColor = content, contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, letterSpacing = androidx.compose.ui.unit.TextUnit(1f, androidx.compose.ui.unit.TextUnitType.Sp))
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Text(subtitle, style = StrongBody)
            }
            Surface(
                onClick = onCamera,
                shape = RoundedCornerShape(22.dp),
                color = button,
                contentColor = onButton,
                modifier = Modifier.size(72.dp).semantics { contentDescription = cameraDescription },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}



/** A quotation in italics on a tinted card, with its author. */
@Composable
fun QuoteCard(text: String, author: String?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    DtCard(modifier = modifier.fillMaxWidth(), containerColor = scheme.surface, contentPadding = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("\u201C$text\u201D", style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic), color = scheme.onSurface)
            if (!author.isNullOrBlank()) Text(author, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** One tab of [DtBottomBar]. */
data class BottomBarItem(val label: String, val icon: @Composable () -> Unit)

/** The bottom bar with four tabs: the selected one has a pill behind its icon and a primary label. */
@Composable
fun DtBottomBar(items: List<BottomBarItem>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val brand = DayTrackTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = scheme.surface,
        contentColor = scheme.onSurfaceVariant,
        shadowElevation = if (brand.isDark) 0.dp else 8.dp,
        border = if (brand.isDark) BorderStroke(1.dp, brand.cardBorder) else null,
    ) {
        Row(
            modifier = Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dt.touchTarget)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(min = 56.dp)
                            .heightIn(min = 32.dp)
                            .background(if (selected) scheme.primaryContainer else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.compose.material3.LocalContentColor provides if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        ) { item.icon() }
                    }
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The main button: primary colour, fully rounded, at least 56dp tall. [icon] goes in front of the text. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: Int? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            Box(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

/** A text-only button in the primary colour, at least 48dp tall. */
@Composable
fun SecondaryTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Dt.touchTarget),
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}
