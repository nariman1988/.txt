package com.bluevault.app

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptography for BlueVault.
 *
 * - Key derivation: PBKDF2WithHmacSHA256, 210,000 iterations, 256-bit key,
 *   per-vault random 128-bit salt.
 * - Encryption: AES/GCM/NoPadding (AES-256-GCM), fresh random 96-bit IV per save.
 *
 * The master password itself is never stored anywhere. A wrong password fails
 * GCM authentication on decrypt, which is how unlock verifies credentials.
 */
object Crypto {

    const val PBKDF2_ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun randomSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    data class Encrypted(val iv: ByteArray, val cipherText: ByteArray)

    fun encrypt(plainText: ByteArray, key: SecretKeySpec): Encrypted {
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return Encrypted(iv, cipher.doFinal(plainText))
    }

    /** @throws javax.crypto.AEADBadTagException when the password is wrong. */
    fun decrypt(encrypted: Encrypted, key: SecretKeySpec): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key,
            GCMParameterSpec(GCM_TAG_BITS, encrypted.iv),
        )
        return cipher.doFinal(encrypted.cipherText)
    }

    fun b64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    fun unb64(text: String): ByteArray =
        Base64.decode(text, Base64.NO_WRAP)
}
