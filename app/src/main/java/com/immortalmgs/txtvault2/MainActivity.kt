package com.immortalmgs.txtvault2

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.widget.Toast
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * .txt — native shell for the encrypted password vault.
 *
 * The vault UI/logic lives in `assets/www` (index.html + app.js + features.js),
 * served locally through [WebViewAssetLoader] at
 * `https://appassets.androidplatform.net/assets/www/index.html` — so the app
 * works fully offline and Web Storage (localStorage/IndexedDB) is origin-bound.
 *
 * This activity only provides:
 *  - a hardened WebView (JS + DOM storage on, file access off),
 *  - the `AndroidVault` JavaScript bridge (`saveTextFile`) used by the web
 *    export flow to open the system file picker (SAF `CREATE_DOCUMENT`),
 *  - file-chooser support for vault import (`onShowFileChooser`),
 *  - external-link handoff to the browser,
 *  - Android back-button delegation to the web UI (`handleAndroidBack()`),
 *  - page hide/show lifecycle hooks so the web vault can auto-lock.
 *
 * Reconstructed in Kotlin from the shipped APK (v1.2.2, versionCode 27).
 * Since v1.2.4 the app identity is com.immortalmgs.txtvault2 (see build.gradle.kts);
 * behavior matches the decompiled original. See decompiled/ for dumps.
 */
class MainActivity : Activity() {

    private var assetLoader: WebViewAssetLoader? = null
    private var webView: WebView? = null
    private var importCallback: ValueCallback<Array<Uri>>? = null
    // True while a system file picker (import/save) is in front of us.
    // Picking a file is still being "in the app" for auto-lock: the
    // pause/resume below must not start the away countdown for it
    // (otherwise an "Immediately" auto-lock would lock the vault the
    // moment the user returns from the picker, losing the import).
    private var pickerOpen = false
    private var pickerJustClosed = false
    private var pendingSaveName: String? = null
    private var pendingSaveContent: String? = null
    private var pendingEnrollPassword: String? = null
    private var pendingSealedCiphertext: ByteArray? = null
    private var pendingFingerprintPurpose: String = ""
    private var fingerprintFinished = true

