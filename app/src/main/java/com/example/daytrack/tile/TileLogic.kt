package com.example.daytrack.tile

import com.example.daytrack.data.DayState
import com.example.daytrack.data.Settings
import com.example.daytrack.data.Status
import com.example.daytrack.data.scheduleIn
import com.example.daytrack.util.toHHmm
import java.time.ZonedDateTime

/*
 * Pure functions: no Android, no database. They decide what the "Check in now" Quick Settings tile shows and where a tap goes.
 */

/** What a tap on the tile opens. */
sealed interface TileTarget {
    data object PlanCamera : TileTarget
    data class CheckInCamera(val checkInId: Long) : TileTarget
    data object Review : TileTarget
}

/** [subtitle] is the line under the tile name, [target] is null when a tap should only open the app's Today screen. */
data class TileInfo(val subtitle: String, val target: TileTarget?, val due: Boolean)

/**
 * The tile for [now]:
 * 1. a holiday: "Holiday" (or "Day skipped" with Skip today on), a tap opens Today;
 * 2. the plan is PENDING and the morning has started: "Plan due", opens the plan camera;
 * 3. the earliest PENDING check-in whose time has passed: "13:00 due", opens its camera;
 * 4. otherwise the next PENDING check-in (or the plan before the morning starts): "Next 15:00", opens its camera;
 * 5. only the review is left: "Review due" or "Review 22:00", opens Review;
 * 6. nothing is left: "Day done".
 */
fun tileInfo(now: ZonedDateTime, state: DayState, settings: Settings): TileInfo {
    val date = state.day.date
    val schedule = state.day.scheduleIn(settings)
    if (settings.isHoliday(date)) return TileInfo("Holiday", null, due = false)
    if (state.day.daySkipped || settings.isSkipToday(date)) return TileInfo("Day skipped", null, due = false)

    val morningStart = date.atTime(schedule.morningStart).atZone(now.zone)
    val planEnd = date.atTime(schedule.morningCutoff).atZone(now.zone)
    val planPending = state.day.planStatus == Status.PENDING && now.isBefore(planEnd)
    if (planPending && !now.isBefore(morningStart)) return TileInfo("Plan due", TileTarget.PlanCamera, due = true)

    val pending = state.checkIns.filter { it.status == Status.PENDING }
    val atSlot = { time: java.time.LocalTime -> date.atTime(time).atZone(now.zone) }
    pending.firstOrNull { !now.isBefore(atSlot(it.slotTime)) }?.let {
        return TileInfo("${it.slotTime.toHHmm()} due", TileTarget.CheckInCamera(it.id), due = true)
    }
    if (planPending) return TileInfo("Plan ${schedule.morningStart.toHHmm()}", TileTarget.PlanCamera, due = false)
    pending.firstOrNull()?.let {
        return TileInfo("Next ${it.slotTime.toHHmm()}", TileTarget.CheckInCamera(it.id), due = false)
    }
    if (state.review == null) {
        val reviewAt = atSlot(schedule.reviewTime)
        return if (now.isBefore(reviewAt)) TileInfo("Review ${schedule.reviewTime.toHHmm()}", TileTarget.Review, due = false)
        else TileInfo("Review due", TileTarget.Review, due = true)
    }
    return TileInfo("Day done", null, due = false)
}
