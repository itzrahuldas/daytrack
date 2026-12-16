package com.example.daytrack.stats

import com.example.daytrack.data.CheckIn
import com.example.daytrack.data.Day
import com.example.daytrack.data.DayOutcome
import com.example.daytrack.data.DiamondEntry
import com.example.daytrack.data.DiamondReason
import com.example.daytrack.data.PlanTask
import com.example.daytrack.data.Review
import com.example.daytrack.data.Status
import com.example.daytrack.data.checkpointTitle
import com.example.daytrack.data.dayOutcome
import com.example.daytrack.data.isHolidayDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/*
 * Phase 14: every number on the Stats screen. Pure functions: no Android, no database, no clock. They are unit-tested on
 * the JVM with fixed example months.
 *
 * Rules that apply everywhere:
 * - A period always ends yesterday, because today is not finished.
 * - A day with "Skip today" on is a SKIPPED day, a holiday day is a HOLIDAY day, a date with no record (after the first
 *   recorded day) is a NO RECORD day. None of them is a miss and none is in any rate.
 * - On an ordinary day, a PENDING item of a finished day counts as missed. A single check-in or plan that was SKIPPED is
 *   not a miss and is left out of its rate.
 */

/** The two tabs of the Stats screen. [bucketDays] is how many days one point of the rating trend covers. */
enum class StatsPeriod(val label: String, val days: Int, val bucketDays: Int, val phrase: String) {
    WEEK("Week", 7, 1, "this week"),
    MONTH("Month", 30, 7, "this month"),
}

/** The first and last date of a period, both included. The last date is yesterday. */
data class DateSpan(val start: LocalDate, val end: LocalDate)

/** The dates [period] covers as seen on [today]: the [StatsPeriod.days] days that end yesterday. */
fun periodSpan(period: StatsPeriod, today: LocalDate): DateSpan {
    val end = today.minusDays(1)
    return DateSpan(end.minusDays((period.days - 1).toLong()), end)
}

/** One recorded day with everything the statistics need. */
data class StatsDay(
    val day: Day,
    val checkIns: List<CheckIn>,
    val review: Review?,
    val tasks: List<PlanTask>,
)

/** How often one checkpoint (the plan, a check-in slot or the review) was done, missed and skipped. */
data class CheckpointStat(
    /** "plan", "review" or the slot time such as "15:00". */
    val key: String,
    /** The name shown on the bar, for example "After lunch (15:00)". */
    val name: String,
    val done: Int,
    val missed: Int,
    val skipped: Int,
) {
    /** Times it was asked and not skipped: done plus missed. */
    val asked: Int get() = done + missed

    /** Done divided by asked, or null when it was never asked. */
    val rate: Double? get() = if (asked == 0) null else done.toDouble() / asked
}

/** One point of the rating trend: the average rating of the reviews from [from] to [to], or null if there were none. */
data class RatingPoint(val from: LocalDate, val to: LocalDate, val average: Double?, val count: Int)

/** How one weekday did: the complete days among the ordinary days that fell on it. */
data class WeekdayStat(val weekday: DayOfWeek, val days: Int, val complete: Int) {
    val rate: Double? get() = if (days == 0) null else complete.toDouble() / days
}

