package com.example.daytrack.alarm

import android.content.Context
import com.example.daytrack.data.DayRepository
import com.example.daytrack.data.DiamondReason
import com.example.daytrack.data.SettingsStore
import com.example.daytrack.data.dueDiamondNotices
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * Posts "You earned a diamond" and "Yesterday was saved with a diamond. 1 use left this month." at the first alarm
 * of the day. The rules for what is due live in [dueDiamondNotices] (pure and tested); this class only reads the
 * ledger, posts, and remembers that yesterday has been announced.
 */
object DiamondNotices {
    /** Posts the notices that are due for [today] (once per day) and returns how many were posted. */
    suspend fun postDue(context: Context, repository: DayRepository, settingsStore: SettingsStore, today: LocalDate): Int {
        val yesterday = today.minusDays(1)
        val through = settingsStore.settings.first().diamondNoticeThrough
        if (through != null && !through.isBefore(yesterday)) return 0
        val due = dueDiamondNotices(repository.ledger(), today, through)
        // Mark first: a crash after posting must not post the same message again at the next alarm.
        settingsStore.setDiamondNoticeThrough(yesterday)
        var posted = 0
        // Buddy cheers for streak milestones too (the streak as it stood at the end of yesterday).
        val milestone = milestoneDue(repository.streak(today), settingsStore.settings.first().celebrated, today)
        if (milestone != null) {
            val (title, text) = milestoneText(milestone)
            settingsStore.setCelebrated(settingsStore.settings.first().celebrated + "$milestone@$today")
            settingsStore.setPendingCelebration("streak:$milestone")
            if (Notifications.postMilestone(context, title, text)) posted++
        }
        if (due.any { it.kind == DiamondReason.EARNED } && milestone == null) settingsStore.setPendingCelebration("diamond")
        for (notice in due) {
            if (Notifications.postDiamond(
                    context, notice.kind == DiamondReason.EARNED, notice.title, notice.text,
                    mood = if (notice.kind == DiamondReason.EARNED) com.example.daytrack.ui.components.BuddyMood.PROUD else null,
                )) posted++
        }
        return posted
    }
}
