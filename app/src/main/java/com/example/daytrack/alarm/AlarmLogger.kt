package com.example.daytrack.alarm

import com.example.daytrack.data.AlarmLog
import com.example.daytrack.data.AlarmLogDao
import java.time.Clock
import java.time.Instant

/**
 * Writes the AlarmLog: the debug trail that proves alarms were set and actually fired.
 * One row per alarm trigger: it is created when the alarm is set and updated when it fires,
 * so scheduledFor and firedAt show on one line how late the alarm was.
 */
class AlarmLogger(private val dao: AlarmLogDao, private val clock: Clock) {

    /** Records that an alarm was set for [triggerAt]. Setting the same alarm twice adds no second row. */
    suspend fun scheduled(type: AlarmType, key: String, triggerAt: Instant, note: String = NOTE_SCHEDULED) {
        dao.markReplaced(type.name, key, triggerAt)
        if (dao.find(type.name, key, triggerAt) == null) {
            dao.insert(AlarmLog(type = type.name, key = key, scheduledFor = triggerAt, note = note))
        }
    }

    /** Records that an alarm fired, with what the app did about it. */
    suspend fun fired(type: AlarmType, key: String, triggerAt: Instant, note: String) {
        val now = clock.instant()
        val row = dao.find(type.name, key, triggerAt)
        if (row != null) {
            dao.update(row.copy(firedAt = now, note = note))
        } else {
            dao.insert(AlarmLog(type = type.name, key = key, scheduledFor = triggerAt, firedAt = now, note = note))
        }
    }

    /** Records something that happened now, such as a reschedule and why. */
    suspend fun event(type: String, key: String, note: String) {
        val now = clock.instant()
        dao.insert(AlarmLog(type = type, key = key, scheduledFor = now, firedAt = now, note = note))
    }

    /** Records a failure. Never throws: it runs while handling another error, often with the database in trouble. */
    suspend fun error(key: String, note: String) {
        try {
            event(TYPE_ERROR, key, note)
        } catch (e: Exception) {
            android.util.Log.e("DayTrackAlarm", "could not write the error to the AlarmLog: $note", e)
        }
    }

    /** Keeps the log from growing forever. */
    suspend fun trim() = dao.trim(KEEP_ROWS)

    companion object {
        const val NOTE_SCHEDULED = "scheduled"
        const val TYPE_RESCHEDULE = "RESCHEDULE"

        /** A receiver or worker failed or ran out of time. The note says where. */
        const val TYPE_ERROR = "ERROR"

        /** The clock sanity check found something saved in the future and corrected it. */
        const val TYPE_TIME_SANITY = "TIME_SANITY"

        /** Something the user or the clock did to a reminder: photo saved, skipped, ran out of time. */
        const val TYPE_ACTION = "ACTION"
        private const val KEEP_ROWS = 500
    }
}
