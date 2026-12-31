package com.immortalmgs.txtvault2

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted-at-rest copy of the vault's logins, read by
 * [TxtAutofillService] when another app asks for autofill.
 *
 * The JSON list is sealed with an AndroidKeyStore AES-256-GCM key.
 * Unlike the fingerprint-unlock key this one is deliberately NOT
 * user-authentication-bound: the service must be able to decrypt
 * while the vault app is locked/backgrounded (that is the whole
 * point of autofill), so protection rests on the hardware-backed
 * keystore plus the app-private storage. Turning autofill off in
 * the sidebar wipes both the ciphertext and the key.
 */
object AutofillStore {

    private const val PREFS = "txt_autofill"
    private const val KEY_ALIAS = "txt_autofill_key"
    private const val PREF_IV = "iv"
    private const val PREF_CIPHERTEXT = "ciphertext"
    private const val PREF_LOG = "debug_log"
    private const val PREF_PENDING_IV = "pending_iv"
    private const val PREF_PENDING_CIPHERTEXT = "pending_ciphertext"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyStore(): KeyStore =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        val store = keyStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(context: Context, json: String): Pair<String, String>? {
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val ciphertext = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP) to
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        } catch (e: Exception) {
            // Store unavailable (e.g. keystore error): the caller
            // simply keeps whatever it had before.
            null
        }
    }

    private fun decrypt(context: Context, ivText: String?, ciphertextText: String?): String? {
        return try {
            val iv = Base64.decode(ivText ?: "", Base64.NO_WRAP)
            val ciphertext = Base64.decode(ciphertextText ?: "", Base64.NO_WRAP)
            if (iv.isEmpty() || ciphertext.isEmpty()) {
                null
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun save(context: Context, json: String) {
        val encrypted = encrypt(context, json) ?: return
        prefs(context).edit()
            .putString(PREF_IV, encrypted.first)
            .putString(PREF_CIPHERTEXT, encrypted.second)
            .apply()
    }

    @Synchronized
    fun load(context: Context): String? {
        val store = prefs(context)
        return decrypt(context, store.getString(PREF_IV, ""), store.getString(PREF_CIPHERTEXT, ""))
    }

    /**
     * Logins the user confirmed at the in-browser save prompt
     * (SaveAutofillActivity) but that have not been imported into
     * the vault yet. Sealed with the same keystore key; wiped
     * together with everything else when autofill is turned off.
     */
    @Synchronized
    fun savePending(context: Context, json: String) {
        val encrypted = encrypt(context, json) ?: return
        prefs(context).edit()
            .putString(PREF_PENDING_IV, encrypted.first)
            .putString(PREF_PENDING_CIPHERTEXT, encrypted.second)
            .apply()
    }

    @Synchronized
    fun loadPending(context: Context): String? {
        val store = prefs(context)
        return decrypt(
            context,
            store.getString(PREF_PENDING_IV, ""),
            store.getString(PREF_PENDING_CIPHERTEXT, ""),
        )
    }

    @Synchronized
    fun clearPending(context: Context) {
        prefs(context).edit()
            .remove(PREF_PENDING_IV)
            .remove(PREF_PENDING_CIPHERTEXT)
            .apply()
    }

    @Synchronized
    fun has(context: Context): Boolean {
        return try {
            val store = prefs(context)
            store.contains(PREF_IV) && store.contains(PREF_CIPHERTEXT) &&
                keyStore().containsAlias(KEY_ALIAS)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Diagnostic lines for the sidebar (package/domain/field counts
     * only — never credential values), capped in length. Cleared
     * together with the credentials when autofill is turned off.
     */
    @Synchronized
    fun appendLog(context: Context, message: String) {
        try {
            val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date())
            val existing = prefs(context).getString(PREF_LOG, "") ?: ""
            val combined = if (existing.isEmpty()) "$time $message" else existing + "\n" + "$time $message"
            val trimmed = if (combined.length > 4000) combined.takeLast(4000) else combined
            prefs(context).edit().putString(PREF_LOG, trimmed).apply()
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun debugLog(context: Context): String {
        return try {
            prefs(context).getString(PREF_LOG, "") ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    @Synchronized
    fun clear(context: Context) {
        try {
            prefs(context).edit().clear().apply()
        } catch (e: Exception) {
        }
        try {
            val store = keyStore()
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        } catch (e: Exception) {
        }
    }
}
