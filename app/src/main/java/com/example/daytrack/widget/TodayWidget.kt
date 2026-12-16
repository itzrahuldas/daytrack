package com.example.daytrack.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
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
    val root = GlanceModifier
        .fillMaxSize()
        .appWidgetBackground()
        .background(WidgetColors.surface)
        .cornerRadius(28.dp)
        .clickable(bodyAction)
        .padding(if (large) 12.dp else 10.dp)
    if (large) LargeLayout(root, model, buttonAction) else SmallLayout(root, model, buttonAction)
}

/** The brand colours of the widget, light and dark, taken from the same tables as the app theme. */
private object WidgetColors {
    private fun pair(day: Color, night: Color): GlanceColorProvider = ColorProvider(day = day, night = night)
    private fun status(pick: (DayTrackColors) -> StatusColors, text: Boolean) =
        pair(pick(LightDayTrackColors).let { if (text) it.text else it.background }, pick(DarkDayTrackColors).let { if (text) it.text else it.background })

    val surface = pair(LightDayTrackColors.surface, DarkDayTrackColors.surface)
    val text = pair(LightDayTrackColors.text, DarkDayTrackColors.text)
    val textSecondary = pair(LightDayTrackColors.textSecondary, DarkDayTrackColors.textSecondary)
    val primary = pair(LightDayTrackColors.primary, DarkDayTrackColors.primary)
    val onPrimary = pair(LightDayTrackColors.onPrimary, DarkDayTrackColors.onPrimary)
    val primaryContainer = pair(LightDayTrackColors.primaryContainer, DarkDayTrackColors.primaryContainer)
    val onPrimaryContainer = pair(LightDayTrackColors.onPrimaryContainer, DarkDayTrackColors.onPrimaryContainer)
    val outline = pair(LightDayTrackColors.outline, DarkDayTrackColors.outline)
    val track = pair(LightDayTrackColors.divider, DarkDayTrackColors.divider)
    val doneText = status({ it.done }, true)
    val lateText = status({ it.late }, true)
    val lateBackground = status({ it.late }, false)
    val missedText = status({ it.missed }, true)
    val diamondText = status({ it.diamond }, true)
    val diamondBackground = status({ it.diamond }, false)
    /** The coral of an overdue checkpoint, and the dark text on it (the same in light and dark). */
    val coral = status({ it.overdue }, false)
    val onCoral = status({ it.overdue }, true)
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

/** Buddy inside the progress ring: green-purple arc for the checkpoints done, coral while something is overdue. */
@Composable
private fun BuddyInRing(model: WidgetModel, size: Dp) {
    Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(R.drawable.widget_ring_track),
            contentDescription = null,
            colorFilter = ColorFilter.tint(WidgetColors.track),
            modifier = GlanceModifier.fillMaxSize(),
        )
        if (model.ringSteps > 0) {
            Image(
                provider = ImageProvider(ringArc(model.ringSteps)),
                contentDescription = model.progressText.ifEmpty { null },
                colorFilter = ColorFilter.tint(if (model.overdue) WidgetColors.coral else WidgetColors.primary),
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
        BuddyImage(model.mood, size - 22.dp)
    }
}

@Composable
private fun SmallLayout(modifier: GlanceModifier, model: WidgetModel, buttonAction: Action) {
    Column(modifier = modifier) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BuddyImage(model.mood, 46.dp)
            Spacer(GlanceModifier.defaultWeight())
            when {
                model.opensCamera -> RoundButton(R.drawable.ic_tile_camera, "Take photo", model.overdue, buttonAction, 44.dp)
                model.target is WidgetTarget.Review -> RoundButton(R.drawable.ic_star, "Write review", false, buttonAction, 44.dp)
                else -> StreakChip(model.streak)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Text(
            model.smallTitle,
            style = TextStyle(color = WidgetColors.text, fontSize = if (model.timeLabel.isEmpty()) 16.sp else 22.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            model.caption,
            style = TextStyle(color = if (model.overdue) WidgetColors.missedText else WidgetColors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun LargeLayout(modifier: GlanceModifier, model: WidgetModel, buttonAction: Action) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        BuddyInRing(model, 80.dp)
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    model.progressText.ifEmpty { model.dateLabel },
                    style = TextStyle(color = WidgetColors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                )
                if (model.focusLocked) {
                    LockIcon()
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
                style = TextStyle(color = WidgetColors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth(),
            )
            Text(
                model.subtitle,
                style = TextStyle(
                    color = if (model.overdue) WidgetColors.missedText else WidgetColors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth(),
            )
            Spacer(GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = GlanceModifier.defaultWeight()) { ProgressDots(model) }
                PillButton(
                    text = model.widgetButtonLabel,
                    icon = if (model.opensCamera) R.drawable.ic_tile_camera else null,
                    coral = model.overdue && model.opensCamera,
                    action = buttonAction,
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

/** The round button of the small widget: purple, or coral while a checkpoint is overdue. [icon] is tinted to read on it. */
@Composable
private fun RoundButton(icon: Int, description: String, coral: Boolean, action: Action, size: Dp) {
    val bg = if (coral) WidgetColors.coral else WidgetColors.primary
    val fg = if (coral) WidgetColors.onCoral else WidgetColors.onPrimary
    Box(
        modifier = GlanceModifier.size(size).cornerRadius(size / 2).background(bg).clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            colorFilter = ColorFilter.tint(fg),
            modifier = GlanceModifier.size(22.dp),
        )
    }
}

/** A fully rounded button with an optional camera icon: purple, coral when [coral], pale purple for a plain "Open". */
@Composable
private fun PillButton(text: String, icon: Int?, coral: Boolean, action: Action) {
    val bg = if (coral) WidgetColors.coral else WidgetColors.primary
    val fg = if (coral) WidgetColors.onCoral else WidgetColors.onPrimary
    Row(
        modifier = GlanceModifier.height(32.dp).cornerRadius(16.dp).background(bg).padding(horizontal = 12.dp).clickable(action),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(provider = ImageProvider(icon), contentDescription = null, colorFilter = ColorFilter.tint(fg), modifier = GlanceModifier.size(16.dp))
            Spacer(GlanceModifier.width(6.dp))
        }
        Text(text, style = TextStyle(color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** A small lock: the Focus lock is covering the locked apps right now. */
@Composable
private fun LockIcon() {
    Image(
        provider = ImageProvider(R.drawable.ic_lock),
        contentDescription = "Focus lock is on",
        colorFilter = ColorFilter.tint(WidgetColors.missedText),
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

/** One dot per checkpoint: the plan, each check-in, the review. Done is green, missed coral-red, pending a hollow ring. */
@Composable
private fun ProgressDots(model: WidgetModel) {
    if (model.progress.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        model.progress.take(MAX_DOTS).forEach { status -> Dot(status) }
    }
}

@Composable
private fun Dot(status: Status) {
    Box(modifier = GlanceModifier.padding(end = 4.dp)) {
        when (status) {
            Status.PENDING -> Box(
                modifier = GlanceModifier.size(11.dp).cornerRadius(6.dp).background(WidgetColors.outline),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = GlanceModifier.size(7.dp).cornerRadius(4.dp).background(WidgetColors.surface)) {}
            }
            else -> Box(modifier = GlanceModifier.size(11.dp).cornerRadius(6.dp).background(dotColor(status))) {}
        }
    }
}

private fun dotColor(status: Status): GlanceColorProvider = when (status) {
    Status.DONE -> WidgetColors.doneText
    Status.MISSED -> WidgetColors.missedText
    Status.PENDING, Status.SKIPPED, Status.HOLIDAY -> WidgetColors.textSecondary
}