/** Everything the Stats screen shows for one period. */
data class PeriodStats(
    val period: StatsPeriod,
    val span: DateSpan,
    /** Ordinary days: recorded, not skipped, not holiday. Every rate below is over these. */
    val activeDays: Int,
    val completeDays: Int,
    val skippedDays: Int,
    val holidayDays: Int,
    val noRecordDays: Int,
    /** Plan first, then the check-in slots by time, then the review. */
    val checkpoints: List<CheckpointStat>,
    /** The checkpoint missed most often (at least once), or null when nothing was missed. */
    val mostMissed: CheckpointStat?,
    /** Sum of missed over all checkpoints. */
    val totalMissed: Int,
    val averageRating: Double?,
    val ratingCount: Int,
    /** Oldest first; one point per day on the Week tab, per 7 days on the Month tab. */
    val ratingTrend: List<RatingPoint>,
    /** Monday to Sunday. */
    val weekdays: List<WeekdayStat>,
    /** The weekday with the highest and lowest complete rate, or null when fewer than two differ. */
    val bestWeekday: WeekdayStat?,
    val worstWeekday: WeekdayStat?,
    val tasksTotal: Int,
    val tasksDone: Int,
    /** Average rating on days whose plan tasks were all done, and on days with tasks where some were not. */
    val ratingPlanDone: Double?,
    val daysPlanDone: Int,
    val ratingPlanNotDone: Double?,
    val daysPlanNotDone: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val diamondsEarned: Int,
    val diamondsUsed: Int,
    val diamondBalance: Int,
) {
    /** Done tasks divided by all tasks, or null when there were no tasks. */
    val taskRate: Double? get() = if (tasksTotal == 0) null else tasksDone.toDouble() / tasksTotal
}

private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else sum() / size

/**
 * Computes every number of one period.
 *
 * [history] holds the recorded days (days outside [periodSpan] are ignored). [firstRecorded] is the oldest recorded date
 * of the whole app; dates before it are not "no record" days. [ledger] is the whole diamond ledger.
 * [currentStreak] and [longestStreak] come from the streak rules over the whole history.
 */
