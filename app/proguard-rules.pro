# .txt ProGuard rules (release minify is currently off)
# Keep the JavaScript bridge interface if minification is enabled later:
-keepclassmembers class com.immortalmgs.txtvault.MainActivity$VaultBridge {
    @android.webkit.JavascriptInterface <methods>;
}
