package com.example.daytrack.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.example.daytrack.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Buddy's moods. [word] completes "Buddy is ...". */
enum class BuddyMood(val word: String) {
    PROUD("proud"), HAPPY("happy"), OKAY("okay"), ANNOYED("annoyed"), ANGRY("angry"), SLEEPING("sleeping"), HOLIDAY("on holiday"),
}

/** The three gradient colours of a mood: light (top left), mid and deep (bottom right). */
data class BuddyGradient(val light: Color, val mid: Color, val deep: Color)

/** The face colours of each mood, from the design brief. HOLIDAY is the same as HAPPY. */
fun BuddyMood.gradient(): BuddyGradient = when (this) {
    BuddyMood.PROUD -> BuddyGradient(Color(0xFFFFF6C9), Color(0xFFFFD34D), Color(0xFFF5A524))
    BuddyMood.HAPPY, BuddyMood.HOLIDAY -> BuddyGradient(Color(0xFFFFF4C2), Color(0xFFFFCF47), Color(0xFFF2A93B))
    BuddyMood.OKAY -> BuddyGradient(Color(0xFFFFF2C7), Color(0xFFFFD666), Color(0xFFEDB443))
    BuddyMood.ANNOYED -> BuddyGradient(Color(0xFFFFE3B0), Color(0xFFFFB54D), Color(0xFFEE8A2A))
    BuddyMood.ANGRY -> BuddyGradient(Color(0xFFFFC2B3), Color(0xFFFF6B57), Color(0xFFD63A2A))
    BuddyMood.SLEEPING -> BuddyGradient(Color(0xFFF1EDFF), Color(0xFFCDC2FF), Color(0xFF9F8DFF))
}

/**
 * Everything that changes with the mood, as numbers, so two moods can be blended for the 400 ms morph.
 * The drawing is in a 100 x 100 box (see [drawBuddy]); the same shapes were traced into the widget vector drawables.
 */
internal data class BuddyLook(
    val gradient: BuddyGradient,
    /** Height of the round eyes, 0 (closed) to 1. */
    val eyeOpen: Float,
    /** The arc of a closed eye: +1 happy "^", -1 asleep. */
    val eyeCurve: Float,
    val eyeScale: Float,
    val browAlpha: Float,
    /** How far the inner end of a brow sits below the outer end. */
    val browTilt: Float,
    /** +1 a smile, 0 flat, negative a frown. */
    val mouthCurve: Float,
    val mouthWidth: Float,
    /** 1 fills the mouth (an open grin). */
    val mouthOpen: Float,
    val cheek: Float,
    val sparkles: Float,
    val sweat: Float,
    val steam: Float,
    val zz: Float,
    val glasses: Float,
)

internal fun lookOf(mood: BuddyMood): BuddyLook {
    val g = mood.gradient()
    fun look(
        eyeOpen: Float = 1f, eyeCurve: Float = 1f, eyeScale: Float = 1f, browAlpha: Float = 0f, browTilt: Float = 0f,
        mouthCurve: Float = 1f, mouthWidth: Float = 1f, mouthOpen: Float = 0f, cheek: Float = 0.85f,
        sparkles: Float = 0f, sweat: Float = 0f, steam: Float = 0f, zz: Float = 0f, glasses: Float = 0f,
    ) = BuddyLook(g, eyeOpen, eyeCurve, eyeScale, browAlpha, browTilt, mouthCurve, mouthWidth, mouthOpen, cheek, sparkles, sweat, steam, zz, glasses)
    return when (mood) {
        BuddyMood.PROUD -> look(eyeOpen = 0f, mouthCurve = 1.35f, mouthWidth = 1.05f, mouthOpen = 1f, cheek = 0.9f, sparkles = 1f)
        BuddyMood.HAPPY -> look()
        BuddyMood.OKAY -> look(eyeScale = 0.9f, mouthCurve = 0.12f, mouthWidth = 0.8f, cheek = 0.5f)
        BuddyMood.ANNOYED -> look(eyeOpen = 0.5f, browAlpha = 1f, browTilt = 0.3f, mouthCurve = -0.4f, mouthWidth = 0.8f, cheek = 0.35f, sweat = 1f)
        BuddyMood.ANGRY -> look(eyeOpen = 0.8f, browAlpha = 1f, browTilt = 1f, mouthCurve = -0.9f, mouthWidth = 0.9f, cheek = 0.5f, steam = 1f)
        BuddyMood.SLEEPING -> look(eyeOpen = 0f, eyeCurve = -1f, mouthCurve = 0.25f, mouthWidth = 0.45f, cheek = 0.6f, zz = 1f)
        BuddyMood.HOLIDAY -> look(glasses = 1f)
    }
}

