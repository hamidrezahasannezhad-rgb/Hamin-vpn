package com.v2ray.ang.dto.entities

/**
 * Stored test result of a profile. HAMIN: [testTimeMillis] is when the result was stored (ms since epoch), 0 when
 * unknown (results stored by older builds, which restore with the field absent).
 */
data class ServerAffiliationInfo(var testDelayMillis: Long = 0L, var testTimeMillis: Long = 0L)