fun computeStats(
    period: StatsPeriod,
    today: LocalDate,
    history: List<StatsDay>,
    firstRecorded: LocalDate?,
    ledger: List<DiamondEntry>,
    currentStreak: Int,
    longestStreak: Int,
): PeriodStats {
    val span = periodSpan(period, today)
    val inSpan = history.filter { it.day.date in span.start..span.end }.sortedBy { it.day.date }
    val byDate = inSpan.associateBy { it.day.date }

    val skippedDays = inSpan.count { it.day.daySkipped }
    val holidayDays = inSpan.count { !it.day.daySkipped && isHolidayDay(it.day, it.checkIns) }
    val active = inSpan.filter { !it.day.daySkipped && !isHolidayDay(it.day, it.checkIns) }

    var noRecordDays = 0
    if (firstRecorded != null) {
        var date = maxOf(span.start, firstRecorded)
        while (!date.isAfter(span.end)) {
            if (date !in byDate) noRecordDays++
            date = date.plusDays(1)
        }
    }

    // Checkpoints.
    var planDone = 0; var planMissed = 0; var planSkipped = 0
    var reviewDone = 0; var reviewMissed = 0
    class Slot(var name: String, var done: Int = 0, var missed: Int = 0, var skipped: Int = 0)
    val slots = java.util.TreeMap<LocalTime, Slot>()
    for (d in active) {
        when (d.day.planStatus) {
            Status.DONE -> planDone++
            Status.SKIPPED -> planSkipped++
            else -> planMissed++
        }
        if (d.review != null) reviewDone++ else reviewMissed++
        for (c in d.checkIns) {
            val slot = slots.getOrPut(c.slotTime) { Slot(checkpointTitle(c.label, c.slotTime)) }
            slot.name = checkpointTitle(c.label, c.slotTime) // the newest day's label wins (the list is oldest first)
            when (c.status) {
                Status.DONE -> slot.done++
                Status.SKIPPED -> slot.skipped++
                else -> slot.missed++
            }
        }
    }
    val checkpoints = buildList {
        add(CheckpointStat("plan", "Morning plan", planDone, planMissed, planSkipped))
        slots.forEach { (time, s) -> add(CheckpointStat(time.toString(), s.name, s.done, s.missed, s.skipped)) }
        add(CheckpointStat("review", "Evening review", reviewDone, reviewMissed, 0))
    }.filter { it.done + it.missed + it.skipped > 0 }
    val mostMissed = checkpoints.filter { it.missed > 0 }.withIndex()
        .sortedWith(compareByDescending<IndexedValue<CheckpointStat>> { it.value.missed }
            .thenBy { it.value.rate ?: 1.0 }.thenBy { it.index })
        .firstOrNull()?.value

    // Ratings.
    val reviews = active.mapNotNull { d -> d.review?.let { d.day.date to it.rating } }
    val trend = ratingTrend(period, span, reviews)

    // Weekdays.
    val weekdays = DayOfWeek.entries.map { weekday ->
        val onIt = active.filter { it.day.date.dayOfWeek == weekday }
        WeekdayStat(weekday, onIt.size, onIt.count { dayOutcome(it.day, it.checkIns, it.review) == DayOutcome.COMPLETE })
    }
    val rated = weekdays.filter { it.days > 0 }
    val best = rated.maxWithOrNull(compareBy<WeekdayStat> { it.rate }.thenByDescending { it.weekday.value })
    val worst = rated.minWithOrNull(compareBy<WeekdayStat> { it.rate }.thenBy { it.weekday.value })
    val differ = rated.size >= 2 && best != null && worst != null && best.rate != worst.rate

    // Tasks, and the rating on days the whole plan was done.
    val tasksTotal = active.sumOf { it.tasks.size }
    val tasksDone = active.sumOf { d -> d.tasks.count { it.done } }
    val withTasks = active.filter { it.tasks.isNotEmpty() && it.review != null }
    val planDoneRatings = withTasks.filter { d -> d.tasks.all { it.done } }.map { it.review!!.rating.toDouble() }
    val planNotDoneRatings = withTasks.filter { d -> !d.tasks.all { it.done } }.map { it.review!!.rating.toDouble() }

    val earned = ledger.count { it.reason == DiamondReason.EARNED && it.date in span.start..span.end }
    val used = ledger.count { it.reason == DiamondReason.USED && it.date in span.start..span.end }

    return PeriodStats(
        period = period,
        span = span,
        activeDays = active.size,
        completeDays = active.count { dayOutcome(it.day, it.checkIns, it.review) == DayOutcome.COMPLETE },
        skippedDays = skippedDays,
        holidayDays = holidayDays,
        noRecordDays = noRecordDays,
        checkpoints = checkpoints,
        mostMissed = mostMissed,
        totalMissed = checkpoints.sumOf { it.missed },
        averageRating = reviews.map { it.second.toDouble() }.averageOrNull(),
        ratingCount = reviews.size,
        ratingTrend = trend,
        weekdays = weekdays,
        bestWeekday = if (differ) best else null,
        worstWeekday = if (differ) worst else null,
        tasksTotal = tasksTotal,
        tasksDone = tasksDone,
        ratingPlanDone = planDoneRatings.averageOrNull(),
        daysPlanDone = planDoneRatings.size,
        ratingPlanNotDone = planNotDoneRatings.averageOrNull(),
        daysPlanNotDone = planNotDoneRatings.size,
        currentStreak = currentStreak,
        longestStreak = longestStreak,
        diamondsEarned = earned,
        diamondsUsed = used,
        diamondBalance = ledger.sumOf { it.change },
    )
}

/**
 * The rating trend: buckets of [StatsPeriod.bucketDays] days counted back from the end of [span], oldest first. The
 * oldest bucket is shorter when the period is not a whole number of buckets. A bucket without reviews has a null average.
 */
fun ratingTrend(period: StatsPeriod, span: DateSpan, reviews: List<Pair<LocalDate, Int>>): List<RatingPoint> {
    val points = ArrayList<RatingPoint>()
    var to = span.end
    while (!to.isBefore(span.start)) {
        val from = maxOf(span.start, to.minusDays((period.bucketDays - 1).toLong()))
        val inBucket = reviews.filter { it.first in from..to }.map { it.second.toDouble() }
        points.add(RatingPoint(from, to, inBucket.averageOrNull(), inBucket.size))
        to = from.minusDays(1)
    }
    return points.reversed()
}

