# .txt

**.txt** is a native Android password vault. It keeps login details on the device, helps you find and copy them, and can protect the vault with a master password. It does not require an account or send vault entries to a server.

The phone home-screen launcher is a full-bleed blue square with centered `.txt` lettering and no border.

## What it does

- Add, edit, and delete saved passwords with a native Android interface.
- Save a Website / App name, account label, URL, password, notes, and any number of custom fields.
- Search Website / App names only.
- Show, hide, and copy passwords and other fields.
- Hold and drag password cards to reorder them with native Android touch handling.
- Hold custom label rows in details or use editor row grips to reorder them without arrow buttons.
- Generate random or reference-based passwords with Weak, Fair, Good, or Strong presets. The reference is optional and can prefill Website / App.
- Lock the vault and change or remove its master password.
- Switch between light and dark themes.
- Export readable text (`.txt`), JSON (`.json`), or password-protected encrypted `.txt` files, and import readable text/JSON or encrypted exports.

## Building

The Android project uses Java 17, Android SDK 35, and Gradle 8.7. With Gradle installed, run:

```sh
gradle --no-daemon assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. The repository does not include a Gradle wrapper; GitHub Actions provides the build environment. Local builds default to version code 2 and version name 1.2.2. To choose another version code, run `gradle --no-daemon assembleDebug -PdebugVersionCode=<number>`; CI uses its monotonically increasing workflow run number.

## Project layout

- `app/src/main/java/com/immortalmgs/txtvault/` — native activity, vault model, encryption, storage, import/export, and RecyclerView adapters.
- `app/src/main/res/` — launcher resources, strings, and light/dark theme resources.
- `app/debug.keystore` — test-only debug signing key.
- `.github/workflows/build-apk.yml` — Android build, signing verification, and APK release workflow.

## Storage and security

When a master password is set, the vault is encrypted with **PBKDF2 (250,000 iterations, SHA-256)** and **AES-256-GCM**. Changes are encrypted again with a fresh initialization vector before being written to Android private preferences. If the master password is removed, or the vault is created without one, entries are stored unencrypted on the device.

Readable `.txt` exports use a notebook format:

```text
Example site -> password
  Account: Work account
  URL: https://example.com
  Email: person@example.com
  Notes: A note
```

JSON exports contain an array of the same entry objects. `Site: password` is also accepted on import. Imports can contain multiple entries and optional indented details. Encrypted `.txt` exports contain a protected payload and require the export password. Readable exports contain sensitive information, so protect them as passwords.

## Android updates and debug signing

The package ID remains `com.immortalmgs.txtvault`. Debug builds use the checked-in `app/debug.keystore` so local and CI builds share one signing certificate. This is a **test-only debug key with a public debug password**. Anyone with the repository can sign debug builds with it; never use it for a production or Play Store release.

Android requires the same package ID **and signing certificate** for an in-place update. If the app currently on a phone was signed by an older, different key, it must be uninstalled once before the stable-key APK can be installed. Back up the vault first because uninstalling can delete local data. After installing the stable-key build, subsequent debug APKs with a higher version code can update in place.

## Security and privacy notes

- Vault data is stored in Android private app storage, not in a cloud account.
- Clearing app storage or uninstalling the app can permanently remove the vault. Keep an encrypted export as a backup.
- A master password is required to decrypt an encrypted vault or encrypted export.
- The repository is public and published APKs are debug builds. Use test credentials when reviewing or demonstrating the app; do not commit real passwords or exported vault files.

Project links: [Telegram: IMMORTAL_MGS](https://t.me/IMMORTAL_MGS) · [GitHub](https://github.com/nariman1988/.txt)
