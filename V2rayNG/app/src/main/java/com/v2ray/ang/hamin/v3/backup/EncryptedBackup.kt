package com.v2ray.ang.hamin.v3.backup

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoException(message: String) : Exception(message)

/**
 * Password-based encrypted backup container (standard javax.crypto only): AES-256-GCM, key from
 * PBKDF2WithHmacSHA256 with a fresh random 16-byte salt and a fresh random 12-byte nonce per file.
 *
 * Format v2 (written now):
 * `"HAMINBKP"` (8) | version = 2 (1) | kdf = 1 PBKDF2-HMAC-SHA256 (1) | iterations, big-endian (4) | salt (16) |
 * nonce (12) | ciphertext + 128-bit GCM tag. The whole 42-byte header is the GCM associated data, so changing the
 * version, the iteration count, the salt or the nonce fails authentication like a changed ciphertext byte.
 *
 * Format v1 (read only, never released): `"HAMINBKP1"` (9) | salt (16) | iv (12) | ciphertext + tag, 120 000
 * iterations, no associated data.
 *
 * A wrong password or a modified byte fails authentication and nothing is returned (GCM releases no plaintext
 * before the tag checks out). No password is stored; derived keys are wiped after use and the caller owns (and
 * wipes) the password array.
 */
object EncryptedBackup {
    private val MAGIC = "HAMINBKP".toByteArray(Charsets.US_ASCII)
    private val MAGIC_V1 = "HAMINBKP1".toByteArray(Charsets.US_ASCII)
    const val VERSION = 2
    private const val KDF_PBKDF2_SHA256 = 1

    /** OWASP (2023) recommends at least 600 000 PBKDF2-HMAC-SHA256 iterations. */
    const val ITERATIONS = 600_000

    /** Iteration counts a file may ask for; outside this the file is refused (no weak or denial-of-service values). */
    private const val MIN_ITERATIONS = 100_000
    private const val MAX_ITERATIONS = 10_000_000
    private const val V1_ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    const val HEADER_BYTES = 8 + 1 + 1 + 4 + SALT_BYTES + IV_BYTES

    /** True when [blob] starts like an encrypted HAMIN backup (v2 or v1), whatever its integrity. */
    fun isEncryptedBackup(blob: ByteArray): Boolean = isEncryptedHeader(blob, blob.size)

    /**
     * True when the first [length] bytes of [head] are the start of an encrypted backup. Reading the first
     * [HEADER_BYTES] bytes of a file is enough. A ZIP file starts with "PK" and never matches.
     */
    fun isEncryptedHeader(head: ByteArray, length: Int = head.size): Boolean {
        if (length >= HEADER_BYTES + 1 && startsWith(head, MAGIC) && head[8].toInt() == VERSION) return true
        return length > MAGIC_V1.size + SALT_BYTES + IV_BYTES && startsWith(head, MAGIC_V1)
    }

    fun encrypt(
        plain: ByteArray,
        password: CharArray,
        random: SecureRandom = SecureRandom(),
        iterations: Int = ITERATIONS,
    ): ByteArray {
        if (password.isEmpty()) throw BackupCryptoException("empty password")
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupCryptoException("bad iteration count")
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = MAGIC + byteArrayOf(VERSION.toByte(), KDF_PBKDF2_SHA256.toByte()) + intBytes(iterations) + salt + iv
        val key = deriveKey(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            return header + cipher.doFinal(plain)
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(blob: ByteArray, password: CharArray): ByteArray {
        if (password.isEmpty()) throw BackupCryptoException("empty password")
        if (!isEncryptedBackup(blob)) throw BackupCryptoException("not an encrypted HAMIN backup")
        if (startsWith(blob, MAGIC_V1)) return decryptV1(blob, password)
        if (blob[9].toInt() != KDF_PBKDF2_SHA256) throw BackupCryptoException("unsupported key derivation")
        val iterations = ((blob[10].toInt() and 0xFF) shl 24) or ((blob[11].toInt() and 0xFF) shl 16) or
            ((blob[12].toInt() and 0xFF) shl 8) or (blob[13].toInt() and 0xFF)
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupCryptoException("wrong password or damaged backup")
        val salt = blob.copyOfRange(14, 14 + SALT_BYTES)
        val iv = blob.copyOfRange(14 + SALT_BYTES, HEADER_BYTES)
        if (blob.size < HEADER_BYTES + TAG_BITS / 8) throw BackupCryptoException("wrong password or damaged backup")
        val key = deriveKey(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(blob, 0, HEADER_BYTES)
            return cipher.doFinal(blob, HEADER_BYTES, blob.size - HEADER_BYTES)
        } catch (e: Exception) {
            throw BackupCryptoException("wrong password or damaged backup")
        } finally {
            key.fill(0)
        }
    }

    private fun decryptV1(blob: ByteArray, password: CharArray): ByteArray {
        val saltStart = MAGIC_V1.size
        val ivStart = saltStart + SALT_BYTES
        val dataStart = ivStart + IV_BYTES
        val salt = blob.copyOfRange(saltStart, ivStart)
        val iv = blob.copyOfRange(ivStart, dataStart)
        val key = deriveKey(password, salt, V1_ITERATIONS)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            return cipher.doFinal(blob, dataStart, blob.size - dataStart)
        } catch (e: Exception) {
            throw BackupCryptoException("wrong password or damaged backup")
        } finally {
            key.fill(0)
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun startsWith(data: ByteArray, prefix: ByteArray): Boolean =
        data.size >= prefix.size && prefix.indices.all { data[it] == prefix[it] }

    private fun intBytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
}

/** HAMIN: a simple, local password strength hint for the backup password (no dictionary, nothing sent anywhere). */
object PasswordStrength {
    enum class Level { TooShort, Weak, Fair, Strong }

    const val MIN_LENGTH = 8

    fun estimate(password: CharArray): Level {
        if (password.size < MIN_LENGTH) return Level.TooShort
        var lower = false
        var upper = false
        var digit = false
        var other = false
        for (c in password) {
            when {
                c.isLowerCase() -> lower = true
                c.isUpperCase() -> upper = true
                c.isDigit() -> digit = true
                else -> other = true
            }
        }
        val classes = listOf(lower, upper, digit, other).count { it }
        val distinct = password.toSet().size
        return when {
            distinct <= 3 -> Level.Weak
            password.size >= 14 && classes >= 2 -> Level.Strong
            password.size >= 10 && classes >= 3 -> Level.Strong
            classes >= 2 -> Level.Fair
            password.size >= 16 -> Level.Fair
            else -> Level.Weak
        }
    }
}
