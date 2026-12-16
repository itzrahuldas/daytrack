package com.example.daytrack.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.daytrack.R

/**
 * Plus Jakarta Sans (SIL Open Font License), one variable font file used at weights 500, 600, 700 and 800.
 * minSdk is 34, so variable-font settings are always supported.
 */
val PlusJakartaSans = FontFamily(
    listOf(500, 600, 700, 800).map { weight ->
        Font(
            resId = R.font.plus_jakarta_sans,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
        )
    },
)

private fun style(size: Int, weight: Int, line: Int, spacing: Double = 0.0) = TextStyle(
    fontFamily = PlusJakartaSans,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = spacing.sp,
)

/** Display 32/800, headline 26/800, title 18-20/800, body 15/500, strong body 15/700, labels 12-13/700. All in sp. */
val DayTrackTypography = Typography(
    displayLarge = style(32, 800, 40),
    displayMedium = style(32, 800, 40),
    displaySmall = style(32, 800, 40),
    headlineLarge = style(26, 800, 34),
    headlineMedium = style(26, 800, 34),
    headlineSmall = style(26, 800, 34),
    titleLarge = style(20, 800, 28),
    titleMedium = style(18, 800, 26),
    titleSmall = style(15, 700, 22),
    bodyLarge = style(15, 500, 22),
    bodyMedium = style(15, 500, 22),
    bodySmall = style(13, 500, 19),
    labelLarge = style(14, 700, 20),
    labelMedium = style(13, 700, 18),
    labelSmall = style(12, 700, 16),
)

/** The "strong body" style, 15/700, for emphasised lines inside a card. */
val StrongBody: TextStyle = style(15, 700, 22)
