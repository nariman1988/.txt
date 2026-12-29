package com.immortalmgs.txtvault;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String ASSET_ORIGIN = "https://appassets.androidplatform.net";
    private static final String APP_URL = ASSET_ORIGIN + "/assets/www/index.html";
    private static final int REQUEST_IMPORT_FILE = 41;
    private static final int REQUEST_SAVE_FILE = 42;

    private WebView webView;
    private WebViewAssetLoader assetLoader;
    private ValueCallback<Uri[]> importCallback;
    private String pendingSaveName;
    private byte[] pendingSaveContent;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // A virtual HTTPS origin gives the vault a secure browser context and
        // persistent Web Storage/IndexedDB without hosting any files online.
        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        webView.setBackgroundColor(0xFFFFFFFF);
        webView.addJavascriptInterface(new VaultBridge(), "AndroidVault");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return openExternalIfNeeded(request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return openExternalIfNeeded(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url.startsWith(ASSET_ORIGIN)) {
                    view.evaluateJavascript("document.documentElement.classList.add('android-app');", null);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback,
                                             WebChromeClient.FileChooserParams fileChooserParams) {
                if (importCallback != null) importCallback.onReceiveValue(null);
                importCallback = filePathCallback;
                try {
                    startActivityForResult(fileChooserParams.createIntent(), REQUEST_IMPORT_FILE);
                } catch (Exception error) {
                    importCallback.onReceiveValue(null);
                    importCallback = null;
                    Toast.makeText(MainActivity.this, "File picker unavailable", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
        });

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFFFFFFF);
        root.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // Keep the top bar and controls below the status bar, camera cutout,
        // and Dynamic Island instead of drawing them underneath the notch.
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);

        // Always start with a fresh document. Session restoration in app.js
        // decides whether the vault may remain unlocked after recreation.
        webView.loadUrl(APP_URL);
    }

    private boolean openExternalIfNeeded(String url) {
        if (url == null) return true;
        if (url.equals("about:blank") || url.startsWith(ASSET_ORIGIN + "/assets/")) return false;
        if (url.startsWith("https://") || url.startsWith("http://")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException error) {
                Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show();
            }
        }
        // Never navigate the vault WebView to an external or file URL.
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_IMPORT_FILE) {
            ValueCallback<Uri[]> callback = importCallback;
            importCallback = null;
            if (callback == null) return;
            if (resultCode != RESULT_OK || data == null) {
                callback.onReceiveValue(null);
                return;
            }

            List<Uri> uris = new ArrayList<>();
            ClipData clipData = data.getClipData();
            if (clipData != null) {
                for (int index = 0; index < clipData.getItemCount(); index++) {
                    Uri uri = clipData.getItemAt(index).getUri();
                    if (uri != null) uris.add(uri);
                }
            }
            if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
            if (uris.isEmpty() && data.getDataString() != null) uris.add(Uri.parse(data.getDataString()));
            callback.onReceiveValue(uris.isEmpty() ? null : uris.toArray(new Uri[0]));
            return;
        }

        if (requestCode == REQUEST_SAVE_FILE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                writePendingSave(data.getData());
            } else {
                clearPendingSave();
                notifyWeb("Save canceled — use Copy text if needed");
            }
        }
    }

    private void writePendingSave(Uri uri) {
        byte[] content = pendingSaveContent == null ? new byte[0] : pendingSaveContent;
        try (OutputStream output = getContentResolver().openOutputStream(uri)) {
            if (output == null) throw new IOException("No output stream");
            output.write(content);
            output.flush();
            notifyWeb("File saved locally");
        } catch (IOException | SecurityException error) {
            notifyWeb("Could not save file — try again");
        } finally {
            clearPendingSave();
        }
    }

    private void launchSaveFile(String filename, String content) {
        launchSaveFile(filename, content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8));
    }

    private void launchSaveFile(String filename, byte[] content) {
        pendingSaveName = safeFileName(filename);
        pendingSaveContent = content == null ? new byte[0] : content;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(pendingSaveName.toLowerCase(Locale.US).endsWith(".zip") ? "application/zip" : "text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, pendingSaveName);
        try {
            startActivityForResult(intent, REQUEST_SAVE_FILE);
        } catch (Exception error) {
            clearPendingSave();
            notifyWeb("File picker unavailable — try again");
        }
    }

    private String safeFileName(String filename) {
        String name = filename == null ? "txt-passwords.txt" : filename.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() == 0) name = "txt-passwords.txt";
        String lowerName = name.toLowerCase(Locale.US);
        if (!lowerName.endsWith(".txt") && !lowerName.endsWith(".zip")) name += ".txt";
        return name;
    }

    private void clearPendingSave() {
        pendingSaveName = null;
        pendingSaveContent = null;
    }

    private void notifyWeb(String message) {
        if (webView == null) return;
        String script = "if (typeof showToast === 'function') { showToast(" + JSONObject.quote(message) + "); }";
        webView.evaluateJavascript(script, null);
    }

    private void dispatchLifecycle(boolean visible) {
        if (webView == null) return;
        String script = visible
                ? "if (typeof vaultUnlocked !== 'undefined' && vaultUnlocked && typeof handlePageShow === 'function') { handlePageShow({ persisted: true }); }"
                : "if (typeof handlePageHide === 'function') { handlePageHide(); }";
        webView.evaluateJavascript(script, null);
    }

    private void systemBack() {
        super.onBackPressed();
    }

    @Override
    public void onBackPressed() {
        if (webView == null) {
            systemBack();
            return;
        }
        webView.evaluateJavascript(
                "typeof handleAndroidBack === 'function' ? handleAndroidBack() : false",
                new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String result) {
                        if (!Boolean.parseBoolean(result) && !isFinishing()) systemBack();
                    }
                });
    }

    @Override
    protected void onPause() {
        dispatchLifecycle(false);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        dispatchLifecycle(true);
    }

    @Override
    protected void onDestroy() {
        if (importCallback != null) {
            importCallback.onReceiveValue(null);
            importCallback = null;
        }
        clearPendingSave();
        if (webView != null) {
            webView.removeJavascriptInterface("AndroidVault");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    public class VaultBridge {
        @JavascriptInterface
        public void saveTextFile(final String filename, final String content) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    launchSaveFile(filename, content);
                }
            });
        }

        @JavascriptInterface
        public void saveBinaryFile(final String filename, final String base64Content) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] content = Base64.decode(base64Content == null ? "" : base64Content, Base64.DEFAULT);
                        launchSaveFile(filename, content);
                    } catch (IllegalArgumentException error) {
                        notifyWeb("Could not encode file — try again");
                    }
                }
            });
        }
    }
}
