package com.example.daytrack.alarm

import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.morningFireTimes
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.data.nextReminderEvent
import com.example.daytrack.util.toHHmm
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

/*
 * Pure functions: no Android, no database, no clock. The next-fire-time rules live here so they can be unit-tested.
 */

/** What an alarm is for. TEST_* types come from the Debug and Setup screens and ignore the database. */
enum class AlarmType {
    MORNING, MORNING_CUTOFF, CHECK_IN, CHECK_IN_SNOOZE, CHECK_IN_MISSED, REVIEW, TEST_MORNING, TEST_CHECK_IN, TEST_REVIEW;

    val isTest: Boolean get() = name.startsWith("TEST_")

    /** Morning alarms use setAlarmClock(); the rest use setExactAndAllowWhileIdle(). */
    val isMorning: Boolean get() = this == MORNING || this == TEST_MORNING
}

/** Fixed request codes, so an alarm can be replaced or cancelled later. */
object RequestCodes {
    const val MORNING = 100
    const val MORNING_CUTOFF = 101
    const val CHECK_IN_BASE = 200
    const val SNOOZE_BASE = 300
    const val REVIEW = 400
    const val TEST_MORNING = 900
    const val TEST_CHECK_IN = 901
    const val TEST_REVIEW = 902

    /** More check-in slots than this are ignored (codes 200..219 and 300..319). */
    const val MAX_SLOTS = 20

    fun checkIn(slotIndex: Int): Int = CHECK_IN_BASE + slotIndex

    /** The snooze chain of slot [slotIndex]: one alarm at a time, either the next snooze or the MISSED moment. */
    fun snooze(slotIndex: Int): Int = SNOOZE_BASE + slotIndex

    fun test(type: AlarmType): Int = when (type) {
        AlarmType.TEST_MORNING -> TEST_MORNING
        AlarmType.TEST_CHECK_IN -> TEST_CHECK_IN
        AlarmType.TEST_REVIEW -> TEST_REVIEW
        else -> throw IllegalArgumentException("$type is not a test alarm")
    }

    /**
     * Notification id for an alarm. Stable per item, so a new reminder replaces the old one.
     * Check-in alarms of one slot (first reminder, snoozes, MISSED) share one id, built from the time of day,
     * so it does not change when slots are added or removed. Check-in keys look like "13:00" or "13:00#2".
     */
    fun notificationId(type: AlarmType, key: String): Int = when (type) {
        AlarmType.MORNING, AlarmType.MORNING_CUTOFF -> MORNING
        AlarmType.REVIEW -> REVIEW
        AlarmType.CHECK_IN, AlarmType.CHECK_IN_SNOOZE, AlarmType.CHECK_IN_MISSED ->
            1000 + LocalTime.parse(key.substringBefore('#')).let { it.hour * 60 + it.minute }
        AlarmType.TEST_MORNING, AlarmType.TEST_CHECK_IN, AlarmType.TEST_REVIEW -> test(type)
    }
}

/**
 * One alarm that should be set. [key] is "HH:mm" for a check-in or its MISSED moment,
 * "HH:mm#k" for snooze reminder k, and "review" for the review.
 */
data class PlannedAlarm(
    val type: AlarmType,
    val requestCode: Int,
    val key: String,
    val triggerAt: Instant,
)

/**
 * The next moment [time] happens strictly after [now].
 * It is today only if [allowToday] is true and the time is still ahead; otherwise tomorrow.
 * "Strictly after" matters: an alarm that fires at exactly 13:00:00 must not schedule 13:00:00 again.
 */
fun nextFireTime(now: ZonedDateTime, time: LocalTime, allowToday: Boolean): ZonedDateTime {
    val today = now.toLocalDate()
    val todayAt = today.atTime(time).atZone(now.zone)
    return if (allowToday && todayAt.isAfter(now)) todayAt else today.plusDays(1).atTime(time).atZone(now.zone)
}

/**
 * The alarms that should exist right now.
 *
 * Which schedule counts: today's alarms use the schedule saved on today's row; every later alarm uses the schedule of
 * the next date that is not a holiday (so on Friday night the next alarms are Saturday's weekend times, and during a
 * holiday the next alarms are the first morning after it). Nothing is planned for a holiday date.
 *
 * Per check-in slot (sorted, so slot i has request code 200 + i):
 * - the first reminder: today if it is still ahead and today's item is open (PENDING, not paused),
 *   otherwise the same slot number of the next working date;
 * - while today's slot is open and has already started: its snooze chain (code 300 + i), which is the next
 *   snooze reminder or, after the last one, the MISSED moment. Nothing once the MISSED moment has passed.
 *
 * Plus one alarm for the evening review, the morning loop and the cut-off, on the same today-or-next-date rule.
 * "Paused" means Skip today or a holiday is on for today.
 */