internal fun lerpLook(a: BuddyLook, b: BuddyLook, t: Float) = BuddyLook(
    gradient = BuddyGradient(lerp(a.gradient.light, b.gradient.light, t), lerp(a.gradient.mid, b.gradient.mid, t), lerp(a.gradient.deep, b.gradient.deep, t)),
    eyeOpen = lerp(a.eyeOpen, b.eyeOpen, t), eyeCurve = lerp(a.eyeCurve, b.eyeCurve, t), eyeScale = lerp(a.eyeScale, b.eyeScale, t),
    browAlpha = lerp(a.browAlpha, b.browAlpha, t), browTilt = lerp(a.browTilt, b.browTilt, t),
    mouthCurve = lerp(a.mouthCurve, b.mouthCurve, t), mouthWidth = lerp(a.mouthWidth, b.mouthWidth, t), mouthOpen = lerp(a.mouthOpen, b.mouthOpen, t),
    cheek = lerp(a.cheek, b.cheek, t), sparkles = lerp(a.sparkles, b.sparkles, t), sweat = lerp(a.sweat, b.sweat, t),
    steam = lerp(a.steam, b.steam, t), zz = lerp(a.zz, b.zz, t), glasses = lerp(a.glasses, b.glasses, t),
)

// The ink and accent colours of Buddy's drawing (not theme colours: Buddy looks the same in light and dark).
private val INK = Color(0xFF3B2314)
private val CHEEK = Color(0xFFFF8F5A)
private val SWEAT = Color(0xFF8EC9FF)
private val STEAM_FILL = Color(0xFFFFE9E4)
private val STEAM_LINE = Color(0xFFD63A2A)
private val ZZ = Color(0xFF7B6CD9)
private val SPARKLE = Color(0xFFFFC531)
private val GLASS = Color(0xFF231D3B)

/** Moving parts that are not part of the mood: blinks, the squash of a bounce, and the looping pulse of the extras. */
internal data class BuddyMotion(
    val blinkLeft: Float = 1f,
    val blinkRight: Float = 1f,
    /** 0 to 1, a pulse that loops while the extras (steam, sparkles, Zz) are showing. */
    val pulse: Float = 0f,
    /** Lift of the whole face in drawing units (negative is up): the bob and the bounce together. */
    val lift: Float = 0f,
    /** 1 is normal; below 1 squashes the face down (the landing of a bounce). */
    val squash: Float = 1f,
)

private fun star(cx: Float, cy: Float, s: Float) = Path().apply {
    moveTo(cx, cy - s); quadraticTo(cx, cy, cx + s, cy)
    quadraticTo(cx, cy, cx, cy + s); quadraticTo(cx, cy, cx - s, cy)
    quadraticTo(cx, cy, cx, cy - s); close()
}

/**
 * Draws Buddy into the whole canvas, which is treated as a 100 x 100 box. The face is a circle of radius 36 at (50, 46);
 * its shadow sits at y 88. Extras fade with their weight in [look].
 */
internal fun DrawScope.drawBuddy(look: BuddyLook, motion: BuddyMotion = BuddyMotion(), shadow: Boolean = true) {
    val unit = size.minDimension / 100f
    scale(unit, unit, pivot = Offset.Zero) {
        val cx = 50f
        val cy = 46f
        val r = 36f
        // Shadow under the face.
        if (shadow) {
            drawOval(INK.copy(alpha = 0.12f * (1f - (1f - motion.squash) * 2f).coerceIn(0.5f, 1f)), topLeft = Offset(cx - 24f, 85.3f), size = Size(48f, 6.4f))
        }

        translate(0f, motion.lift) {
            scale(1f + (1f - motion.squash) * 0.5f, motion.squash, pivot = Offset(cx, cy + r)) {
                drawExtrasBehind(look, motion)
                // The face: radial gradient, light at the top left.
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to look.gradient.light, 0.5f to look.gradient.mid, 1f to look.gradient.deep,
                        center = Offset(cx - 0.3f * r, cy - 0.35f * r), radius = 1.46f * r,
                    ),
                    radius = r, center = Offset(cx, cy),
                )
                // Gloss.
                rotate(-28f, pivot = Offset(36.6f, 25.3f)) {
                    drawOval(Color.White.copy(alpha = 0.5f), topLeft = Offset(36.6f - 11.3f, 25.3f - 6.5f), size = Size(22.6f, 13f))
                }
                // Cheeks.
                val cheek = CHEEK.copy(alpha = 0.55f * look.cheek)
                drawCircle(cheek, 6.2f, Offset(28f, 54f))
                drawCircle(cheek, 6.2f, Offset(72f, 54f))
                drawEyes(look, motion)
                drawBrows(look)
                drawMouth(look)
                if (look.glasses > 0.01f) drawGlasses(look.glasses)
                drawExtrasFront(look, motion)
            }
        }
    }
}

