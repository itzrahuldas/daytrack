package com.example.daytrack.ui.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.daytrack.R
import com.example.daytrack.backup.BackupWarningCard
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.DayState
import com.example.daytrack.data.PlanTask
import com.example.daytrack.data.Settings
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.StreakInfo
import com.example.daytrack.data.holidayHeadline
import com.example.daytrack.focus.FocusLockWarningCard
import com.example.daytrack.focus.loadLauncherApps
import com.example.daytrack.ocr.OcrRepository
import com.example.daytrack.stats.StatsPeriod
import com.example.daytrack.ui.AppViewModelProvider
import com.example.daytrack.ui.components.BadgeChip
import com.example.daytrack.ui.components.BuddyFace
import com.example.daytrack.ui.components.BuddyMood
import com.example.daytrack.ui.components.CheckpointRow
import com.example.daytrack.ui.components.DiamondChip
import com.example.daytrack.ui.components.DtCard
import com.example.daytrack.ui.components.FullScreenPhoto
import com.example.daytrack.ui.components.NextActionCard
import com.example.daytrack.ui.components.ProgressRing
import com.example.daytrack.ui.components.QuoteCard
import com.example.daytrack.widget.buildWidgetModel
import com.example.daytrack.ui.components.StreakChip
import com.example.daytrack.ui.theme.DayTrackTheme
import com.example.daytrack.ui.theme.Dt
import com.example.daytrack.ui.theme.StatusColors
import com.example.daytrack.util.durationUntilNextDay
import com.example.daytrack.util.today
import com.example.daytrack.widget.WidgetTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class TodayViewModel(
    private val repository: DayRepository,
    private val clock: Clock,
    private val settingsStore: SettingsStore,
    private val ocr: OcrRepository,
    private val moodEngine: com.example.daytrack.stats.BuddyMoodEngine,
    private val quotes: com.example.daytrack.quotes.QuoteKeeper,
) : ViewModel() {

    /** The quote for the card: it fits the mood and the moment and never repeats within 30 days. */
    suspend fun quote(tags: List<String>): com.example.daytrack.quotes.Quote? = quotes.current(tags)

    /** The celebration card has been seen. */
    fun celebrationSeen() { viewModelScope.launch { settingsStore.setPendingCelebration(null) } }

    /** Buddy's mood at [now]: the consistency score, smoothed (Phase 17). */
    suspend fun mood(now: ZonedDateTime): com.example.daytrack.ui.components.BuddyMood = moodEngine.current(now)
    val zone: ZoneId get() = clock.zone

    /** Today's plan tasks, live. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val tasks: StateFlow<List<PlanTask>> = flow {
        emitAll(
            today.flatMapLatest { ocr.observeTasks(it) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The settings, live: the schedule, the locked apps and the emergency passes. */
    val settings: StateFlow<Settings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    /** False unless Labs and "Read diary photos" are both on (Settings > Advanced > Labs). */
    val ocrEnabled: StateFlow<Boolean> = settingsStore.settings.map { it.ocrActive }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The current time; the screen asks again every half minute. */
    fun now(): ZonedDateTime = ZonedDateTime.now(clock)

    fun addTask(text: String) { viewModelScope.launch { ocr.addTask(today.value, text) } }
    fun editTask(task: PlanTask, text: String) { viewModelScope.launch { ocr.editTask(task.id, text) } }
    fun setTaskDone(task: PlanTask, done: Boolean) { viewModelScope.launch { ocr.setTaskDone(task.id, done) } }
    fun deleteTask(task: PlanTask) { viewModelScope.launch { ocr.deleteTask(task.id) } }

    /**
     * Today's date, kept current: if the app stays open (or in memory) past midnight the screen moves on to the new
     * day by itself instead of showing yesterday. Restarts when the screen comes back after being hidden.
     */
    val today: StateFlow<LocalDate> = flow {
        while (true) {
            val now = ZonedDateTime.now(clock)
            emit(now.toLocalDate())
            delay(durationUntilNextDay(now).toMillis() + 1_000L)
        }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), clock.today())

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<DayState?> = today
        .flatMapLatest { date ->
            flow {
                // Anything still PENDING on an earlier day can no longer be completed.
                repository.finalizePastDays(date)
                emitAll(repository.observeDay(date))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Holiday until Thu 24 Dec" while a holiday covers today, otherwise null; with the note when there is one. */
    val holiday: StateFlow<HolidayInfo?> = combine(today, settingsStore.settings) { date, settings ->
        settings.holiday?.takeIf { date in it }?.let { HolidayInfo(holidayHeadline(it.end), it.note) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Recomputed whenever today's data changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val streak: StateFlow<StreakInfo> = combine(state, repository.observeDiamonds()) { _, _ -> Unit }
        .mapLatest { repository.streakInfo(today.value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StreakInfo(0, 0))

    /** The last 7 finished days, for the hero card's second line, for example "Last 7 days: 4 of 6 days complete"; null with no data. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val weekLine: StateFlow<String?> = combine(state, repository.observeDiamonds()) { _, _ -> Unit }
        .mapLatest {
            moodEngine.weekScore(now())?.let { "Score $it this week" }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** What the Today screen shows during a holiday. */
data class HolidayInfo(val headline: String, val note: String)

/** A photo opened full screen, or offered for a retake. */
private data class ViewedPhoto(val title: String, val path: String, val retake: WidgetTarget?)

/**
 * The Today screen (Phase 16): the date and a greeting with the streak and diamonds, Buddy's hero card, the card for what
 * to do next, the day's checkpoints, the plan tasks and a quote (or the Focus lock card while a lock is active).
 */
@Composable
fun TodayScreen(
    onOpenSettings: () -> Unit,
    onOpenDiamonds: () -> Unit,
    onTakePlanPhoto: () -> Unit,
    onTakeCheckInPhoto: (Long) -> Unit,
    onOpenReview: (String) -> Unit,
    viewModel: TodayViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val holiday by viewModel.holiday.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ocrEnabled by viewModel.ocrEnabled.collectAsStateWithLifecycle()
    val weekLine by viewModel.weekLine.collectAsStateWithLifecycle()
    var viewing by remember { mutableStateOf<ViewedPhoto?>(null) }
    var offered by remember { mutableStateOf<ViewedPhoto?>(null) }

    // The clock the model works from: asked again every half minute while the screen is in front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by produceState(viewModel.now()) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = viewModel.now()
                delay(30_000L)
            }
        }
    }

    val open: (WidgetTarget) -> Unit = { target ->
        when (target) {
            WidgetTarget.PlanCamera -> onTakePlanPhoto()
            is WidgetTarget.CheckInCamera -> onTakeCheckInPhoto(target.checkInId)
            WidgetTarget.Review -> onOpenReview(today.toString())
            WidgetTarget.Today -> Unit
        }
    }

    val s = state
    val mood by produceState<com.example.daytrack.ui.components.BuddyMood?>(null, now, s) { value = viewModel.mood(now) }
    val quoteTags = com.example.daytrack.quotes.momentTags(
        mood = mood ?: com.example.daytrack.ui.components.BuddyMood.HAPPY,
        overdue = s?.let { buildWidgetModel(now, it, settings, 0, elapsedNow = com.example.daytrack.util.SystemElapsedClock.millis()).overdue } == true,
        planPending = s?.day?.planStatus == com.example.daytrack.data.Status.PENDING,
        hour = now.hour,
        streak = streak.streak,
    )
    val quote by produceState<com.example.daytrack.quotes.Quote?>(null, quoteTags) { value = viewModel.quote(quoteTags) }
    CelebrationDialog(settings.pendingCelebration, onSeen = viewModel::celebrationSeen)
    val model = remember(now, s, settings, streak, mood) {
        s?.let { buildTodayModel(now, it, settings, streak.streak, streak.diamonds, mood, com.example.daytrack.util.SystemElapsedClock.millis()) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Dt.screenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(Dt.cardGap),
    ) {
        item { Header(today, model?.greeting ?: com.example.daytrack.ui.today.greetingFor(now), streak, onOpenDiamonds) }
        item { FocusLockWarningCard() }
        item { BackupWarningCard(onOpenSettings) }
        val onHoliday = holiday
        if (model != null) {
            item { HeroCard(model.hero, weekLine) }
            if (onHoliday != null) {
                item { HolidayBanner(onHoliday) }
            } else if (s != null) {
                if (s.day.daySkipped) item { SkippedBanner() }
                model.next?.let { next ->
                    item {
                        NextActionCard(
                            label = next.label,
                            title = next.title,
                            subtitle = next.subtitle,
                            overdue = next.overdue,
                            onCamera = { open(next.target) },
                            cameraDescription = if (next.target == WidgetTarget.Review) "Write the evening review" else "Take photo for ${next.title}",
                            icon = if (next.target == WidgetTarget.Review) R.drawable.ic_star else R.drawable.ic_tile_camera,
                        )
                    }
                }
                item {
                    CheckpointsCard(model.rows) { action ->
                        when (action) {
                            RowAction.None -> Unit
                            is RowAction.Open -> open(action.target)
                            is RowAction.Photo -> offered = ViewedPhoto(action.title, action.path, action.retake)
                        }
                    }
                }
                item {
                    PlanTasksCard(
                        tasks = tasks,
                        planDone = s.day.planStatus == com.example.daytrack.data.Status.DONE,
                        ocrEnabled = ocrEnabled,
                        onAdd = viewModel::addTask,
                        onEdit = viewModel::editTask,
                        onToggle = viewModel::setTaskDone,
                        onDelete = viewModel::deleteTask,
                    )
                }
                item {
                    if (model.focusLocked) FocusLockOnCard(settings, today) else TodayQuote(quote)
                }
            }
        }
    }

    offered?.let { photo ->
        AlertDialog(
            onDismissRequest = { offered = null },
            title = { Text(photo.title) },
            text = { Text("This photo is saved. You can look at it or take it again.") },
            confirmButton = { TextButton(onClick = { viewing = photo; offered = null }) { Text("View photo") } },
            dismissButton = {
                TextButton(onClick = { photo.retake?.let(open); offered = null }) { Text("Retake photo") }
            },
        )
    }
    viewing?.let { photo ->
        FullScreenPhoto(title = photo.title, path = photo.path, onClose = { viewing = null })
    }
}

/** The date, a greeting for the time of day, and the streak and diamond chips (tap them for the Diamonds screen). */
@Composable
private fun Header(date: LocalDate, greeting: String, streak: StreakInfo, onOpenDiamonds: () -> Unit) {
    val stacked = LocalDensity.current.fontScale > 1.15f
    val chips: @Composable () -> Unit = {
        Row(
            modifier = Modifier.clickable(onClickLabel = "Open diamonds", onClick = onOpenDiamonds),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StreakChip(streak.streak)
            DiamondChip(streak.diamonds)
        }
    }
    val titles: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(
                date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(greeting, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        }
    }
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            titles(Modifier)
            chips()
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            titles(Modifier.weight(1f))
            chips()
        }
    }
}

/** The chip colours for Buddy's mood: green when happy, amber or red when late, quiet when asleep. */
@Composable
private fun moodChipColors(mood: BuddyMood): StatusColors {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    return when (mood) {
        BuddyMood.PROUD, BuddyMood.HAPPY -> brand.done
        BuddyMood.OKAY, BuddyMood.HOLIDAY -> brand.late
        BuddyMood.ANNOYED -> brand.late
        BuddyMood.ANGRY -> brand.missed
        BuddyMood.SLEEPING -> StatusColors(scheme.onPrimaryContainer, scheme.primaryContainer)
    }
}

/** Buddy inside a ring (checkpoints done out of total), a mood chip, the line that matters now and the week. */
@Composable
private fun HeroCard(hero: TodayHero, weekLine: String?) {
    val brand = DayTrackTheme.colors
    val scheme = MaterialTheme.colorScheme
    val late = hero.mood == BuddyMood.ANNOYED || hero.mood == BuddyMood.ANGRY
    val ringColor = when {
        late -> brand.overdue.background
        hero.total > 0 && hero.done >= hero.total -> brand.done.text
        else -> scheme.primary
    }
    val stacked = LocalDensity.current.fontScale > 1.15f
    val ring: @Composable () -> Unit = {
        ProgressRing(progress = hero.progress, color = ringColor, size = 116.dp, strokeWidth = 10.dp) {
            BuddyFace(mood = hero.mood, size = 78.dp, shadow = false)
        }
    }
    val texts: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BadgeChip(hero.chip, moodChipColors(hero.mood))
            Text(hero.line, style = MaterialTheme.typography.titleMedium)
            Text(
                "${hero.done} of ${hero.total} done" + (weekLine?.let { " \u00B7 $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
    DtCard(modifier = Modifier.fillMaxWidth()) {
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ring()
                texts(Modifier.fillMaxWidth())
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ring()
                texts(Modifier.weight(1f))
            }
        }
    }
}

/** "Today's checkpoints", with how many are done, and one tappable row each. */
@Composable
private fun CheckpointsCard(rows: List<TodayRow>, onAction: (RowAction) -> Unit) {
    val done = rows.count { it.state == com.example.daytrack.ui.components.CheckpointState.DONE || it.state == com.example.daytrack.ui.components.CheckpointState.LATE }
    DtCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Today's checkpoints", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            Text(
                "$done of ${rows.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        rows.forEach { row ->
            CheckpointRow(
                title = row.title,
                subtitle = row.subtitle,
                state = row.state,
                badge = row.badge,
                onClick = if (row.action == RowAction.None) null else ({ onAction(row.action) }),
                onClickLabel = when (row.action) {
                    RowAction.None -> null
                    is RowAction.Photo -> "Open photo"
                    is RowAction.Open -> if (row.action.target == WidgetTarget.Review) "Open the review" else "Take photo"
                },
            )
        }
    }
}

