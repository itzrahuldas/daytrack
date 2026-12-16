package com.example.daytrack.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime

/**
 * The single source of truth for days, check-ins and reviews.
 * The UI, receivers, workers and the widget all share one instance (created in AppContainer).
 */
class DayRepository(
    private val db: AppDatabase,
    private val settingsStore: SettingsStore,
    private val clock: Clock,
) {
    private val dayDao = db.dayDao()
    private val checkInDao = db.checkInDao()
    private val reviewDao = db.reviewDao()
    private val diamondDao = db.diamondDao()

    /**
     * Creates the [Day] row for [date] and one CheckIn per slot of the day's schedule, if they are missing.
     * Safe to call repeatedly. A [date] after today is ignored: no row is ever created for a day that has not come.
     *
     * The day records which schedule it uses (weekday or weekend) and keeps a copy. A changed schedule replaces that copy
     * only for today (and only while nothing has fired yet) and for future days, never for past days; while the copy
     * is replaced, untouched slots that are no longer in it are dropped and new ones are added.
     * On a skipped day new slots start SKIPPED; on a holiday they start HOLIDAY. A holiday also turns the PENDING
     * items of today and later days into HOLIDAY, and when a holiday is shortened or ended they become PENDING again,
     * except the ones whose time has already passed today.
     */
    suspend fun ensureDay(date: LocalDate) {
        val settings = settingsStore.settings.first()
        val now = ZonedDateTime.now(clock)
        val today = now.toLocalDate()
        // A day that has not come never gets a row: one would only exist because the phone's clock was ahead once.
        if (date.isAfter(today)) return
        db.withTransaction {
            val kind = settings.kindFor(date)
            val current = settings.scheduleOf(kind)
            val holiday = settings.isHoliday(date) && !date.isBefore(today)
            dayDao.insertIgnore(
                Day(
                    date = date,
                    planStatus = if (holiday) Status.HOLIDAY else Status.PENDING,
                    scheduleKind = kind,
                    scheduleSnapshot = encodeSchedule(current),
                ),
            )
            var day = checkNotNull(dayDao.get(date))
            val existing = checkInDao.getForDate(date)

            // Which schedule the day runs on.
            var schedule = day.scheduleIn(settings)
            if (day.scheduleSnapshot == null) {
                day = day.copy(scheduleSnapshot = encodeSchedule(schedule))
            } else if (nothingFiredYet(now, day, existing, schedule) &&
                (day.scheduleKind != kind || encodeSchedule(schedule) != encodeSchedule(current))
            ) {
                schedule = current
                day = day.copy(scheduleKind = kind, scheduleSnapshot = encodeSchedule(current))
            }

            // Holiday on or off for today and later days.
            if (!date.isBefore(today)) {
                val futureDate = date.isAfter(today)
                if (holiday) {
                    if (day.planStatus == Status.PENDING) day = day.copy(planStatus = Status.HOLIDAY)
                    existing.filter { it.status == Status.PENDING }.forEach { checkInDao.update(it.copy(status = Status.HOLIDAY)) }
                } else {
                    val planOpensAgain = futureDate || now.isBefore(date.atTime(schedule.morningCutoff).atZone(now.zone))
                    if (day.planStatus == Status.HOLIDAY && planOpensAgain) day = day.copy(planStatus = Status.PENDING)
                    existing.filter { it.status == Status.HOLIDAY && (futureDate || it.slotTime.isAfter(now.toLocalTime())) }
                        .forEach { checkInDao.update(it.copy(status = Status.PENDING)) }
                }
            }
            dayDao.update(day)

            val slots = schedule.normalizedSlots()
            val wanted = slots.map { it.time }.toSet()
            existing
                .filter {
                    it.slotTime !in wanted && (it.status == Status.PENDING || it.status == Status.HOLIDAY) &&
                        it.photoPath == null && it.snoozeCount == 0
                }
                .forEach { checkInDao.delete(it.id) }
            // Today's rows follow a renamed slot. Past days keep the name they had.
            if (!date.isBefore(today)) {
                val labels = slots.associate { it.time to it.label }
                existing.filter { it.slotTime in wanted && it.label != labels[it.slotTime] }
                    .forEach { checkInDao.update(it.copy(label = labels.getValue(it.slotTime))) }
            }
            val startStatus = when {
                day.daySkipped -> Status.SKIPPED
                holiday -> Status.HOLIDAY
                else -> Status.PENDING
            }
            checkInDao.insertIgnore(buildCheckIns(date, slots).map { it.copy(status = startStatus) })
        }
    }

    /** The schedule the day [date] runs on (its saved copy, or the current one of its kind if it has no row yet). */
    suspend fun scheduleOf(date: LocalDate): Schedule {
        val settings = settingsStore.settings.first()
        return dayDao.get(date)?.scheduleIn(settings) ?: settings.scheduleFor(date)
    }

    /**
     * Makes sure every date of the holiday up to [today] has a day row with the status HOLIDAY, so that a holiday
     * day with no alarm and no app start still counts as a holiday (and not as a gap) in the streak and History.
     * Never changes a day that already has a row.
     */
    suspend fun materializeHolidays(today: LocalDate) {
        val settings = settingsStore.settings.first()
        val holiday = settings.holiday ?: return
        val last = minOf(holiday.end, today.minusDays(1))
        var date = holiday.start
        var guard = 0
        while (!date.isAfter(last) && guard++ < MAX_HOLIDAY_DAYS) {
            if (dayDao.get(date) == null) {
                val kind = settings.kindFor(date)
                dayDao.insertIgnore(
                    Day(
                        date = date,
                        planStatus = Status.HOLIDAY,
                        scheduleKind = kind,
                        scheduleSnapshot = encodeSchedule(settings.scheduleOf(kind)),
                    ),
                )
            }
            date = date.plusDays(1)
        }
    }

    /** Saves the holiday (or removes it with null) and brings today's rows in line. Re-plan the alarms afterwards. */
    suspend fun setHoliday(holiday: Holiday?, today: LocalDate) {
        settingsStore.setHoliday(holiday)
        materializeHolidays(today)
        ensureDay(today)
    }

    /**
     * "End holiday now": the holiday stops after yesterday. Past holiday days keep their HOLIDAY rows; today's
     * items that have not started yet become PENDING again. Re-plan the alarms afterwards.
     */
    suspend fun endHolidayNow(today: LocalDate) {
        materializeHolidays(today)
        val holiday = settingsStore.settings.first().holiday ?: return
        settingsStore.setHoliday(holiday.endedOn(today.minusDays(1)))
        ensureDay(today)
    }

    /**
     * Closes every day before [today]: PENDING plans and check-ins become MISSED, past holiday days get their HOLIDAY
     * rows, and the diamond rules run over the finished days in date order (see [planDiamonds]). The ledger is a pure
     * function of the day history, so running this again, late, or after a restored backup gives the same ledger.
     */
    suspend fun finalizePastDays(today: LocalDate) {
        materializeHolidays(today)
        db.withTransaction {
            dayDao.markPastPlansMissed(today)
            checkInDao.markPastMissed(today)
            reconcileDiamonds(today)
        }
    }

    /** Brings the stored diamond ledger in line with the rules for every finished day (all dates before [today]). */
    private suspend fun reconcileDiamonds(today: LocalDate) {
        val yesterday = today.minusDays(1)
        val plan = planDiamonds(outcomesUpTo(yesterday), yesterday)
        val change = ledgerChange(diamondDao.all(), plan, clock.instant())
        change.delete.forEach { diamondDao.delete(it.id) }
        change.insert.forEach { diamondDao.insertIgnore(it) }
    }

    /** How every recorded day up to [date] counts, before any diamond is used (no FROZEN yet). */
    private suspend fun outcomesUpTo(date: LocalDate): Map<LocalDate, DayOutcome> {
        val days = dayDao.getUpTo(date)
        val checkIns = checkInDao.getUpTo(date).groupBy { it.date }
        val reviews = reviewDao.getUpTo(date).associateBy { it.date }
        return days.associate { day ->
            day.date to dayOutcome(day, checkIns[day.date].orEmpty(), reviews[day.date])
        }
    }

    /** True while a diamond saved [date] (a USED row in the ledger). */
    fun observeFrozen(date: LocalDate): Flow<Boolean> = diamondDao.observeUsedBetween(date, date).map { it.isNotEmpty() }

    /** Live diamond balance: the sum of the ledger. */
    fun observeDiamonds(): Flow<Int> = diamondDao.observeBalance()

    /** The whole ledger, newest first, for the Diamonds screen. */
    fun observeLedger(): Flow<List<DiamondEntry>> = diamondDao.observeAll()

    /**
     * Live view of one day: the day, its check-ins sorted by time, and its review.
     * Creates the day first if it does not exist yet.
     */
    fun observeDay(date: LocalDate): Flow<DayState> = flow {
        ensureDay(date)
        emitAll(
            combine(
                dayDao.observe(date),
                checkInDao.observeForDate(date),
                reviewDao.observe(date),
            ) { day, checkIns, review -> day?.let { DayState(it, checkIns, review) } }
                .filterNotNull(),
        )
    }

    /**
     * Live view of a day that is already in the database, or null if there is no record for it.
     * Unlike [observeDay] it never creates a day, so looking at an old date in History changes nothing.
     */
    fun observeExistingDay(date: LocalDate): Flow<DayState?> = combine(
        dayDao.observe(date),
        checkInDao.observeForDate(date),
        reviewDao.observe(date),
    ) { day, checkIns, review -> day?.let { DayState(it, checkIns, review) } }

    /**
     * Live category of every recorded day of [month] (days with no record are absent), for the History calendar.
     * [today] decides whether an empty day is still open or already missed.
     */
    fun observeMonth(month: YearMonth, today: LocalDate): Flow<Map<LocalDate, DayCategory>> = combine(
        dayDao.observeBetween(month.atDay(1), month.atEndOfMonth()),
        checkInDao.observeBetween(month.atDay(1), month.atEndOfMonth()),
        reviewDao.observeBetween(month.atDay(1), month.atEndOfMonth()),
        diamondDao.observeUsedBetween(month.atDay(1), month.atEndOfMonth()),
    ) { days, checkIns, reviews, frozen ->
        val checkInsByDate = checkIns.groupBy { it.date }
        val reviewsByDate = reviews.associateBy { it.date }
        val frozenDates = frozen.toSet()
        val categories = days.associate { day ->
            day.date to dayCategory(day, checkInsByDate[day.date].orEmpty(), reviewsByDate[day.date], today, day.date in frozenDates)
        }
        // A day with no record at all can still have been saved by a diamond.
        categories + frozenDates.filter { it !in categories }.associateWith { DayCategory.FROZEN }
    }

    /**
     * Stores the plan photo path for [date] and marks the plan DONE. [source] says where the photo came from and
     * [capturedAt] when it was taken (null means now, which is right for a camera photo).
     */
    suspend fun savePlanPhoto(
        date: LocalDate,
        photoPath: String,
        source: PhotoSource = PhotoSource.CAMERA,
        capturedAt: Instant? = null,
    ) {
        ensureDay(date)
        val day = checkNotNull(dayDao.get(date))
        val now = clock.instant()
        dayDao.update(
            day.copy(
                planPhotoPath = photoPath,
                planSavedAt = now,
                planStatus = Status.DONE,
                planSource = source,
                planCapturedAt = capturedAt ?: now,
            ),
        )
    }

    /**
     * Stores the photo for a check-in and marks it DONE (also works for a MISSED slot on the same day).
     * [source] and [capturedAt] are as for [savePlanPhoto].
     */
    suspend fun saveCheckInPhoto(
        checkInId: Long,
        photoPath: String,
        source: PhotoSource = PhotoSource.CAMERA,
        capturedAt: Instant? = null,
    ) {
        val item = checkInDao.get(checkInId) ?: return
        val now = clock.instant()
        checkInDao.update(
            item.copy(
                photoPath = photoPath,
                doneAt = now,
                status = Status.DONE,
                photoSource = source,
                photoCapturedAt = capturedAt ?: now,
            ),
        )
    }

    /** All check-ins of [date], sorted by time. */
    suspend fun checkInsOf(date: LocalDate): List<CheckIn> = checkInDao.getForDate(date)

    /** One check-in by id, or null if it no longer exists (for example its slot was removed in Settings). */
    suspend fun checkIn(checkInId: Long): CheckIn? = checkInDao.get(checkInId)

    /**
     * Marks a check-in SKIPPED: no more reminders for it. Only a PENDING check-in can be skipped, so a late tap on an
     * old notification cannot turn a DONE or MISSED slot into SKIPPED. Returns true if it changed.
     */
    suspend fun skipCheckIn(checkInId: Long): Boolean {
        val item = checkInDao.get(checkInId) ?: return false
        if (item.status != Status.PENDING) return false
        checkInDao.update(item.copy(status = Status.SKIPPED))
        return true
    }

    /** Remembers that snooze reminder number [count] was sent for a check-in. */
    suspend fun recordSnooze(checkInId: Long, count: Int) {
        val item = checkInDao.get(checkInId) ?: return
        checkInDao.update(item.copy(snoozeCount = count))
    }

    /** Marks a check-in MISSED if it is still PENDING. Returns true if it changed. */
    suspend fun markCheckInMissed(checkInId: Long): Boolean {
        val item = checkInDao.get(checkInId) ?: return false
        if (item.status != Status.PENDING) return false
        checkInDao.update(item.copy(status = Status.MISSED))
        return true
    }

    /** Marks the plan of [date] MISSED if it is still PENDING (the morning cut-off passed). Returns true if it changed. */
    suspend fun markPlanMissed(date: LocalDate): Boolean {
        val day = dayDao.get(date) ?: return false
        if (day.planStatus != Status.PENDING) return false
        dayDao.update(day.copy(planStatus = Status.MISSED))
        return true
    }

    /**
     * Marks today's plan MISSED once the morning cut-off time has passed and it is still PENDING.
     * Time-based like [expireOverdueCheckIns], so it also catches up after the phone was off.
     */
    suspend fun expireOverduePlan(now: ZonedDateTime): Boolean {
        val date = now.toLocalDate()
        val cutoff = scheduleOf(date).morningCutoff
        if (now.isBefore(date.atTime(cutoff).atZone(now.zone))) return false
        return markPlanMissed(date)
    }

    /**
     * Marks today's PENDING check-ins MISSED once their MISSED moment has passed
     * (slot + (maxSnoozes + 1) x snoozeMinutes) and returns the ones that changed.
     * This is time-based, so it also catches up after the phone was off or an alarm was late.
     */
    suspend fun expireOverdueCheckIns(now: ZonedDateTime): List<CheckIn> {
        val settings = settingsStore.settings.first()
        val overdue = checkInDao.getForDate(now.toLocalDate()).filter {
            it.status == Status.PENDING &&
                !now.isBefore(
                    missedMoment(now.toLocalDate().atTime(it.slotTime).atZone(now.zone), settings.snoozeMinutes, settings.maxSnoozes),
                )
        }
        overdue.forEach { checkInDao.update(it.copy(status = Status.MISSED)) }
        return overdue
    }

    /** Saves (or overwrites) the evening review for [date]. [rating] must be 1 to 5. */
    suspend fun saveReview(date: LocalDate, rating: Int, wentWell: String, slipped: String, notes: String) {
        require(rating in 1..5) { "rating must be 1..5, was $rating" }
        ensureDay(date)
        reviewDao.upsert(Review(date, rating, wentWell, slipped, notes, clock.instant()))
    }

    /**
     * Turns "Skip today" on or off for [date].
     * On: today's PENDING plan and check-ins become SKIPPED and the day no longer affects the streak.
     * Off: the flag is cleared; items already marked SKIPPED stay SKIPPED.
     */
    suspend fun setSkipToday(date: LocalDate, skip: Boolean) {
        if (skip) {
            ensureDay(date)
            db.withTransaction {
                val day = checkNotNull(dayDao.get(date))
                dayDao.update(
                    day.copy(
                        daySkipped = true,
                        planStatus = if (day.planStatus == Status.PENDING) Status.SKIPPED else day.planStatus,
                    ),
                )
                checkInDao.skipPending(date)
            }
            settingsStore.setSkipTodayDate(date)
        } else {
            dayDao.get(date)?.let { dayDao.update(it.copy(daySkipped = false)) }
            settingsStore.setSkipTodayDate(null)
        }
    }

    /**
     * Current streak as of [today]: see [streak] for the rules. Days that a diamond saved (the USED rows of the
     * ledger) are neutral: they keep the streak alive and add nothing.
     */
    suspend fun streak(today: LocalDate): Int {
        val frozen = diamondDao.all().filter { it.reason == DiamondReason.USED }.map { it.date }
        return streak(today, withFrozenDays(outcomesUpTo(today), frozen))
    }

    /** The streak as of [today] together with the diamonds in hand, the same numbers on Today and the widget. */
    suspend fun streakInfo(today: LocalDate): StreakInfo = StreakInfo(streak(today), diamondDao.balance())

    /** The newest [limit] diary photos (plan and check-in), newest first. Used by the OCR test page. */
    suspend fun latestPhotos(limit: Int): List<com.example.daytrack.ocr.DiaryPhoto> =
        com.example.daytrack.ocr.latestPhotos(dayDao.latestWithPhoto(limit), checkInDao.latestWithPhoto(limit), limit)

    /**
     * The numbers of the Stats screen for [period] as seen on [today] (see [com.example.daytrack.stats.computeStats]):
     * the finished days up to yesterday, read once.
     */
    suspend fun stats(period: com.example.daytrack.stats.StatsPeriod, today: LocalDate): com.example.daytrack.stats.PeriodStats {
        val span = com.example.daytrack.stats.periodSpan(period, today)
        val days = dayDao.getUpTo(span.end).filter { !it.date.isBefore(span.start) }
        val checkIns = checkInDao.getBetween(span.start, span.end).groupBy { it.date }
        val reviews = reviewDao.getUpTo(span.end).associateBy { it.date }
        val tasks = db.planTaskDao().getBetween(span.start, span.end).groupBy { it.date }
        val history = days.map { com.example.daytrack.stats.StatsDay(it, checkIns[it.date].orEmpty(), reviews[it.date], tasks[it.date].orEmpty()) }
        val ledger = diamondDao.all()
        val frozen = ledger.filter { it.reason == DiamondReason.USED }.map { it.date }
        val outcomes = withFrozenDays(outcomesUpTo(today), frozen)
        return com.example.daytrack.stats.computeStats(
            period = period,
            today = today,
            history = history,
            firstRecorded = dayDao.firstDate(),
            ledger = ledger,
            currentStreak = streak(today, outcomes),
            longestStreak = com.example.daytrack.stats.longestStreak(today, outcomes),
        )
    }

    /** The last 7 days up to [today] (today included) with the schedule each used, for the consistency score. */
    suspend fun scoredWeek(today: LocalDate, settings: Settings): List<com.example.daytrack.stats.ScoredDay> {
        val start = today.minusDays(6)
        val days = dayDao.getUpTo(today).filter { !it.date.isBefore(start) }
        val checkIns = checkInDao.getBetween(start, today).groupBy { it.date }
        return days.map { com.example.daytrack.stats.ScoredDay(it, checkIns[it.date].orEmpty(), it.scheduleIn(settings)) }
    }

    /** The whole ledger, oldest first, read once. */
    suspend fun ledger(): List<DiamondEntry> = diamondDao.all()

    /**
     * Debug only: writes fake history days from [pattern] (see [parseFakePattern]), the last letter being yesterday,
     * and remembers their dates so [removeFakeDays] can delete them. A date that already has a real record is left
     * alone. Runs the diamond rules afterwards. Returns how many days were written, or null if the pattern is invalid.
     */
    suspend fun addFakeDays(pattern: String, today: LocalDate): Int? {
        val plan = parseFakePattern(pattern, today.minusDays(1)) ?: return null
        val settings = settingsStore.settings.first()
        val written = LinkedHashSet<LocalDate>()
        db.withTransaction {
            for ((date, kind) in plan) {
                if (dayDao.get(date) != null) continue
                val schedule = settings.scheduleFor(date)
                val slots = schedule.normalizedSlots()
                val done = kind == FakeKind.COMPLETE
                val stamp = date.atTime(12, 0).atZone(clock.zone).toInstant()
                val status = when (kind) {
                    FakeKind.COMPLETE -> Status.DONE
                    FakeKind.INCOMPLETE -> Status.MISSED
                    FakeKind.HOLIDAY -> Status.HOLIDAY
                    FakeKind.SKIPPED -> Status.SKIPPED
                    FakeKind.NONE -> Status.MISSED
                }
                dayDao.insertIgnore(
                    Day(
                        date = date,
                        planStatus = status,
                        daySkipped = kind == FakeKind.SKIPPED,
                        planSavedAt = if (done) stamp else null,
                        scheduleKind = settings.kindFor(date),
                        scheduleSnapshot = encodeSchedule(schedule),
                    ),
                )
                checkInDao.insertIgnore(
                    buildCheckIns(date, slots).map {
                        it.copy(status = if (done) Status.DONE else status, doneAt = if (done) stamp else null)
                    },
                )
                // Rating 3, 4 or 5 by the day of the month, so the rating trend has something to show.
                if (done) reviewDao.upsert(Review(date, 3 + date.dayOfMonth % 3, "fake", "fake", "Fake day from the Debug screen", stamp))
                // Four fake plan tasks: all done on a complete day, only the first on a bad day.
                if (kind == FakeKind.COMPLETE || kind == FakeKind.INCOMPLETE) {
                    repeat(FAKE_TASKS) { i ->
                        db.planTaskDao().insert(
                            PlanTask(date = date, text = "Fake task ${i + 1}", position = i, done = done || i == 0, source = TaskSource.MANUAL),
                        )
                    }
                }
                written.add(date)
            }
        }
        settingsStore.setFakeDays(settings.fakeDays + written)
        finalizePastDays(today)
        return written.size
    }

    /** Debug only: deletes the fake days made by [addFakeDays] (their check-ins and reviews go with them), then re-runs the diamond rules. */
    suspend fun removeFakeDays(today: LocalDate): Int {
        val fake = settingsStore.settings.first().fakeDays
        db.withTransaction { fake.forEach { dayDao.delete(it) } }
        settingsStore.setFakeDays(emptySet())
        finalizePastDays(today)
        return fake.size
    }

    private companion object {
        const val FAKE_TASKS = 4

        /** A holiday longer than this many days is not filled in day by day. */
        const val MAX_HOLIDAY_DAYS = 400
    }
}
