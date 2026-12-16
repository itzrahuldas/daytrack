package com.example.daytrack.data

import java.time.LocalTime

/*
 * Pure data and functions: no Android. The whole daily schedule is one value, so a later phase can keep several
 * of them (for example weekday and weekend) and hand the right one to the alarm engine.
 */

/** One check-in time with a short name, such as 12:30 "Before lunch". An empty [label] means "show the time". */
data class CheckInSlot(val time: LocalTime, val label: String = "") {
    /** The slot as shown to the user: "Before lunch" or, with no label, "12:30". */
    fun displayName(): String = checkpointName(label, time)
}

/** "Before lunch" for a labelled slot, otherwise the "HH:mm" time. */
fun checkpointName(label: String, time: LocalTime): String = label.ifBlank { time.toString() }

/** "Before lunch (12:30)" for a labelled slot, otherwise "Check-in 12:30". */
fun checkpointTitle(label: String, time: LocalTime): String =
    if (label.isBlank()) "Check-in $time" else "$label ($time)"

/** Labels are one short line: no line breaks, no "|" (the storage separator), at most [MAX_LABEL_LENGTH] characters. */
fun cleanLabel(raw: String): String =
    raw.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim().take(MAX_LABEL_LENGTH)

const val MAX_LABEL_LENGTH = 30

/**
 * Everything that decides when the day's reminders happen.
 * The morning loop rings at [morningStart], then every [morningIntervalMinutes], while the time is before [morningCutoff].
 */
data class Schedule(
    val morningStart: LocalTime = LocalTime.of(9, 0),
    val morningIntervalMinutes: Int = 5,
    val morningCutoff: LocalTime = LocalTime.of(10, 30),
    val slots: List<CheckInSlot> = listOf(
        CheckInSlot(LocalTime.of(12, 30), "Before lunch"),
        CheckInSlot(LocalTime.of(15, 0), "After lunch"),
        CheckInSlot(LocalTime.of(19, 0), "Evening snacks"),
    ),
    val reviewTime: LocalTime = LocalTime.of(22, 0),
) {
    /** Slots sorted by time, one per time (the first one wins), labels cleaned. */
    fun normalizedSlots(): List<CheckInSlot> =
        slots.map { it.copy(label = cleanLabel(it.label)) }.distinctBy { it.time }.sortedBy { it.time }
}

/** Slots as text for DataStore: one "HH:mm|label" per line. */
fun encodeSlots(slots: List<CheckInSlot>): String =
    slots.joinToString("\n") { "${it.time}|${cleanLabel(it.label)}" }

/** The reverse of [encodeSlots]. Lines that are not a valid time are skipped. */
fun decodeSlots(raw: String): List<CheckInSlot> = raw.lines().mapNotNull { line ->
    val time = runCatching { LocalTime.parse(line.substringBefore('|').trim()) }.getOrNull() ?: return@mapNotNull null
    CheckInSlot(time, cleanLabel(line.substringAfter('|', "")))
}

/** Which of the two schedules a day uses. Stored as text (the enum name). */
enum class ScheduleKind { WEEKDAY, WEEKEND }

/** The default Weekend schedule: a slower morning, the same check-ins and review as the weekday. */
val DEFAULT_WEEKEND_SCHEDULE = Schedule(
    morningStart = LocalTime.of(10, 0),
    morningIntervalMinutes = 5,
    morningCutoff = LocalTime.of(11, 30),
)

/** Saturday and Sunday. */
val DEFAULT_WEEKEND_DAYS: Set<java.time.DayOfWeek> = setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY)

/** Which schedule [date] uses, given the days of the week that count as weekend. */
fun scheduleKindFor(date: java.time.LocalDate, weekendDays: Set<java.time.DayOfWeek>): ScheduleKind =
    if (date.dayOfWeek in weekendDays) ScheduleKind.WEEKEND else ScheduleKind.WEEKDAY

/**
 * A schedule as text, for the database snapshot and DataStore. First line: "start|interval|cutoff|review";
 * then one "HH:mm|label" line per check-in.
 */
fun encodeSchedule(schedule: Schedule): String {
    val head = "${schedule.morningStart}|${schedule.morningIntervalMinutes}|${schedule.morningCutoff}|${schedule.reviewTime}"
    return (listOf(head) + schedule.normalizedSlots().map { "${it.time}|${cleanLabel(it.label)}" }).joinToString("\n")
}

/** The reverse of [encodeSchedule], or null when the text is not a schedule. */
fun decodeSchedule(raw: String): Schedule? = runCatching {
    val lines = raw.lines()
    val head = lines.first().split('|')
    require(head.size == 4)
    Schedule(
        morningStart = LocalTime.parse(head[0]),
        morningIntervalMinutes = head[1].toInt(),
        morningCutoff = LocalTime.parse(head[2]),
        slots = decodeSlots(lines.drop(1).joinToString("\n")),
        reviewTime = LocalTime.parse(head[3]),
    )
}.getOrNull()

/** The earliest time of day at which anything of this schedule can ring. */
fun Schedule.firstReminderTime(): LocalTime {
    val times = mutableListOf(reviewTime)
    if (morningStart < morningCutoff) times += morningStart
    normalizedSlots().forEach { times += it.time }
    return times.min()
}

/** A holiday: every date from [start] to [end], both included. [note] is free text for the user. */
data class Holiday(val start: java.time.LocalDate, val end: java.time.LocalDate, val note: String = "") {
    operator fun contains(date: java.time.LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)

    /** The same holiday cut short so that it ended on [lastDay], or null if that leaves no day. */
    fun endedOn(lastDay: java.time.LocalDate): Holiday? =
        if (lastDay.isBefore(start)) null else copy(end = minOf(end, lastDay))
}

private val HOLIDAY_DATE_FORMAT: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)

/** "Holiday until Thu 24 Dec": shown on Today, the widget and the tile. */
fun holidayHeadline(end: java.time.LocalDate): String = "Holiday until ${end.format(HOLIDAY_DATE_FORMAT)}"
