# SNTCH Diagnostics

SNTCH Diagnostics is a separate Android application (`com.sntch.diagnostics`)
with its own install, app data, and permissions. It does not replace or read the
main SNTCH app's private storage. Selected production SNTCH source files are
compiled into this APK so Wi-Fi routing, HTTPS v2, trust checks, and QR parsing
use the same implementations rather than a new networking stack.

## Use

1. Install `diagnostics-debug.apk` alongside the main SNTCH app.
2. Start in **Fixtures** mode for local permission and QR-format checks.
3. Choose **Supervised live** only when a qualified adult/technician is
   physically present and supervising.
4. Grant requested Android permissions. During a live Wi-Fi check, enter the
   controller's displayed Wi-Fi PIN in the masked field; it is used only in
   memory to request Android's network approval and is never logged or saved.
5. Review the live console; copy or save the sanitized local report if needed.

Diagnostics never flashes, restarts, or erases controller storage. It does not
submit assessment data. Workflow stages that would modify classroom records are
reported as `SKIPPED` or `BLOCKED`, not simulated as live successes.

## Modes and current limits

- **Fixtures** mode does not claim to verify live Wi-Fi, HTTPS, trust,
  authentication, classroom admission, or workflow results.
- **Supervised live** checks use the production `SessionWifiConnector` and
  `HardwareV2Api` (HTTPS v2, certificate pinning, platform hostname
  verification, and controller identity validation). They do not fall back to
  HTTP or weaken TLS.
- Android app sandboxes are separate. The main app's saved controller trust
  record and authentication state are not transferred. The diagnostic app can
  use an operator-supplied public trust QR that matches the CONTROL QR. The
  retry check runs two read-only HTTPS v2 requests and records the elapsed
  time and failure stage, if any. Authorized pairing credentials are not
  available to this app, so teacher sign-in verification remains `BLOCKED`.
- SESSION and ACTIVITY QR checks validate formats using the same production
  parsers. Admission, acceptance, relay, submission, and receipt checks are
  `SKIPPED`/`BLOCKED` unless an isolated fixture or supervised read-only
  integration is available.

Reports are plain text, sanitized, and stored only in the app's private
`files/diagnostics` directory. They are not uploaded.

## Build and tests

From `android/`:

```sh
./gradlew --no-parallel --max-workers=1 :diagnostics:testDebugUnitTest :diagnostics:assembleDebug
```

The debug APK is written to
`diagnostics/build/outputs/apk/debug/diagnostics-debug.apk`.
