package com.example.daytrack.util

import com.example.daytrack.data.ReminderMark
import com.example.daytrack.data.Settings
import com.example.daytrack.data.snoozeFiredTooEarly
import com.example.daytrack.focus.EmergencyPass
import com.example.daytrack.stats.MoodMemory
import com.example.daytrack.ui.components.BuddyMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** What the clock sanity check calls impossible at a fixed "now", and the snooze gap guard. */
class TimeSanityTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 16)
    private val now = ZonedDateTime.of(today, LocalTime.of(15, 8), zone)
    private val tomorrow = today.plusDays(1)
    private val minute = 60_000L

    private fun fixes(s: Settings, elapsed: Long? = null) = settingsFixes(s, now, elapsed)
    private inline fun <reified T : SettingsFix> List<SettingsFix>.has() = any { it is T }

    private fun tomorrowAt(h: Int, m: Int) = ZonedDateTime.of(tomorrow, LocalTime.of(h, m), zone).toInstant()

    @Test
    fun cleanSettingsNeedNoCorrection() {
        val clean = Settings(
            emergency = EmergencyPass(today, 1, now.toInstant().minusSeconds(3600)),
            nudgeAt = now.toInstant().plusSeconds(3600),
            nudgeDate = today,
            nudgeCount = 2,
            moodMemory = MoodMemory(BuddyMood.ANNOYED, now.toInstant().minusSeconds(600), true),
            currentQuote = "Buddy: Hello|${now.toInstant().minusSeconds(60).toEpochMilli()}|late,slipping",
            skipTodayDate = today,
            diamondNoticeThrough = today,
            celebrated = setOf("7@2026-12-10"),
            lastBackupAt = now.toInstant().minusSeconds(86_400),
            backupTrackingStart = now.toInstant().minusSeconds(86_400 * 30),
        )
        assertEquals(emptyList<SettingsFix>(), fixes(clean))
    }

    @Test
    fun everythingSavedWhileTheClockWasADayAheadIsFound() {
        // The clock was a day ahead when these were written; now it is right again.
        val skewed = Settings(
            emergency = EmergencyPass(tomorrow, 2, tomorrowAt(13, 2), startedElapsedMs = null),
            nudgeAt = now.toInstant().plusSeconds(40 * 3600),
            nudgeDate = tomorrow,
            nudgeCount = 4,
            nudgeDismissedInRow = 3,
            moodMemory = MoodMemory(BuddyMood.ANGRY, tomorrowAt(12, 0), false),
            currentQuote = "Seneca: Time|${tomorrowAt(12, 0).toEpochMilli()}|late",
            skipTodayDate = tomorrow,
            diamondNoticeThrough = tomorrow,
            celebrated = setOf("7@2026-12-17", "30@2026-11-01"),
            lastBackupAt = tomorrowAt(12, 0),
            backupTrackingStart = tomorrowAt(9, 0),
        )
        val found = fixes(skewed, elapsed = 100L)
        assertTrue(found.has<SettingsFix.ClearEmergency>())
        assertTrue(found.has<SettingsFix.ClearNudgeAt>())
        assertTrue(found.has<SettingsFix.ResetNudgeCounters>())
        assertTrue(found.has<SettingsFix.ClampMoodSince>())
        assertTrue(found.has<SettingsFix.ClearQuote>())
        assertTrue(found.has<SettingsFix.ClearSkipToday>())
        assertTrue(found.has<SettingsFix.ClampDiamondNotice>())
        assertTrue(found.has<SettingsFix.ClearLastBackup>())
        assertTrue(found.has<SettingsFix.ClampBackupStart>())
        assertEquals(setOf("7@2026-12-17"), found.filterIsInstance<SettingsFix.DropCelebrated>().single().entries)
        assertEquals(today, found.filterIsInstance<SettingsFix>().filterIsInstance<SettingsFix.ClampDiamondNotice>().single().to)
    }

    @Test
    fun aPassThatIsReallyRunningIsNotRemovedEvenIfTheClockMovedBack() {
        // Started a minute ago by the elapsed clock, but the wall clock went a day back so the saved end looks far ahead.
        val running = EmergencyPass(today, 1, now.toInstant().plusSeconds(86_400 + 540), startedElapsedMs = 5_000_000L)
        assertFalse(fixes(Settings(emergency = running), elapsed = 5_000_000L + minute).has<SettingsFix.ClearEmergency>())
        // Ten minutes later the same record is stale, because the elapsed clock says the pass is over.
        assertTrue(fixes(Settings(emergency = running), elapsed = 5_000_000L + 11 * minute).has<SettingsFix.ClearEmergency>())
    }

    @Test
    fun aPassWithAnEndWithinTenMinutesIsKept() {
        val pass = EmergencyPass(today, 1, now.toInstant().plusSeconds(9 * 60))
        assertFalse(fixes(Settings(emergency = pass)).has<SettingsFix.ClearEmergency>())
    }

    @Test
    fun aPassFromTheFutureDateWithAnEndInThePastIsStillRemoved() {
        val pass = EmergencyPass(tomorrow, 2, now.toInstant().minusSeconds(60))
        assertTrue(fixes(Settings(emergency = pass)).has<SettingsFix.ClearEmergency>())
    }

    @Test
    fun theNudgeLimitIsAboutAnOvernightGapPlusADay() {
        assertFalse(fixes(Settings(nudgeAt = now.toInstant().plusSeconds(29 * 3600))).has<SettingsFix.ClearNudgeAt>())
        assertTrue(fixes(Settings(nudgeAt = now.toInstant().plusSeconds(31 * 3600))).has<SettingsFix.ClearNudgeAt>())
    }

    @Test
    fun theClockJumpingBackADayMakesTodaysRecordsLookFutureAndTheyAreCorrected() {
        // The clock ran a day ahead, then was set back: yesterday's-clock "today" is tomorrow now.
        val s = Settings(nudgeDate = tomorrow, nudgeCount = 6, nudgeDismissedInRow = 3, nudgeAt = null)
        assertTrue(fixes(s).has<SettingsFix.ResetNudgeCounters>())
        // The same counters on today's date are real and stay.
        assertFalse(fixes(s.copy(nudgeDate = today)).has<SettingsFix.ResetNudgeCounters>())
    }

    @Test
    fun theMoodIsOnlyClampedWhenItsTimeIsAfterNow() {
        val past = MoodMemory(BuddyMood.OKAY, now.toInstant().minusSeconds(1), false)
        val future = MoodMemory(BuddyMood.OKAY, now.toInstant().plusSeconds(1), false)
        assertFalse(fixes(Settings(moodMemory = past)).has<SettingsFix.ClampMoodSince>())
        val fix = fixes(Settings(moodMemory = future)).filterIsInstance<SettingsFix.ClampMoodSince>().single()
        assertEquals(now.toInstant(), fix.to)
    }

    @Test
    fun everyFixCarriesAnExplanationForTheLog() {
        val skewed = Settings(nudgeDate = tomorrow, skipTodayDate = tomorrow, lastBackupAt = Instant.parse("2027-01-01T00:00:00Z"))
        assertTrue(fixes(skewed).all { it.note.isNotBlank() })
    }

    // --- snooze gap ---

    private val mark = ReminderMark(checkInId = 7, elapsedMs = 9_000_000L)

    @Test
    fun aSnoozeFifteenMinutesAfterTheLastReminderIsOnTime() {
        assertFalse(snoozeFiredTooEarly(mark, 7, 9_000_000L + 15 * minute, 15))
        assertFalse(snoozeFiredTooEarly(mark, 7, 9_000_000L + 14 * minute, 15)) // within the one-minute tolerance
    }

    @Test
    fun aSnoozeThatArrivesAfterAClockJumpForwardIsTooEarly() {
        // The wall clock was moved ahead, so the alarm fired two minutes after the last reminder.
        assertTrue(snoozeFiredTooEarly(mark, 7, 9_000_000L + 2 * minute, 15))
        assertTrue(snoozeFiredTooEarly(mark, 7, 9_000_000L, 15))
    }

    @Test
    fun aClockJumpBackNeverMakesASnoozeTooEarly() {
        // The alarm comes later than planned (the elapsed gap is long); nothing is blocked.
        assertFalse(snoozeFiredTooEarly(mark, 7, 9_000_000L + 3 * 60 * minute, 15))
    }

    @Test
    fun afterARestartTheElapsedClockIsLowerAndTheSnoozeIsAllowed() {
        assertFalse(snoozeFiredTooEarly(mark, 7, 40_000L, 15))
    }

    @Test
    fun aMarkOfAnotherCheckInOrNoMarkNeverBlocks() {
        assertFalse(snoozeFiredTooEarly(mark, 8, 9_000_000L + minute, 15))
        assertFalse(snoozeFiredTooEarly(null, 7, 9_000_000L + minute, 15))
    }

    @Test
    fun aShorterSnoozeUsesItsOwnLength() {
        assertTrue(snoozeFiredTooEarly(mark, 7, 9_000_000L + 2 * minute, 5)) // 5 min snooze, 2 min gap
        assertFalse(snoozeFiredTooEarly(mark, 7, 9_000_000L + 4 * minute, 5)) // inside the tolerance
    }
}
