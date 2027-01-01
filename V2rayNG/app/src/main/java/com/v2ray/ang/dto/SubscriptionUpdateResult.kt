package com.v2ray.ang.dto

/**
 * Result of subscription update operation
 */
data class SubscriptionUpdateResult(
    val configCount: Int = 0,      // Total configs updated
    val successCount: Int = 0,     // Subscriptions updated successfully
    val failureCount: Int = 0,     // Subscriptions failed to update
    val skipCount: Int = 0,        // Subscriptions skipped (disabled)
    /**
     * HAMIN SECURITY-01: the subscriptions the proxy could not download and that were not downloaded directly, since
     * the user had not agreed to a direct download for this operation; also counted in [failureCount].
     */
    val directBlockedIds: List<String> = emptyList()
) {
    /**
     * Combine two results by adding their counts
     */
    operator fun plus(other: SubscriptionUpdateResult): SubscriptionUpdateResult {
        return SubscriptionUpdateResult(
            configCount = this.configCount + other.configCount,
            successCount = this.successCount + other.successCount,
            failureCount = this.failureCount + other.failureCount,
            skipCount = this.skipCount + other.skipCount,
            directBlockedIds = this.directBlockedIds + other.directBlockedIds
        )
    }
}
