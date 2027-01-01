package com.v2ray.ang.dto

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** HAMIN SECURITY-01: the subscriptions kept from a direct download add up like the counts. */
class SubscriptionUpdateResultTest {

    @Test
    fun directBlockedIdsAreKeptWhenResultsAreAdded() {
        val sum = SubscriptionUpdateResult(successCount = 1, configCount = 3) +
            SubscriptionUpdateResult(failureCount = 1, directBlockedIds = listOf("a")) +
            SubscriptionUpdateResult(failureCount = 1, directBlockedIds = listOf("b"))

        assertEquals(3, sum.configCount)
        assertEquals(1, sum.successCount)
        assertEquals(2, sum.failureCount)
        assertEquals(listOf("a", "b"), sum.directBlockedIds)
    }

    @Test
    fun aResultWithoutBlockedDownloadsListsNone() {
        assertEquals(emptyList<String>(), SubscriptionUpdateResult(successCount = 1).directBlockedIds)
    }
}
