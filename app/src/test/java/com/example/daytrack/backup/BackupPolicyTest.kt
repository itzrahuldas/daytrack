package com.example.daytrack.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class BackupPolicyTest {
    @Test
    fun fileNamesUseTheDate() {
        assertEquals("DayTrack-backup-2026-12-15.zip", backupFileName(LocalDate.of(2026, 12, 15)))
        assertEquals(LocalDate.of(2026, 12, 15), backupDateOf("DayTrack-backup-2026-12-15.zip"))
        assertEquals(LocalDate.of(2026, 12, 15), backupDateOf("DayTrack-backup-2026-12-15 (1).zip"))
        assertNull(backupDateOf("holiday.zip"))
        assertNull(backupDateOf("DayTrack-backup-2026-99-99.zip"))
    }

    @Test
    fun theNewestFourStay() {
        val names = (1..6).map { "DayTrack-backup-2026-12-0$it.zip" }.shuffled()
        assertEquals(
            listOf("DayTrack-backup-2026-12-02.zip", "DayTrack-backup-2026-12-01.zip"),
            backupsToDelete(names),
        )
    }

    @Test
    fun fourOrFewerAreAllKept() {
        assertTrue(backupsToDelete((1..4).map { "DayTrack-backup-2026-12-0$it.zip" }).isEmpty())
        assertTrue(backupsToDelete(emptyList()).isEmpty())
    }

    @Test
    fun otherFilesInTheFolderAreNeverDeleted() {
        val names = listOf("notes.txt", "photo.jpg", "DayTrack-backup-2026-12-01.zip", "other.zip")
        assertTrue(backupsToDelete(names, keep = 1).isEmpty())
        assertEquals(listOf("DayTrack-backup-2026-12-01.zip"), backupsToDelete(names + "DayTrack-backup-2026-12-08.zip", keep = 1))
    }

    @Test
    fun aSecondBackupOnTheSameDayCountsAsNewer() {
        val names = listOf("DayTrack-backup-2026-12-08.zip", "DayTrack-backup-2026-12-08 (1).zip", "DayTrack-backup-2026-12-01.zip")
        // Keep two: the two from the 8th stay, the one from the 1st goes.
        assertEquals(listOf("DayTrack-backup-2026-12-01.zip"), backupsToDelete(names, keep = 2))
    }

    private val now = Instant.parse("2026-12-30T10:00:00Z")

    @Test
    fun aBackupFromThisWeekIsNotOverdue() {
        assertFalse(isBackupOverdue(now, now.minusSeconds(3 * 86400), null))
    }

    @Test
    fun aBackupOlderThanFourteenDaysIsOverdue() {
        assertTrue(isBackupOverdue(now, now.minusSeconds(15 * 86400), null))
        assertFalse(isBackupOverdue(now, now.minusSeconds(14 * 86400), null))
    }

    @Test
    fun withNoBackupYetTheDaysCountFromWhenTheAppStartedTracking() {
        assertFalse(isBackupOverdue(now, null, now.minusSeconds(2 * 86400)))
        assertTrue(isBackupOverdue(now, null, now.minusSeconds(20 * 86400)))
        assertFalse(isBackupOverdue(now, null, null))
    }

    @Test
    fun anOldBackupMattersMoreThanTheTrackingStart() {
        assertFalse(isBackupOverdue(now, now.minusSeconds(86400), now.minusSeconds(100 * 86400)))
    }
}
