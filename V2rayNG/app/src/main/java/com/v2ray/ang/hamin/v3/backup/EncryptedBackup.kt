package com.v2ray.ang.hamin.v3.backup

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoException(message: String) : Exception(message)

/**
 * Password-based encrypted backup container: AES-256-GCM with a fresh salt and IV per file.
 * File layout: "HAMINBKP1" (9 bytes) | salt (16) | iv (12) | ciphertext + GCM tag.
 * A wrong password or a modified byte fails authentication and nothing is returned.
 */
object EncryptedBackup {
    private val MAGIC = "HAMINBKP1".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256

    fun isEncryptedBackup(blob: ByteArray): Boolean =
        blob.size > MAGIC.size + SALT_BYTES + IV_BYTES && MAGIC.indices.all { blob[it] == MAGIC[it] }

    fun encrypt(plain: ByteArray, password: CharArray, random: SecureRandom = SecureRandom()): ByteArray {
        if (password.isEmpty()) throw BackupCryptoException("empty password")
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            val encrypted = cipher.doFinal(plain)
            return MAGIC + salt + iv + encrypted
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(blob: ByteArray, password: CharArray): ByteArray {
        if (password.isEmpty()) throw BackupCryptoException("empty password")
        if (!isEncryptedBackup(blob)) throw BackupCryptoException("not an encrypted HAMIN backup")
        val saltStart = MAGIC.size
        val ivStart = saltStart + SALT_BYTES
        val dataStart = ivStart + IV_BYTES
        val salt = blob.copyOfRange(saltStart, ivStart)
        val iv = blob.copyOfRange(ivStart, dataStart)
        val key = deriveKey(password, salt)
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

    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
