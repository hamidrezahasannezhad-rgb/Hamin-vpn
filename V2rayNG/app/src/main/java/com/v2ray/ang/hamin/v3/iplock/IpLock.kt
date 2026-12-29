package com.v2ray.ang.hamin.v3.iplock

data class ExitObservation(val ip: String, val countryCode: String?, val observedAtMillis: Long)

data class IpLockState(val last: ExitObservation? = null)

/** [messageKey] selects the UI text: "baseline", "unchanged", "ip_changed", "country_changed", "ip_and_country_changed", "unknown". */
data class IpLockResult(
    val baselineRecorded: Boolean,
    val ipChanged: Boolean,
    val countryChanged: Boolean,
    val alert: Boolean,
    val messageKey: String,
)

/**
 * Watches the measured exit IP and country for a sensitive account. It only warns about changes; it does not
 * and cannot guarantee that the IP stays fixed.
 */
object IpLock {
    fun evaluate(state: IpLockState, current: ExitObservation): Pair<IpLockState, IpLockResult> {
        val ip = current.ip.trim().lowercase()
        if (ip.isEmpty()) {
            return state to IpLockResult(false, false, false, false, "unknown")
        }
        val normalized = current.copy(ip = ip, countryCode = current.countryCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() })
        val previous = state.last
        if (previous == null) {
            return IpLockState(normalized) to IpLockResult(true, false, false, false, "baseline")
        }
        val ipChanged = previous.ip != normalized.ip
        val countryChanged = previous.countryCode != null && normalized.countryCode != null &&
            previous.countryCode != normalized.countryCode
        val key = when {
            ipChanged && countryChanged -> "ip_and_country_changed"
            ipChanged -> "ip_changed"
            countryChanged -> "country_changed"
            else -> "unchanged"
        }
        val result = IpLockResult(false, ipChanged, countryChanged, ipChanged || countryChanged, key)
        return (if (ipChanged || countryChanged) IpLockState(normalized) else state) to result
    }
}
