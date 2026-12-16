package com.example.daytrack.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** A status shown as text on a background: "done" is [text] on [background]. */
@Immutable
data class StatusColors(val text: Color, val background: Color)

/**
 * The DayTrack brand colours (Phase 15), provided through [LocalDayTrackColors] next to the Material colour scheme.
 * No screen hard-codes a hex value: it reads these (or the Material scheme made from them).
 */
@Immutable
data class DayTrackColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val text: Color,
    val textSecondary: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val outline: Color,
    val divider: Color,
    /** The 1dp border of a card in dark mode (light cards use a soft shadow instead). */
    val cardBorder: Color,
    val done: StatusColors,
    val late: StatusColors,
    val missed: StatusColors,
    /** The overdue card: dark text on coral, in both themes. */
    val overdue: StatusColors,
    val diamond: StatusColors,
)

/** The light palette. [surfaceVariant] is not in the brief for light; it is a pale tint between the divider and the background. */
val LightDayTrackColors = DayTrackColors(
    isDark = false,
    background = Color(0xFFF6F5FB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEFEDF8),
    text = Color(0xFF17152B),
    textSecondary = Color(0xFF5E5A78),
    primary = Color(0xFF5B3DF5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFECE8FF),
    onPrimaryContainer = Color(0xFF3F2BB8),
    outline = Color(0xFFD8D5E5),
    divider = Color(0xFFECEAF3),
    cardBorder = Color(0xFFECEAF3),
    done = StatusColors(Color(0xFF0B6B3F), Color(0xFFDDF5E8)),
    late = StatusColors(Color(0xFF9A4A00), Color(0xFFFFF1DC)),
    missed = StatusColors(Color(0xFFB42318), Color(0xFFFDE7E7)),
    overdue = StatusColors(Color(0xFF2A0E12), Color(0xFFFF6B6B)),
    diamond = StatusColors(Color(0xFF1D4ED8), Color(0xFFE6F0FF)),
)

val DarkDayTrackColors = DayTrackColors(
    isDark = true,
    background = Color(0xFF0F0E1A),
    surface = Color(0xFF1C1A2E),
    surfaceVariant = Color(0xFF26233D),
    text = Color(0xFFF2F0FF),
    textSecondary = Color(0xFFB4AFD6),
    primary = Color(0xFFA99BFF),
    onPrimary = Color(0xFF17152B),
    primaryContainer = Color(0xFF2D2754),
    onPrimaryContainer = Color(0xFFD6CEFF),
    outline = Color(0xFF3B3757),
    divider = Color(0xFF2A2742),
    cardBorder = Color(0xFF2A2742),
    done = StatusColors(Color(0xFF6EE7A8), Color(0xFF143326)),
    late = StatusColors(Color(0xFFFFC069), Color(0xFF3A2C14)),
    missed = StatusColors(Color(0xFFFF9A9A), Color(0xFF3A1D24)),
    overdue = StatusColors(Color(0xFF2A0E12), Color(0xFFFF6B6B)),
    diamond = StatusColors(Color(0xFF8DB8FF), Color(0xFF172A4D)),
)
