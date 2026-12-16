package com.example.daytrack.ocr

/*
 * Pure functions: turn the text read from a plan photo into task lines. No Android, no database.
 */

/** Most tasks taken from one photo; a page with more lines is cut here. */
const val MAX_PLAN_TASKS = 60

private const val MAX_TASK_LENGTH = 200

/** "9", "9:30", "9.30", "9am", "9:30 pm", "9-10", "9:00 - 10:30", "9 to 10". Only a time, nothing else. */
private val TIME_ONLY = Regex(
    "^\\d{1,2}([:.]\\d{2})?\\s*(am|pm)?(\\s*(-|\\u2013|\\u2014|to|till|until)\\s*\\d{1,2}([:.]\\d{2})?\\s*(am|pm)?)?$",
    RegexOption.IGNORE_CASE,
)

/** A bullet, a tick box or a list number at the start of a line: "- ", "* ", "[ ] ", "[x] ", "1. ", "2) ". */
private val LEADING_MARK = Regex(
    "^(?:[-*\\u2022\\u00B7\\u25AA\\u25E6\\u2013\\u2014]+\\s*|\\[\\s?[xX]?\\s?]\\s*|\\(?\\d{1,2}[.)]\\s+)",
)

/**
 * Splits the recognized text of a plan photo into tasks: one per line, in order.
 * Empty lines and lines that are only a time (or only symbols) are dropped, a leading bullet or list number is removed,
 * long lines are cut, repeats (ignoring case) are kept once, and at most [MAX_PLAN_TASKS] are returned.
 * A line such as "9:00 Study DSA" stays whole.
 */
fun splitPlanTasks(text: String): List<String> {
    val seen = HashSet<String>()
    val tasks = ArrayList<String>()
    for (raw in text.split('\n')) {
        var line = raw.replace('\r', ' ').trim()
        line = LEADING_MARK.replace(line, "").trim()
        if (line.isEmpty()) continue
        if (line.none { it.isLetterOrDigit() }) continue
        if (TIME_ONLY.matches(line)) continue
        if (line.length > MAX_TASK_LENGTH) line = line.take(MAX_TASK_LENGTH).trim()
        if (!seen.add(line.lowercase())) continue
        tasks.add(line)
        if (tasks.size >= MAX_PLAN_TASKS) break
    }
    return tasks
}
