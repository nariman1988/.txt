# ZIP runtime

`zip.min.js` is the standalone browser bundle of `@zip.js/zip.js` **2.31.0**.
It provides local ZIP reading/writing and WinZip AE-2 AES encryption (AES-256 by
default). The app uses `useWebWorkers: false`; the bundle contains the fallback
codec code needed by the WebView, so no network or worker file is required.

- Source: https://www.npmjs.com/package/@zip.js/zip.js/v/2.31.0
- License: BSD 3-Clause; see `zip.LICENSE`.
- The file is vendored because the app must work offline and the Android app
  packages its web assets directly rather than installing npm dependencies.
