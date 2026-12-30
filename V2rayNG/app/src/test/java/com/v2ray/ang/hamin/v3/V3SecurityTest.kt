package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.backup.BackupCryptoException
import com.v2ray.ang.hamin.v3.backup.EncryptedBackup
import com.v2ray.ang.hamin.v3.iplock.ExitObservation
import com.v2ray.ang.hamin.v3.iplock.IpLock
import com.v2ray.ang.hamin.v3.iplock.IpLockState
import com.v2ray.ang.hamin.v3.routing.ChangeKind
import com.v2ray.ang.hamin.v3.routing.GuardReason
import com.v2ray.ang.hamin.v3.routing.GuardResult
import com.v2ray.ang.hamin.v3.routing.PerAppMode
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import com.v2ray.ang.hamin.v3.routing.SecureRoutingGuard
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3SecurityTest {
    @Test fun backupRoundTripAndRestore() {
        val plain = "{\"profiles\":[\"p1\",\"p2\"],\"settings\":{\"dns\":\"cloudflare\"}}".toByteArray()
        val blob = EncryptedBackup.encrypt(plain, "correct horse".toCharArray())
        assertTrue(EncryptedBackup.isEncryptedBackup(blob))
        assertFalse(blob.toString(Charsets.ISO_8859_1).contains("cloudflare"))
        val restored = EncryptedBackup.decrypt(blob, "correct horse".toCharArray())
        assertArrayEquals(plain, restored)
        assertEquals(plain.size + EncryptedBackup.HEADER_BYTES + 16, blob.size)
    }

    @Test fun backupRejectsWrongPasswordAndTampering() {
        val plain = "backup-data".toByteArray()
        val blob = EncryptedBackup.encrypt(plain, "pw".toCharArray())
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(blob, "wrong".toCharArray()) }
        val tampered = blob.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 1).toByte()
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(tampered, "pw".toCharArray()) }
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt("plain zip".toByteArray(), "pw".toCharArray()) }
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.encrypt(plain, CharArray(0)) }
        val again = EncryptedBackup.encrypt(plain, "pw".toCharArray())
        assertFalse(blob.contentEquals(again))
    }

    @Test fun ipLockWarnsOnIpOrCountryChangeOnly() {
        val (s1, r1) = IpLock.evaluate(IpLockState(), ExitObservation("198.51.100.7", "id", 1L))
        assertTrue(r1.baselineRecorded)
        assertFalse(r1.alert)
        assertEquals("baseline", r1.messageKey)
        val (s2, r2) = IpLock.evaluate(s1, ExitObservation(" 198.51.100.7 ", "ID", 2L))
        assertFalse(r2.alert)
        assertEquals("unchanged", r2.messageKey)
        assertEquals(s1, s2)
        val (s3, r3) = IpLock.evaluate(s2, ExitObservation("203.0.113.9", "id", 3L))
        assertTrue(r3.ipChanged)
        assertTrue(r3.alert)
        assertEquals("ip_changed", r3.messageKey)
        assertFalse(r3.countryChanged)
        val (_, r4) = IpLock.evaluate(s3, ExitObservation("203.0.113.9", "pl", 4L))
        assertTrue(r4.countryChanged)
        assertEquals("country_changed", r4.messageKey)
        val (_, r5) = IpLock.evaluate(s3, ExitObservation("", null, 5L))
        assertFalse(r5.alert)
        assertEquals("unknown", r5.messageKey)
        val (s6, r6) = IpLock.evaluate(IpLockState(ExitObservation("192.0.2.1", "id", 1L)), ExitObservation("192.0.2.2", "pl", 2L))
        assertEquals(s6, s6)
        assertTrue(r6.alert)
        assertEquals("ip_and_country_changed", r6.messageKey)
    }

    @Test fun guardProtectsKillSwitchAndPerAppRouting() {
        val base = RoutingPolicy(killSwitchEnabled = true, perAppMode = PerAppMode.ALLOW_SELECTED, allowedPackages = setOf("a.b"))
        assertEquals(GuardResult.Allowed, SecureRoutingGuard.validate(base, base, ChangeKind.DNS))
        assertEquals(GuardResult.Allowed, SecureRoutingGuard.validate(base, base, ChangeKind.PROFILE))
        val killOff = SecureRoutingGuard.validate(base, base.copy(killSwitchEnabled = false), ChangeKind.MUX)
        assertEquals(GuardResult.Rejected(GuardReason.KILL_SWITCH_MAY_NOT_BE_DISABLED), killOff)
        val perApp = SecureRoutingGuard.validate(base, base.copy(allowedPackages = setOf("a.b", "c.d")), ChangeKind.DNS)
        assertEquals(GuardResult.Rejected(GuardReason.PER_APP_RULES_CHANGED), perApp)
        val direct = SecureRoutingGuard.validate(base, base, ChangeKind.ROUTING_RULES)
        assertEquals(GuardResult.Rejected(GuardReason.CHANGE_NOT_ALLOWED_FOR_AUTOMATION), direct)
        val killChange = SecureRoutingGuard.validate(base, base, ChangeKind.KILL_SWITCH)
        assertEquals(GuardResult.Rejected(GuardReason.CHANGE_NOT_ALLOWED_FOR_AUTOMATION), killChange)
        val killWasOff = RoutingPolicy(killSwitchEnabled = false)
        assertEquals(GuardResult.Allowed, SecureRoutingGuard.validate(killWasOff, killWasOff, ChangeKind.DNS))
    }
}
