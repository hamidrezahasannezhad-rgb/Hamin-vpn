package com.v2ray.ang.hamin.v3.routing

enum class ChangeKind { PROFILE, DNS, MUX, IP_VERSION, KILL_SWITCH, PER_APP_ROUTING, ROUTING_RULES }

enum class PerAppMode { OFF, ALLOW_SELECTED, BYPASS_SELECTED }

data class RoutingPolicy(
    val killSwitchEnabled: Boolean,
    val perAppMode: PerAppMode = PerAppMode.OFF,
    val allowedPackages: Set<String> = emptySet(),
    val blockedPackages: Set<String> = emptySet(),
    // In-memory snapshot only. Never persist or log these settings with an observation.
    val routingRules: String? = null,
    val domainStrategy: String? = null,
    val bypassLan: String? = null,
    val rootMode: Boolean = false,
    val routeOnly: Boolean = false,
    val lockdown: Boolean = false,
)

enum class GuardReason {
    CHANGE_NOT_ALLOWED_FOR_AUTOMATION,
    KILL_SWITCH_MAY_NOT_BE_DISABLED,
    PER_APP_RULES_CHANGED,
    ROUTING_CHANGED,
}

sealed interface GuardResult {
    data object Allowed : GuardResult
    data class Rejected(val reason: GuardReason) : GuardResult
}

/**
 * The automatic optimizer may change only performance variables. It may never switch off the Kill Switch, change
 * per-app routing, or change routing rules that decide what goes outside the tunnel.
 */
object SecureRoutingGuard {
    val AUTOMATION_ALLOWED = setOf(ChangeKind.PROFILE, ChangeKind.DNS, ChangeKind.MUX, ChangeKind.IP_VERSION)

    fun validate(before: RoutingPolicy, after: RoutingPolicy, changeKind: ChangeKind): GuardResult {
        if (changeKind !in AUTOMATION_ALLOWED) {
            return GuardResult.Rejected(GuardReason.CHANGE_NOT_ALLOWED_FOR_AUTOMATION)
        }
        if ((before.killSwitchEnabled && !after.killSwitchEnabled) || (before.lockdown && !after.lockdown)) {
            return GuardResult.Rejected(GuardReason.KILL_SWITCH_MAY_NOT_BE_DISABLED)
        }
        if (before.perAppMode != after.perAppMode || before.allowedPackages != after.allowedPackages ||
            before.blockedPackages != after.blockedPackages
        ) {
            return GuardResult.Rejected(GuardReason.PER_APP_RULES_CHANGED)
        }
        if (before.routingRules != after.routingRules || before.domainStrategy != after.domainStrategy ||
            before.bypassLan != after.bypassLan || before.rootMode != after.rootMode ||
            before.lockdown != after.lockdown || before.routeOnly != after.routeOnly ||
            before.killSwitchEnabled != after.killSwitchEnabled
        ) {
            return GuardResult.Rejected(GuardReason.ROUTING_CHANGED)
        }
        return GuardResult.Allowed
    }
}
