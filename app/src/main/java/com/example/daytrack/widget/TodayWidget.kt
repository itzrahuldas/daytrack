package com.example.daytrack.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import com.example.daytrack.DayTrackApp
import com.example.daytrack.MainActivity
import com.example.daytrack.R
import com.example.daytrack.data.Status
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.theme.DarkDayTrackColors
import com.example.daytrack.ui.theme.DayTrackColors
import com.example.daytrack.ui.theme.LightDayTrackColors
import com.example.daytrack.ui.theme.StatusColors
import com.example.daytrack.ui.navigation.Routes
import com.example.daytrack.util.today
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * The home-screen widget: today's progress and one button that opens the right screen.
 * Two layouts in the DayTrack look: 2x2 (Buddy, the time, a round camera button that turns coral when overdue) and 4x2
 * (Buddy in a progress ring, streak and diamond chips, the next checkpoint, progress dots, a Take photo button).
 */
class TodayWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as DayTrackApp).container
        val repository = container.repository
        val clock = container.clock
        val today = clock.today()

        // Load first, so the very first frame already shows real data.
        val initialState = repository.observeDay(today).first()
        val initialSettings = container.settingsStore.settings.first()
        val initialStreak = repository.streakInfo(today)

        provideContent {
            val state by repository.observeDay(today).collectAsState(initialState)
            val settings by container.settingsStore.settings.collectAsState(initialSettings)
            val diamonds by repository.observeDiamonds().collectAsState(initialStreak.diamonds)
            val streak by produceState(initialStreak, state, diamonds) { value = repository.streakInfo(today) }
            val now = ZonedDateTime.now(clock)
            val mood by produceState<com.example.daytrack.ui.components.BuddyMood?>(null, state, settings) { value = container.moodEngine.current(now) }
            val model = buildWidgetModel(now, state, settings, streak.streak, streak.diamonds, mood, com.example.daytrack.util.SystemElapsedClock.millis())
            WidgetContent(context, today, model)
        }
    }

    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val LARGE = DpSize(250.dp, 110.dp)
    }
}

/** The whole widget; internal so the Debug > Design gallery can render the same composable with example models. */
@Composable
internal fun WidgetContent(context: Context, today: LocalDate, model: WidgetModel) {
    val buttonAction = actionStartActivity(widgetIntent(context, today, model.target))
    val bodyAction = actionStartActivity(widgetIntent(context, today, WidgetTarget.Today))
    val large = LocalSize.current.width >= 250.dp
    val palette = if (model.overdue) WidgetPalette.Overdue else WidgetPalette.Normal
    val root = GlanceModifier
        .fillMaxSize()
        .appWidgetBackground()
        .background(ImageProvider(palette.background))
        .cornerRadius(28.dp)
        .clickable(bodyAction)
        .padding(if (large) 12.dp else 10.dp)
    if (large) LargeLayout(root, model, buttonAction, palette) else SmallLayout(root, model, buttonAction, palette)
}

/** The brand colours of the widget, light and dark, taken from the same tables as the app theme. */
private object WidgetColors {
    private fun pair(day: Color, night: Color): GlanceColorProvider = ColorProvider(day = day, night = night)
    private fun status(pick: (DayTrackColors) -> StatusColors, text: Boolean) =
        pair(pick(LightDayTrackColors).let { if (text) it.text else it.background }, pick(DarkDayTrackColors).let { if (text) it.text else it.background })

    val text = pair(LightDayTrackColors.text, DarkDayTrackColors.text)
    val textSecondary = pair(LightDayTrackColors.textSecondary, DarkDayTrackColors.textSecondary)
    val primary = pair(LightDayTrackColors.primary, DarkDayTrackColors.primary)
    val onPrimary = pair(LightDayTrackColors.onPrimary, DarkDayTrackColors.onPrimary)
    /** The faint ring behind the progress arc: the brand purple at low strength. */
    val ringTrack = pair(LightDayTrackColors.primary.copy(alpha = 0.16f), DarkDayTrackColors.primary.copy(alpha = 0.26f))
    /** The round disc behind Buddy: white in light, a deep pit in dark, so Buddy's yellow stands out. */
    val disc = pair(LightDayTrackColors.surface.copy(alpha = 0.85f), DarkDayTrackColors.onPrimary.copy(alpha = 0.6f))
    val doneText = status({ it.done }, true)
    val lateText = status({ it.late }, true)
    val lateBackground = status({ it.late }, false)
    val missedText = status({ it.missed }, true)
    val diamondText = status({ it.diamond }, true)
    val diamondBackground = status({ it.diamond }, false)