/** "3 apps locked until you check in", with the names and the emergency passes left. */
@Composable
private fun FocusLockOnCard(settings: Settings, today: LocalDate) {
    val context = LocalContext.current
    val labels by produceState<Map<String, String>>(emptyMap(), settings.lockedApps) {
        value = loadLauncherApps(context).associate { it.packageName to it.label }
    }
    val names = settings.lockedApps.mapNotNull { labels[it] }.sorted()
    val passes = settings.emergency.left(today)
    val count = settings.lockedApps.size
    DtCard(modifier = Modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surfaceVariant) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                painterResource(R.drawable.ic_lock),
                contentDescription = null,
                tint = DayTrackTheme.colors.missed.text,
                modifier = Modifier.size(28.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Focus lock is on", style = MaterialTheme.typography.titleSmall)
                Text(
                    "$count ${if (count == 1) "app is" else "apps are"} locked until you check in",
                    style = com.example.daytrack.ui.theme.StrongBody,
                )
                Text(
                    (if (names.isNotEmpty()) names.take(4).joinToString(", ") + " \u00B7 " else "") +
                        "$passes emergency ${if (passes == 1) "pass" else "passes"} left",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SkippedBanner() {
    DtCard(modifier = Modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            "Today is skipped. Reminders are off until midnight and the day does not count for your streak.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun HolidayBanner(info: HolidayInfo) {
    DtCard(modifier = Modifier.fillMaxWidth(), containerColor = DayTrackTheme.colors.late.background, contentColor = DayTrackTheme.colors.late.text) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(info.headline, style = MaterialTheme.typography.titleMedium)
            if (info.note.isNotBlank()) Text(info.note, style = MaterialTheme.typography.bodyMedium)
            Text(
                "No reminders and no focus lock. Your streak is unchanged. End it early in Settings > Schedule.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** The quote card: the text and who said it, or just "Buddy" for his own lines. */
@Composable
private fun TodayQuote(quote: com.example.daytrack.quotes.Quote?) {
    if (quote == null) return
    QuoteCard(text = quote.text, author = quote.credit)
}

/** A proud Buddy and confetti for a streak milestone ("streak:7") or a new diamond ("diamond"). Shown once, until "Yay!". */
@Composable
private fun CelebrationDialog(pending: String?, onSeen: () -> Unit) {
    if (pending == null) return
    val (title, text) = if (pending.startsWith("streak:")) {
        com.example.daytrack.alarm.milestoneText(pending.substringAfter(':').toIntOrNull() ?: 7)
    } else {
        "You earned a diamond!" to "Ten complete days in a row. It saves your streak when a day goes wrong."
    }
    val celebration = com.example.daytrack.ui.components.rememberCelebration()
    androidx.compose.runtime.LaunchedEffect(pending) { celebration.play {} }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onSeen,
        confirmButton = { androidx.compose.material3.TextButton(onClick = onSeen) { Text("Yay!") } },
        title = { Text(title) },
        text = {
            androidx.compose.foundation.layout.Box {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BuddyFace(mood = com.example.daytrack.ui.components.BuddyMood.PROUD, size = 120.dp)
                    Text(text)
                }
                com.example.daytrack.ui.components.ConfettiBurst(celebration, Modifier.matchParentSize())
            }
        },
    )
}
