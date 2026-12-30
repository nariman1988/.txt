package com.bluevault.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.crypto.spec.SecretKeySpec

/**
 * Persists the vault as a single encrypted file (`vault.enc`) in the app's
 * private storage. The file is a JSON envelope:
 *
 * { "version": 1, "salt": "<b64>", "iv": "<b64>", "data": "<b64 ciphertext>" }
 *
 * Plaintext entries never touch disk outside this envelope.
 */
class VaultStore(context: Context) {

    private val file: File = File(context.filesDir, "vault.enc")

    /** Salt for the current vault; kept in memory after create/unlock. */
    var salt: ByteArray? = null
        private set

    fun exists(): Boolean = file.exists() && file.length() > 0

    /** Encrypts [entries] with a key derived from [password] and a fresh IV. */
    fun create(entries: List<VaultEntry>, password: CharArray) {
        salt = Crypto.randomSalt()
        save(entries, password)
    }

    fun save(entries: List<VaultEntry>, password: CharArray) {
        val currentSalt = salt ?: Crypto.randomSalt().also { salt = it }
        val key = Crypto.deriveKey(password, currentSalt)
        writeEnvelope(entries, key, currentSalt)
    }

    fun saveWithKey(entries: List<VaultEntry>, key: SecretKeySpec) {
        val currentSalt = salt ?: error("Vault salt missing — unlock first")
        writeEnvelope(entries, key, currentSalt)
    }

    /**
     * Decrypts the vault with [password].
     * @return the entries, or null if the file is missing/corrupt or the
     *         password is wrong (GCM tag mismatch).
     */
    fun unlock(password: CharArray): List<VaultEntry>? {
        val envelope = readEnvelopeFile(file) ?: return null
        return try {
            val parsedSalt = Crypto.unb64(envelope.getString("salt"))
            val key = Crypto.deriveKey(password, parsedSalt)
            val plain = Crypto.decrypt(
                Crypto.Encrypted(
                    iv = Crypto.unb64(envelope.getString("iv")),
                    cipherText = Crypto.unb64(envelope.getString("data")),
                ),
                key,
            )
            salt = parsedSalt
            parseEntries(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Validates an imported backup against [password] without touching the
     * current vault. Returns the entries if the password decrypts the backup.
     */
    fun tryDecryptBytes(bytes: ByteArray, password: CharArray): List<VaultEntry>? {
        return try {
            val envelope = JSONObject(String(bytes, Charsets.UTF_8))
            val parsedSalt = Crypto.unb64(envelope.getString("salt"))
            val key = Crypto.deriveKey(password, parsedSalt)
            val plain = Crypto.decrypt(
                Crypto.Encrypted(
                    iv = Crypto.unb64(envelope.getString("iv")),
                    cipherText = Crypto.unb64(envelope.getString("data")),
                ),
                key,
            )
            parseEntries(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /** Raw bytes of the current encrypted vault file, for export/backup. */
    fun exportBytes(): ByteArray? =
        if (file.exists()) file.readBytes() else null

    /** Replaces the vault file with imported (already-encrypted) bytes. */
    fun importBytes(bytes: ByteArray) {
        val envelopeSalt = JSONObject(String(bytes, Charsets.UTF_8))
            .getString("salt")
        salt = Crypto.unb64(envelopeSalt)
        file.writeBytes(bytes)
    }

    fun deleteVault() {
        salt = null
        if (file.exists()) file.delete()
    }

    private fun writeEnvelope(entries: List<VaultEntry>, key: SecretKeySpec, saltBytes: ByteArray) {
        val plain = serializeEntries(entries).toByteArray(Charsets.UTF_8)
        val encrypted = Crypto.encrypt(plain, key)
        val envelope = JSONObject().apply {
            put("version", 1)
            put("salt", Crypto.b64(saltBytes))
            put("iv", Crypto.b64(encrypted.iv))
            put("data", Crypto.b64(encrypted.cipherText))
        }
        file.writeText(envelope.toString(), Charsets.UTF_8)
    }

    private fun readEnvelopeFile(f: File): JSONObject? {
        if (!f.exists()) return null
        return try {
            JSONObject(f.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    private fun serializeEntries(entries: List<VaultEntry>): String {
        val array = JSONArray()
        entries.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    private fun parseEntries(json: String): List<VaultEntry> {
        val array = JSONArray(json)
        val result = mutableListOf<VaultEntry>()
        for (i in 0 until array.length()) {
            result += VaultEntry.fromJson(array.getJSONObject(i))
        }
        return result
    }
}
