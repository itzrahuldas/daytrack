package com.example.daytrack.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** WCAG contrast of the text and background pairs from the design brief: normal text needs at least 4.5 to 1. */
class ContrastTest {
    private fun channel(v: Float): Double = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    private fun luminance(c: Color) = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    private fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun pairs(c: DayTrackColors): List<Triple<String, Color, Color>> = listOf(
        Triple("text on background", c.text, c.background),
        Triple("text on surface", c.text, c.surface),
        Triple("secondary text on background", c.textSecondary, c.background),
        Triple("secondary text on surface", c.textSecondary, c.surface),
        Triple("text on surface variant", c.text, c.surfaceVariant),
        Triple("on primary on primary", c.onPrimary, c.primary),
        Triple("primary text on surface", c.primary, c.surface),
        Triple("on primary container", c.onPrimaryContainer, c.primaryContainer),
        Triple("done", c.done.text, c.done.background),
        Triple("late", c.late.text, c.late.background),
        Triple("missed", c.missed.text, c.missed.background),
        Triple("overdue card", c.overdue.text, c.overdue.background),
        Triple("diamond", c.diamond.text, c.diamond.background),
    )

    private fun check(name: String, c: DayTrackColors) {
        val failures = pairs(c).filter { ratio(it.second, it.third) < 4.5 }
            .map { "${it.first}: %.2f".format(ratio(it.second, it.third)) }
        assertTrue("$name pairs below 4.5:1: $failures", failures.isEmpty())
    }

    @Test fun lightPairsReadWell() = check("light", LightDayTrackColors)

    @Test fun darkPairsReadWell() = check("dark", DarkDayTrackColors)
}
