package com.example.daytrack.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/*
 * Streak freeze diamonds (Phase 12). Pure functions: no Android, no database, no clock. They are unit-tested on the JVM.
 *
 * The whole ledger is a pure function of the day history, so a late app start, a restored backup or a removed fake day
 * always gives the same result: the app computes the plan again and brings the stored ledger in line with it.
 */

/** Complete days in a row (frozen, skipped and holiday days not counted) that earn one diamond. */
const val DAYS_PER_DIAMOND = 10

/** Most diamonds that may be used in one calendar month (the month of the bad day). */
const val MAX_USES_PER_MONTH = 2

/** The diamonds earned and used over a history: [earned] and [used] are dates, in date order. */
data class DiamondPlan(val earned: List<LocalDate>, val used: List<LocalDate>) {
    /** Diamonds in hand after the whole history. */
    val balance: Int get() = earned.size - used.size
}

/**
 * Walks the finished days in date order and decides where diamonds are earned and used.
 *
 * - A COMPLETE day adds 1 to the run. Every [DAYS_PER_DIAMOND]th complete day of a run earns a diamond.
 * - A SKIPPED or HOLIDAY day changes nothing.
 * - An INCOMPLETE day, or a date with no record, is a bad day. If the run is alive (at least one complete day since
 *   the last break), a diamond is in hand and fewer than [MAX_USES_PER_MONTH] were used in that day's month, a diamond
 *   is used: the day is frozen and the run goes on unchanged. Otherwise the run ends.
 * - Earned diamonds survive a broken streak. There is no cap.
 *
 * [outcomes] holds the finished days (it may also hold FROZEN, which is read as INCOMPLETE); the walk starts at the
 * oldest date in it and ends at [lastFinished], normally yesterday.
 */
fun planDiamonds(outcomes: Map<LocalDate, DayOutcome>, lastFinished: LocalDate): DiamondPlan {
    val first = outcomes.keys.filter { !it.isAfter(lastFinished) }.minOrNull() ?: return DiamondPlan(emptyList(), emptyList())
    val earned = ArrayList<LocalDate>()
    val used = ArrayList<LocalDate>()
    val usedPerMonth = HashMap<YearMonth, Int>()
    var run = 0
    var balance = 0
    var date = first
    while (!date.isAfter(lastFinished)) {
        when (outcomes[date]) {
            DayOutcome.COMPLETE -> {
                run++
                if (run % DAYS_PER_DIAMOND == 0) {
                    earned.add(date)
                    balance++
                }
            }
            DayOutcome.SKIPPED, DayOutcome.HOLIDAY -> Unit
            DayOutcome.INCOMPLETE, DayOutcome.FROZEN, null -> {
                val month = YearMonth.from(date)
                val usesThisMonth = usedPerMonth[month] ?: 0
                if (run >= 1 && balance >= 1 && usesThisMonth < MAX_USES_PER_MONTH) {
                    used.add(date)
                    balance--
                    usedPerMonth[month] = usesThisMonth + 1
                } else {
                    run = 0
                }
            }
        }
        date = date.plusDays(1)
    }
    return DiamondPlan(earned, used)
}

/** [outcomes] with every date in [frozenDates] turned into FROZEN. The streak and History read frozen days from here. */
fun withFrozenDays(outcomes: Map<LocalDate, DayOutcome>, frozenDates: Collection<LocalDate>): Map<LocalDate, DayOutcome> {
    if (frozenDates.isEmpty()) return outcomes
    val result = HashMap(outcomes)
    frozenDates.forEach { result[it] = DayOutcome.FROZEN }
    return result
}

/** What has to change in the stored ledger to match a plan. */
data class LedgerChange(val delete: List<DiamondEntry>, val insert: List<DiamondEntry>)

/**
 * Compares the stored ledger with [plan]. Rows that match (same date and reason) are kept as they are, so their
 * createdAt stays; stale or duplicate rows are deleted and missing rows are inserted with [now].
 * Running it again after applying the change gives an empty change.
 */
fun ledgerChange(stored: List<DiamondEntry>, plan: DiamondPlan, now: Instant): LedgerChange {
    val wanted = plan.earned.map { it to DiamondReason.EARNED } + plan.used.map { it to DiamondReason.USED }
    val wantedSet = wanted.toSet()
    val seen = HashSet<Pair<LocalDate, DiamondReason>>()
    val delete = ArrayList<DiamondEntry>()
    for (row in stored) {
        val key = row.date to row.reason
        val rightChange = row.change == if (row.reason == DiamondReason.EARNED) 1 else -1
        if (key in wantedSet && rightChange && seen.add(key)) continue
        delete.add(row)
    }
    val insert = wanted.filter { it !in seen }.map { (date, reason) ->
        DiamondEntry(
            date = date,
            change = if (reason == DiamondReason.EARNED) 1 else -1,
            reason = reason,
            createdAt = now,
        )
    }
    return LedgerChange(delete, insert)
}

/** The diamonds in hand: the sum of the ledger. */
fun diamondBalance(ledger: List<DiamondEntry>): Int = ledger.sumOf { it.change }