fun planAlarms(now: ZonedDateTime, settings: Settings, today: DayState): List<PlannedAlarm> {
    val date = now.toLocalDate()
    val zone = now.zone
    val schedule = today.day.scheduleIn(settings)
    val paused = settings.isSkipToday(date) || today.day.daySkipped || settings.isHoliday(date)
    val nextDate = settings.firstWorkingDateFrom(date.plusDays(1))
    val next = settings.scheduleFor(nextDate)

    val todaySlots = schedule.normalizedSlots().map { it.time }.take(RequestCodes.MAX_SLOTS)
    val nextSlots = next.normalizedSlots().map { it.time }.take(RequestCodes.MAX_SLOTS)

    val checkIns = (0 until maxOf(todaySlots.size, nextSlots.size)).flatMap { index ->
        val todaySlot = todaySlots.getOrNull(index)
        val open = todaySlot != null &&
            today.checkIns.firstOrNull { it.slotTime == todaySlot }?.status == Status.PENDING && !paused
        val todayStart = if (open) date.atTime(todaySlot).atZone(zone) else null

        val first: PlannedAlarm? = when {
            todayStart != null && todayStart.isAfter(now) ->
                PlannedAlarm(AlarmType.CHECK_IN, RequestCodes.checkIn(index), todaySlot!!.toHHmm(), todayStart.toInstant())
            nextSlots.getOrNull(index) != null -> {
                val slot = nextSlots[index]
                PlannedAlarm(
                    AlarmType.CHECK_IN, RequestCodes.checkIn(index), slot.toHHmm(),
                    nextDate.atTime(slot).atZone(zone).toInstant(),
                )
            }
            else -> null
        }

        val chain = if (todayStart != null && !todayStart.isAfter(now)) {
            nextReminderEvent(now, todayStart, settings.snoozeMinutes, settings.maxSnoozes)
                // A chain never runs past midnight: at midnight the slot is MISSED anyway, and an alarm on
                // the next date would be mistaken for tomorrow's slot at the same time of day.
                ?.takeIf { it.at.toLocalDate() == date }
                ?.let { event ->
                    val key = todaySlot!!.toHHmm()
                    PlannedAlarm(
                        type = if (event.isMissed) AlarmType.CHECK_IN_MISSED else AlarmType.CHECK_IN_SNOOZE,
                        requestCode = RequestCodes.snooze(index),
                        key = if (event.isMissed) key else "$key#${event.number}",
                        triggerAt = event.at.toInstant(),
                    )
                }
        } else {
            null
        }
        listOfNotNull(first, chain)
    }

    val reviewToday = date.atTime(schedule.reviewTime).atZone(zone)
    val reviewAt = if (today.review == null && !paused && reviewToday.isAfter(now)) reviewToday
    else nextDate.atTime(next.reviewTime).atZone(zone)
    val review = PlannedAlarm(AlarmType.REVIEW, RequestCodes.REVIEW, REVIEW_KEY, reviewAt.toInstant())

    // The morning loop runs while the plan is PENDING and nothing pauses today. Outside that it waits for the next date.
    val planOpen = today.day.planStatus == Status.PENDING && !paused
    val morningToday = if (planOpen) {
        morningFireTimes(date, zone, schedule.morningStart, schedule.morningIntervalMinutes, schedule.morningCutoff)
            .firstOrNull { it.isAfter(now) }
    } else {
        null
    }
    val morningAt = morningToday
        ?: morningFireTimes(nextDate, zone, next.morningStart, next.morningIntervalMinutes, next.morningCutoff).firstOrNull()
    val morning = morningAt?.let {
        PlannedAlarm(AlarmType.MORNING, RequestCodes.MORNING, it.toLocalTime().toHHmm(), it.toInstant())
    }

    val cutoffToday = date.atTime(schedule.morningCutoff).atZone(zone)
    val cutoffAt = if (planOpen && cutoffToday.isAfter(now)) cutoffToday else nextDate.atTime(next.morningCutoff).atZone(zone)
    val cutoff = PlannedAlarm(AlarmType.MORNING_CUTOFF, RequestCodes.MORNING_CUTOFF, CUTOFF_KEY, cutoffAt.toInstant())

    return listOfNotNull(morning, cutoff) + checkIns + review
}

const val REVIEW_KEY = "review"
const val CUTOFF_KEY = "cutoff"