    // The overdue card is coral with dark text in both themes (the same pair as the app's overdue card).
    private val coralText = LightDayTrackColors.overdue.text
    val onCoral = pair(coralText, coralText)
    val onCoralSoft = pair(coralText.copy(alpha = 0.9f), coralText.copy(alpha = 0.9f))
    val onCoralTrack = pair(Color.White.copy(alpha = 0.4f), Color.White.copy(alpha = 0.4f))
    val coralDisc = pair(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.55f))
    val onCoralButtonText = pair(Color.White, Color.White)
}

/** Every colour one look of the card needs, so the layouts do not ask "is it overdue?" at every step. */
private class WidgetPalette(
    @DrawableRes val background: Int,
    val text: GlanceColorProvider,
    val textSecondary: GlanceColorProvider,
    /** The subtitle line ("46 min late" when overdue). */
    val subtitle: GlanceColorProvider,
    val ringArc: GlanceColorProvider,
    val ringTrack: GlanceColorProvider,
    val disc: GlanceColorProvider,
    val buttonBackground: GlanceColorProvider,
    val buttonForeground: GlanceColorProvider,
    val dotDone: GlanceColorProvider,
    val dotMissed: GlanceColorProvider,
    val dotPending: GlanceColorProvider,
) {
    companion object {
        val Normal = WidgetPalette(
            background = R.drawable.widget_bg_normal,
            text = WidgetColors.text,
            textSecondary = WidgetColors.textSecondary,
            subtitle = WidgetColors.textSecondary,
            ringArc = WidgetColors.primary,
            ringTrack = WidgetColors.ringTrack,
            disc = WidgetColors.disc,
            buttonBackground = WidgetColors.primary,
            buttonForeground = WidgetColors.onPrimary,
            dotDone = WidgetColors.doneText,
            dotMissed = WidgetColors.missedText,
            dotPending = WidgetColors.textSecondary,
        )
        val Overdue = WidgetPalette(
            background = R.drawable.widget_bg_overdue,
            text = WidgetColors.onCoral,
            textSecondary = WidgetColors.onCoralSoft,
            subtitle = WidgetColors.onCoral,
            ringArc = WidgetColors.onCoral,
            ringTrack = WidgetColors.onCoralTrack,
            disc = WidgetColors.coralDisc,
            buttonBackground = WidgetColors.onCoral,
            buttonForeground = WidgetColors.onCoralButtonText,
            dotDone = WidgetColors.onCoral,
            dotMissed = WidgetColors.onCoralButtonText,
            dotPending = WidgetColors.onCoralSoft,
        )
    }
}

internal fun buddyDrawable(mood: BuddyMood): Int = when (mood) {
    BuddyMood.PROUD -> R.drawable.buddy_proud
    BuddyMood.HAPPY -> R.drawable.buddy_happy
    BuddyMood.OKAY -> R.drawable.buddy_okay
    BuddyMood.ANNOYED -> R.drawable.buddy_annoyed
    BuddyMood.ANGRY -> R.drawable.buddy_angry
    BuddyMood.SLEEPING -> R.drawable.buddy_sleeping
    BuddyMood.HOLIDAY -> R.drawable.buddy_holiday
}

private fun ringArc(steps: Int): Int = when (steps.coerceIn(1, 12)) {
    1 -> R.drawable.widget_ring_arc_1
    2 -> R.drawable.widget_ring_arc_2
    3 -> R.drawable.widget_ring_arc_3
    4 -> R.drawable.widget_ring_arc_4
    5 -> R.drawable.widget_ring_arc_5
    6 -> R.drawable.widget_ring_arc_6
    7 -> R.drawable.widget_ring_arc_7
    8 -> R.drawable.widget_ring_arc_8
    9 -> R.drawable.widget_ring_arc_9
    10 -> R.drawable.widget_ring_arc_10
    11 -> R.drawable.widget_ring_arc_11
    else -> R.drawable.widget_ring_arc_12
}

