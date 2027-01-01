package com.v2ray.ang.core

/**
 * Why the running tunnel stops. A manual stop by the user ends the tunnel and leaves it down; any other stop is an
 * unexpected loss that tries to recover the core while the TUN interface stays up, so traffic is not sent outside
 * the tunnel during the recovery window.
 */
enum class StopReason(val unexpected: Boolean) {
    USER(false),
    PERMISSION_REVOKED(false),
    SYSTEM(false),
    START_FAILURE(false),
    RELOAD_FAILURE(true),
    CORE_EXIT(true),
    AETHER_EXIT(true),
    RECOVERY_EXHAUSTED(true);

    val isManual: Boolean get() = this == USER
}

/** Why the core is reloaded in place or restarted. */
enum class ReloadReason {
    NETWORK_HANDOVER,
    MANUAL_RESTART,
    PROFILE_SWITCH,
    CORE_RECOVERY,
}

/**
 * What Android reports for this app's VPN service. Always-on and lockdown ("Block connections without VPN") are
 * read from [android.net.VpnService]; the app cannot enable them on its own. A connected VPN is not a kill switch:
 * only verified lockdown blocks traffic outside the tunnel.
 */
data class VpnKillSwitchState(
    val verified: Boolean = false,
    val alwaysOn: Boolean = false,
    val lockdown: Boolean = false,
    val tunnelUp: Boolean = false,
) {
    /** True only when Android confirms this service runs in lockdown mode. */
    val killSwitchEnabled: Boolean get() = verified && lockdown

    companion object {
        val UNKNOWN = VpnKillSwitchState()

        fun fromPlatform(alwaysOn: Boolean, lockdown: Boolean, tunnelUp: Boolean): VpnKillSwitchState =
            VpnKillSwitchState(verified = true, alwaysOn = alwaysOn, lockdown = lockdown, tunnelUp = tunnelUp)
    }
}

/**
 * Process-local copy of the state published by [com.v2ray.ang.service.CoreVpnService], read by the V3 routing
 * policy in the same daemon process. It starts unknown and is cleared when the VPN service stops, so a stopped
 * service never claims a kill switch it does not verify.
 */
object VpnKillSwitchStateStore {
    @Volatile
    private var state = VpnKillSwitchState.UNKNOWN

    fun current(): VpnKillSwitchState = state

    fun update(newState: VpnKillSwitchState) {
        state = newState
    }

    fun clear() {
        state = VpnKillSwitchState.UNKNOWN
    }
}

/**
 * Bounded recovery for a core that failed to reload or stopped unexpectedly. While a recovery attempt is pending
 * the VPN interface stays established, so packets wait in the TUN queue instead of leaving directly. After
 * [MAX_ATTEMPTS] the service stops and reports the failure to the user; it never retries without a limit.
 */
object CoreRecoveryPolicy {
    const val MAX_ATTEMPTS = 3

    private val DELAYS_MS = longArrayOf(1_000L, 3_000L, 7_000L)

    fun delayForAttempt(attempt: Int): Long? = DELAYS_MS.getOrNull(attempt)

    /** A failed reload keeps the tunnel up while [shouldRecover] still allows another attempt. */
    fun shouldRecover(attempt: Int, serviceActive: Boolean): Boolean =
        serviceActive && delayForAttempt(attempt) != null

    /** The core reload path for a possibly switched profile. */
    fun reloadReason(previousGuid: String?, selectedGuid: String?): ReloadReason =
        if (!previousGuid.isNullOrEmpty() && !selectedGuid.isNullOrEmpty() && previousGuid != selectedGuid) {
            ReloadReason.PROFILE_SWITCH
        } else {
            ReloadReason.MANUAL_RESTART
        }

    /**
     * After a failed profile reload, restore the previous profile only while the selection is still the failed one;
     * a later selection made by the user is never overwritten.
     */
    fun shouldRestorePreviousProfile(previousGuid: String?, failedGuid: String?, selectedGuid: String?): Boolean =
        !previousGuid.isNullOrEmpty() && failedGuid != null && selectedGuid == failedGuid && previousGuid != failedGuid
}
