package com.example.daytrack.ui.theme

import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.daytrack.DayTrackApp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The brand colours of the current theme. Read them with [DayTrackTheme.colors]. */
val LocalDayTrackColors = compositionLocalOf { LightDayTrackColors }

/** True when "Remove animations" is on in the phone's settings: Buddy and every animation stay still. */
val LocalReduceMotion = compositionLocalOf { false }

/** Spacing and sizes of the design system. */
object Dt {
    /** Padding at the left and right of every screen. */
    val screenPadding: Dp = 20.dp

    /** Space between cards. */
    val cardGap: Dp = 12.dp

    /** Corner of a card (24 to 28dp). */
    val cardCorner: Dp = 26.dp

    /** The smallest size of anything that can be tapped. */
    val touchTarget: Dp = 48.dp
}

object DayTrackTheme {
    /** The brand colours: status pairs, card border, diamonds and the rest that Material has no slot for. */
    val colors: DayTrackColors
        @Composable @ReadOnlyComposable get() = LocalDayTrackColors.current
}

private val DayTrackShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(50),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun DayTrackColors.toMaterial(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = textSecondary,
        onSecondary = surface,
        secondaryContainer = surfaceVariant,
        onSecondaryContainer = text,
        tertiary = done.text,
        onTertiary = done.background,
        tertiaryContainer = done.background,
        onTertiaryContainer = done.text,
        background = background,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = textSecondary,
        surfaceTint = primary,
        outline = outline,
        outlineVariant = divider,
        error = missed.text,
        onError = missed.background,
        errorContainer = missed.background,
        onErrorContainer = missed.text,
        // Material's Card and friends read these container slots: keep them on the brand surfaces.
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = surface,
        surfaceBright = surface,
        surfaceDim = background,
    )
}

/**
 * The DayTrack theme: brand colours (light or dark, following the system), Plus Jakarta Sans and rounded shapes.
 * With the Settings switch "Use wallpaper colours" on, the Material colour scheme comes from the wallpaper instead; the
 * [DayTrackColors] status pairs stay the brand ones, so "done" is green and "missed" red on every wallpaper.
 */
@Composable
fun DayTrackTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** Forces wallpaper colours on or off (the Design gallery shows the brand colours); null follows the Settings switch. */
    dynamicColor: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? DayTrackApp
    val dynamicFlow = remember(app) { app?.container?.settingsStore?.settings?.map { it.dynamicColor }?.distinctUntilChanged() }
    val dynamicSetting by (dynamicFlow?.collectAsState(initial = false) ?: remember { androidx.compose.runtime.mutableStateOf(false) })
    val dynamic = dynamicColor ?: dynamicSetting
    val brand = if (darkTheme) DarkDayTrackColors else LightDayTrackColors
    val scheme = when {
        dynamic && darkTheme -> dynamicDarkColorScheme(context)
        dynamic -> dynamicLightColorScheme(context)
        else -> brand.toMaterial()
    }
    val reduceMotion = remember(context) {
        AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(LocalDayTrackColors provides brand, LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = scheme, typography = DayTrackTypography, shapes = DayTrackShapes, content = content)
    }
}