    /** JavaScript bridge exposed to the web vault as `window.AndroidVault`. */
    inner class VaultBridge {
        @android.webkit.JavascriptInterface
        fun saveTextFile(filename: String?, content: String?) {
            runOnUiThread { launchSaveFile(filename, content) }
        }

        @android.webkit.JavascriptInterface
        fun biometricAvailable(): Boolean = this@MainActivity.isBiometricAvailable()

        @android.webkit.JavascriptInterface
        fun hasFingerprintUnlock(): Boolean = this@MainActivity.hasSealedFingerprintCredential()

        @android.webkit.JavascriptInterface
        fun enrollFingerprint(password: String?) {
            runOnUiThread { this@MainActivity.startFingerprintEnroll(password) }
        }

        @android.webkit.JavascriptInterface
        fun unlockWithFingerprint() {
            runOnUiThread { this@MainActivity.startFingerprintUnlock() }
        }

        @android.webkit.JavascriptInterface
        fun setFingerprintEnabled(enabled: Boolean) {
            runOnUiThread { if (!enabled) this@MainActivity.clearFingerprintCredential() }
        }

        /** Android Autofill (API 26+): the web UI syncs the login list
         *  here; TxtAutofillService reads it from AutofillStore. */
        @android.webkit.JavascriptInterface
        fun autofillAvailable(): Boolean = Build.VERSION.SDK_INT >= 26

        @android.webkit.JavascriptInterface
        fun hasAutofillCredentials(): Boolean =
            Build.VERSION.SDK_INT >= 26 && AutofillStore.has(this@MainActivity)

        @android.webkit.JavascriptInterface
        fun setAutofillCredentials(json: String?) {
            runOnUiThread {
                if (!json.isNullOrEmpty()) AutofillStore.save(this@MainActivity, json)
            }
        }

        @android.webkit.JavascriptInterface
        fun setAutofillEnabled(enabled: Boolean) {
            runOnUiThread { if (!enabled) AutofillStore.clear(this@MainActivity) }
        }

        /** Logins confirmed at the autofill save prompt, waiting to
         *  be imported into the vault by the web UI on unlock. */
        @android.webkit.JavascriptInterface
        fun getPendingAutofillSaves(): String =
            if (Build.VERSION.SDK_INT >= 26) {
                AutofillStore.loadPending(this@MainActivity) ?: "[]"
            } else {
                "[]"
            }

        @android.webkit.JavascriptInterface
        fun clearPendingAutofillSaves() {
            runOnUiThread { AutofillStore.clearPending(this@MainActivity) }
        }

        @android.webkit.JavascriptInterface
        fun getAutofillDebugLog(): String =
            if (Build.VERSION.SDK_INT >= 26) AutofillStore.debugLog(this@MainActivity) else ""

        @android.webkit.JavascriptInterface
        fun openAutofillSettings() {
            runOnUiThread { this@MainActivity.openAutofillSettingsNative() }
        }

        /** Opens Chrome's own settings page, where the user flips
         *  "Autofill using another service" (required before recent
         *  Chrome versions will delegate web-form autofill to any
         *  third-party service at all). */
        @android.webkit.JavascriptInterface
        fun openChromeAutofillSettings() {
            runOnUiThread { this@MainActivity.openChromeSettingsNative() }
        }

        /** Optional vault setting: block screenshots/screen recording and
         *  blank the Recents thumbnail while enabled. */
        @android.webkit.JavascriptInterface
        fun setSecureWindow(enabled: Boolean) {
            runOnUiThread {
                if (enabled) {
                    this@MainActivity.window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE,
                    )
                } else {
                    this@MainActivity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        val createdWebView = WebView(this)
        webView = createdWebView

        createdWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            allowFileAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mediaPlaybackRequiresUserGesture = true
        }
        createdWebView.setBackgroundColor(Color.WHITE)
        createdWebView.addJavascriptInterface(VaultBridge(), BRIDGE_NAME)

        createdWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (url.startsWith(ASSET_ORIGIN)) {
                    view.evaluateJavascript(
                        "document.documentElement.classList.add('android-app');",
                        null,
                    )
                }
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ) = assetLoader?.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean = openExternalIfNeeded(request.url.toString())

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                openExternalIfNeeded(url)
        }