/** Diamonds that may still be used in the month of [date]: [MAX_USES_PER_MONTH] minus the ones used that month. */
fun usesLeftInMonth(ledger: List<DiamondEntry>, date: LocalDate): Int {
    val month = YearMonth.from(date)
    val used = ledger.count { it.reason == DiamondReason.USED && YearMonth.from(it.date) == month }
    return (MAX_USES_PER_MONTH - used).coerceAtLeast(0)
}

/** How many more complete days in a row the next diamond needs, from 1 to [DAYS_PER_DIAMOND]. */
fun daysToNextDiamond(streak: Int): Int = DAYS_PER_DIAMOND - streak.coerceAtLeast(0) % DAYS_PER_DIAMOND

/** "1 day" or "12 days". */
fun daysText(count: Int): String = if (count == 1) "1 day" else "$count days"

/** "1 diamond" or "2 diamonds". */
fun diamondsText(count: Int): String = if (count == 1) "1 diamond" else "$count diamonds"

/** The words that follow the big streak number on Today, for example "days, 2 diamonds". */
fun streakCaption(streak: Int, diamonds: Int): String = "${if (streak == 1) "day" else "days"}, ${diamondsText(diamonds)}"

/** The streak line for Today and the widget, for example "12 days, 2 diamonds". */
fun streakText(streak: Int, diamonds: Int): String = "$streak ${streakCaption(streak, diamonds)}"

/** "Yesterday was saved with a diamond. 1 use left this month." Names the date when it was not yesterday. */
fun savedNoticeText(date: LocalDate, today: LocalDate, usesLeft: Int): String {
    val whose = if (date == today.minusDays(1)) "Yesterday" else date.toString()
    val left = if (usesLeft == 1) "1 use left this month." else "$usesLeft uses left this month."
    return "$whose was saved with a diamond. $left"
}

/** One diamond notification that is due: [kind] EARNED or USED for [date]. */
data class DiamondNotice(val kind: DiamondReason, val date: LocalDate, val title: String, val text: String)

/**
 * The diamond notifications to post at the first alarm of [today]: one for each diamond earned and each day saved
 * on a date after [through] (the last day already announced) up to yesterday, and not older than a week.
 * Returns nothing once yesterday has been announced, so the first alarm of the day posts them and the rest do not.
 */
fun dueDiamondNotices(ledger: List<DiamondEntry>, today: LocalDate, through: LocalDate?): List<DiamondNotice> {
    val yesterday = today.minusDays(1)
    if (through != null && !through.isBefore(yesterday)) return emptyList()
    val oldest = yesterday.minusDays(6)
    val from = if (through != null && through.plusDays(1).isAfter(oldest)) through.plusDays(1) else oldest
    return ledger
        .filter { !it.date.isBefore(from) && !it.date.isAfter(yesterday) }
        .sortedWith(compareBy({ it.date }, { it.reason }))
        .map {
            if (it.reason == DiamondReason.EARNED) {
                DiamondNotice(
                    it.reason, it.date, "You earned a diamond",
                    "$DAYS_PER_DIAMOND complete days in a row. That makes ${diamondsText(diamondBalance(ledger.filter { row -> !row.date.isAfter(it.date) }))}.",
                )
            } else {
                DiamondNotice(it.reason, it.date, "Streak saved", savedNoticeText(it.date, today, usesLeftInMonth(ledger, it.date)))
            }
        }
}

/** The streak and the diamonds in hand, as one value for Today and the widget. */
data class StreakInfo(val streak: Int, val diamonds: Int) {
    val text: String get() = streakText(streak, diamonds)
    val caption: String get() = streakCaption(streak, diamonds)
}

/** What a fake history day (Debug only) looks like. */
enum class FakeKind { COMPLETE, INCOMPLETE, SKIPPED, HOLIDAY, NONE }

/**
 * Reads a fake history pattern: one letter per day, oldest first, the last letter being [lastDate].
 * C complete, X bad (a missed day), S skipped, H holiday, "." or "-" no record. Spaces are ignored.
 * Returns null if another character is found. NONE days are left out of the result.
 */
fun parseFakePattern(pattern: String, lastDate: LocalDate): Map<LocalDate, FakeKind>? {
    val letters = pattern.filter { !it.isWhitespace() }
    if (letters.isEmpty() || letters.length > MAX_FAKE_DAYS) return null
    val result = LinkedHashMap<LocalDate, FakeKind>()
    letters.forEachIndexed { index, letter ->
        val kind = when (letter.uppercaseChar()) {
            'C' -> FakeKind.COMPLETE
            'X' -> FakeKind.INCOMPLETE
            'S' -> FakeKind.SKIPPED
            'H' -> FakeKind.HOLIDAY
            '.', '-' -> FakeKind.NONE
            else -> return null
        }
        if (kind != FakeKind.NONE) result[lastDate.minusDays((letters.length - 1 - index).toLong())] = kind
    }
    return result
}

/** The longest fake pattern the Debug screen accepts. */
const val MAX_FAKE_DAYS = 120