/** Buddy, drawn from a vector drawable (never a Bitmap). */
@Composable
private fun BuddyImage(mood: BuddyMood, size: Dp) {
    Image(
        provider = ImageProvider(buddyDrawable(mood)),
        contentDescription = "Buddy is ${mood.word}",
        modifier = GlanceModifier.size(size),
    )
}

/** Buddy on a round disc, so his colours stand out from the card. */
@Composable
private fun BuddyOnDisc(mood: BuddyMood, size: Dp, palette: WidgetPalette) {
    Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(R.drawable.widget_buddy_disc),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.disc),
            modifier = GlanceModifier.fillMaxSize(),
        )
        BuddyImage(mood, size - 6.dp)
    }
}

/** Buddy inside the progress ring: a purple arc for the checkpoints done, dark on coral while something is overdue. */
@Composable
private fun BuddyInRing(model: WidgetModel, size: Dp, palette: WidgetPalette) {
    Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(R.drawable.widget_ring_track),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.ringTrack),
            modifier = GlanceModifier.fillMaxSize(),
        )
        if (model.ringSteps > 0) {
            Image(
                provider = ImageProvider(ringArc(model.ringSteps)),
                contentDescription = model.progressText.ifEmpty { null },
                colorFilter = ColorFilter.tint(palette.ringArc),
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
        BuddyOnDisc(model.mood, size - 14.dp, palette)
    }
}

