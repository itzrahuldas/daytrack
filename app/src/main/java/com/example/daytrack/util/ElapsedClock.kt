package com.example.daytrack.util

import android.os.SystemClock

/**
 * Milliseconds since the phone started (SystemClock.elapsedRealtime), including deep sleep. Unlike the wall clock it
 * cannot be moved by changing the date or time, so it is what time SPANS (an emergency pass, the gap between two
 * snooze reminders) are measured with. It starts again from zero after a restart, which callers must treat as
 * "the phone restarted since the value was saved". Tests pass plain numbers instead.
 */
fun interface ElapsedClock {
    fun millis(): Long
}

/** The real elapsed-time clock. */
object SystemElapsedClock : ElapsedClock {
    override fun millis(): Long = SystemClock.elapsedRealtime()
}
