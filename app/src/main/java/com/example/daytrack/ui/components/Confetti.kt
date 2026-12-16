package com.example.daytrack.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.material3.MaterialTheme
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** How long a burst lasts. */
private const val BURST_MILLIS = 1_100

/** One piece of confetti: where it goes, how fast, how big, which colour and how it spins. */
internal data class ConfettiPiece(
    val angle: Float,
    val speed: Float,
    val size: Float,
    val colorIndex: Int,
    val spin: Float,
)

/** The pieces of one burst; the same [seed] always gives the same pieces, so tests and screenshots are repeatable. */
internal fun confettiPieces(seed: Int, count: Int = CONFETTI_COUNT, colors: Int = 5): List<ConfettiPiece> {
    val random = Random(seed)
    return List(count) {
        ConfettiPiece(
            // Mostly upwards and sideways: from -160 to -20 degrees (0 degrees is to the right, minus is up).
            angle = Math.toRadians(-160.0 + random.nextDouble() * 140.0).toFloat(),
            speed = 0.35f + random.nextFloat() * 0.55f,
            size = 6f + random.nextFloat() * 6f,
            colorIndex = random.nextInt(colors),
            spin = (random.nextFloat() - 0.5f) * 720f,
        )
    }
}

internal const val CONFETTI_COUNT = 40

/**
 * A short celebration: a confetti burst and then [play]'s callback. With "Remove animations" on nothing is drawn and the
 * callback runs at once.
 */
@Stable
class Celebration internal constructor(private val scope: CoroutineScope, private val reduceMotion: Boolean) {
    /** Counts bursts; the confetti draws again each time it changes. */
    var trigger by mutableIntStateOf(0)
        private set

    /** Starts a burst, then calls [then] once it has been seen. */
    fun play(then: () -> Unit) {
        scope.launch {
            if (!reduceMotion) {
                trigger++
                delay(BURST_MILLIS - 250L)
            }
            then()
        }
    }
}

@Composable
fun rememberCelebration(): Celebration {
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    return remember(scope, reduce) { Celebration(scope, reduce) }
}

/** Draws the confetti of [celebration] over the whole box it is placed in. It never takes touches. */
@Composable
fun ConfettiBurst(celebration: Celebration, modifier: Modifier = Modifier.fillMaxSize()) {
    val progress = remember { Animatable(1f) }
    val trigger = celebration.trigger
    LaunchedEffect(trigger) {
        if (trigger > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(BURST_MILLIS, easing = LinearEasing))
        }
    }
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(scheme.primary, brand.done.text, brand.late.text, brand.diamond.text, brand.overdue.background)
    val pieces = remember(trigger) { confettiPieces(trigger, colors = palette.size) }
    if (trigger == 0 || progress.value >= 1f) return
    Canvas(modifier = modifier) {
        val t = progress.value
        val origin = Offset(size.width / 2f, size.height * 0.55f)
        pieces.forEach { piece ->
            val distance = piece.speed * size.height * 0.9f * t
            val x = origin.x + cos(piece.angle) * distance
            // Gravity pulls each piece down as the burst ages.
            val y = origin.y + sin(piece.angle) * distance + 1.6f * size.height * 0.5f * t * t
            val alpha = if (t < 0.7f) 1f else (1f - t) / 0.3f
            rotate(piece.spin * t, pivot = Offset(x, y)) {
                drawRect(
                    color = palette[piece.colorIndex].copy(alpha = alpha.coerceIn(0f, 1f)),
                    topLeft = Offset(x - piece.size * density / 2f, y - piece.size * density * 0.3f),
                    size = Size(piece.size * density, piece.size * density * 0.6f),
                )
            }
        }
    }
}
