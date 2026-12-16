package com.example.daytrack.ocr

/*
 * Pure functions for the diary search and for storing recognized lines. No Android, no database.
 */

private val WORD = Regex("[\\p{L}\\p{M}\\p{N}]+")

/** The words of a search box entry: letters (with their accents and marks) and digits, lower case. "DSA, study!" gives [dsa, study]. */
fun searchWords(input: String): List<String> = WORD.findAll(input).map { it.value.lowercase() }.toList()

/**
 * Turns what was typed into an SQLite FTS4 MATCH expression: every word is a prefix ("dsa" also finds "dsa2"), and all
 * words must appear. Words are quoted, so typing OR, AND, NOT or NEAR cannot break the query. Returns null when the
 * entry has no word.
 */
fun ftsQuery(input: String): String? {
    val words = searchWords(input)
    if (words.isEmpty()) return null
    return words.joinToString(" ") { "\"$it*\"" }
}

/**
 * The line to show under a search hit: the first line that has every searched word, else the first line that has any,
 * else the first non-blank line, else an empty text. Matching ignores case.
 */
fun matchingLine(lines: List<String>, input: String): String {
    val words = searchWords(input)
    val lower = lines.map { it.lowercase() }
    val all = lower.indexOfFirst { line -> words.isNotEmpty() && words.all { it in line } }
    if (all >= 0) return lines[all].trim()
    val any = lower.indexOfFirst { line -> words.any { it in line } }
    if (any >= 0) return lines[any].trim()
    return lines.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}

/** The recognized lines as a JSON array of strings, for example ["Study DSA","Gym"]. */
fun encodeLines(lines: List<String>): String = buildString {
    append('[')
    lines.forEachIndexed { index, line ->
        if (index > 0) append(',')
        append('"')
        for (c in line) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
    append(']')
}

/** Reads what [encodeLines] wrote. Anything that is not a JSON array of strings gives an empty list. */
fun decodeLines(json: String): List<String> {
    val text = json.trim()
    if (!text.startsWith("[") || !text.endsWith("]")) return emptyList()
    val result = ArrayList<String>()
    var i = 1
    val end = text.length - 1
    while (i < end) {
        when (text[i]) {
            ' ', ',', '\n', '\r', '\t' -> i++
            '"' -> {
                val sb = StringBuilder()
                i++
                while (i < end + 1 && text[i] != '"') {
                    val c = text[i]
                    if (c == '\\' && i + 1 < text.length) {
                        when (val n = text[i + 1]) {
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = text.substring(i + 2, minOf(i + 6, text.length))
                                val code = hex.toIntOrNull(16) ?: return emptyList()
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> sb.append(n)
                        }
                        i += 2
                    } else {
                        sb.append(c)
                        i++
                    }
                }
                if (i > end) return emptyList() // no closing quote
                result.add(sb.toString())
                i++
            }
            else -> return emptyList()
        }
    }
    return result
}
