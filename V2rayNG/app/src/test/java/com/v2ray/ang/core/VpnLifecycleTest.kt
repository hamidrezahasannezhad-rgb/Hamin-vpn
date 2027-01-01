package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VpnLifecycleTest {

    @Test
    fun aConnectedVpnIsNotAKillSwitch() {
        // VPN connected or VPN mode selected alone must never report kill switch enabled.
        val connected = VpnKillSwitchState.fromPlatform(alwaysOn = false, lockdown = false, tunnelUp = true)
        assertTrue(connected.verified)
        assertTrue(connected.tunnelUp)
        assertFalse(connected.killSwitchEnabled)
        assertFalse(VpnKillSwitchState.UNKNOWN.killSwitchEnabled)
    }

    @Test
    fun alwaysOnAloneIsNotLockdown() {
        val alwaysOnOnly = VpnKillSwitchState.fromPlatform(alwaysOn = true, lockdown = false, tunnelUp = true)
        assertTrue(alwaysOnOnly.alwaysOn)
        assertFalse(alwaysOnOnly.killSwitchEnabled)

        val lockedDown = VpnKillSwitchState.fromPlatform(alwaysOn = true, lockdown = true, tunnelUp = true)
        assertTrue(lockedDown.killSwitchEnabled)
    }

    @Test
    fun killSwitchNeedsVerifiedPlatformState() {
        assertFalse(VpnKillSwitchState(verified = false, lockdown = true, tunnelUp = true).killSwitchEnabled)
    }

    @Test
    fun clearingTheStoreRemovesTheKillSwitchClaim() {
        VpnKillSwitchStateStore.update(VpnKillSwitchState.fromPlatform(true, true, true))
        assertTrue(VpnKillSwitchStateStore.current().killSwitchEnabled)
        VpnKillSwitchStateStore.clear()
        assertFalse(VpnKillSwitchStateStore.current().killSwitchEnabled)
        assertFalse(VpnKillSwitchStateStore.current().verified)
    }

    @Test
    fun recoveryIsBoundedAndDelaysGrow() {
        val first = CoreRecoveryPolicy.delayForAttempt(0)!!
        val second = CoreRecoveryPolicy.delayForAttempt(1)!!
        val third = CoreRecoveryPolicy.delayForAttempt(2)!!
        assertTrue(first > 0L)
        assertTrue(second > first)
        assertTrue(third > second)
        assertNull(CoreRecoveryPolicy.delayForAttempt(CoreRecoveryPolicy.MAX_ATTEMPTS))
        assertFalse(CoreRecoveryPolicy.shouldRecover(CoreRecoveryPolicy.MAX_ATTEMPTS, serviceActive = true))
        assertTrue(CoreRecoveryPolicy.shouldRecover(0, serviceActive = true))
        assertFalse(CoreRecoveryPolicy.shouldRecover(0, serviceActive = false))
    }

    @Test
    fun manualStopIsNotUnexpectedButFailuresAre() {
        assertTrue(StopReason.USER.isManual)
        assertFalse(StopReason.USER.unexpected)
        assertFalse(StopReason.PERMISSION_REVOKED.unexpected)
        for (reason in listOf(
            StopReason.RELOAD_FAILURE,
            StopReason.CORE_EXIT,
            StopReason.AETHER_EXIT,
            StopReason.RECOVERY_EXHAUSTED,
        )) {
            assertTrue(reason.unexpected)
            assertFalse(reason.isManual)
        }
    }

    @Test
    fun reloadReasonDistinguishesProfileSwitchFromRestart() {
        assertEquals(ReloadReason.PROFILE_SWITCH, CoreRecoveryPolicy.reloadReason("old", "new"))
        assertEquals(ReloadReason.MANUAL_RESTART, CoreRecoveryPolicy.reloadReason("same", "same"))
        assertEquals(ReloadReason.MANUAL_RESTART, CoreRecoveryPolicy.reloadReason(null, "new"))
        assertEquals(ReloadReason.MANUAL_RESTART, CoreRecoveryPolicy.reloadReason("old", null))
    }

    @Test
    fun failedProfileRestoresOnlyWhenSelectionWasNotChangedAgain() {
        assertTrue(CoreRecoveryPolicy.shouldRestorePreviousProfile("good", "bad", "bad"))
        // A later selection by the user is never overwritten.
        assertFalse(CoreRecoveryPolicy.shouldRestorePreviousProfile("good", "bad", "other"))
        assertFalse(CoreRecoveryPolicy.shouldRestorePreviousProfile(null, "bad", "bad"))
        assertFalse(CoreRecoveryPolicy.shouldRestorePreviousProfile("same", "same", "same"))
        assertFalse(CoreRecoveryPolicy.shouldRestorePreviousProfile("good", "bad", null))
    }
}