        createdWebView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                importCallback?.onReceiveValue(null)
                importCallback = filePathCallback
                // Prefer the document picker over ALL folders/providers.
                // The WebView's default intent (ACTION_GET_CONTENT with
                // the <input accept> MIME filter applied) hides/greys
                // files in some folders on some phones (Samsung My
                // Files, Downloads subfolders, Drive, chat-app document
                // folders), because those providers report unusual MIME
                // types for .txt/.csv files. Browsing */* and validating
                // the content in the web UI fixes that; if no document
                // picker exists we fall back to the WebView default.
                try {
                    pickerOpen = true
                    startActivityForResult(
                        buildImportIntent(),
                        REQUEST_IMPORT_FILE,
                    )
                } catch (e: Exception) {
                    try {
                        startActivityForResult(
                            fileChooserParams.createIntent(),
                            REQUEST_IMPORT_FILE,
                        )
                    } catch (fallbackError: Exception) {
                        pickerOpen = false
                        importCallback?.onReceiveValue(null)
                        importCallback = null
                        Toast.makeText(
                            this@MainActivity,
                            "File picker unavailable",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                return true
            }
        }

        val frame = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(
                createdWebView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        setContentView(frame)

        // Keep the web UI clear of system bars / display cutout.
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(frame)

        createdWebView.loadUrl(APP_URL)
    }

    override fun onPause() {
        dispatchLifecycle(resumed = false)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        dispatchLifecycle(resumed = true)
    }

    override fun onDestroy() {
        importCallback?.onReceiveValue(null)
        importCallback = null
        clearPendingSave()
        webView?.let { view ->
            view.removeJavascriptInterface(BRIDGE_NAME)
            view.destroy()
        }
        webView = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val view = webView
        if (view != null) {
            view.evaluateJavascript(
                "typeof handleAndroidBack === 'function' ? handleAndroidBack() : false",
                ValueCallback<String> { result ->
                    val handled = result?.toBoolean() ?: false
                    if (!handled && !isFinishing) systemBack()
                },
            )
        } else {
            systemBack()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMPORT_FILE || requestCode == REQUEST_SAVE_FILE) {
            if (pickerOpen) pickerJustClosed = true
            pickerOpen = false
        }
        when (requestCode) {
            REQUEST_IMPORT_FILE -> handleImportResult(resultCode, data)
            REQUEST_SAVE_FILE -> {
                val uri = data?.data
                if (resultCode != RESULT_OK || uri == null) {
                    clearPendingSave()
                    notifyWeb("Save canceled — use Copy text if needed")
                } else {
                    writePendingSave(uri)
                }
            }
        }
    }

    // ------------------------------------------------------------- fingerprint
    // The master password is sealed once (AES-256-GCM) under an
    // AndroidKeyStore key that requires a strong biometric for every
    // use and is invalidated if a new fingerprint is enrolled. The
    // sealed bytes live in private SharedPreferences; plaintext only
    // exists in memory during enroll/unlock. Requires Android 11+
    // (API 30) for the auth-bound key parameters, so older phones
    // simply never see the option (password unlock always works).

    private fun fingerprintPrefs() =
        getSharedPreferences(FINGERPRINT_PREFS, Context.MODE_PRIVATE)

    private fun isBiometricAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val manager = getSystemService(BiometricManager::class.java) ?: return false
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun hasSealedFingerprintCredential(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        return try {
            val prefs = fingerprintPrefs()
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            prefs.contains("iv") && prefs.contains("ciphertext") &&
                keyStore.containsAlias(FINGERPRINT_KEY_ALIAS)
        } catch (e: Exception) {
            false
        }
    }

    private fun fingerprintKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        val existing = keyStore.getKey(FINGERPRINT_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            FINGERPRINT_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun clearFingerprintCredential() {
        try {
            fingerprintPrefs().edit().clear().apply()
        } catch (e: Exception) {
        }
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (keyStore.containsAlias(FINGERPRINT_KEY_ALIAS)) {
                keyStore.deleteEntry(FINGERPRINT_KEY_ALIAS)
            }
        } catch (e: Exception) {
        }
        pendingEnrollPassword = null
        pendingSealedCiphertext = null
    }

    private fun startFingerprintEnroll(password: String?) {
        if (Build.VERSION.SDK_INT < 30 || password.isNullOrEmpty()) {
            notifyFingerprintResult(true, false, "Fingerprint unlock is not available on this phone.")
            return
        }
        try {
            pendingEnrollPassword = password
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, fingerprintKey())
            showFingerprintPrompt(cipher, enroll = true)
        } catch (e: KeyPermanentlyInvalidatedException) {
            clearFingerprintCredential()
            notifyFingerprintResult(true, false, "Fingerprint unlock could not be turned on. Please try again.")
        } catch (e: Exception) {
            pendingEnrollPassword = null
            notifyFingerprintResult(true, false, "Fingerprint unlock could not be turned on. Please try again.")
        }
    }