/**
 * The longest run of COMPLETE days in the whole history, counted like the streak: SKIPPED, HOLIDAY and FROZEN days are
 * neutral, an INCOMPLETE day or a date with no record ends the run, and today does not end it while it is open.
 */
fun longestStreak(today: LocalDate, outcomes: Map<LocalDate, DayOutcome>): Int {
    val first = outcomes.keys.minOrNull() ?: return 0
    var best = 0
    var run = 0
    var date = first
    while (!date.isAfter(today)) {
        when (outcomes[date]) {
            DayOutcome.COMPLETE -> {
                run++
                if (run > best) best = run
            }
            DayOutcome.SKIPPED, DayOutcome.HOLIDAY, DayOutcome.FROZEN -> Unit
            DayOutcome.INCOMPLETE, null -> if (date != today) run = 0
        }
        date = date.plusDays(1)
    }
    return best
}

/** "5 of 7 tasks done", or "No tasks" when there are none. */
fun tasksDoneText(done: Int, total: Int): String = if (total == 0) "No tasks" else "$done of $total tasks done"

/** "83%" for 0.8333, or "-" for no value. */
fun percentText(rate: Double?): String = if (rate == null) "-" else "${Math.round(rate * 100)}%"

/** "4.2" for an average rating, or "-" for none. */
fun ratingText(value: Double?): String = if (value == null) "-" else String.format(Locale.ROOT, "%.1f", value)

private fun weekdayName(day: DayOfWeek): String =
    day.name.lowercase().replaceFirstChar { it.uppercase() }

/** The checkpoint as used in a sentence: "the morning plan", "the evening review", "the 15:00 check-in". */
private fun sentenceName(stat: CheckpointStat): String = when (stat.key) {
    "plan" -> "the morning plan"
    "review" -> "the evening review"
    else -> "the ${stat.key} check-in"
}

/** At least this many ordinary days are needed before an insight is given. */
const val MIN_DAYS_FOR_INSIGHT = 3

/** A rating gap of at least this much, with at least [MIN_DAYS_PER_SIDE] days on each side, is worth saying. */
const val RATING_GAP = 0.5
const val MIN_DAYS_PER_SIDE = 2

/**
 * The one line at the top of the Stats screen, chosen by simple rules, first match wins:
 * 1. fewer than [MIN_DAYS_FOR_INSIGHT] ordinary days: not enough days yet;
 * 2. a checkpoint missed at least twice: "You miss the 15:00 check-in most: 4 times this month";
 * 3. a rating gap of [RATING_GAP] between days the whole plan was done and days it was not;
 * 4. two weekdays that differ: the weakest weekday;
 * 5. nothing missed: "No missed checkpoints this week"; otherwise the single miss.
 */
fun insightLine(stats: PeriodStats): String {
    if (stats.activeDays < MIN_DAYS_FOR_INSIGHT) {
        return "Not enough finished days yet. Insights appear after $MIN_DAYS_FOR_INSIGHT days of use."
    }
    val missed = stats.mostMissed
    if (missed != null && missed.missed >= 2) {
        return "You miss ${sentenceName(missed)} most: ${missed.missed} times ${stats.period.phrase}"
    }
    val withPlan = stats.ratingPlanDone
    val without = stats.ratingPlanNotDone
    if (withPlan != null && without != null && stats.daysPlanDone >= MIN_DAYS_PER_SIDE &&
        stats.daysPlanNotDone >= MIN_DAYS_PER_SIDE && withPlan - without >= RATING_GAP
    ) {
        return "Your rating is higher on days you finish your plan: ${ratingText(withPlan)} against ${ratingText(without)}"
    }
    val worst = stats.worstWeekday
    if (worst != null) {
        return "${weekdayName(worst.weekday)} is your weakest day: ${worst.complete} of ${worst.days} complete"
    }
    if (stats.totalMissed == 0) return "No missed checkpoints ${stats.period.phrase}. Keep it up."
    return "You missed ${stats.totalMissed} checkpoint ${stats.period.phrase}: ${sentenceName(missed!!)}."
}
