package com.bluevault.app

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Optional fingerprint/face quick-unlock.
 *
 * The master password is encrypted once with an AES key that lives in the
 * Android Keystore (hardware-backed on most devices, never leaves the
 * device and is not exportable). The ciphertext + IV are kept in private
 * preferences. After a successful biometric prompt the app decrypts the
 * password in memory and goes through the normal unlock path — biometric
 * success alone never reveals entries directly.
 *
 * Note: if the user enrolls a new fingerprint the keystore key may be
 * invalidated depending on device settings; the app then simply asks for
 * the master password again and re-creates the blob on next enable.
 */
class BiometricStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("bluevault_biometric", Context.MODE_PRIVATE)

    val hasStoredPassword: Boolean
        get() = prefs.contains(KEY_BLOB)

    fun storePassword(password: CharArray) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val plain = String(password).toByteArray(Charsets.UTF_8)
            val encrypted = cipher.doFinal(plain)
            plain.fill(0)
            val blob = JSONObject().apply {
                put("iv", Crypto.b64(cipher.iv))
                put("data", Crypto.b64(encrypted))
            }
            prefs.edit().putString(KEY_BLOB, blob.toString()).apply()
        } catch (e: Exception) {
            clear()
        }
    }

    fun readPassword(): CharArray? {
        val raw = prefs.getString(KEY_BLOB, null) ?: return null
        return try {
            val blob = JSONObject(raw)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(128, Crypto.unb64(blob.getString("iv"))),
            )
            val plain = cipher.doFinal(Crypto.unb64(blob.getString("data")))
            String(plain, Charsets.UTF_8).toCharArray()
                .also { plain.fill(0) }
        } catch (e: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_BLOB).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        )
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ALIAS = "bluevault_biometric_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_BLOB = "encrypted_password"
    }
}