private fun DrawScope.drawEyes(look: BuddyLook, motion: BuddyMotion) {
    val centres = listOf(Offset(38.5f, 42f) to motion.blinkLeft, Offset(61.5f, 42f) to motion.blinkRight)
    for ((c, blink) in centres) {
        val open = (look.eyeOpen * blink).coerceIn(0f, 1f)
        val rx = 4.2f * look.eyeScale
        val ry = 5.6f * look.eyeScale * open
        if (ry > 0.35f) {
            // A half-closed eye sits a little lower, so it looks like a heavy lid.
            val cy = c.y + (1f - look.eyeOpen) * 2.4f
            drawOval(INK, topLeft = Offset(c.x - rx, cy - ry), size = Size(rx * 2f, ry * 2f))
            if (open > 0.6f) drawCircle(Color.White, 1.4f * look.eyeScale, Offset(c.x + 1.4f, cy - 2f * look.eyeScale))
        }
        // A closed eye in the mood itself: an arc ("^" happy, "u" asleep).
        val arcAlpha = (1f - 2f * look.eyeOpen).coerceIn(0f, 1f)
        if (arcAlpha > 0.02f) {
            val endY = c.y + 1.5f
            val path = Path().apply {
                moveTo(c.x - 4.8f, endY); quadraticTo(c.x, endY - 8f * look.eyeCurve, c.x + 4.8f, endY)
            }
            drawPath(path, INK.copy(alpha = arcAlpha), style = Stroke(2.8f, cap = StrokeCap.Round))
        }
        // A blink in a mood with open eyes: a flat line while the lid is down.
        val lineAlpha = look.eyeOpen * (1f - blink)
        if (lineAlpha > 0.05f) {
            drawLine(INK.copy(alpha = lineAlpha), Offset(c.x - 4.2f, c.y + 1f), Offset(c.x + 4.2f, c.y + 1f), 2.8f, StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawBrows(look: BuddyLook) {
    if (look.browAlpha < 0.02f) return
    val color = INK.copy(alpha = look.browAlpha)
    val inner = 29.5f + 6.5f * look.browTilt
    drawLine(color, Offset(28.5f, 29.5f), Offset(46f, inner), 3.4f, StrokeCap.Round)
    drawLine(color, Offset(71.5f, 29.5f), Offset(54f, inner), 3.4f, StrokeCap.Round)
}

private fun DrawScope.drawMouth(look: BuddyLook) {
    val half = 15.8f * look.mouthWidth
    val y0 = 57f + if (look.mouthCurve < 0f) 2.5f * -look.mouthCurve else 0f
    val left = Offset(50f - half, y0)
    val right = Offset(50f + half, y0)
    val control = Offset(50f, y0 + 13f * look.mouthCurve)
    val curve = Path().apply { moveTo(left.x, left.y); quadraticTo(control.x, control.y, right.x, right.y) }
    if (look.mouthOpen > 0.02f) {
        val bowl = Path().apply { moveTo(left.x, left.y); quadraticTo(control.x, control.y, right.x, right.y); close() }
        drawPath(bowl, INK.copy(alpha = look.mouthOpen))
    }
    drawPath(curve, INK, style = Stroke(3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawGlasses(weight: Float) {
    val lens = GLASS.copy(alpha = 0.94f * weight)
    val corner = CornerRadius(6f, 6f)
    drawRoundRect(lens, Offset(28.5f, 35.5f), Size(19f, 15f), corner)
    drawRoundRect(lens, Offset(52.5f, 35.5f), Size(19f, 15f), corner)
    drawLine(lens, Offset(47.5f, 40f), Offset(52.5f, 40f), 2f, StrokeCap.Round)
    drawLine(lens, Offset(28.5f, 39f), Offset(23.5f, 37f), 2f, StrokeCap.Round)
    drawLine(lens, Offset(71.5f, 39f), Offset(76.5f, 37f), 2f, StrokeCap.Round)
    val shine = Color.White.copy(alpha = 0.35f * weight)
    drawLine(shine, Offset(32f, 39f), Offset(36f, 39f), 1.6f, StrokeCap.Round)
    drawLine(shine, Offset(56f, 39f), Offset(60f, 39f), 1.6f, StrokeCap.Round)
}

/** Steam puffs (angry) go behind the head. */
private fun DrawScope.drawExtrasBehind(look: BuddyLook, motion: BuddyMotion) {
    if (look.steam > 0.02f) {
        val grow = 1f + 0.18f * motion.pulse
        for ((x, y) in listOf(27f to 9f, 73f to 9f)) {
            val fill = STEAM_FILL.copy(alpha = 0.95f * look.steam)
            val line = STEAM_LINE.copy(alpha = 0.45f * look.steam)
            for ((dx, dy) in listOf(-4f to 2f, 0f to -1.5f, 4f to 2f)) {
                val c = Offset(x + dx * grow, y + dy * grow - 2f * motion.pulse)
                drawCircle(line, 4.2f * grow, c, style = Stroke(1f))
                drawCircle(fill, 4.2f * grow, c)
            }
        }
    }
}

/** Sparkles, the sweat drop and the Zz go in front. */
private fun DrawScope.drawExtrasFront(look: BuddyLook, motion: BuddyMotion) {
    if (look.sparkles > 0.02f) {
        val k = look.sparkles * (0.85f + 0.3f * motion.pulse)
        for ((x, y, s) in listOf(Triple(83f, 24f, 6.5f), Triple(17f, 28f, 4.5f), Triple(90f, 40f, 3.5f))) {
            val path = star(x, y, s * k)
            drawPath(path, Color.White.copy(alpha = 0.9f * look.sparkles), style = Stroke(1.6f, join = StrokeJoin.Round))
            drawPath(path, SPARKLE.copy(alpha = look.sparkles))
        }
    }
    if (look.sweat > 0.02f) {
        val drip = 1.2f * motion.pulse
        translate(0f, drip) {
            val path = Path().apply {
                moveTo(78f, 21f); cubicTo(78f, 21f, 72.5f, 28f, 72.5f, 33f)
                arcTo(Rect(72.5f, 27.5f, 83.5f, 38.5f), 180f, -180f, false)
                cubicTo(83.5f, 28f, 78f, 21f, 78f, 21f); close()
            }
            drawPath(path, SWEAT.copy(alpha = look.sweat))
            drawCircle(Color.White.copy(alpha = 0.7f * look.sweat), 1.3f, Offset(76f, 31.5f))
        }
    }
    if (look.zz > 0.02f) {
        val rise = -2f * motion.pulse
        val a = look.zz
        val big = Path().apply { moveTo(68f, 14f + rise); lineTo(75f, 14f + rise); lineTo(68f, 22f + rise); lineTo(75f, 22f + rise) }
        val small = Path().apply { moveTo(80f, 5f + rise); lineTo(85f, 5f + rise); lineTo(80f, 11f + rise); lineTo(85f, 11f + rise) }
        drawPath(big, ZZ.copy(alpha = a), style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(small, ZZ.copy(alpha = 0.8f * a), style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Buddy, the mood face, drawn on a Canvas (no image files). It blinks every 3 to 6 seconds, bobs 2dp, morphs between
 * moods in 400 ms (shape, brows, mouth and colour animate, the extras fade), and bounces and winks when tapped.
 * With "Remove animations" on in the phone's settings it stays still. [contentDescription] defaults to "Buddy is proud".
 */
@Composable
fun BuddyFace(
    mood: BuddyMood,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    animated: Boolean = true,
    /** The soft ellipse under the face; turn it off when Buddy sits inside a ring. */
    shadow: Boolean = true,
    contentDescription: String = "Buddy is ${mood.word}",
) {
    val still = LocalReduceMotion.current || !animated
    val target = remember(mood) { lookOf(mood) }
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(mood, still) {
        if (still) {
            from = target; to = target; progress.snapTo(1f)
        } else {
            from = lerpLook(from, to, progress.value)
            to = target
            progress.snapTo(0f)
            progress.animateTo(1f, tween(400, easing = FastOutSlowInEasing))
        }
    }
    val look = if (still) target else lerpLook(from, to, progress.value)

    val blink = remember { Animatable(1f) }
    val wink = remember { Animatable(1f) }
    val bounce = remember { Animatable(0f) }
    val landing = remember { Animatable(1f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(3_000L, 6_000L))
            blink.animateTo(0f, tween(70))
            blink.animateTo(1f, tween(110))
        }
    }
    val scope = rememberCoroutineScope()
    val tap = {
        if (!still) {
            scope.launch { wink.animateTo(0f, tween(100)); delay(220); wink.animateTo(1f, tween(140)) }
            scope.launch {
                bounce.animateTo(1f, tween(130))
                bounce.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
            }
            scope.launch {
                landing.animateTo(0.9f, tween(110)); landing.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            }
        }
    }

    val infinite = rememberInfiniteTransition(label = "buddy")
    val bob by infinite.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    val pulse by infinite.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")

    // 2dp of bob on a face drawn at `size`: the drawing box is 100 units, so 2dp is 200 / size units.
    val bobUnits = 200f / size.value
    val motion = BuddyMotion(
        blinkLeft = blink.value,
        blinkRight = minOf(blink.value, wink.value),
        pulse = if (still) 0f else pulse,
        lift = if (still) 0f else -bob * bobUnits - bounce.value * 9f,
        squash = if (still) 1f else landing.value,
    )
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Make Buddy bounce", role = Role.Button) { tap() },
    ) { drawBuddy(look, motion, shadow) }
}
