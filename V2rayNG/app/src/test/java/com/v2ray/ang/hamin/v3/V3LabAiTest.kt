package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.ai.OnlineAnalysisPolicy
import com.v2ray.ang.hamin.v3.ai.SuggestionResult
import com.v2ray.ang.hamin.v3.lab.DecisionAction
import com.v2ray.ang.hamin.v3.lab.DecisionReason
import com.v2ray.ang.hamin.v3.lab.LabEngine
import com.v2ray.ang.hamin.v3.lab.LabExporter
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.LabRecord
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3LabAiTest {
    private fun measured(success: Int, fail: Int, latency: Int, jitter: Int = 30, kbps: Int = 5000, outage: Int = 0) =
        LabMeasurement(TrialStatus.VERIFIED, success, fail, latency, jitter, kbps, outage)

    @Test fun keepOnlyClearVerifiedImprovement() {
        val base = measured(9, 1, 400)
        val better = measured(10, 0, 250)
        val keep = LabEngine.decide(base, better)
        assertEquals(DecisionAction.KEEP, keep.action)
        assertEquals(DecisionReason.IMPROVED, keep.reason)
        val equal = LabEngine.decide(base, measured(9, 1, 400))
        assertEquals(DecisionAction.ROLLBACK, equal.action)
        assertEquals(DecisionReason.NO_MEASURABLE_GAIN, equal.reason)
        val tiny = LabEngine.decide(base, measured(9, 1, 380))
        assertEquals(DecisionAction.ROLLBACK, tiny.action)
    }

    @Test fun throughputIsScoredAndCanDecideATrial() {
        val low = measured(10, 0, 300, jitter = 20, kbps = 100)
        val high = measured(10, 0, 300, jitter = 20, kbps = 100_000)
        val unknown = LabMeasurement(TrialStatus.VERIFIED, 10, 0, 300, 20, null, 0)
        val lowScore = LabEngine.score(low)!!
        val highScore = LabEngine.score(high)!!
        val unknownScore = LabEngine.score(unknown)!!
        assertTrue(highScore > lowScore)
        assertTrue(highScore - lowScore > 4.0)
        assertTrue(unknownScore < lowScore)
        val keep = LabEngine.decide(low, high)
        assertEquals(DecisionAction.KEEP, keep.action)
        assertEquals(DecisionReason.IMPROVED, keep.reason)
        assertEquals(highScore, keep.scoreAfter!!, 1e-9)
        val drop = LabEngine.decide(high, low)
        assertEquals(DecisionAction.ROLLBACK, drop.action)
        assertEquals(DecisionReason.SLOWER_REAL_TRAFFIC, drop.reason)
    }

    @Test fun failedOrUnverifiedTrialIsRolledBack() {
        val base = measured(9, 1, 400)
        assertEquals(DecisionAction.ROLLBACK, LabEngine.decide(base, measured(0, 5, 0)).action)
        val inProgress = LabEngine.decide(base, LabMeasurement(TrialStatus.IN_PROGRESS, 2, 0, 300))
        assertEquals(DecisionAction.EVALUATING, inProgress.action)
        assertEquals(DecisionReason.MORE_SAMPLES_NEEDED, inProgress.reason)
        val tooFew = LabEngine.decide(base, measured(2, 0, 100))
        assertEquals(DecisionAction.ROLLBACK, tooFew.action)
        assertEquals(DecisionAction.ROLLBACK, LabEngine.decide(LabMeasurement(TrialStatus.NOT_DONE), base).action)
    }

    @Test fun labCsvRedactsSecretsAndLinks() {
        val record = LabRecord(
            measuredAtMillis = 1234L, networkKey = "mci", apn = "mci", countryCode = "IR", protocol = "vless",
            dns = "vless://secret-uuid@1.2.3.4:443", ipVersion = "ipv4", muxEnabled = false, killSwitchEnabled = true,
            variable = TrialVariable.DNS, candidateToken = "cloudflare",
            baseline = measured(9, 1, 400), candidate = measured(10, 0, 250), decision = LabEngine.decide(measured(9, 1, 400), measured(10, 0, 250)),
        )
        val csv = LabExporter.toCsv(listOf(record))
        val lines = csv.trim().split("\n")
        assertEquals(2, lines.size)
        assertTrue(csv.contains("[redacted]"))
        assertFalse(csv.contains("secret-uuid"))
        assertFalse(csv.contains("1.2.3.4"))
        assertFalse(csv.contains("vless://"))
        assertTrue(lines[0].startsWith("measured_at,network,apn"))
        assertTrue(lines[1].contains("\"KEEP\""))
        assertEquals("", LabExporter.clean(null))
        assertEquals("\"[redacted]\"", LabExporter.clean("token=abc"))
    }

    @Test fun telemetryIsWhitelistedAndNeedsConsent() {
        val t = OnlineAnalysisPolicy.sanitize(
            mapOf(
                "network_type" to "MCI", "protocol" to "vless", "health_state" to "weak",
                "failure_category" to "high_latency", "latency_bucket" to "lt_800", "drops_last_hour" to "99",
                "stability_score" to "55", "server_address" to "1.2.3.4", "uuid" to "secret", "raw_log" to "anything",
            )
        )
        assertEquals("mci", t.networkType)
        assertEquals(60, t.dropsLastHour)
        assertNull(OnlineAnalysisPolicy.buildPayload(false, t))
        val payload = OnlineAnalysisPolicy.buildPayload(true, t)
        assertNotNull(payload)
        assertEquals(setOf("network_type", "day_part", "protocol", "health_state", "failure_category", "latency_bucket", "drops_last_hour", "stability_score"), payload!!.keys)
        assertFalse(payload.toString().contains("1.2.3.4"))
        assertFalse(payload.toString().contains("secret"))
        val unknown = OnlineAnalysisPolicy.sanitize(mapOf("network_type" to "something-else", "protocol" to "weird"))
        assertEquals("none", unknown.networkType)
        assertEquals("other", unknown.protocol)
    }

    @Test fun modelSuggestionIsValidatedAndNeverDirectlyApplied() {
        val tokens = setOf("p1", "p2")
        val dns = OnlineAnalysisPolicy.validateSuggestion("DNS", "cloudflare", tokens)
        assertTrue(dns is SuggestionResult.AcceptedForTrial)
        assertEquals(TrialVariable.DNS, (dns as SuggestionResult.AcceptedForTrial).variable)
        assertEquals("cloudflare", dns.value)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion("PROFILE", "p2", tokens) is SuggestionResult.AcceptedForTrial)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion("PROFILE", "p9", tokens) is SuggestionResult.Rejected)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion("KILL_SWITCH", "off", tokens) is SuggestionResult.Rejected)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion("DNS", "vless://x", tokens) is SuggestionResult.Rejected)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion("MUX", "on", tokens) is SuggestionResult.AcceptedForTrial)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion("MUX", "maybe", tokens) is SuggestionResult.Rejected)
        assertTrue(OnlineAnalysisPolicy.validateSuggestion(null, "on", tokens) is SuggestionResult.Rejected)
        assertTrue(OnlineAnalysisPolicy.onTransportFailure("timeout") is SuggestionResult.FallbackToLocal)
    }
}
