package com.bluevault.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Non-sensitive settings only (auto-lock timeout, biometric opt-in).
 * Secrets are never stored here in plaintext — see BiometricStore.
 */
class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("bluevault_prefs", Context.MODE_PRIVATE)

    /** Minutes of inactivity before auto-lock. 0 = never (while foregrounded). */
    var autoLockMinutes: Int
        get() = prefs.getInt(KEY_AUTO_LOCK, 5)
        set(value) = prefs.edit().putInt(KEY_AUTO_LOCK, value).apply()

    var biometricEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC, value).apply()

    /** Seconds before a copied password is cleared from the clipboard. 0 = keep. */
    var clipboardClearSeconds: Int
        get() = prefs.getInt(KEY_CLIPBOARD_CLEAR, 45)
        set(value) = prefs.edit().putInt(KEY_CLIPBOARD_CLEAR, value).apply()

    companion object {
        private const val KEY_AUTO_LOCK = "auto_lock_minutes"
        private const val KEY_BIOMETRIC = "biometric_enabled"
        private const val KEY_CLIPBOARD_CLEAR = "clipboard_clear_seconds"

        val AUTO_LOCK_OPTIONS = listOf(0, 1, 5, 15, 30)
    }
}
