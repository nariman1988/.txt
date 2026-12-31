package com.immortalmgs.txtvault2

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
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
    private var pendingSaveName: String? = null
    private var pendingSaveContent: String? = null

    /** JavaScript bridge exposed to the web vault as `window.AndroidVault`. */
    inner class VaultBridge {
        @android.webkit.JavascriptInterface
        fun saveTextFile(filename: String?, content: String?) {
            runOnUiThread { launchSaveFile(filename, content) }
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
                try {
                    startActivityForResult(
                        fileChooserParams.createIntent(),
                        REQUEST_IMPORT_FILE,
                    )
                } catch (e: Exception) {
                    importCallback?.onReceiveValue(null)
                    importCallback = null
                    Toast.makeText(
                        this@MainActivity,
                        "File picker unavailable",
                        Toast.LENGTH_SHORT,
                    ).show()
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

    // ------------------------------------------------------------------ import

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
            startActivityForResult(intent, REQUEST_SAVE_FILE)
        } catch (e: Exception) {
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
        val script = if (!resumed) {
            "if (typeof handlePageHide === 'function') { handlePageHide(); }"
        } else {
            "if (typeof vaultUnlocked !== 'undefined' && vaultUnlocked && " +
                "typeof handlePageShow === 'function') { handlePageShow({ persisted: true }); }"
        }
        view.evaluateJavascript(script, null)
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
        private const val REQUEST_IMPORT_FILE = 41
        private const val REQUEST_SAVE_FILE = 42
    }
}
