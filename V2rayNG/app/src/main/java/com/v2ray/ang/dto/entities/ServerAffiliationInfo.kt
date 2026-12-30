package com.v2ray.ang.dto.entities

/**
 * Stored test result of a profile. HAMIN: [testTimeMillis] is when the result was stored (ms since epoch), 0 when
 * unknown (results stored by older builds, which restore with the field absent).
 * HAMIN: [recentResults] is a bounded history of recent test results (see hamin.v3.select.TestHistory), used by
 * "connect best"; null in records from older builds. Clearing the last result before a new test keeps the history.
 */
data class ServerAffiliationInfo(
    var testDelayMillis: Long = 0L,
    var testTimeMillis: Long = 0L,
    var recentResults: String? = null,
)
