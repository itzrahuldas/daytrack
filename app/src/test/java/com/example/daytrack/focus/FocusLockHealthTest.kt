package com.example.daytrack.focus

import org.junit.Assert.assertEquals
import org.junit.Test

/** The three facts the Focus lock card is chosen from. */
class FocusLockHealthTest {
    @Test
    fun listedAndConnectedIsOn() =
        assertEquals(LockServiceHealth.ON, resolveLockHealth(enabled = true, connected = true, advancedProtection = false))

    @Test
    fun listedButNotConnectedNeedsARestart() {
        // After a reinstall or a killed process Android lists the service as on but does not run it.
        assertEquals(LockServiceHealth.NEEDS_RESTART, resolveLockHealth(enabled = true, connected = false, advancedProtection = false))
    }

    @Test
    fun notListedIsOffOrBlocked() {
        assertEquals(LockServiceHealth.OFF, resolveLockHealth(enabled = false, connected = false, advancedProtection = false))
        assertEquals(LockServiceHealth.BLOCKED_BY_ADVANCED_PROTECTION, resolveLockHealth(false, false, advancedProtection = true))
    }

    @Test
    fun aServiceThatIsListedIsNeverReportedAsBlocked() {
        assertEquals(LockServiceHealth.NEEDS_RESTART, resolveLockHealth(enabled = true, connected = false, advancedProtection = true))
    }

    @Test
    fun theGraceIsLongerThanASlowConnect() {
        assert(RESTART_GRACE_MS >= 5_000)
    }
}
