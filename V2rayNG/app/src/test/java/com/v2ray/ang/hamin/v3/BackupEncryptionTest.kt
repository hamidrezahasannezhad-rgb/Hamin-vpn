package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.backup.BackupCryptoException
import com.v2ray.ang.hamin.v3.backup.EncryptedBackup
import com.v2ray.ang.hamin.v3.backup.PasswordStrength
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupEncryptionTest {
    // A lower iteration count keeps the test fast; the default is checked separately.
    private val fast = 100_000

    private fun zipBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("MAIN"))
            zip.write("subscription=https://example.invalid/sub".toByteArray())
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    @Test fun roundTripKeepsZipBytesAndHidesContent() {
        val plain = zipBytes()
        val blob = EncryptedBackup.encrypt(plain, "Correct-Horse-9".toCharArray(), iterations = fast)
        assertTrue(EncryptedBackup.isEncryptedBackup(blob))
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("example.invalid"))
        assertArrayEquals(plain, EncryptedBackup.decrypt(blob, "Correct-Horse-9".toCharArray()))
        assertEquals(plain.size + EncryptedBackup.HEADER_BYTES + 16, blob.size)
        // Fresh salt and nonce every time.
        val again = EncryptedBackup.encrypt(plain, "Correct-Horse-9".toCharArray(), iterations = fast)
        assertNotEquals(blob.copyOfRange(14, 42).toList(), again.copyOfRange(14, 42).toList())
    }

    @Test fun defaultParametersAreStrong() {
        assertTrue(EncryptedBackup.ITERATIONS >= 310_000)
        val blob = EncryptedBackup.encrypt("x".toByteArray(), "password1".toCharArray())
        assertEquals('H'.code.toByte(), blob[0])
        assertEquals(2, blob[8].toInt())
        val iterations = ((blob[10].toInt() and 0xFF) shl 24) or ((blob[11].toInt() and 0xFF) shl 16) or
            ((blob[12].toInt() and 0xFF) shl 8) or (blob[13].toInt() and 0xFF)
        assertEquals(EncryptedBackup.ITERATIONS, iterations)
    }

    @Test fun wrongPasswordFailsWithoutOutput() {
        val blob = EncryptedBackup.encrypt(zipBytes(), "right-password".toCharArray(), iterations = fast)
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(blob, "wrong-password".toCharArray()) }
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(blob, CharArray(0)) }
    }

    @Test fun anyTamperedByteFailsIncludingTheHeader() {
        val blob = EncryptedBackup.encrypt(zipBytes(), "right-password".toCharArray(), iterations = fast)
        // Salt, nonce, ciphertext and tag positions, and the KDF id.
        for (pos in listOf(9, 14, 30, 41, 42, blob.size / 2, blob.size - 1)) {
            val t = blob.copyOf()
            t[pos] = (t[pos].toInt() xor 0x01).toByte()
            assertThrows(BackupCryptoException::class.java, { EncryptedBackup.decrypt(t, "right-password".toCharArray()) }, "byte $pos")
        }
        // Iteration count changed to another valid value: caught by the authenticated header.
        val iter = blob.copyOf()
        iter[11] = (iter[11].toInt() xor 0x10).toByte()
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(iter, "right-password".toCharArray()) }
        // Absurd iteration count: refused before any key derivation.
        val huge = blob.copyOf()
        huge[10] = 0x7F
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(huge, "right-password".toCharArray()) }
        // Truncated.
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(blob.copyOf(50), "right-password".toCharArray()) }
    }

    @Test fun legacyPlainZipIsDetectedAsNotEncrypted() {
        val zip = zipBytes()
        assertEquals('P'.code.toByte(), zip[0])
        assertFalse(EncryptedBackup.isEncryptedBackup(zip))
        assertFalse(EncryptedBackup.isEncryptedHeader(zip, minOf(zip.size, EncryptedBackup.HEADER_BYTES + 1)))
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(zip, "pw".toCharArray()) }
        // Too short to be a header.
        assertFalse(EncryptedBackup.isEncryptedHeader("HAMINBKP".toByteArray()))
        // Header check works from the first bytes of a file alone.
        val blob = EncryptedBackup.encrypt(zip, "pw-pw-pw-pw".toCharArray(), iterations = fast)
        assertTrue(EncryptedBackup.isEncryptedHeader(blob.copyOf(EncryptedBackup.HEADER_BYTES + 1)))
    }

    @Test fun versionOneFilesStillDecrypt() {
        val plain = zipBytes()
        val password = "old-format".toCharArray()
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password, salt, 120_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val v1 = "HAMINBKP1".toByteArray(Charsets.US_ASCII) + salt + iv + cipher.doFinal(plain)
        assertTrue(EncryptedBackup.isEncryptedBackup(v1))
        assertArrayEquals(plain, EncryptedBackup.decrypt(v1, password))
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.decrypt(v1, "nope".toCharArray()) }
    }

    @Test fun refusesWeakParametersOnWrite() {
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.encrypt(byteArrayOf(1), "pw".toCharArray(), iterations = 1000) }
        assertThrows(BackupCryptoException::class.java) { EncryptedBackup.encrypt(byteArrayOf(1), CharArray(0), iterations = fast) }
    }

    @Test fun passwordStrengthHint() {
        assertEquals(PasswordStrength.Level.TooShort, PasswordStrength.estimate("abc".toCharArray()))
        assertEquals(PasswordStrength.Level.Weak, PasswordStrength.estimate("aaaaaaaaaa".toCharArray()))
        assertEquals(PasswordStrength.Level.Weak, PasswordStrength.estimate("abcdefgh".toCharArray()))
        assertEquals(PasswordStrength.Level.Fair, PasswordStrength.estimate("abcdefg1".toCharArray()))
        assertEquals(PasswordStrength.Level.Strong, PasswordStrength.estimate("Abcdefg1xy".toCharArray()))
        assertEquals(PasswordStrength.Level.Strong, PasswordStrength.estimate("correct horse battery".toCharArray()))
    }
}
