# .txt — Android Password Vault

A minimal, modern password organizer for Android, designed **completely in white and blue**
(primary `#2563EB`). The vault UI and logic run in a hardened WebView over
locally-served assets; the native side is a small Kotlin shell.

**Everything stays on the device** — no account, no cloud sync, no tracking
(the only network permission is for loading web fonts; the vault itself never leaves the phone).

## Recovered from the shipped APK

This project was reconstructed from `app-debug (10).apk` (v1.2.2, versionCode 27,
`com.immortalmgs.txtvault`):

| APK part | Recovered to |
|---|---|
| `assets/www/index.html`, `app.js`, `features.js`, `styles.css` | `app/src/main/assets/www/` (verbatim) |
| `classes3.dex` → `MainActivity` + `VaultBridge` | `app/src/main/java/com/immortalmgs/txtvault2/MainActivity.kt` (rewritten in Kotlin, same behavior) |
| Binary `AndroidManifest.xml` | `app/src/main/AndroidManifest.xml` (decoded) |
| `res/mipmap-*/ic_launcher.png` | `app/src/main/res/mipmap-*/ic_launcher.png` |
| DEX dump of the original shell | `decompiled/MainActivity-decompiled.java.txt`, `decompiled/analysis.txt` |

An earlier Jetpack Compose experiment ("BlueVault") is preserved, unbuilt, in
`legacy-bluevault-compose/` for reference.

## How it works

```
┌──────────────────────────── Android (Kotlin shell) ────────────────────────────┐
│  MainActivity (single Activity)                                                │
│   • WebViewAssetLoader serves assets/www at                                    │
│     https://appassets.androidplatform.net/assets/www/index.html                │
│   • WebSettings: JS + DOM storage on, file access off                          │
│   • JS bridge "AndroidVault" -> saveTextFile() via SAF file picker             │
│   • onShowFileChooser -> vault import;  back -> JS handleAndroidBack()         │
│   • onPause/onResume -> JS handlePageHide()/handlePageShow() (auto-lock)       │
└────────────────────────────────────────────────────────────────────────────────┘
                                     │
┌──────────────────────────── Web vault (assets/www) ────────────────────────────┐
│  index.html · app.js · features.js · styles.css                                │
│   • PBKDF2-SHA256 (600k iterations for new vaults) -> AES-256-GCM (WebCrypto)                 │
│   • Encrypted vault in localStorage; session key in IndexedDB                  │
│   • Idle auto-lock (5 min), sidebar, generator presets, import/export          │
└────────────────────────────────────────────────────────────────────────────────┘
```

### Bridge API (web → native)

| JS call | Native behavior |
|---|---|
| `window.AndroidVault.saveTextFile(filename, content)` | Opens SAF `ACTION_CREATE_DOCUMENT` (`text/plain`), writes the export file |
| file input change (import) | `WebChromeClient.onShowFileChooser` → system picker → returns `Uri[]` to the page |
| Android back button | Delegated to JS `handleAndroidBack()`; falls back to finishing the activity |

## Features

- Encrypted vault with master password (PBKDF2-HMAC-SHA256, 600,000 iterations for new vaults, AES-256-GCM)
- Add/edit/delete/reorder password entries, visibility toggles, detail view
- Password generator with strength presets (weak → strong) in the sidebar
- Portable **export/import** of the (encrypted) vault
- Security settings: change master password, session handling
- Auto-lock on page hide / idle timeout, with session restore on return
- Light/dark theme, white & blue design throughout

## Build

Requirements: JDK 17 + Android SDK 35. No Google Fonts needed at build time
(they load from the network at runtime, with system-font fallback offline).

```bash
gradle wrapper --gradle-version 8.9   # once, if the wrapper is missing
./gradlew assembleDebug               # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease
```

Or open the folder in Android Studio and press **Run**.

CI: pushing to `arena/**` (or running the workflow manually) builds a debug APK
via GitHub Actions — download the `bluevault-apk` artifact
(`BlueVault-debug.apk`, debug-signed for testing/sideloading).

## Project structure

```
app/src/main/
├── AndroidManifest.xml
├── assets/www/                 # the vault web app (verbatim from the APK)
│   ├── index.html
│   ├── app.js                  # crypto, vault state, UI logic
│   ├── features.js             # sidebar, generator, import/export
│   └── styles.css              # white & blue theme
├── java/com/immortalmgs/txtvault2/
│   └── MainActivity.kt         # Kotlin WebView shell + AndroidVault bridge
└── res/                        # launcher icons, strings (.txt), themes
decompiled/                     # reference dumps from the original APK
legacy-bluevault-compose/       # earlier Compose experiment (not built)
```

## Security notes

- The master password never leaves the device; it derives the AES key in memory (WebCrypto).
- A wrong password fails AES-GCM authentication — that is how unlock is verified.
- `android:allowBackup="false"` and `usesCleartextTraffic="false"`.
- There is no server-side recovery: forget the master password and the vault
  cannot be opened. Export an encrypted backup and keep it somewhere safe.

## Tech

Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.9 · compileSdk/targetSdk 35 · minSdk 23 ·
androidx.webkit (WebViewAssetLoader) · WebCrypto (PBKDF2 / AES-GCM) in the web layer