    private fun startFingerprintUnlock() {
        if (Build.VERSION.SDK_INT < 30 || !hasSealedFingerprintCredential()) {
            notifyFingerprintResult(false, false, "FINGERPRINT_NOT_ENROLLED")
            return
        }
        try {
            val prefs = fingerprintPrefs()
            val iv = Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)
            pendingSealedCiphertext = Base64.decode(prefs.getString("ciphertext", ""), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, fingerprintKey(), GCMParameterSpec(128, iv))
            showFingerprintPrompt(cipher, enroll = false)
        } catch (e: KeyPermanentlyInvalidatedException) {
            clearFingerprintCredential()
            notifyFingerprintResult(false, false, "FINGERPRINT_INVALIDATED")
        } catch (e: Exception) {
            notifyFingerprintResult(false, false, "Fingerprint unlock failed. Please use your master password.")
        }
    }

    private fun showFingerprintPrompt(cipher: Cipher, enroll: Boolean) {
        pendingFingerprintPurpose = if (enroll) "enroll" else "unlock"
        fingerprintFinished = false
        val executor = mainExecutor
        val prompt = BiometricPrompt.Builder(this)
            .setTitle(if (enroll) "Turn on fingerprint unlock" else "Unlock .txt")
            .setSubtitle("Use your fingerprint")
            .setNegativeButton("Cancel", executor, DialogInterface.OnClickListener { _, _ ->
                finishFingerprint(false, "")
            })
            .build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher),
            CancellationSignal(),
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val message = if (errorCode == 5 || errorCode == 10 || errorCode == 13) {
                        ""
                    } else {
                        errString.toString()
                    }
                    finishFingerprint(false, message)
                }

                override fun onAuthenticationFailed() {
                    // Fingerprint not recognized yet: the system prompt
                    // stays open so the user can try again.
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    try {
                        val authenticatedCipher = result.cryptoObject?.cipher
                            ?: throw IllegalStateException("Missing cipher")
                        if (pendingFingerprintPurpose == "enroll") {
                            val password = pendingEnrollPassword
                                ?: throw IllegalStateException("Missing password")
                            val ciphertext = authenticatedCipher.doFinal(
                                password.toByteArray(Charsets.UTF_8),
                            )
                            fingerprintPrefs().edit()
                                .putString(
                                    "iv",
                                    Base64.encodeToString(authenticatedCipher.iv, Base64.NO_WRAP),
                                )
                                .putString(
                                    "ciphertext",
                                    Base64.encodeToString(ciphertext, Base64.NO_WRAP),
                                )
                                .apply()
                            finishFingerprint(true, "")
                        } else {
                            val sealed = pendingSealedCiphertext
                                ?: throw IllegalStateException("Missing sealed data")
                            val plaintext = authenticatedCipher.doFinal(sealed)
                            finishFingerprint(true, String(plaintext, Charsets.UTF_8))
                        }
                    } catch (e: Exception) {
                        finishFingerprint(
                            false,
                            "Fingerprint unlock failed. Please use your master password.",
                        )
                    }
                }
            }
        )
    }

    private fun finishFingerprint(success: Boolean, value: String) {
        if (fingerprintFinished) return
        fingerprintFinished = true
        val enroll = pendingFingerprintPurpose == "enroll"
        pendingFingerprintPurpose = ""
        pendingEnrollPassword = null
        pendingSealedCiphertext = null
        notifyFingerprintResult(enroll, success, value)
    }

    private fun notifyFingerprintResult(enroll: Boolean, success: Boolean, value: String) {
        val callback = if (enroll) "onFingerprintEnrollResult" else "onFingerprintUnlockResult"
        val script =
            "if (typeof $callback === 'function') { $callback($success, ${JSONObject.quote(value)}); }"
        webView?.evaluateJavascript(script, null)
    }

    // ------------------------------------------------------------------ import

    private fun buildImportIntent(): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_TITLE, "Choose export file")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun handleImportResult(resultCode: Int, data: Intent?) {
        val callback = importCallback
        importCallback = null
        if (callback == null) return

        if (resultCode != RESULT_OK || data == null) {
            callback.onReceiveValue(null)
            return
        }

        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        if (uris.isEmpty()) data.dataString?.let { uris.add(Uri.parse(it)) }
        callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    // -------------------------------------------------------------------- save

    private fun launchSaveFile(filename: String?, content: String?) {
        pendingSaveName = safeFileName(filename)
        pendingSaveContent = content ?: ""
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (pendingSaveName?.endsWith(".csv") == true) "text/csv" else "text/plain"
            putExtra(Intent.EXTRA_TITLE, pendingSaveName)
        }
        try {
            pickerOpen = true
            startActivityForResult(intent, REQUEST_SAVE_FILE)
        } catch (e: Exception) {
            pickerOpen = false
            clearPendingSave()
            notifyWeb("File picker unavailable — try again")
        }
    }

    private fun writePendingSave(uri: Uri) {
        val content = pendingSaveContent ?: ""
        try {
            val stream = contentResolver.openOutputStream(uri)
                ?: throw IOException("No output stream")
            stream.use {
                it.write(content.toByteArray(Charsets.UTF_8))
                it.flush()
            }
            notifyWeb("File saved locally")
        } catch (e: Exception) {
            notifyWeb("Could not save file — try again")
        } finally {
            clearPendingSave()
        }
    }

    private fun clearPendingSave() {
        pendingSaveName = null
        pendingSaveContent = null
    }

    private fun safeFileName(name: String?): String {
        var result = name?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "txt-passwords.txt"
        if (result.isEmpty()) result = "txt-passwords.txt"
        if (!result.lowercase(Locale.US).let { it.endsWith(".txt") || it.endsWith(".csv") || it.endsWith(".json") }) result += ".txt"
        return result
    }

    // ------------------------------------------------------------------- misc

    /** @return true when the WebView should NOT load [url] itself. */
    private fun openExternalIfNeeded(url: String?): Boolean {
        if (url == null) return true
        if (url == "about:blank" || url.startsWith("$ASSET_ORIGIN/assets/")) return false
        if (url.startsWith("https://") || url.startsWith("http://")) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show()
            }
        }
        return true
    }

    private fun dispatchLifecycle(resumed: Boolean) {
        val view = webView ?: return
        if (!resumed && pickerOpen) return
        if (resumed && pickerJustClosed) {
            pickerJustClosed = false
            // Clear any away timestamp recorded while the picker was
            // up (e.g. a visibility change), so returning from the
            // picker never counts as time spent outside the app.
            view.evaluateJavascript("awayStartedAt = null;", null)
        }
        val script = if (!resumed) {
            "if (typeof handlePageHide === 'function') { handlePageHide(); }"
        } else {
            "if (typeof vaultUnlocked !== 'undefined' && vaultUnlocked && " +
                "typeof handlePageShow === 'function') { handlePageShow({ persisted: true }); }"
        }
        view.evaluateJavascript(script, null)
    }

    private fun openAutofillSettingsNative() {
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE)
                .setData(Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (e: Exception) {
                // Try the next, more general settings screen.
            }
        }
        Toast.makeText(
            this,
            "Open Android Settings to choose an autofill service",
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun openChromeSettingsNative() {
        val chromePackages = listOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
        )
        // Chrome's preference activity, scoped to the browser package,
        // lands on Chrome Settings where "Autofill services" lives.
        for (chromePackage in chromePackages) {
            val intent = Intent(Intent.ACTION_APPLICATION_PREFERENCES).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_APP_BROWSER)
                addCategory(Intent.CATEGORY_PREFERENCE)
                setPackage(chromePackage)
            }
            try {
                startActivity(intent)
                return
            } catch (e: Exception) {
                // Try the next Chrome channel / fallback below.
            }
        }
        for (chromePackage in chromePackages) {
            val launch = packageManager.getLaunchIntentForPackage(chromePackage)
            if (launch != null) {
                try {
                    startActivity(launch)
                    return
                } catch (e: Exception) {
                    // Try the next Chrome channel.
                }
            }
        }
        Toast.makeText(
            this,
            "Chrome not found — open Chrome Settings > Autofill services",
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun notifyWeb(message: String) {
        webView?.evaluateJavascript(
            "if (typeof showToast === 'function') { showToast(${JSONObject.quote(message)}); }",
            null,
        )
    }

    @Suppress("DEPRECATION")
    private fun systemBack() {
        super.onBackPressed()
    }

    companion object {
        private const val APP_URL =
            "https://appassets.androidplatform.net/assets/www/index.html"
        private const val ASSET_ORIGIN = "https://appassets.androidplatform.net"
        private const val BRIDGE_NAME = "AndroidVault"
        private const val FINGERPRINT_PREFS = "txt_fingerprint"
        private const val FINGERPRINT_KEY_ALIAS = "txt_fingerprint_key"
        private const val REQUEST_IMPORT_FILE = 41
        private const val REQUEST_SAVE_FILE = 42
    }
}
