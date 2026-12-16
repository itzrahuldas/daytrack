package com.example.daytrack.lock

import java.time.Duration
import java.time.Instant

/* Pure rules for the app lock. No Android. */

/** The choices for "lock after the app has been in the background for": immediately, 1 minute or 5 minutes. */
val LOCK_TIMEOUT_CHOICES: List<Int> = listOf(0, 1, 5)

fun lockTimeoutLabel(minutes: Int): String = when (minutes) {
    0 -> "Immediately"
    1 -> "After 1 minute"
    else -> "After $minutes minutes"
}

/**
 * Whether the app must ask for the fingerprint or PIN now.
 * - Lock off: never.
 * - Not unlocked yet since the app process started: yes.
 * - Unlocked and in front, or in the background for less than the timeout: no.
 * [backgroundedAt] is when the app last went to the background (null while it is in front).
 */
fun mustUnlock(
    enabled: Boolean,
    unlocked: Boolean,
    backgroundedAt: Instant?,
    now: Instant,
    timeoutMinutes: Int,
): Boolean {
    if (!enabled) return false
    if (!unlocked) return true
    if (backgroundedAt == null) return false
    return Duration.between(backgroundedAt, now) >= Duration.ofMinutes(timeoutMinutes.toLong().coerceAtLeast(0))
}
