# .txt

**.txt** is a small, local-first password vault for Android and modern web browsers. It keeps login details in one place, helps you find and copy them, and can protect the vault with a master password. It does not require an account or send vault entries to a server.

## What it looks like

The app uses a clean blue interface with a `.txt` brand mark, a search bar, password cards, and a sidebar for appearance, security, and file actions. Light and dark themes are available from the sidebar; the selected theme is saved on the device, with the system preference used until a choice is made. Passwords are hidden by default and can be shown or copied individually. Add/edit forms, account details, notes, password-strength feedback, and lock/unlock screens are included.

The phone home-screen launcher is a full-bleed blue square with centered `.txt` lettering and no border. The in-app branding is separate from the launcher resource.

## What it does

- Add, edit, and delete saved passwords.
- Save a website/app name, account label, URL, password, notes, and any number of custom fields such as email, username, or phone.
- Search website / app names.
- Show, hide, and copy passwords and other fields.
- Generate a strong password and see a simple strength indicator.
- Hold and drag password cards to reorder them. The full-size preview follows the finger, with gentle auto-scroll near the screen edges; keyboard users can use the handle's arrow keys.
- Hold custom labels in the full details view or use the editor grips to reorder them, without up/down buttons.
- Generate random or reference-based passwords with Weak, Fair, Good, or Strong presets in the sidebar; the reference is optional and can prefill Website / App. Copy the result or prefill a new entry.
- Static text selection and long-press callouts are disabled outside the add/edit form and editable fields.
- Lock the vault and change or remove its master password.
- Switch between persistent light and dark themes.
- Export readable text or password-protected encrypted `.txt` files.
- Import readable `.txt`/JSON exports and encrypted `.txt` exports.

## How it works

1. Open the app and create a master password, or choose to continue without one during first-time setup.
2. Tap **Add Password** and fill in the login details.
3. Use the search field to find an entry, then show, copy, edit, or delete it.
4. Use the sidebar to import or export passwords and manage the master password.

When a master password is set, the vault is encrypted with **PBKDF2 (250,000 iterations, SHA-256)** and **AES-256-GCM**. Changes are encrypted again with a fresh initialization vector before being written to browser storage. A recent unlocked session can be restored with a non-extractable key in IndexedDB; the app applies a five-minute idle timeout. If the master password is removed, or the vault is created without one, entries are stored unencrypted on the device.

The Android app is a WebView wrapper around the same local web app. The web version can also be hosted as static files on GitHub Pages.

## Import and export

Readable exports use a simple notebook format:

```text
Example site -> password
  Account: Work account
  URL: https://example.com
  Email: person@example.com
  Notes: A note
```

`Site: password` is also accepted. Imports can contain multiple entries and optional indented details. Encrypted `.txt` exports contain an encrypted payload and require the export password when imported. Decrypted exports are readable text, so protect them as sensitive information.

## Project layout

- `index.html` — application screens and dialogs.
- `styles.css` — responsive light/dark interface.
- `app.js` — vault state, encryption, storage, and password actions.
- `features.js` — import/export, text parsing, sidebar password generation, and dialog behavior.
- `app/` — Android WebView project, launcher resources, and test-only debug signing key.
- `.github/workflows/` — static-site and debug-APK CI builds.

## Building

The Android project uses Java 17, Android SDK 35, and Gradle 8.7. With Gradle installed, run:

```sh
gradle --no-daemon assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. The repository does not include a Gradle wrapper; the GitHub Actions workflows provide the build environment. Local builds default to version code 2 and version name 1.2.2. To choose another version code, run `gradle --no-daemon assembleDebug -PdebugVersionCode=<number>`; CI uses its monotonically increasing workflow run number.

On `main`, the APK workflow also publishes a versioned, non-prerelease GitHub release with the installable APK. The current release is [`.txt` 1.2.2](https://github.com/nariman1988/.txt/releases/tag/v1.2.2); the existing `debug-apk` prerelease continues to update its download link.

For the web version, serve `index.html`, `app.js`, `features.js`, and `styles.css` from the same directory. No backend is required.

## Android updates and debug signing

The package ID remains `com.immortalmgs.txtvault`. Debug builds use the checked-in `app/debug.keystore` so local and CI builds share one signing certificate instead of generating a new certificate on every GitHub runner. This is a **test-only debug key with a public debug password**. Anyone with the repository can sign debug builds with it; never use it for a production or Play Store release.

Android requires the same package ID **and signing certificate** for an in-place update. If the app currently on a phone was signed by an older, different CI-generated key, it must be uninstalled once before the stable-key APK can be installed. Back up the vault first because uninstalling can delete local data. After installing the stable-key build, subsequent debug APKs with a higher version code can update in place.

## Security and privacy notes

- Vault data is stored in the browser/Android app's local storage, not in a cloud account.
- Clearing app or browser storage can permanently remove the vault. Keep an encrypted export as a backup.
- A master password is required to decrypt an encrypted vault or encrypted export. Keep it somewhere safe and separate from the exported file.
- The repository is public and published APKs are debug builds. Use test credentials when reviewing or demonstrating the app; do not commit real passwords or exported vault files.

Project links: [GitHub repository](https://github.com/nariman1988/.txt) · [Telegram](https://t.me/IMMORTAL_MGS)