@Composable
private fun SmallLayout(modifier: GlanceModifier, model: WidgetModel, buttonAction: Action, palette: WidgetPalette) {
    Column(modifier = modifier) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BuddyOnDisc(model.mood, 52.dp, palette)
            Spacer(GlanceModifier.defaultWeight())
            when {
                model.opensCamera -> RoundButton(R.drawable.ic_tile_camera, "Take photo", buttonAction, 46.dp, palette)
                model.target is WidgetTarget.Review -> RoundButton(R.drawable.ic_star, "Write review", buttonAction, 46.dp, palette)
                else -> StreakChip(model.streak)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Text(
            model.smallTitle,
            style = TextStyle(color = palette.text, fontSize = if (model.timeLabel.isEmpty()) 16.sp else 24.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            model.caption,
            style = TextStyle(color = if (model.overdue) palette.subtitle else palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun LargeLayout(modifier: GlanceModifier, model: WidgetModel, buttonAction: Action, palette: WidgetPalette) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        BuddyInRing(model, 84.dp, palette)
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "DAYTRACK \u00B7 ${model.dateLabel.uppercase()}",
                    style = TextStyle(color = if (model.overdue) palette.textSecondary else WidgetColors.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                )
                if (model.focusLocked) {
                    LockIcon(palette)
                    Spacer(GlanceModifier.width(4.dp))
                }
                StreakChip(model.streak)
                if (model.diamonds > 0) {
                    Spacer(GlanceModifier.width(4.dp))
                    DiamondChip(model.diamonds)
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Text(
                model.title,
                style = TextStyle(color = palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth(),
            )
            Text(
                model.subtitle,
                style = TextStyle(
                    color = if (model.overdue) palette.subtitle else palette.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth(),
            )
            Spacer(GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                    ProgressDots(model, palette)
                    if (model.progress.isNotEmpty()) {
                        Spacer(GlanceModifier.width(2.dp))
                        Text(
                            "${model.progressDone} of ${model.progress.size}",
                            style = TextStyle(color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                }
                PillButton(
                    text = model.widgetButtonLabel,
                    icon = if (model.opensCamera) R.drawable.ic_tile_camera else null,
                    action = buttonAction,
                    palette = palette,
                )
            }
        }
    }
}

/** Streak: a flame and the number, on the amber pair. */
@Composable
private fun StreakChip(days: Int) {
    Row(
        modifier = GlanceModifier.height(20.dp).cornerRadius(10.dp).background(WidgetColors.lateBackground).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_flame),
            contentDescription = if (days == 1) "Streak: 1 day" else "Streak: $days days",
            colorFilter = ColorFilter.tint(WidgetColors.lateText),
            modifier = GlanceModifier.size(12.dp),
        )
        Spacer(GlanceModifier.width(3.dp))
        Text(days.toString(), style = TextStyle(color = WidgetColors.lateText, fontSize = 12.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** Diamonds in hand: a diamond and the number, on the blue pair. */
@Composable
private fun DiamondChip(count: Int) {
    Row(
        modifier = GlanceModifier.height(20.dp).cornerRadius(10.dp).background(WidgetColors.diamondBackground).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_diamond),
            contentDescription = if (count == 1) "1 diamond" else "$count diamonds",
            colorFilter = ColorFilter.tint(WidgetColors.diamondText),
            modifier = GlanceModifier.size(12.dp),
        )
        Spacer(GlanceModifier.width(3.dp))
        Text(count.toString(), style = TextStyle(color = WidgetColors.diamondText, fontSize = 12.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** The round button of the small widget: purple, or dark on the coral card while a checkpoint is overdue. */
@Composable
private fun RoundButton(icon: Int, description: String, action: Action, size: Dp, palette: WidgetPalette) {
    Box(
        modifier = GlanceModifier.size(size).cornerRadius(size / 2).background(palette.buttonBackground).clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            colorFilter = ColorFilter.tint(palette.buttonForeground),
            modifier = GlanceModifier.size(24.dp),
        )
    }
}

/** A fully rounded button with an optional camera icon: purple, or dark on the coral card while a checkpoint is overdue. */
@Composable
private fun PillButton(text: String, icon: Int?, action: Action, palette: WidgetPalette) {
    Row(
        modifier = GlanceModifier.height(34.dp).cornerRadius(17.dp).background(palette.buttonBackground).padding(horizontal = 14.dp).clickable(action),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(provider = ImageProvider(icon), contentDescription = null, colorFilter = ColorFilter.tint(palette.buttonForeground), modifier = GlanceModifier.size(16.dp))
            Spacer(GlanceModifier.width(6.dp))
        }
        Text(text, style = TextStyle(color = palette.buttonForeground, fontSize = 12.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** A small lock: the Focus lock is covering the locked apps right now. */
@Composable
private fun LockIcon(palette: WidgetPalette) {
    Image(
        provider = ImageProvider(R.drawable.ic_lock),
        contentDescription = "Focus lock is on",
        colorFilter = ColorFilter.tint(palette.text),
        modifier = GlanceModifier.size(14.dp),
    )
}

/**
 * The intent a widget tap sends to MainActivity: the same extras the notifications use.
 * The URI makes each target a different intent, so Android keeps one PendingIntent per target instead of
 * reusing the first one (it ignores extras when it compares intents).
 */
private fun widgetIntent(context: Context, today: LocalDate, target: WidgetTarget): Intent {
    val (intent, key) = when (target) {
        WidgetTarget.Today ->
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) to "today"
        WidgetTarget.PlanCamera -> MainActivity.cameraIntent(context, Routes.MODE_PLAN) to "plan"
        is WidgetTarget.CheckInCamera ->
            MainActivity.cameraIntent(context, Routes.MODE_CHECKIN, target.checkInId) to "checkin-${target.checkInId}"
        WidgetTarget.Review -> MainActivity.reviewIntent(context, today) to "review-$today"
    }
    return intent.setData(Uri.parse("daytrack://widget/$key"))
}

/** Glance drops a container's children beyond 10, so dots are drawn in one row of at most [MAX_DOTS]. */
private const val MAX_DOTS = 9

/** One dot per checkpoint: the plan, each check-in, the review. Done is filled, missed is red, pending a hollow ring. */
@Composable
private fun ProgressDots(model: WidgetModel, palette: WidgetPalette) {
    if (model.progress.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        model.progress.take(MAX_DOTS).forEach { status -> Dot(status, palette) }
    }
}

@Composable
private fun Dot(status: Status, palette: WidgetPalette) {
    Box(modifier = GlanceModifier.padding(end = 4.dp)) {
        when (status) {
            Status.PENDING -> Image(
                provider = ImageProvider(R.drawable.widget_dot_ring),
                contentDescription = null,
                colorFilter = ColorFilter.tint(palette.dotPending),
                modifier = GlanceModifier.size(12.dp),
            )
            else -> Box(modifier = GlanceModifier.size(12.dp).cornerRadius(6.dp).background(dotColor(status, palette))) {}
        }
    }
}

private fun dotColor(status: Status, palette: WidgetPalette): GlanceColorProvider = when (status) {
    Status.DONE -> palette.dotDone
    Status.MISSED -> palette.dotMissed
    Status.PENDING, Status.SKIPPED, Status.HOLIDAY -> palette.dotPending
}
