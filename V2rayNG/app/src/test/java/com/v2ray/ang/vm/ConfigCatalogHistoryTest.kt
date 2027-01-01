package com.v2ray.ang.vm

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.hamin.v3.select.TestHistory
import com.v2ray.ang.hamin.v3.select.TestSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ConfigCatalogHistoryTest {
    @Test fun reloadPlusDelayedBatchKeepsEveryIndependentTestExactlyOnce() {
        val sample = TestSample(75, 1_800_000_000_987, true)
        val next = sample.copy(testId = "second")
        val tcp = sample.copy(real = false, testId = "third", delayMillis = 42, atMillis = sample.atMillis + 1)
        val stored = TestHistory.decode(TestHistory.encode(listOf(sample)))
        val entry = ConfigCatalog.buildEntry("p", ProfileItem.create(EConfigType.VLESS), "", 75, sample.atMillis, true, stored)
        val merged = ConfigCatalog.withResults(entry, listOf(sample, next, tcp))
        assertEquals(listOf(sample, next, tcp), merged.history)
        assertEquals(tcp.atMillis, merged.testedAt)
        assertEquals(42L, merged.delayMillis)
        assertEquals(merged, ConfigCatalog.withResults(merged, listOf(sample)))
    }
}
