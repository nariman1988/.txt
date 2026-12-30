package com.bluevault.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import javax.crypto.spec.SecretKeySpec

enum class MainTab { VAULT, GENERATOR, SETTINGS }

sealed interface Screen {
    data object Setup : Screen
    data object Locked : Screen
    data object Main : Screen
    data class Detail(val entryId: String) : Screen
    data class Edit(val entryId: String?) : Screen // null = new entry
}

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val store = VaultStore(application)
    val prefs = AppPrefs(application)
    private val biometricStore = BiometricStore(application)

    var screen by mutableStateOf<Screen>(
        if (store.exists()) Screen.Locked else Screen.Setup
    )
        private set

    var tab by mutableStateOf(MainTab.VAULT)
        private set

    val entries = mutableStateListOf<VaultEntry>()

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var noticeMessage by mutableStateOf<String?>(null)
        private set

    /** Bumped on any user interaction; drives the inactivity auto-lock timer. */
    var interactionTick by mutableStateOf(0)
        private set

    var autoLockMinutes by mutableStateOf(prefs.autoLockMinutes)
        private set

    var biometricEnabled by mutableStateOf(prefs.biometricEnabled)
        private set

    var clipboardClearSeconds by mutableStateOf(prefs.clipboardClearSeconds)
        private set

    // The master password + derived key live only in memory while unlocked.
    private var masterPassword: CharArray? = null
    private var derivedKey: SecretKeySpec? = null

    val isUnlocked: Boolean get() = masterPassword != null

    /** True when the vault file already exists (unlock vs. first-time setup). */
    val hasVault: Boolean get() = store.exists()

    /** True when biometric quick-unlock can be offered on the lock screen. */
    val canOfferBiometric: Boolean
        get() = biometricEnabled && biometricStore.hasStoredPassword

    fun bumpInteraction() {
        interactionTick++
    }

    fun clearMessages() {
        errorMessage = null
        noticeMessage = null
    }

    // ------------------------------------------------------------------ setup

    fun createVault(password: CharArray, enableBiometric: Boolean) {
        store.create(emptyList(), password)
        masterPassword = password.copyOf()
        derivedKey = Crypto.deriveKey(password, store.salt!!)
        entries.clear()
        if (enableBiometric) {
            biometricStore.storePassword(password)
            prefs.biometricEnabled = true
            biometricEnabled = true
        }
        screen = Screen.Main
        tab = MainTab.VAULT
        noticeMessage = "Vault created — everything stays on this device."
    }

    fun unlock(password: CharArray): Boolean {
        val unlocked = store.unlock(password)
        if (unlocked == null) {
            errorMessage = "Incorrect master password. Try again."
            return false
        }
        masterPassword = password.copyOf()
        derivedKey = Crypto.deriveKey(password, store.salt!!)
        entries.clear()
        entries.addAll(
            unlocked.sortedByDescending { it.updatedAt }
        )
        errorMessage = null
        screen = Screen.Main
        tab = MainTab.VAULT
        bumpInteraction()
        return true
    }

    /** Reads the keystore-protected password blob; call after biometric OK. */
    fun unlockWithBiometric(): Boolean {
        val password = biometricStore.readPassword() ?: run {
            errorMessage = "Biometric unlock is no longer available. Enter your master password."
            return false
        }
        val ok = unlock(password)
        password.fill('\u0000')
        return ok
    }

    fun lock() {
        masterPassword?.fill('\u0000')
        masterPassword = null
        derivedKey = null
        entries.clear()
        tab = MainTab.VAULT
        screen = if (store.exists()) Screen.Locked else Screen.Setup
        clearMessages()
    }

    // ---------------------------------------------------------------- entries

    fun openEntry(id: String) {
        screen = Screen.Detail(id)
    }

    fun openNewEntry(prefillPassword: String = "") {
        pendingGeneratedPassword = prefillPassword
        screen = Screen.Edit(null)
    }

    fun openEdit(id: String) {
        screen = Screen.Edit(id)
    }

    fun goHome() {
        tab = MainTab.VAULT
        screen = Screen.Main
    }

    fun selectTab(newTab: MainTab) {
        tab = newTab
        screen = Screen.Main
        bumpInteraction()
    }

    /** Password produced by the standalone generator, consumed by Edit (New). */
    var pendingGeneratedPassword: String by mutableStateOf("")
        private set

    fun consumePendingPassword(): String {
        val value = pendingGeneratedPassword
        pendingGeneratedPassword = ""
        return value
    }

    fun entryById(id: String?): VaultEntry? =
        entries.firstOrNull { it.id == id }

    fun saveEntry(entry: VaultEntry) {
        val password = masterPassword ?: run {
            errorMessage = "Vault is locked."
            return
        }
        val now = System.currentTimeMillis()
        val stamped = if (entries.any { it.id == entry.id }) {
            entry.copy(updatedAt = now).also {
                val index = entries.indexOfFirst { e -> e.id == entry.id }
                entries[index] = it
            }
        } else {
            entry.copy(createdAt = entry.createdAt, updatedAt = now).also {
                entries.add(0, it)
            }
        }
        // Keep favorites/newest first.
        val sorted = entries.sortedByDescending { it.updatedAt }
        entries.clear(); entries.addAll(sorted)
        persist(password)
        noticeMessage = "Saved “${stamped.title}”."
        screen = Screen.Detail(stamped.id)
        bumpInteraction()
    }

    fun deleteEntry(id: String) {
        val password = masterPassword ?: return
        entries.removeAll { it.id == id }
        persist(password)
        noticeMessage = "Entry deleted."
        goHome()
    }

    fun toggleFavorite(id: String) {
        val password = masterPassword ?: return
        val index = entries.indexOfFirst { it.id == id }
        if (index < 0) return
        entries[index] = entries[index].copy(
            favorite = !entries[index].favorite,
            updatedAt = System.currentTimeMillis(),
        )
        persist(password)
        bumpInteraction()
    }

    private fun persist(password: CharArray) {
        // Re-derive from the in-memory password so the salt stays stable.
        val key = derivedKey ?: Crypto.deriveKey(password, store.salt!!)
        derivedKey = key
        store.saveWithKey(entries.toList(), key)
    }

    // --------------------------------------------------------------- security

    fun setAutoLockMinutes(minutes: Int) {
        autoLockMinutes = minutes
        prefs.autoLockMinutes = minutes
        bumpInteraction()
    }

    fun setClipboardClearSeconds(seconds: Int) {
        clipboardClearSeconds = seconds
        prefs.clipboardClearSeconds = seconds
    }

    /** Enables/disables biometric quick-unlock. Requires unlocked vault. */
    fun setBiometricEnabled(enabled: Boolean) {
        if (enabled) {
            val password = masterPassword
            if (password == null) {
                errorMessage = "Unlock your vault first."
                return
            }
            biometricStore.storePassword(password)
        } else {
            biometricStore.clear()
        }
        prefs.biometricEnabled = enabled
        biometricEnabled = enabled
    }

    fun changeMasterPassword(current: CharArray, newPassword: CharArray): Boolean {
        if (masterPassword == null ||
            !masterPassword.contentEquals(current)
        ) {
            errorMessage = "Current master password is incorrect."
            return false
        }
        // create() generates a fresh salt and re-encrypts the given entries.
        store.create(entries.toList(), newPassword)
        masterPassword = newPassword.copyOf()
        derivedKey = Crypto.deriveKey(newPassword, store.salt!!)
        if (biometricEnabled) biometricStore.storePassword(newPassword)
        errorMessage = null
        noticeMessage = "Master password changed."
        bumpInteraction()
        return true
    }

    fun eraseVault() {
        masterPassword?.fill('\u0000')
        masterPassword = null
        derivedKey = null
        entries.clear()
        biometricStore.clear()
        prefs.biometricEnabled = false
        biometricEnabled = false
        store.deleteVault()
        screen = Screen.Setup
        clearMessages()
    }

    // ---------------------------------------------------------------- backup

    fun exportBytes(): ByteArray? = store.exportBytes()

    /** Imports an encrypted backup. The current master password must decrypt it. */
    fun importBackup(bytes: ByteArray, password: CharArray): Boolean {
        val imported = store.tryDecryptBytes(bytes, password)
        if (imported == null) {
            errorMessage = "Could not decrypt that backup. Check the master password."
            return false
        }
        store.importBytes(bytes)
        masterPassword = password.copyOf()
        derivedKey = Crypto.deriveKey(password, store.salt!!)
        if (biometricEnabled) biometricStore.storePassword(password)
        entries.clear()
        entries.addAll(imported.sortedByDescending { it.updatedAt })
        errorMessage = null
        noticeMessage = "Backup restored (${imported.size} entries)."
        screen = Screen.Main
        tab = MainTab.VAULT
        return true
    }

    // ------------------------------------------------------------------ misc

    fun setError(message: String?) {
        errorMessage = message
    }

    fun setNotice(message: String?) {
        noticeMessage = message
    }

    override fun onCleared() {
        masterPassword?.fill('\u0000')
        masterPassword = null
        derivedKey = null
        super.onCleared()
    }
}
