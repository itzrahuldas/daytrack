package com.example.daytrack.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class AlarmVolumeKeeperTest {

    private class FakeStream(override var volume: Int, override val maxVolume: Int = 7) : AlarmStream

    /** Stands in for the file on disk: it outlives a keeper, like it outlives a killed process. */
    private class FakeSaved(var value: Int? = null) : SavedVolume {
        override fun get(): Int? = value
        override fun set(value: Int?) {
            this.value = value
        }
    }

    @Test
    fun raisingSetsTheMaximumAndRemembersTheOldLevel() {
        val stream = FakeStream(volume = 2)
        val saved = FakeSaved()
        AlarmVolumeKeeper(stream, saved).raiseToMax()
        assertEquals(7, stream.volume)
        assertEquals(2, saved.value)
    }

    @Test
    fun restoringPutsTheOldLevelBackAndForgetsIt() {
        val stream = FakeStream(volume = 2)
        val saved = FakeSaved()
        val keeper = AlarmVolumeKeeper(stream, saved)
        keeper.raiseToMax()
        keeper.restore()
        assertEquals(2, stream.volume)
        assertNull(saved.value)
        assertFalse(keeper.isRaised())
    }

    @Test
    fun restoringTwiceDoesNothingTheSecondTime() {
        val stream = FakeStream(volume = 3)
        val keeper = AlarmVolumeKeeper(stream, FakeSaved())
        keeper.raiseToMax()
        keeper.restore()
        stream.volume = 5 // the user turned it up afterwards
        keeper.restore()
        assertEquals(5, stream.volume)
    }

    @Test
    fun restoringWithoutRaisingChangesNothing() {
        val stream = FakeStream(volume = 4)
        AlarmVolumeKeeper(stream, FakeSaved()).restore()
        assertEquals(4, stream.volume)
    }

    @Test
    fun raisingAgainKeepsTheOriginalLevel() {
        val stream = FakeStream(volume = 1)
        val saved = FakeSaved()
        val keeper = AlarmVolumeKeeper(stream, saved)
        keeper.raiseToMax()
        keeper.raiseToMax() // the stream is now at the maximum; that must not become the "old" level
        keeper.restore()
        assertEquals(1, stream.volume)
    }

    @Test
    fun aNewKeeperRestoresAfterTheOldOneWasKilled() {
        val stream = FakeStream(volume = 2)
        val saved = FakeSaved()
        AlarmVolumeKeeper(stream, saved).raiseToMax() // the service dies here, never restoring
        assertEquals(7, stream.volume)

        val afterRestart = AlarmVolumeKeeper(stream, saved)
        assertTrue(afterRestart.isRaised())
        afterRestart.restore()
        assertEquals(2, stream.volume)
        assertFalse(afterRestart.isRaised())
    }

    @Test
    fun aSilentAlarmVolumeIsRestoredToSilent() {
        val stream = FakeStream(volume = 0)
        val keeper = AlarmVolumeKeeper(stream, FakeSaved())
        keeper.raiseToMax()
        keeper.restore()
        assertEquals(0, stream.volume)
    }

    @Test
    fun aSavedLevelAboveTheMaximumIsClamped() {
        val stream = FakeStream(volume = 3, maxVolume = 7)
        val keeper = AlarmVolumeKeeper(stream, FakeSaved(value = 15))
        keeper.restore()
        assertEquals(7, stream.volume)
    }

    // --- the ring time limit ---

    @Test
    fun ringTimeIsTheSettingInMinutes() {
        assertEquals(Duration.ofMinutes(2), ringDuration(2))
    }

    @Test
    fun ringTimeIsBetweenOneAndTenMinutes() {
        assertEquals(Duration.ofMinutes(1), ringDuration(0))
        assertEquals(Duration.ofMinutes(1), ringDuration(-5))
        assertEquals(Duration.ofMinutes(MAX_RING_MINUTES.toLong()), ringDuration(999))
    }

    @Test
    fun theAlarmIsNotUpBeforeItsRingTime() {
        val start = Instant.parse("2026-12-16T03:30:00Z")
        assertFalse(ringTimeIsUp(start, start.plusSeconds(119), ringMinutes = 2))
    }

    @Test
    fun theAlarmIsUpAtExactlyItsRingTime() {
        val start = Instant.parse("2026-12-16T03:30:00Z")
        assertTrue(ringTimeIsUp(start, start.plusSeconds(120), ringMinutes = 2))
        assertTrue(ringTimeIsUp(start, start.plusSeconds(600), ringMinutes = 2))
    }

    @Test
    fun aLongerSettingRingsLonger() {
        val start = Instant.parse("2026-12-16T03:30:00Z")
        assertFalse(ringTimeIsUp(start, start.plusSeconds(200), ringMinutes = 4))
        assertTrue(ringTimeIsUp(start, start.plusSeconds(240), ringMinutes = 4))
    }
}
