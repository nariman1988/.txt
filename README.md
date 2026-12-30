# BlueVault — Android Password Organizer

A minimal, modern password manager for Android, designed **completely in white and blue**.
Built with **Kotlin + Jetpack Compose (Material 3)**.

Everything lives **on the device** — no account, no cloud, no network permission, no tracking.

## Features

- **Master-password vault** — create your vault once, unlock with your master password
- **AES-256-GCM encryption** — key derived with PBKDF2-HMAC-SHA256 (210,000 iterations, per-vault salt)
- **Organize entries** — title, username, password, website, notes, categories
  (Web, App, Finance, Social, Work, Shopping, Other), favorites, search & filters
- **Vault health** — spots weak and reused passwords at a glance
- **Password generator** — length, uppercase/lowercase/numbers/symbols, strength meter,
  usable standalone or straight into a new entry
- **Copy & auto-clear** — copy credentials, clipboard wipes itself after a timeout
- **Biometric quick unlock** — optional fingerprint/face unlock (key stored in Android Keystore)
- **Auto-lock** — lock after 1/5/15/30 minutes of inactivity (or on demand)
- **Encrypted backups** — export/import `bluevault-backup.enc` (same AES-256 encryption)
- **Change master password**, erase vault, open saved websites from an entry

## Download the APK

Every push to the `arena/**` branch (or a manual run) builds a debug APK via
GitHub Actions — see the **Build Android APK** workflow. Download the
`bluevault-apk` artifact to get `BlueVault-debug.apk`, copy it to your phone and install
(it's debug-signed, meant for testing/sideloading).

## Build it yourself

Requirements: Android Studio (Koala or newer) **or** JDK 17 + Android SDK 35 + Gradle 8.9.

```bash
# generate the wrapper if needed
gradle wrapper --gradle-version 8.9

./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk

./gradlew assembleRelease   # release build
```

Or open the project folder in Android Studio and press **Run**.

## Project structure

```
app/src/main/java/com/bluevault/app/
├── MainActivity.kt        # entry point, biometric prompt
├── VaultViewModel.kt      # app state & vault operations
├── VaultStore.kt          # encrypted vault file (vault.enc)
├── Crypto.kt              # PBKDF2 + AES-256-GCM
├── PasswordTools.kt       # generator & strength checks
├── BiometricStore.kt      # Keystore-protected quick unlock
├── AppPrefs.kt            # non-sensitive settings
├── VaultModels.kt         # entries & categories
└── ui/
    ├── Theme.kt           # white & blue palette
    ├── VaultApp.kt        # setup, unlock, home, detail
    └── VaultScreens.kt    # add/edit, generator, settings
```

## Security model

- The master password is never stored. It derives the AES key in memory only.
- A wrong password fails GCM authentication — that is how unlock is verified.
- The vault file (`vault.enc`) only ever contains ciphertext (salt + IV + AES-GCM data).
- Because there is no account/server, **there is no password recovery**: forget the
  master password and the vault cannot be opened. Export an encrypted backup to be safe.
- `android:allowBackup="false"` keeps the vault out of cloud backups.

## Tech

Kotlin 2.0.21 · AGP 8.7.3 · Compose BOM 2024.10.01 · compileSdk/targetSdk 35 · minSdk 26
