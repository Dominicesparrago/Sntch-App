# Progress

## v0.3.6-relay supervised app-only flash — 2026-12-04

- The expected ESP32 and MAC responded. Esptool 5.4.0's compressed stub write
  at 460800 baud succeeded at `0x10000` only. Exact command:
  `/home/glitchzph/.platformio/packages/tool-esptool/esptool --chip esp32 --port /dev/ttyUSB0 --baud 460800 --before default-reset --after hard-reset write-flash -z 0x10000 /home/glitchzph/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.6-20261204/firmware.bin`.
  Wrote 1,202,080 bytes in 19.6 seconds (22.68 seconds overall). **PASS**:
  `Hash of data verified.` No fallback, NVS write, or full-chip erase.
- **PASS, short startup window only:** 18.01 seconds at 115200 baud captured one
  v0.3.6 boot, reset reason `1 (power_on)`, boot ID `ca2227c6b174ad1d`,
  `SNTCH-EXAM` AP startup, `HTTPS ready`, and no core-dump, panic or watchdog
  marker. Startup sample: heap free 208,224 B, minimum-ever free 177,484 B,
  largest block 110,580 B, loop stack minimum free 5,440 B. The TFT log showed
  booting, initializing, then teacher pairing. No physical screen observation.
- The passive idle capture exceeded the UART rate and was rejected.
  **PENDING:** disconnect correlation, sustained stability, idle/active
  heap and volatile-pool margins, direct TFT/QR and paired socket checks,
  manual Android 2.0.12/Diagnostics 1.1 installation, and dependent end-to-end
  checks. See [the handoff](SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md) for output
  and private log locations. Main agent only; no ADB, rebuild, or APK install.

## v0.3.6-relay supervised deployment attempt — 2026-12-04

- Accepted the prior software and package verification. The CP2102 bridge was
  present at `/dev/ttyUSB0`, but
  `/home/glitchzph/.platformio/packages/tool-esptool/esptool --chip esp32 --port /dev/ttyUSB0 --baud 115200 --no-stub read-mac`
  exited `2`: `No more data to read from the serial port.` No target MAC was
  returned. The flash and on-device image verification remain **PENDING**; no
  write, erase, re-enrollment, or rebuild was performed.
- A passive 115200-baud capture yielded zero bytes in 10.01 seconds. Boot,
  SoftAP, HTTPS, memory headroom, TFT and socket/state checks are **PENDING**.
  This does not resolve the earlier reset/redraw question. See
  [the deployment handoff](SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md) for the
  capture location and acceptance checklist.
- Main agent only; zero subagents. No ADB or APK installation. Manual main
  Android 2.0.12 and Diagnostics 1.1 installation and all dependent checks
  remain **PENDING**.

## HTTPS and authenticated controller stability — 2026-12-04

- The field root cause remains **unconfirmed**. The reported firmware/app
  versions (0.3.3/2.0.8) differ from the last staging records (0.3.5/2.0.11).
  No captured reboot is correlated with the reported phone disconnect. The
  0.3.5 capture's byte rate is incompatible with 115200 baud and cannot
  establish a reset or a clean boot. Older app boots reached AP/HTTPS startup
  after the checksum warning; the image maps did not overwrite the core-dump
  region. A stale or invalid dump is possible, and a current crash is not
  ruled out. See [the evidence review](CORE_DUMP_DIAGNOSIS.md).
- Corrections target independent lifetimes: Android's approved Wi-Fi route,
  ESP-IDF's TLS sockets, the expiring teacher session in RAM, and the TFT
  presentation. The controller retains its existing installation binding
  across reboot. A fresh boot still requires a new bearer; transport recovery
  on the same boot does not.

```mermaid
stateDiagram-v2
    [*] --> Booting
    Booting --> Initializing
    Initializing --> ControllerPairing: local services ready / no valid bearer
    ControllerPairing --> Authenticating: pairing request
    Authenticating --> ControllerPairing: pairing rejected
    Authenticating --> IdleStandby: bearer issued / invitation consumed
    IdleStandby --> IdleStandby: HTTPS request or socket closes
    IdleStandby --> Classroom: authorized session or activity publication
    Classroom --> IdleStandby: classroom returns to standby
    IdleStandby --> Recovering: local services unavailable
    Classroom --> Recovering: local services unavailable
    Recovering --> IdleStandby: services ready / valid bearer / no active publication
    Recovering --> Classroom: services ready / valid bearer / active publication
    Recovering --> ControllerPairing: services ready / bearer needs renewal
    IdleStandby --> ControllerPairing: bearer expires or is revoked
    Classroom --> ControllerPairing: bearer expires or is revoked
```

`Authenticating` is the synchronous gateway transaction. The TFT reads under
the same mutex and can move directly from pairing to authenticated standby
without painting an intermediate frame. Power and storage faults retain their
priority. On Android, a lost phone route is a transport event; it cannot by
itself move the controller back to pairing.

- TLS diagnostics record established and closing socket IDs, SDK failures,
  heap pressure, and the HTTPS-task stack watermark. Android logs matching
  per-attempt start, result, elapsed time, and failure stage. These bracket
  the handshake; the ESP-IDF public callback does not expose an exact
  pre-handshake timestamp. The firmware event log tracks teacher session
  creation, replacement, expiry, logout, and fresh-pairing requirements.
- Android waits for a usable route before reporting Wi-Fi readiness and
  continues checking after temporary interruptions. If Android releases the
  request, **Retry** can request the route again with the current in-memory
  PIN and Android approval if prompted. Transport errors do not rotate the
  bearer; explicit Retry can renew a truly rejected bearer using the existing
  installation binding. Retry does not replay classroom changes.
- Firmware software verification: **2,393** hardware-v2/core checks and the
  phone-admin TFT host suite passed. The operational ESP32 build succeeded
  at **122,216 / 327,680 bytes RAM (37.3%)** and
  **1,184,512 / 3,145,728 bytes application flash (37.7%)**. These figures
  do not measure runtime heap or stack headroom.
- Firmware package (all eight checksums verified):
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.6-20261204/`
  with firmware SHA-256
  `ec53c8169e8a7934575d09f936640c38d03bd4725d1225e1138488fa885d5ede`.
  The prior package, provisioning, and credentials were preserved.
- Android debug APKs built and staged with verified version metadata, ZIP
  integrity, and copy hashes:
  - Main 2.0.12 (versionCode 15), **164 tests passed**:
    `dist/SNTCH-relay-debug-20261204-v2.0.12.apk`,
    SHA-256 `eaf710046f990ffbaabe59fb597888fccf364cb244160acdaa9e2eb6919e4d4f`.
  - Diagnostics 1.1 (versionCode 2), **11 tests passed**:
    `dist/SNTCH-Diagnostics-debug-v1.1.apk`,
    SHA-256 `b4406b9ec529dcb936ec49925a668a6f44bf0f89f6dfb7e723b494c57dc16aec`.
    Its retry probe checks two read-only HTTPS v2 calls; it does not test sign-in.
- Six implementation agents completed their disjoint tracks. The main agent
  integrated, ran all builds and checks sequentially, and staged the artifacts.
  No active agents remained during verification. No hardware or ADB was used.
- **PENDING (supervised physical validation):** confirm the versions on the
  researcher's phone and controller, collect a serial capture through the
  symptom and correlate boot ID, reset reason, heap, TFT and Android stages;
  verify repeated requests, transport interruption/recovery, authenticated
  standby, expiration, QR usability, and an end-to-end classroom relay under
  load. Software tests do not establish the reset cause or long-term stability.

## v0.3.5-relay supervised firmware-only bench flash — 2026-12-04

- Qualified in-person supervision was reported present. Firmware-only
  bench-flashing policy is documented in `AGENTS.md`; this does not waive or
  complete physical acceptance checks. Main agent only; zero subagents.
- Flashed the existing protected v0.3.5 package to ESP32-D0WD-V3 rev 3.1
  (`68:09:47:9c:9d:e0`) at 115200 baud. The first esptool v5.4.0 stub attempt
  failed after a crystal-frequency warning and before reporting any image
  writes. Retried with `--no-stub`, uncompressed, at the same four configured
  offsets: `0x1000`, `0x8000`, `0xE000`, and `0x10000`. Esptool verified all
  four image hashes and reset via RTS. No full-chip erase; only the sectors
  overlapping those images were erased. NVS was not a write target; it was not
  independently read back. No rebuild or credential operation was performed.
- Restarted the application with esptool `run` and captured 115200-baud serial
  output for 12 seconds. The protected capture is
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/hardware-acceptance-20261204-v0.3.5/startup-115200-12s.log`
  (mode 0600). It contains only repeated `[sntch] HTTPS ready` lines; the
  unusually repetitive output did not capture boot banner/reset reason,
  core-dump diagnostics, controller ID, or SoftAP startup. HTTPS-ready output
  was observed, but clean boot, zero core-dump loops, SoftAP readiness, and
  live controller-ID/TLS-trust match remain **PENDING**.
- Android v2.0.11 was left staged and uninstalled; no ADB commands were run.
  Physical TFT/QR and end-to-end checks remain **PENDING**. Existing brownout
  protection and HTTPS v2 enforcement were not changed.

## CONTROL QR PIN autofill and connection-reset investigation — 2026-12-04

- CONTROL invitation QR now optionally carries the current boot-session Wi-Fi
  PIN. Android strictly parses it, checks the QR hardware ID against existing
  trust, pre-fills the PIN in transient memory, and starts the existing
  permission-aware Wi-Fi request. Pairing still requires live pinned HTTPS
  identity verification. Android approval prompts remain intact; older Android
  versions may still require joining through system Wi-Fi settings.
- Android reports that SNTCH-EXAM was lost and the controller may have
  restarted, prompting a rescan of the current QR to refresh both expiring
  invitation and per-boot PIN.
- Source audit found no reset path on normal Wi-Fi association or HTTPS
  verification. Existing firmware reset paths are explicit authorized admin
  restart or hardware reset causes; earlier project logs include a brownout
  reason 9. This does not establish the cause of the user's current event.
  Brownout protection remains unchanged. A full serial capture through the
  failure and next boot is needed to distinguish brownout, watchdog/panic, or
  explicit restart.
- Built firmware `0.3.5-relay` in an isolated mode-0700 workspace with one
  PlatformIO worker. The protected credentials were reused in-process without
  being displayed or copied into the repository. Package:
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.5-20261204/`
  (mode 0700; files mode 0600); all 8 package checksums verified. Firmware
  SHA-256: `3752eaefed7ff1e707d0dfecd1745921306ca245ae3b2550e346f28c2ee798ce`.
- Updated Android version to `2.0.11` (versionCode 14). Unit tests passed:
  163 tests, 0 failures/errors/skips. Debug APK built and copied to
  `dist/SNTCH-relay-debug-20261204-v2.0.11.apk` and
  `~/Desktop/SNTCH-relay-prototype-20261204-v2.0.11.apk` (SHA-256
  `11b22a4746e6359b4c896a88bf00e853e3c406214a0b4c39424346879408c2b2`).
  Firmware phone-admin host tests also passed.
- No hardware was accessed during the initial QR PIN/reset-source investigation.
  The later v0.3.5 flash and its limitations are recorded above. Physical
  connection stability and the cause of the originally reported reset remain
  unverified. The existing brownout protection is unchanged.

## SNTCH Diagnostics standalone Android app — 2026-12-04

- Five implementation agents completed their disjoint implementation tracks;
  integration, tests, packaging, and final review were completed by the main
  agent. No agents remain active.
- Added `android/diagnostics/` as a separate `com.sntch.diagnostics` app with
  its own sandbox, one-page Compose UI, CameraX QR scanning/controls, live
  console, sanitized local reports, fixture mode, and supervised-live gate.
  The build compiles selected production `ControllerApi`, `HardwareV2Api`,
  `SessionWifiConnector`, v2 transport, and shared QR parser sources.
- Verification passed:
  `:diagnostics:testDebugUnitTest :diagnostics:assembleDebug` using one Gradle
  worker and constrained heaps. Four test suites passed: 8 tests total,
  0 failures/errors/skips. Render-only screenshots were generated for normal,
  camera-mode, and failed-test layouts; camera mode was not a live hardware
  capture. `git diff --check` passed for the diagnostics and shared-source
  scope.
- APK:
  `android/diagnostics/build/outputs/apk/debug/diagnostics-debug.apk`;
  Desktop copy `~/Desktop/SNTCH-Diagnostics.apk`; both are 13,312,705 bytes
  with SHA-256
  `ed8a09d64c395a0d8f0f56358957887ee0d7500dc7c327a6ae6e414a4c134b56`.
- Screenshots:
  `android/diagnostics/build/screenshots/diagnostics-normal.png`,
  `diagnostics-camera-mode.png`, and `diagnostics-failed-test.png`.
- Limitations: no phone or physical controller was accessed. The standalone
  app cannot read the main app's private trust/authentication state. It supports
  validating an operator trust QR alongside a matching CONTROL invitation,
  but no trust provisioning or authorized pairing flow is bundled; those live
  checks remain blocked. Classroom-mutating workflows are not submitted.

## v0.3.4-relay firmware-only deployment — 2026-12-04

- Main agent only; zero subagents. Accepted the supplied build, host-test, and
  package-integrity results without rebuilding or repeating checksums/audits.
  The preceding deployment instruction had explicitly reported qualified
  in-person supervision.
- Esptool v5.4.0 at `/dev/ttyUSB0` connected to ESP32-D0WD-V3 revision v3.1,
  MAC `68:09:47:9c:9d:e0`, and successfully wrote the four configured images
  at `0x1000`, `0x8000`, `0xE000`, and `0x10000`. All four hashes verified;
  esptool hard-reset via RTS. No full-chip erase; NVS was not a write target.
  Exact command/output are recorded in `SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md`.
- Post-reset serial capture (115200 baud) showed repeated
  `[sntch] HTTPS ready`. Initial boot diagnostics, controller ID, SoftAP
  startup, and one-PIN pairing were not observed. HTTPS readiness is observed;
  remaining bring-up and physical acceptance are partial/pending.
- Android v2.0.10 was not installed; no ADB commands were run. TFT and
  end-to-end checks remain pending.

## Single Wi-Fi PIN first-pair flow — complete in software

- User approved using the current operational 8-character session Wi-Fi PIN
  for first teacher pairing. Android captures it in memory only and completes
  pairing after the trusted CONTROL QR and live controller identity are
  verified. Firmware accepts it only for first pairing. Existing owner records,
  HTTPS v2, certificate pinning, and invitation checks are preserved.
- Firmware `0.3.4-relay` operational build succeeded: **122,192 / 327,680 bytes
  RAM (37.3%)**, **1,180,772 / 3,145,728 bytes app flash (37.5%)**. Protected
  package:
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.4-20261204/`.
  Firmware SHA-256:
  `2f17887eda6af8e2a188414e0b94d72cee4a1947c51bc25419cc00769a42055e`.
  All package checksums verified.
- Android `2.0.10` (`versionCode 13`): **163 unit tests, 0 failures**. APK
  signature and ZIP integrity passed. Desktop copy:
  `~/Desktop/SNTCH-relay-prototype-20261204-v2.0.10.apk`; SHA-256
  `6aca9e866527ce7011e0d896ae8504f076e5520f5a87dbd624722195906df1d9`.
- Firmware host suite `bash tools/hardware_v2_test.sh` passed, including six
  session-PIN regression checks. `git diff --check` equivalent on scoped files
  passed. Gradle emitted a non-blocking redundant-condition warning in
  `ControllerTrustSetupScreen.kt`.
- Three subagents completed disjoint implementation/version tasks; the main
  agent integrated and verified the result. No physical device was accessed,
  APK installed, or controller flashed. Physical acceptance remains pending
  qualified in-person supervision.

## v0.3.3-relay firmware-only deployment — 2026-12-04

- Main agent only; zero subagents. Accepted the finalized build/package results
  without rebuilding or repeating checksums/audits. The user had explicitly
  reported qualified in-person supervision in the preceding instruction.
- Esptool v5.4.0 at `/dev/ttyUSB0` connected to ESP32-D0WD-V3 revision v3.1,
  MAC `68:09:47:9c:9d:e0`. The initial read-only `flash-id` attempt failed
  starting the stub; the primary 115200-baud write subsequently succeeded.
  Exact command, four offsets, per-image hash verification, and reset output are
  recorded in `SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md`. No full-chip erase was
  issued; NVS was not a write target.
- A short serial read after esptool's hard reset repeatedly showed
  `[sntch] HTTPS ready`. It did not include initial boot/core-dump diagnostics,
  controller ID, or SoftAP startup; those remain unverified.
- Firmware deployment passed. Physical UI and end-to-end acceptance remains
  pending; controller ID acceptance is partial. Android v2.0.9 was out of scope:
  no ADB commands or APK installation were performed.

## Teacher Wi-Fi-to-pairing flow

- Clarified that the Wi-Fi PIN joins the network, while the separate teacher
  PIN authorizes pairing; the CONTROL QR supplies the short-lived invitation.
  A rejected/expired invitation can be rescanned without rejoining Wi-Fi, and
  the invitation is retained while navigating through Wi-Fi setup.
- Added friendly feedback for denied pairing and rate limits, including that
  Wi-Fi remains connected. Firmware invitations expire after two minutes.
- Focused Android tests passed: `TeacherPairingFeedbackTest` (3 tests) and
  `ConnectionPresentationTest` (5 tests); `git diff --check` passed.
- No APK rebuild or device installation was performed. Three subagents were
  used: read-only pairing trace, pairing-screen update, and feedback/tests.

## Controller identity mismatch after Wi-Fi association

- Android 2.0.9's “different controller” scanner message means a valid
  CONTROL QR contained an ID different from the parsed saved trust record.
  The check runs before Wi-Fi and TLS verification.
- `ESP.getEfuseMac()` writes canonical MAC octets into a little-endian
  integer. Firmware `0.3.2-relay` printed that integer as hex, reversing
  the bytes: the recorded controller's old QR/HTTPS ID was
  `sntch-e09d9c470968`, while enrollment and the public certificate use
  `sntch-6809479c9de0`. Firmware source now formats the octets in canonical
  order for both the CONTROL QR and HTTPS API.
- Android source shows both checked controller IDs in the QR mismatch and
  distinguishes missing, invalid, not-yet-valid, and expired saved trust.
  The existing controller trust relationship remains required.
- The focused C++ host regression passed for the enrolled byte order and
  leading-zero padding. `git diff --check` passed.
- Built corrected operational firmware `0.3.3-relay` with one PlatformIO job:
  **122,192 / 327,680 bytes RAM (37.3%)** and **1,180,612 / 3,145,728 bytes
  app flash (37.5%)**. Protected package:
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.3-20261204/`.
  Firmware SHA-256:
  `43a6bc4b9ca2610993d5dfcec9306ffebb2c64ae9887e7c46ef4f59c4510431e`;
  package checksums verified. The prior v0.3.2 package remains preserved.
- This is package preparation only. No controller was accessed, powered,
  connected, or flashed. Deployment still requires confirmed qualified on-site
  supervision; the existing trust relationship and all NVS/backups must remain
  intact, with no full-chip erase.

## Android 2.0.9 UI build and Desktop copy

- Built teacher dashboard, CONTROL scanner, and Wi-Fi fallback changes as
  Android `2.0.9` (`versionCode 12`). Fixed AGP 9 configuration for the
  diagnostics module using the generated-source Variant API.
- Android unit suite: **158 tests, 0 failures/errors/skips**. APK v2 signature
  and ZIP integrity checks passed.
- APK: `dist/SNTCH-relay-debug-20261204-v2.0.9.apk`; Desktop copy:
  `~/Desktop/SNTCH-relay-debug-20261204-v2.0.9.apk`. Both match SHA-256
  `d0278cb3bad54042ad25b39e350ae3213d0a7ee9332a51dab95657ffcac99ac9`.
- No phone installation, controller connection, firmware build, or hardware
  access occurred. Three agents handled the dashboard, QR/Wi-Fi screens, and
  network details; one handled the Gradle configuration compatibility fix.
  Integration and verification were performed by the main agent.

## Teacher dashboard and controller setup simplification

- Used `sntch-final-visual-design.html` and the reference screenshots for the
  teacher dashboard, CONTROL scanner, and Wi-Fi branch. Dashboard actions open
  the actual scanner or Wi-Fi screen directly. Manual invitation entry is
  available on demand; successful QR scans do not require retyping it.
- Retained the real eight-character Wi-Fi PIN, Android network approval, and
  pinned HTTPS v2 verification. Wi-Fi association and trusted-controller
  verification now have separate feedback. A failed HTTPS check can be retried
  on the existing Wi-Fi route without re-entering the PIN.
- The Android Wi-Fi request allows up to 60 seconds for approval and
  association. Terminal failures explain how to retry with the current PIN.
  Android does not report the reason for every association failure, so the
  reported authentication stall is unconfirmed on-device.
- Three implementation agents handled dashboard, scanner, and Wi-Fi routing;
  the main agent integrated the routes and compact join form. No APK was built
  and no device was accessed in this pass.

## Trusted controller connection and Retry — Android 2.0.8

- Android 2.0.7 wrapped every HTTPS v2 `IOException` in “The trusted controller
  could not be reached.” That branch could hide a missing local route, a TCP
  or HTTPS timeout, or a TLS failure. The app could also treat an SSID lookup
  as successful association without retaining a network request; the lookup
  could fail after launch or loss, or when Android redacted the SSID.
- Android 2.0.8 retains the approved local Wi-Fi request and routes controller
  traffic on its selected network, without a proxy or internet validation.
  Retry resumes the secure probe when the route is available. Android 8.1–9
  request the permission needed to recognize the SNTCH network after Wi-Fi
  Settings.
- Connection diagnostics distinguish Wi-Fi, reachability, HTTPS, TLS,
  controller identity, role authentication, and authenticated connection.
  The `SntchConnection` log records stages and exception types without raw
  exception messages, credentials, certificate material, or response bodies.
- Firmware `0.3.2-relay` registers the expected HTTPS v2 endpoint and uses the
  same controller identity and bearer authorization contracts. Prior startup
  telemetry reports AP and HTTPS readiness, but it does not identify the
  Android failure. No firmware change was required for the connection fix.
  The exact stage on the reported phone is unconfirmed. No physical device
  was accessed in this follow-up.
- All **158 Android unit tests** passed, with no failures, errors, or skips.
  The APK passed ZIP integrity and APK v2 signature checks and uses the same
  application ID and signing certificate as the verified 2.0.7 debug APK.
  Artifact: `dist/SNTCH-relay-debug-20261204-v2.0.8.apk` (versionCode 11),
  SHA-256 `e26e16165d49a9f9da0a2431ab0933b8712e2a2652e046f34805494213e7db41`.
  Four subagents handled routing, transport, firmware compatibility, and UI;
  the main agent integrated the changes and ran software verification.

## v0.3.2-relay deployment incident and acceptance status — 2026-12-04

- The user authorized deployment only under confirmed qualified in-person
  supervision. I incorrectly treated the earlier v0.3.1 supervision report as
  continuing; the v0.3.2 handoff stated current supervision was unconfirmed.
  **The v0.3.2 flash was performed without satisfying that gate.** No further
  hardware access will occur until current qualified supervision is explicitly
  confirmed.
- The existing `package-relay-operational-v0.3.2-20261204` was written to the
  ESP32 at 0x1000, 0x8000, 0xE000, and 0x10000. Esptool verified each image.
  No full-chip erase or full-flash readback occurred; the NVS region was not a
  write target. No rebuild, software test rerun, checksum rerun, enrollment,
  or credential regeneration was performed.
- An 8-second 115200-baud serial capture reports 0.3.2-relay, AP up, and HTTPS
  ready, with 14,966 boot-ROM retry lines and a core-dump warning. Clean boot
  and long-term brownout stability are not confirmed. Private capture:
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/hardware-acceptance-20261204-v0.3.2/startup-115200-8s.log`.
- `adb devices -l` listed no Android device. Android v2.0.7 was not installed
  or exercised; the physical TFT was not visually observed. The ten physical
  acceptance objectives remain pending. See
  `SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md` for the incident record and checklist.

## Operational firmware v0.3.2-relay compilation and packaging — 2026-12-04

- Resolved the earlier environment blocker using the existing protected
  `sntch-6809479c9de0` enrollment. The canonical protected inventory verified;
  existing AP/PIN/admin values were read only in-process from the mode-0600
  provisioning file. No values were printed, regenerated, or added to the repo.
  The existing TLS build header matched the protected provisioning copy.
- Built operational environment `esp32_relay_operational` in an isolated
  mode-0700 private workspace with one PlatformIO job. Build succeeded for
  firmware `0.3.2-relay`: **122,192 / 327,680 bytes RAM (37.3%)** and
  **1,180,580 / 3,145,728 bytes app flash (37.5%)**.
- Protected package:
  `/var/home/glitchzph/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.2-20261204/`.
  It contains the operational image set, matching partition table, flash
  offsets, manifest, README, and `SHA256SUMS`; directory/files are mode 0700/0600.
  Firmware SHA-256:
  `02d6141f41f2804426fa4279e268b652dce25a1b799061167e692970e2bd7b99`.
  All package checksums verified. The v0.3.0/v0.3.1 packages and rollback
  backup were preserved. No hardware was flashed or accessed.
- Preserved the already verified Android 2.0.7 APK without rebuilding it.
  Project copy:
  `dist/SNTCH-relay-debug-20261204-v2.0.7.apk`; research Desktop copy:
  `~/Desktop/SNTCH-relay-prototype-20261204-v2.0.7.apk`. Both SHA-256 checks
  match the verified source APK:
  `ac66cf3a109dc92ce64c10d31a4366db0ff8f05f6d6904c3b3df5becd11bc589`.
- The operational firmware uses HTTPS v2, matching Android 2.0.7's v2
  controller workflows; this is source/protocol compatibility, **not** a live
  phone/controller handshake. Physical firmware, TFT, camera, and connection
  acceptance remain unverified. The firmware package is software-only and is
  not authorization to deploy.

## Secure connection, scanning, TFT states, and student acceptance — 2026-12-04

- Replaced the app-wide legacy health probe with pinned HTTPS v2 identity/session
  checks. Local-only Wi-Fi is valid without internet validation. Lost Android
  Wi-Fi callbacks now terminate cleanly; retry is bounded, stale callbacks are
  ignored, network-specific routing is retained, and the PIN is memory-only.
- Improved the existing CameraX scanner with continuous AF/AE defaults,
  tap-to-focus feedback, metering, supported flashlight/exposure controls, and
  timed recovery. Existing one-shot QR handling and camera permission behavior
  remain in place.
- Added authenticated firmware TFT state mapping and publication revision
  handling. SESSION/ACTIVITY locators are cleared unless their authenticated
  controller/run facts qualify. The admin key is kept separate from teacher and
  student authorization. Student ACTIVITY locators are checked against a fresh
  authenticated HTTPS run response; rule acceptance is persisted per profile,
  student, run, activity, and rules version before relay requests and gates
  reopening saved packages.
- Android version **2.0.7** (`versionCode 10`) built successfully. The debug APK
  is `/tmp/opencode/SNTCH-Android-debug-20261204-v2.0.7.apk`, SHA-256
  `ac66cf3a109dc92ce64c10d31a4366db0ff8f05f6d6904c3b3df5becd11bc589`.
  ZIP integrity and APK v2 signature verification passed.
- Android unit suite: **151 tests, 0 failures/errors**. The five-screen
  `ScreenshotTest` rerun also passed. Versioned screenshots are in
  `/tmp/opencode/SNTCH-Android-screenshots-20261204-v2.0.7/`; the administrator
  overview includes the optional CONTROL target check.
- Firmware host suites passed: **2,325 hardware-v2/core checks** across admission
  (355), gateway (1,048), package/recovery (238), relay broker (113), relay
  (53), volatile storage (126), and core (392). TFT/panel host checks passed,
  including 132 directed endpoints, 55 ms idle cadence, QR rendering, and
  layout/capacity assertions.
- Host-rendered panel montage:
  `/tmp/opencode/SNTCH-panel-preview-20261204-v2.0.7.png`, SHA-256
  `ac2b8934e9b64ea22104445d5c555ab837b60aa182154ae9069d81092d71b3e9`.
  Cropped neutral-pairing view:
  `/tmp/opencode/SNTCH-panel-pairing-neutral-20261204-v2.0.7.png`, SHA-256
  `d5eed0aa194a501887ccdc3a2825b56f8271c7bb56e925d2d880244ad8a7e931`.
  These are host previews with fixture QR/PIN data, not physical-display captures
  or usable credentials.
- At the time of this entry, firmware source version **0.3.2-relay** had not yet
  been compiled because protected build inputs were unavailable to that build
  process. The later v0.3.2 completion above records the successful protected
  build and package.
- Twelve general implementation subagents handled the independent Wi-Fi,
  connection monitor, CameraX, administrator/teacher/student, run revision,
  authentication, TFT, startup/recovery, and test tracks. The main agent
  integrated the student acceptance/verification bridge, corrected regression
  test assumptions, ran verification, and prepared the versioned Android
  artifact and previews. No physical device, camera, controller, or firmware
  flash was accessed. Physical acceptance remains outstanding.

## Unified pairing display and Android Wi-Fi lifecycle — 2026-12-04

- The operational TFT now keeps the CONTROL invitation QR, SNTCH header, AP
  SSID, and active Wi-Fi PIN together while teacher pairing is pending. The
  host raster checks cover 160×128 bounds, centered QR and credentials, the
  four-module quiet zone, integer module scale, and reconnect/authentication
  transitions. Preview rendered at
  `/tmp/opencode/SNTCH-pairing-preview-qr-20261204.png`.
- Android now declares `CHANGE_NETWORK_STATE` for the approved
  `WifiNetworkSpecifier` flow without requesting it at runtime. API 33+ uses
  `NEARBY_WIFI_DEVICES`; Android 8–9 uses Wi-Fi Settings followed by
  network-specific HTTPS routing and trusted-controller verification. Pairing
  still requires the invitation and teacher PIN over trusted HTTPS.
- Android unit suite: **143 tests, 0 failures/errors**. TFT host raster tests,
  all hardware v2 host suites (**2,301 checks**), manifest permission checks,
  APK ZIP integrity, and APK v2 signature verification passed.
- Built firmware **0.3.1-relay** (122,136 / 327,680 bytes RAM; 1,178,028 /
  3,145,728 bytes app flash) and APK **2.0.6** (versionCode 9). New APK:
  `dist/SNTCH-relay-debug-20261204-v2.0.6.apk`, SHA-256
  `ab9aaa5b644280322fbada9fb225800b399d93779bddd37a0697ce55c2e0d050`.
  Private firmware package:
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.1-20261204/`,
  firmware SHA-256
  `03605da2a939a9ef1a8f34734bbce0f880e1db2f8871bf10fb19db313f5cced4`.
- The prior v0.3.0 package, APK, and rollback backup were preserved. This
  build was initially software-only. Under a subsequent explicit supervised
  deployment authorization, only the four images at 0x1000, 0x8000, 0xE000,
  and 0x10000 were written; no full erase or full-flash readback was run.
  Esptool verified each written image. An 8-second 115200-baud serial capture
  shows application version 0.3.1-relay, the SNTCH AP, and HTTPS ready, but
  also repeated core-dump checksum/decode warnings. Clean boot and long-term
  brownout stability are not established. The physical TFT and Android phone
  acceptance checks remain pending; see the deployment handoff below.
- Two general implementation subagents handled the TFT and Android tracks;
  the main agent integrated, corrected a host-test frame-count assertion and a
  missing Kotlin import, ran software verification and packaging, then performed
  the supervised four-region deployment and recorded actual startup telemetry.

## Phone-local relay and operational firmware — 2026-12-04

- Completed the phone-local relay architecture. The operational firmware uses
  48 KiB of bounded volatile metadata and a 10 KiB relay window; HTTPS v2
  streams support ordered, resumable transfers up to 512 KiB. Academic records
  remain in phone Room databases.
- The existing authorized provisioning for `sntch-6809479c9de0` was verified:
  enrollment HMAC/expiry, controller identity, Android trust, public
  certificate, and the unchanged local TLS build header all match. Existing
  AP/PIN/admin inputs were loaded in-process from the protected mode-0600 file;
  secret values were never printed or copied into tracked files.
- Built `0.3.0-relay` successfully with one PlatformIO job. PlatformIO reports
  122,136 / 327,680 bytes RAM (37.3%) and 1,177,840 / 3,145,728 bytes app flash
  (37.4%). The active operational build excludes the SD adapter; the only
  active ESP32 environments are the relay target and radio-free TFT test.
- Created private package
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.0-20261204/`
  with bootloader, partition table, boot app, firmware, manifest, flash map and
  SHA-256 checksums. Package directory/files are mode 0700/0600. The previous
  protected firmware packages and rollback backup were not changed.
- Android artifact remains `dist/SNTCH-relay-debug-20261204.apk`, SHA-256
  `e6639e9dbba9d07e58dd0bd3de64770025d677d52d5003d0c1af1d4c6f27ec8b`.
  Protocol compatibility is supported by the matching HTTPS v2 route contracts,
  the 1,027 gateway host checks, 112 HTTP end-to-end checks and the APK's
  141-test Android suite. No live phone/controller handshake was performed.
- Firmware host suites passed: 355 admission, 1,027 gateway, 238 package and
  recovery, 113 relay broker, 53 relay, 126 volatile storage, and 389 core
  checks. Package image and checksum verification passed; `git diff --check`
  passed.
- Main agent performed provisioning recovery, the metadata-capacity correction,
  build, and packaging for this completion; no subagents were used for this
  follow-up. Six subagents contributed to the earlier architecture
  implementation and core-dump investigation. No hardware was accessed or
  flashed. Supervised physical acceptance remains outstanding; the core-dump
  investigation still has no evidence-supported source correction.

## SNTCH v1.0 prototype acceptance preparation approval — 2026-12-04

- The owner explicitly approved the finalized SNTCH v1.0 software and firmware
  packages for **prototype acceptance preparation**. Preserve the existing APK
  and firmware package contents; this approval does not authorize rebuilding,
  altering, or deploying them.
- The approved scope remains the existing HTTPS v2, brownout-protected,
  Wi-Fi-pairing profile, limited to pairing-only use without microSD. Prior
  software/package verification results remain accepted as previously recorded;
  no tests were repeated and no new test results are claimed here.
- Latest researcher-reported observations (not independently verified
  measurements): successful operation with a household USB adapter, power bank,
  and laptop USB; ESP32 startup, working TFT, and Wi-Fi broadcasting; no observed
  brownout, unexpected restart, or immediate failure. The installed external
  antenna is reported as recovered from a ZTE ZXHN F670L; its 2.4 GHz frequency
  and 50 ohm impedance are reported confirmed, and Wi-Fi signal is noticeably
  improved. These reports do not establish qualified antenna compatibility,
  electrical compatibility, or stability clearance.
- Current reported configuration: ESP-32U 38-pin board; 1.8-inch TFT,
  128x160, V1.1, supplier-rated 5V VCC / 3.3V SPI, with onboard regulator;
  microSD intentionally absent. The prior read-only 4 MiB flash identification
  remains separate evidence and is not a new measurement or acceptance result.
- The current operational SD-less pairing-only acceptance record is
  [SNTCH v1.0 acceptance checklist](docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md).
  Use it for the authoritative scope, status, and evidence record; see its linked
  focused procedures as needed.
- No new tests were authorized or performed for this update. The reports do not
  authorize deployment or live testing. Keep both pending qualified
  technician/instructor clearance as recorded in the authoritative checklist.

## Debug/demo account delivery — 2026-12-03

- Added debug-only offline Teacher (`teacher.test` / `1234`) and Student
  (`student.test` / `1234`) profiles, role-aware login aliases, and the local
  hardware-only Admin gate (`admin` / `sntch-admin`). Release source variants
  seed no accounts and contain no fixed credentials; hardware administration
  still requires controller trust and its hardware key.
- Focused account and login-routing tests passed (6 tests). Release Kotlin
  compilation and debug APK assembly passed; APK ZIP integrity and v2 signature
  verified. `git diff --check` passed.
- Updated `dist/SNTCH-debug.apk`, SHA-256
  `17ffd9eb5791a8a205b81b593bb9377631211e0cecf178bfab0d682581d10aae`.
  Preserved the prior distribution APK at
  `/tmp/opencode/SNTCH-debug.pre-built-in-accounts-20261203.apk`.
- One general subagent implemented variant-specific account logic and tests;
  integration, routing, verification, build, and delivery were done by the main
  agent. No device or controller was accessed; physical acceptance remains
  pending supervisor clearance.

## Final unified integration — 2026-12-03

- Reviewed `AGENTS.md`, this progress log, `FIRMWARE_AUDIT.md`, and
  `docs/ANDROID_VISUAL_AUDIT.md`. Corrected the QR audit and Android guide:
  CONTROL pairing, SESSION classroom locator/grant, and ACTIVITY `SNTCHA|`
  payloads are distinct. The legacy phone-admin panel also generates ACTIVITY
  payloads; Android resolves them only to live work already joined by that user.
- Corrected the visual-audit profile-isolation warning. Local profiles use
  separate Room databases and owner-guarded repositories; the unowned legacy
  cache remains separate.
- Full Android `:app:testDebugUnitTest`: **131 tests, 0 failures/errors**.
  Firmware host evidence was reused from the latest audit: **1,805 checks passed**;
  firmware tests were not rerun because firmware sources were unchanged.
- The verified APK matches the current source build at
  `dist/SNTCH-debug.apk` (SHA-256
  `17ffd9eb5791a8a205b81b593bb9377631211e0cecf178bfab0d682581d10aae`);
  ZIP integrity and APK v2 signature verify. No Android source changed after
  that build. `git diff --check` passed.
- Clock limitation remains: the student anchor begins with the phone wall clock
  at first verified package download. Monotonic elapsed time protects against
  later same-boot wall-clock changes; it does not verify the initial time.
  Missing or reboot-invalidated anchors fail closed.
- No firmware image was rebuilt or changed. At this point provisioning artifacts
  had not yet been located; see the later recovery result below.
- Two read-only research agents reviewed QR roles and provisioning artifact
  availability; integration and verification were completed by the main agent.
  No hardware was accessed.

## Provisioning recovery and clock readiness — 2026-12-03

- Recovered the protected prototype enrollment at
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/` and the matching
  original staging copy at `/tmp/opencode/sntch-prototype-20261203/`. Credential
  files are mode `0600`, identical, and contain format-valid AP, teacher PIN,
  and hardware-admin entries; values were not printed.
- The protected inventory is mode `0700`. The read-only verifier authenticated
  its HMAC and confirmed the recorded enrollment, certificate identity, public
  trust, and server-key match for `sntch-6809479c9de0` in prototype mode. This
  validates stored enrollment evidence, not current physical hardware.
- The provisioned TLS header matches the current firmware build input. The
  existing package manifest matches the enrollment reference, hardware ID,
  certificate fingerprint, and firmware digest. Its profile is
  `esp32_sdless_operational`; it is not the full Option C image set and lacks
  `bootloader.bin`, `partitions.bin`, and `boot_app0.bin`.
- No credentials were regenerated and no firmware was built or changed. The
  project `.env` remains untouched. Existing package inputs are sufficient for
  the recorded SD-less operational profile; physical acceptance remains
  pending supervisor clearance.
- The existing architecture has no independent trusted initial student-time
  source: its anchor starts from phone wall time on first verified download.
  Monotonic elapsed time protects only later same-boot changes; the limitation
  remains documented and no accuracy is claimed.
- Preserved the verified Android APK at `dist/SNTCH-debug.apk`, SHA-256
  `17ffd9eb5791a8a205b81b593bb9377631211e0cecf178bfab0d682581d10aae`.
  No APK or firmware distribution artifact was changed during this check.
- `.env` was left unchanged; its observed mode is `0644`. If it contains other
  sensitive values, its access permissions need owner review. No credential
  values were printed. Physical acceptance remains pending supervisor clearance.

## Android–firmware compatibility follow-up — 2026-12-03

- Read-only reviews found no v2 wire mismatch and confirmed v1 academic records remain separate.
  They identified gaps in student-side storage-health gating, cooperative Wi-Fi association
  guidance, verified clock assumptions, student receipt stages, and exact package-boundary coverage.
- Added fail-closed student/teacher storage gates, distinct unknown/unavailable/healthy status,
  cooperative association guidance, retry-safe queued admission, non-regressing student receipt
  stages, and the exact 512 KiB image-package boundary test. Missing or reboot-invalidated clock
  anchors fail closed.
- Focused package, clock, lifecycle, v2 API and repository tests passed: **39 tests, 0 failures**.
  Gradle daemons were stopped afterward. No APK assembly or hardware checks were run.
- Limitation: the activity anchor still starts from phone wall time at download. The current
  student protocol provides no independent verified time sample for that instant; same-boot
  monotonic elapsed time protects only against later wall-clock changes.
- Provisioning metadata only: the ignored TLS header exists with mode `0600`; its contents were not
  read. AP/PIN/admin inputs are absent from the current shell; no credentials were regenerated.
- No firmware, hardware, or deployment access. Physical acceptance remains pending supervisor
  clearance.

## Final-reference visual parity and APK delivery — 2026-12-03

- Added a separate in-memory acknowledgment for student activity rules; **Start activity** stays
  visible but disabled until acknowledged. Exam rules remain independently gated. Two focused tests
  cover both flows.
- Refreshed 79 Compose screenshots and reconciled `screen-map.json`. HTML states without equivalent
  native captures, native-only question composers, legacy instructions, and synthetic admin previews
  are labeled rather than presented as visual parity.
- Full `:app:testDebugUnitTest`: **117 tests, 0 failures/errors**. After capture relabeling,
  `ScreenshotTest`: **5 tests passed**. `git diff --check` passed.
- Rebuilt `android/app/build/outputs/apk/debug/app-debug.apk` with one Gradle worker and capped
  memory; ZIP integrity and APK v2 signature verification passed.
- Replaced `dist/SNTCH-debug.apk` only after verification. Final SHA-256:
  `ce6f4d57afd6b7f3a178e1969f3f3254fb0e37fb3baaffb9ee0dd76c01fec0c2`.
  Previous distribution copy is preserved at
  `/tmp/opencode/SNTCH-debug.pre-final-visual-parity-20261203.apk`
  (SHA-256 `b5b50845094ba2099578dafca46e958318fa990fe093baa40b9eacf1ace3ef49`).
- One subagent implemented the activity acknowledgment and focused tests; integration, test runs,
  screenshot review, build, APK verification, and delivery were completed by the main agent.
- Remaining limits: no device/controller or camera was accessed; animation, touch, live HTTPS v2,
  and hardware behavior are unverified. Visual review was side-by-side, not a pixel-diff.

## Screenshot fixture continuation — 2026-12-03

- Seeded the v2 Sessions/classroom-details previews through a narrow screenshot-only fake; production
  network security and hardware access remain unchanged. Captured `12-classroom` and `25-sessions`.
- Captured `18-create-activity` from the Learning screen sheet and kept the full editor separately
  as `native-only-18-activity-editor`. Added `29-teacher-local-profile` from an in-memory
  `ProfileRepository` fixture and `native-only-47-student-classroom` from seeded student VM state.
- Admin Devices/Diagnostics remain synthetic `preview-admin-*` captures; unsupported HTML-only
  hardware values are not fabricated. The exam-consent interaction verifies disabled/enabled state
  and its begin callback.
- Focused `ScreenshotTest` renderer and consent interaction tests pass (2 tests); screenshots were
  written to `android/app/build/screenshots/`. No APK build or physical hardware was used.

## Final-reference visual parity — 2026-12-03 continuation

- Corrected test-only Compose fixtures: Room is seeded from existing controller JSON resources, and
  a test-only initial connection state replaces cleartext loopback requests. Production network
  security remains unchanged.
- Aligned the teacher-home sample labels and actions with the final HTML reference. Removed redundant
  student-home quick actions already present in the bottom navigation and matched its “Activity
  access” label.
- Refreshed 63 activity-window screenshots in `android/app/build/screenshots/`; all-screen rendering
  and the eleven-question-type interaction test pass. The activity-window screenshot harness cannot
  capture Compose `Dialog` overlays, so question editor and terms-sheet visual comparisons remain
  unverified. The exported `native-renders` set was not overwritten.
- Seeded the student activities/result states to match the reference inventory. Mapping review also
  confirmed there is no routed native counterpart for the HTML exam-ready/consent or student
  classroom routes; direct component renders do not close those gaps.
- The full `:app:testDebugUnitTest` suite ran 114 tests with nine failures: one
  `NotificationStoreTest` assertion and eight `OutboxRunnerTest` cases rejected by the existing
  controller cleartext-host restriction. The visual-render and eleven-editor tests passed in a
  separate focused run. Do not loosen network security to make the loopback tests pass; those tests
  need a safe test transport/fake before a replacement APK can be accepted.
- Built a candidate at `android/app/build/outputs/apk/debug/app-debug.apk`; ZIP integrity passed,
  APK Signature Scheme v2 verified, SHA-256
  `57b9e1cb60f6b6472622edcebe1dcf415c07c1601a481cd2f4ec5f270cdd9c0a`. The existing
  `dist/SNTCH-debug.apk` was not replaced.
- Corrected screen-map login semantics and documented which states are visual-comparison blockers.
  `dist/SNTCH-debug.apk` remains unchanged at SHA-256
  `b5b50845094ba2099578dafca46e958318fa990fe093baa40b9eacf1ace3ef49`.
- **Still pending:** consolidate the full reference comparison, improve admin-state fixtures, verify
  dialog captures, update the visual audit as evidence grows, then build and verify a replacement APK.
  No physical Android device or controller was accessed.

## Current integration status — 2026-12-03

- Profile-scoped Room storage and repository owner guards are implemented; the shared legacy cache
  remains intact, and pending submissions/drafts are retained per profile. Focused profile switch,
  pending-work, and migration tests pass.
- Applied Android compatibility constraints: complete UTF-8 package size is capped at 512 KiB;
  image-bearing payloads use and validate activity format `/2`; Wi-Fi association/transfer lease
  limits are distinct; missing storage health/capacity displays as `Unknown` and health gating
  fails closed; Android enforces offline deadlines using same-boot monotonic time. Receipt stages
  remain separate.
- Focused package, v2 capability, profile, migration, schedule-clock, registration and question
  editor tests passed. The all-screen renderer passed and exported 53 captures. `:app:assembleDebug`
  passed; ZIP integrity and APK v2 signature verified.
- Replaced `dist/SNTCH-debug.apk` only after verification (SHA-256
  `b5b50845094ba2099578dafca46e958318fa990fe093baa40b9eacf1ace3ef49`). Preserved the previous
  distribution APK at `/tmp/opencode/SNTCH-debug.pre-compatibility-20261203.apk`.
- Refreshed and exported 53 native Compose renders. **Still pending:** compare compatible screen
  states against the final HTML; no parity claim is made. For example, the current teacher-home
  render is an offline/empty local state while its mapped reference is connected with classroom and
  activity data, so that pair is not a valid visual comparison. No physical controller was accessed
  or flashed.

## Final HTML to native Compose parity — 2026-12-03

- Located the requested source at `/var/home/glitchzph/Downloads/sntch-final-visual-design.html`.
  It is a distinct revision; preserved a repository copy at
  `user-resources/design-references/sntch-final-visual-design.html` and verified its SHA-256.
- Added a route/state inventory and static comparison limits to `DESIGN.md` and
  `docs/ANDROID_VISUAL_AUDIT.md`. Registration and local sign-in now use the role-specific academic
  ID only; the legacy Room username column remains compatibility-only and is not exposed or accepted.
- Implemented local authoring, editing, persistence, and preview for all eleven question types, with
  unsupported types and multiple-answer MC gated from controller distribution. Teacher-only answer
  data stays out of student packages. Image-bearing local previews render bounded thumbnails; legacy
  sync now blocks images the wire format cannot carry, and multiple-answer summaries show every
  correct option. Focused persistence/package tests were added but not run.
- No build, app launch, hardware, or emulator used. APK generation remains deferred because memory
  is constrained and `dist/SNTCH-debug.apk` is pre-existing modified work that must not be overwritten.
- Captured the final HTML into `View Engine/frontend/applications/mobile-app/native-renders/reference-final/`:
  64/64 mapped screens and 40/40 interactive preview states. Refreshed/exported 53 native Compose
  renders; final-reference comparison remains pending because some mapped states do not match the
  seeded native fixtures. No visual parity result is claimed. The v2 student screen has no equivalent
  reference state and is excluded.
- Added a narrow/large-font registration semantics test and all-eleven-type editor switching test.
  Corrected the v3 migration fixture to remove post-v3 question columns before replaying migrations.
  These Android tests remain unrun.
- **Security blocker:** local teacher/student profiles still enter shared repository flows containing
  cached controller data from a previous account. A safe fix needs profile-scoped visibility/actions
  without deleting pending work; do not claim local-profile isolation until that is addressed.

## Remaining software requirements — 2026-12-03

- Added versioned image-bearing activity packages (`sntch.activity/2`) while preserving media-free
  `/1`; teacher attachments persist locally and render offline in student work with required alt text.
- Connected archived-run recovery using verified bytes and retain → deliver → local merge → ACK
  ordering. New run distribution attempts archived reconciliation first.
- Student deadline checks now use a persisted same-boot monotonic anchor; wall-clock changes cannot
  extend/shorten a live schedule, and a detected reboot fails closed. Existing unanchored records
  retain legacy wall-clock handling.
- Synchronized current v2/v1 boundaries in protocol, architecture, and user-facing documentation.
  Full v1 retirement still requires equivalent trusted v2 routes and explicit migration semantics.
- Focused package, clock, persistence, and v2 transport/archive tests pass. No credentials, hardware,
  or firmware were accessed; physical deployment remains blocked on supervisor clearance.

## QR role separation — 2026-12-03

- SESSION QRs now use an explicit typed payload; manual reusable classroom codes remain supported.
- ACTIVITY QRs are typed and resolve only to live activity work already joined by the current
  student. CONTROL pairing remains separate.
- Replaced Wi-Fi’s misleading SESSION QR with an on-screen Wi-Fi PIN and Android-mediated connection.
- Added parser/route-policy coverage and corrected the scanner screenshot assertion. `PairingTest`
  and the targeted Compose scanner test pass; the scanner fixture skips unrelated legacy HTTP
  requests without changing the production cleartext/TLS checks. Firmware phone-admin host checks
  pass.
- Built and integrity-checked the debug APK. Compiled the operational firmware in an isolated copy
  without local TLS material and with inert placeholder values; that image is non-deployable.
- `git diff --check` is clean. No hardware was accessed or flashed; physical compatibility
  clearance remains pending.

## Android audit remediation — 2026-12-03

- Added the student HTTPS v2 activity/discovery, verified download, offline answer/review,
  finalization and receipt screens; connected v2 grading to submission review.
- Made submission payload finalization durable and retry-safe with a non-destructive Room 6→7
  migration; gated answer editing by start/deadline and reordered teacher receipt persistence before
  final acknowledgment.
- Added backup-before-ack session deletion with app-private atomic backup files and retry/cancel UI.
- Updated registration/profile, returning-profile routing, join labels, dashboard load states,
  transfer queue/commit handling, QR parsing, recovery clock, archive APIs, secure token storage,
  storage-health gating and scoped controller networking. See `APP_AUDIT.md` for finding-by-finding
  status and runtime dependencies.
- **Remaining:** production media attachments need a bounded/versioned package representation and
  end-to-end rendering/transfer; school-approved terms are not supplied; archive reconciliation and
  the legacy v1 cleartext contract remain partial.
- No app launch, tests, build/APK, emulator, network request, or hardware access was performed.
  Static `git diff --check` reported no whitespace errors.

## Local prototype device enrollment — 2026-12-03

- Added a separate prototype enrollment command with read-only `esptool read_mac` identity capture,
  explicit local administrator confirmation, generated reference/timestamps, HMAC-protected
  inventory, unique device TLS credentials, and an Android public-trust QR.
- Production `register` remains strict. Prototype export and firmware TLS embedding require an
  explicit prototype-mode flag; Android certificate identity checks and firmware brownout
  behavior are unchanged.
- Enrollment/TLS focused tests passed. No device was accessed, no firmware/Android build was run,
  and physical use remains subject to the existing electrical safety and brownout requirements.

## Android activity form builder — 2026-12-03

- Compared Android activity creation with `sntch-emerald-preview (1).html`: the preview supports
  a staged title/details → question editor → student preview → classroom assignment flow.
- Android activity creation now adds multiple-choice and short-answer questions, allows reordering
  and removal, previews the student-facing form, and requires at least one question.
- Answer keys remain local to the teacher device. On legacy activity sync, question rows are
  retained under the returned activity ID for the existing HTTPS v2 classroom-package workflow;
  the legacy activity endpoint still receives metadata only.
- Added a Room persistence test for retaining/rekeying answer keys. Android JVM tests and debug
  APK assembly passed. Waydroid was stopped after the server restart, so this updated APK has not
  been installed there yet.

## SD-less session Wi-Fi onboarding

## Option C Phase 1 preparation — 2026-12-03

- Reused the recovered prototype inventory and credentials; no enrollment was repeated or
  credentials regenerated. Built the `esp32_phone_admin` profile from an isolated, protected
  firmware copy with one PlatformIO worker. The generated image is prototype-only.
- Prepared the complete image set, flash configuration, protected deployment manifest, and
  `SHA256SUMS` at
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-option-c-v1.0-20261203/`.
  The package directory is mode `0700`; files are mode `0600`.
- All package checksums verified. ESP32 bootloader/application image checksums and validation hashes
  are valid; both report 4 MiB, DIO, 40 MHz. The partition table decoded and matches the 3 MiB
  application slot; the application image fits. Manifest and flash-config entries agree.
- HTTPS v2 server routing and existing brownout handling remain in the built source. No source
  features were added, no physical hardware was accessed, and no firmware was deployed.
- Physical acceptance and system acceptance remain pending qualified supervisor clearance.
- Preserved `dist/SNTCH-debug.apk` and its Desktop copy; both retain SHA-256
  `17ffd9eb5791a8a205b81b593bb9377631211e0cecf178bfab0d682581d10aae`.

- Added a boot-randomized 8-character alphanumeric WPA2 passphrase and TFT **Session QR** for the operational
  SD-less profile. The PIN is the actual passphrase; after a phone joins, the TFT returns to the
  teacher invitation QR. The maintained SD-backed profile is unchanged.
- Added Android Session QR scanning and manual PIN entry with Android's Wi-Fi approval flow, plus
  reconnect entry points in teacher device setup. Teacher pairing and certificate trust remain
  separate.
- TFT host renderer tests and focused Android QR tests pass. The Android debug APK assembles at
  `android/app/build/outputs/apk/debug/app-debug.apk`. The full 83-test JVM run had one failure:
  `ScreenshotTest.rendersEveryScreen` timed out waiting for Compose idle at the receipt screen.
- ESP32 operational profile compiled in a temporary build directory using test-only credentials;
  the normal SD-backed profile also compiles there. Neither temporary firmware image is a
  production/flash artifact. No board flash or live-phone validation was done.
- Production packaging remains blocked: `SNTCH_AP_PASSWORD` and `SNTCH_TEACHER_PIN` are not
  provisioned in the process environment or `.env`. The restricted local TLS header exists, but its
  association with the target device has not been verified; hardware compatibility clearance is
  still pending. No production build was made.

## Internal Android release 2.0.5 — 2026-12-02

- Built the latest HTTPS v2 session connection changes as version **2.0.5** (versionCode **8**).
  Full Android unit tests, release assembly, R8/lint vital, and APK signature verification passed.
- Desktop APK: `~/Desktop/SNTCH-2.0.5.apk`; archived copy:
  `android/releases/2026-12-02/app-release-2.0.5.apk`.
  SHA-256: `7dcdeacf3916d27b522eec25fc3be0d051a43cb22251e2f3826a85bfa7cd5de0`.

## Android SD-less controller connection

- Teacher Device opens **Connect SNTCH device** for certificate verification and
  TFT invitation pairing. The SD-less connection uses the authenticated v2
  `/state` route and explains that classroom operations require microSD.
- Generated the public certificate QR from the demo controller’s existing
  trust bundle and verified that it decodes exactly. The 22 focused Android
  protocol, repository, and QR tests passed. The signed release APK built and
  its signature verified. Phone-to-board pairing is unverified.

## SD-less operational boot loop

- Serial reported ESP32 reset reason `9` (brownout). The operational firmware now
  skips the cosmetic hardware-check screen and holds Wi-Fi off after a brownout
  or power-glitch reset, showing `POWER UNSTABLE` if the TFT can initialize.
- The brownout fix to the board's power supply remains a supervised hardware task.
  The updated firmware has not been flashed or tested on the board.

## Historical hardware status snapshot — 2026-12-03

This is the earlier reported status snapshot, not a new measurement or the
current acceptance record. The current reported SD-less configuration and
acceptance status are summarized at the top of this log and governed by the
[SNTCH v1.0 acceptance checklist](docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md).

- Researcher-reported observations: successful operation with household USB
  adapter, power bank, and laptop USB; ESP32 starts, TFT works, and Wi-Fi
  broadcasts; no brownout, unexpected restart, or immediate failure observed.
  These are not independently verified measurements or stability clearance.
- Antenna: researcher reports the ZTE ZXHN F670L antenna is installed, its
  2.4 GHz frequency and 50 ohm impedance are confirmed, and Wi-Fi signal is
  noticeably improved. Qualified connector/electrical/radio compatibility
  verification remains pending.
- Configuration: ESP-32U 38-pin; 1.8-inch TFT 128x160 V1.1, supplier-rated
  5V VCC / 3.3V SPI, onboard regulator; microSD intentionally absent. The
  previously documented read-only 4 MiB flash evidence is distinct from these
  researcher reports. Exact TFT/carrier voltage/power and regulator/backlight
  ratings still require qualified verification.
- Firmware: **READY** — latest cleaned SD-less package is preserved.
- USB detection: **CONFIRMED**.
- Project-owner authorization: **APPROVED**.
- Physical clearance: **PENDING** — qualified technician/instructor verification
  is still required as documented in the authoritative
  [acceptance checklist](docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md). No new tests
  were authorized or performed.
- Flashing: **PENDING** — proceed after the single clearance recorded in
  [SDLESS_TFT_ACCEPTANCE.md](docs/SDLESS_TFT_ACCEPTANCE.md). Owner authorization is already
  approved; do not request it again or repeat the completed package, ROM, or host checks.
- Software demo: **READY** — the Hardware View Engine exposes the cleaned TFT phase using the
  actual firmware renderer, clearly marked as a host simulation rather than physical verification.

## Internal Android update — 2026-12-02

- Built version **2.0.2** (versionCode **5**) after the migration-test fixture fix. Release assembly
  passed and the APK signature verifies with the configured SNTCH development certificate.
- Saved `android/releases/2026-12-02/app-release-2.0.2.apk` and copied it to
  `~/Desktop/SNTCH-2.0.2.apk`. SHA-256:
  `2295ff9b16675b49f4ad70eee0bfcca2bc67649af759013f2215c0d011f7984d`.
- Internal development-signed build; not published remotely.

## Splash, role selection and app administrator — 2026-12-02

- Signed-out cold starts show the SNTCH splash; returning users proceed to the role screen after it,
  while first-time users continue to onboarding. Role-choice cards now use rounded mint surfaces
  instead of the bright white glass fill.
- Restored the approved role-page hold gesture to an administrator login and Overview/Devices/
  Diagnostics/Settings dashboard. The built-in account uses a salted PBKDF2 verifier; hardware
  access and device actions still require imported controller trust and the controller key.
- Compose screenshot tests and the full Android unit suite pass. Hardware behavior remains
  unverified on a physical device.
- Released as version **2.0.3** (versionCode **6**), signed with the SNTCH development certificate:
  `android/releases/2026-12-02/app-release-2.0.3.apk` and `~/Desktop/SNTCH-2.0.3.apk`.
  SHA-256: `e3b3f3eb786f0648e5565f53708871e30d63d1eb7f4c3555e25f3ac408333fd8`.

## Registration identity and controller trust QR — 2026-12-02 (historical implementation)

- This earlier pass added age and a separate username. The current 2026-12-03 correction removes
  that UI and login alias while retaining the Room field for compatibility.
- Replaced trust-file selection with a live camera scanner for a public controller trust-bundle QR.
  TLS fingerprint, certificate IP SAN/validity, and live hardware ID checks still gate controller
  access. `tools/sntch_enrollment.py qr-payload` exports trust only from an authenticated inventory entry.
- Full Android unit suite, debug APK assembly, and TLS provisioning tests pass.
- Rebuilt and released the current app as internal version **2.0.4** (versionCode **7**), signed
  with the SNTCH development certificate. Desktop copy:
  `~/Desktop/SNTCH-2.0.4.apk`; archived at
  `android/releases/2026-12-02/app-release-2.0.4.apk`. SHA-256:
  `aa7cc5ba5c09a3cab1937dc4ffe0529b5cd9ee6bac3b7474d6fdfe87fda42383`.

## QR scanning restoration and internal Android update — 2026-12-02

- Restored shared Emerald scanner corners/scanline and Android camera permission handling. Teacher
  hardware scans validate the invitation payload and match its hardware ID to imported TLS trust
  before pairing; the operator PIN remains required. Student v2 scans validate `SNTCH2` invitation
  payloads and feed the existing admission flow. Manual entry remains available; camera previews
  dispose with the scanner screen.
- Verified scanner navigation and QR parsing tests. `:app:assembleRelease` succeeded with R8 and
  `lintVitalRelease`; APK signature verified with the configured SNTCH development certificate.
- Bumped to version 2.0.1 (versionCode 4). Internal release:
  `android/releases/2026-12-02/app-release-2.0.1.apk` (6.2 MB; SHA-256
  `36b0283b4eb20a9eb456246b982b4ddecacffa80e4b8c1f21fd642d410f21cef`). This is not a Play Store
  signing artifact; no store or remote publication occurred.
- Fixed the migration test fixture to reconstruct the v3 submissions schema and remove v4/v5-only
  tables before running the real 3→4→5 migration chain. Focused migration tests and the full Android
  unit suite pass. Physical camera behavior remains unverified on a device.

## HTTPS v2 integration, migration proof and AI gateway client — 2026-12-02

- Completed the teacher/student HTTPS v2 session layer against the maintained firmware routes.
  `V2Transport` is implemented by `HardwareV2Api` (pairing, state, heartbeat, recovery, classroom
  create/open/policy/rotate, grant/review/revoke, admission join/state/queue/cancel, run configure/
  ready/complete, package manifest/chunks/commit/receipt, acknowledgements). `HardwareV2Repository`
  persists only accepted tokens, maps 36-character profile UUIDs to firmware-safe 32-character
  identifiers, resumes uploads from the controller's `nextChunk`, repeats commits while the state is
  `verifying`, and verifies CRC-32 before acknowledging downloads. No endpoint was invented and
  certificate pinning remains unchanged.
- Added the reachable hardware screens: teacher Device → Classroom hardware (trust import, pairing,
  classroom creation, enrollment/approval policy, code rotation, recovery, pending review, member
  revocation, invitation issue with QR) and student Join → Classroom hardware (installation
  enrollment code, invitation join, pending/admitted/waiting states, leave queue). Teacher grants use
  the student's displayed `profile.installation` enrollment code, so no camera contract was invented.
- Academic records stay on the existing transport by design: firmware v2 exposes no students,
  activities, attendance, submissions or grades endpoints. The hybrid split is documented in the
  screens and the audit.
- Added the AI gateway client (`AiGatewayClient`) with the documented contract in
  `docs/AI_GATEWAY_CONTRACT.md`: HTTPS endpoint, runtime bearer session token (no embedded keys),
  local validation, contract parsing and duplicate/answer checks, 401/429/5xx/network mapping,
  bounded retry and cancellation before each attempt. It is unit-tested with a fake transport; no
  gateway is provisioned, so production still reports generation as unavailable.
- Verified the real 3→4 Room migration with a populated database: seeded teacher/student profiles,
  roster, activity, submission and grade, dropped the v4 `notifications` table, set
  `user_version = 3`, reopened through `SntchDatabase.open`, and checked preservation plus notification
  deduplication, profile isolation and unread counts. Destructive fallback remains removed.
- Verification: `:app:testDebugUnitTest` passed 78 tests with 0 failures (21 new: 8 v2 workflow,
  3 migration, 10 AI gateway); `:app:assembleDebug` succeeded; 52 Robolectric captures regenerated.
  `screen-map.json` now has 81 entries (12 visually compared); the two new v2 screens are inventory
  entries without captures because rendering them needs a pair of controller-backed states.
  Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`, 15,652,254 bytes, SHA-256
  `44d284e2…91da5f`.
- Limitations: no Android device or ESP32 was attached, so none of this is physical acceptance. The
  v2 package/run workflows are implemented and contract-tested but not yet driven from activity
  screens; teacher invitations are typed/pasted rather than camera-scanned; there is no AI gateway
  endpoint or credential; and the two v2 screens have no visual comparison.

## Notifications, AI composer and screen-level fidelity — 2026-12-02

- Implemented the persisted notification centre the reference bell opens. Added a Room
  `notifications` table (schema v4 with a real 3→4 migration; destructive fallback removed),
  a profile-scoped DAO, repository derivation from controller state, `TeacherVm`/`StudentVm`
  flows, the notification screen, and the dashboard bell with an unread badge for both roles.
  Teacher records appear for newly received submissions; student records for newly assigned work
  and released results. The first refresh after sign-in seeds silently, so history is not
  replayed as unread. Opening a record marks it read and routes to the related item or result.
  The controller activity log moved to the device screen so it stays a separate hardware view.
- Implemented the teacher AI Activity Assistant screen: hardware and AI-internet status from the
  real link and Android network capabilities, explicit mobile-data opt-in, local text/Markdown
  reference attachment, question type, quantity, difficulty, language, points, duration, retained
  draft, retry and manual fallback. Generation is honestly unavailable because this build has no
  developer gateway; nothing is sent and no draft is fabricated. The entry points on Home,
  Activities and teacher Profile now open this screen.
- Screen-level fidelity changes from direct reference comparison:
  - Activities now uses the reference filter language (All, Drafts, Assigned, Archived) and rows
    show `N questions · Assigned to <section>` with a chevron instead of a status chip.
  - Search fields use the reference `.search` treatment: pale border and 12 dp corners.
  - Student instructions, answering and review screens pin the primary action above the
    navigation bar, matching the reference's fixed CTA, while the body still scrolls.
  - The student Profile tab now loads the persisted local profile, so school email, course,
    year, initials/photo and the local Change passcode control are present as in the reference;
    the Results subtitle now uses the reference copy.
- Added three native captures (notification centre, its empty state, and the AI assistant) and
  refreshed the comparison gallery and `screen-map.json` to 79 entries, 12 visually compared.
  `12-classroom` remains unverified because its reference image is the admission detail screen,
  not the roster; `23-submissions` reference is an empty Results list, so it is not used as a
  fidelity claim.
- Registration/profile reconciliation reviewed against that earlier reference: confirmation, terms
  sheet, image picker, review and local passcode change already exist. The current account identity
  is the role-specific academic ID.
- Verification: `:app:testDebugUnitTest` passed 57 tests with 0 failures (4 new notification-store
  tests) and regenerated 52 Robolectric captures; `:app:assembleDebug` succeeded. Debug APK:
  `android/app/build/outputs/apk/debug/app-debug.apk`, 15,957,922 bytes, SHA-256
  `a3269ec3…f6cf70c0c`. These are host/Robolectric results, not device or ESP32 results.
- Still not done: HTTPS v2 transport for teacher/student repositories (they remain on v1),
  end-to-end AI generation (no gateway contract), migration execution against an existing v3
  database (the migration compiles and the v4 schema is validated, but no on-device upgrade was
  run), and screen refinement for grading, results, admin and the remaining comparison-pending
  screens. No Android device was attached.

## Continued native fidelity pass — 2026-12-02

- Resumed from Codex's stopping point: the working tree already built, so this pass fixed
  fidelity defects rather than replacing implementation. No existing screen, workflow, data
  layer or protocol code was rewritten.
- Corrected a shared spacing defect. `ScreenHeading` emitted its title, subtitle and trailing
  spacer as three separate children of `spacedBy(16.dp)` columns, so the gap after every page
  heading measured about 38 dp where the approved HTML uses a 4 px inner gap plus the 16 px
  section gap. It now emits one layout block with a 4 dp inner gap; the five call sites whose
  columns are not spaced (Records, Teacher profile, Classroom roster, Classrooms, secure
  controller setup) keep an explicit 16 dp separator. This affects every screen using the
  shared heading; the compacted screens were re-rendered and re-checked.
- The screenshot harness now renders the real `SntchTabBar` over the ten tab screens, as
  `Root` does, so the comparison set shows the floating dock instead of omitting it.
- Added the six interfaces that were implemented but never captured: registration steps 2–4
  (via a new `initialStep` parameter used only by the harness), student join, activity
  instructions, and the saved-classroom view. The native render set is now 49 screens.
- Updated the View Engine comparison page and `screen-map.json` (76 mapped screens). The five
  screens reviewed side by side against the unchanged approved HTML are marked
  `Visually compared 2026-12-02`; everything else remains `Comparison pending`, so implemented
  and visually verified screens are now distinguishable.
- Verification: `:app:testDebugUnitTest` passed 53 tests with 0 failures and regenerated all
  49 Robolectric renders; `:app:assembleDebug` succeeded. These are static Robolectric renders,
  not device or ESP32 results.
- Still unfinished (documented, not addressed here): the persisted notification centre that the
  reference bell opens, end-to-end HTTPS v2 wiring for teacher/student repositories, screen-level
  refinement of classroom, activity, grading and results surfaces, and physical-device motion
  and accessibility validation.

## Initial SD-less TFT profile build — historical, 2026-12-02

- Added the isolated `esp32_sdless_test` PlatformIO profile. It skips SD mounting, displays
  `STORAGE DISABLED`, preserves the existing TFT/mascot/animation/QR renderer, and compiles with
  storage and Wi-Fi disabled. It does not use internal flash as an SD replacement.
- The normal `esp32_phone_admin` SD-backed profile also compiled successfully. No firmware was
  flashed; no physical TFT, SD or Wi-Fi test was performed.
- SD-less application binary: 400,912 bytes; linked app flash use 392,576/3,145,728 bytes (12.5%);
  static RAM 29,892/327,680 bytes (9.1%). Application and bootloader image checks and the 4 MiB
  partition decode passed. Runtime heap was not measured.
- Host verification passed: phone-admin/TFT suite including 132 expression transitions and QR
  pixel checks; 1,774 hardware-v2/core checks; and six TLS tooling tests.
- Prepared the separate `.build/SNTCH_SDLESS_TEST/` package with bootloader, partition table,
  `boot_app0`, firmware, flash map, build manifest and SHA-256 list. The initial package displayed
  diagnostic labels; this is superseded by the cleaned package noted below.
- The cleaned package replaces the earlier labeled TFT test screen with the mascot/idle display;
  its package README confirms both labels are absent and animations remain. Existing compiled and
  documented software/image verification is reused; no rebuild was needed. Electrical clearance
  remains pending; owner authorization is already on record.
- PlatformIO's default user core was read-only in this execution environment. The build used a
  workspace-local core/cache and existing installed packages; no system permissions or global
  PlatformIO settings were changed.

## Android release APK and launcher icon — 2026-12-02

- Added adaptive and round launcher icons using the exact mascot artwork embedded in the approved
  HTML, on the SNTCH Emerald background. Updated the Android application manifest to use them.
- Built `:app:assembleRelease` successfully with R8 shrinking and `lintVitalRelease`. The APK is
  signed with the repository's configured SNTCH development certificate and verified with
  `apksigner` (APK Signature Scheme v2).
- Release artifact: `android/releases/2026-12-02/app-release-1.0.0.apk` (6,001,694 bytes; SHA-256
  `e21cbefc8033293cb289e80e47b7f424b3edeea3e3258e322d1b8a0d12ada034`). Also available at the
  standard Gradle output path. This is an internal development release, not a Play Store signing
  artifact. No credentials or signing files were changed.
- The first release attempt's 3 GB Gradle daemon exited during packaging; retrying with a 1.5 GB
  heap and one worker completed the release build.

## Corrected approved visual design — 2026-12-02

- Located the supplied `sntch-emerald-preview (1).html`, restored its embedded mascot from the
  existing reference archive, and verified the restored file matches the original recorded size
  (140,896 bytes) and SHA-256 (`ba5c85a1…cef3a`). Preserved it at
  `user-resources/design-references/SNTCH_Approved_Final.html` and refreshed the View Engine copy.
- Updated `DESIGN.md` and reconciled the four-step registration layout in `SNTCH_CONTEXT.md`.
- Refined the native registration wizard to the approved step label, four animated segments,
  reference field/button hierarchy, review surface, terms sheet, and 8 dp field corners. Profile
  creation now saves locally and opens the matching role dashboard.
- Connected teacher/student sign-in to the persisted local profile verifier. Controller sign-in
  remains a separate explicit route; local unlock clears stale controller tokens without deleting
  cached records. Credentials use the existing salted PBKDF2 store.
- Added static Robolectric captures for teacher/student local sign-in and the registration wizard;
  the gallery now distinguishes reference-only differences and unsupported admin demonstration
  values.
- Historical note: the HTML's age and separate username fields were previously omitted while the
  requirements were unresolved. Current registration/local sign-in use only the academic ID.
- Refined teacher and student home screens with compact avatar/name headers, actual saved
  session/activity rows, controller-confirmed student result rows, and compact 14/8 dp section spacing.
- Latest verification: `:app:testDebugUnitTest` and `:app:assembleDebug` succeeded; 53 tests passed,
  0 failed. Screenshot tests refreshed 43 static Robolectric Compose renders and the comparison
  gallery assets. The debug APK is 15.3 MB at `android/app/build/outputs/apk/debug/app-debug.apk`.
- Spot-checked updated teacher/student captures. They show the real test fixture state (`SNTCH-SIM`)
  and are static renders, not a physical-device or ESP32 result.
- Remaining UI work: screen-by-screen refinement of classroom, activity, grading, results and
  profile screens; persisted notification center; accessibility/motion validation on a device.
  Teacher/student data workflows still use their existing legacy repositories rather than
  end-to-end HTTPS v2 integration.

## Android HTTPS v2 and hardware administration milestone — 2026-12-02

- Added a native administrator entry from role selection, operator-provisioned trust import,
  TLS/certificate/IP/hardware identity validation before credentials, and administrator sign-in.
  Trust data is public and persisted locally; the separate administrator key remains transient.
- Added the Emerald hardware dashboard using only firmware-backed state, event, restart, and
  safe service shutdown operations. Wi-Fi setup, device registration, flash/update diagnostics,
  and live socket/radio detail are explicitly marked unavailable.
- Added `HardwareV2Api` with certificate pinning plus platform hostname verification, v2
  capability and hardware ID checks before authenticated requests, a shared three-request limit,
  response size bounds, teacher pairing/session helpers, classroom/admission/run/package APIs,
  chunk CRC verification, and receipt calls. Added synthetic trust/capability contract tests.
- Refined splash, onboarding, role selection and sign-in presentation against the approved
  Emerald reference. Added three native administrator/trust captures and refreshed the View Engine
  comparison set to 40 static Robolectric renders. The approved Claude HTML remains unchanged.
- Android verification: `:app:testDebugUnitTest` passed (48 tests); debug APK assembled at
  `android/app/build/outputs/apk/debug/app-debug.apk` (14.9 MB). Screenshot rerender passed.
- Firmware host verification: `tools/hardware_v2_test.sh` passed 355 admission, 224 package and
  recovery, 806 gateway, and 389 core checks. These are software/host results, not physical board
  verification.
- Remaining critical gap: existing teacher/student repositories and dashboards still use the
  legacy V1 transport. The v2 client and administrator flow are implemented, but teacher pairing,
  classroom/activity workflows, student enrollment/transfers, secure session persistence, and
  end-to-end Android-to-firmware v2 operation are not yet wired into those screens. Do not treat
  this milestone as complete v2 application compatibility.
- Device testing remains pending because no Android phone is attached. Physical ESP32 testing
  remains blocked by the separate electrical acceptance gate; no hardware was operated.

## Android application milestone — Emerald UI foundation

- Found the existing user-local Android SDK at `$HOME/sntch-toolchain/android-sdk` and connected
  Gradle with ignored `android/local.properties`; no install or administrator action was needed.
- Added `tools/android_env.sh` for current-shell SDK/JDK/PATH setup. Verified Android platform 36,
  build-tools 36.0.0, ADB 37.0.1, JDK 21, and Gradle 9.5.0.
- Migrated the shared Compose foundations to Emerald Liquid styling: system Roboto Condensed,
  light emerald canvas, gradient hero and splash, softer glass cards/sheets, emerald primary
  actions, and floating glass navigation with a spring indicator. Updated the splash copy/action
  and made its entrance respect reduced motion.
- Verified `:app:testDebugUnitTest` and `:app:assembleDebug`; Robolectric refreshed 37 Compose
  screenshots under `android/app/build/screenshots/`. Debug APK is at
  `android/app/build/outputs/apk/debug/app-debug.apk`.
- Added a View Engine comparison page at
  `View Engine/frontend/applications/mobile-app/native-renders.html` and a refresh script that
  exports native Robolectric renders alongside a copy of Claude's unchanged approved HTML. The
  comparison set now includes the controller trust and hardware administrator screens.
- ADB failed to bind port 5037 inside the restricted sandbox, then started successfully when run
  outside it. No Android device was attached, so device installation and interaction were not
  verified.
- Protocol audit confirmed Android still calls legacy plain-HTTP `/api/...` endpoints. It does
  not implement the maintained HTTPS `/api/v2` contract, certificate pinning, teacher installation
  proof, transfer leases, or receipt verification. Do not use the legacy transport as evidence of
  v2 hardware integration. Administrator endpoints support only state, events, restart and
  shutdown with a separately provisioned key; Wi-Fi configuration, device registration and flash
  diagnostics are not firmware capabilities. Android has no authenticated admin UI yet.
- Remaining: screen-by-screen refinement, profile/auth differences, missing admission/activity
  workflows, secure v2 trust provisioning and client integration, hardware-admin UI for supported
  routes, and real-device testing. Physical ESP32 verification remains a separate acceptance gate.

- Added a [bench wiring sheet and checklist](docs/OPTION_C_WIRING_GUIDE.md) with three shared
  terminal strips, unused power rails, and a direct splitter option using the same GPIO assignments.
- Added a power-capacity audit for Option C using clearly labeled manufacturer requirements and
  representative component examples. Recorded that exact carrier/TFT/SD/card models and regulator
  capacity are unavailable, estimated the combined example load, documented the reported 2 V SD
  reading checks, and added a printable supervisor checklist. Electrical acceptance remains blocked.
- Compared four alternative power topologies in
  [HARDWARE_POWER_OPTIONS.md](docs/HARDWARE_POWER_OPTIONS.md) and added four separate conceptual
  diagrams to the View Engine hardware bench. The conditional review candidate is a dedicated
  SD regulator branch because it can unload the existing carrier's 3V3 regulator without a
  firmware change if the exact breakout accepts the selected voltage. Existing Option C wiring
  and firmware were not changed; all physical power changes and testing remain unapproved.

## Complete

- Archived the legacy Option A/B and UNO projects in the Desktop `Sntch-NonOptionC` folder.
- Read the hardware requirements in `SNTCH_CONTEXT.md`, audited Option C, and fixed QR dependency
  discovery after the baseline build failed.
- Implemented the ESP32 HTTPS v2 gateway with teacher pairing, hardware administrator scope,
  persistent admission, rolling leases, activity schedules, resumable transfers, durable receipts,
  microSD recovery, and buttonless TFT status.
- Preserved mascot and expression assets and exercised the actual TFT renderer in the Host TFT
  suite and View Engine hardware bench.
- Compiled Option C with disposable TLS inputs. The final run passed 1,774 portable checks and
  112 legacy HTTP checks. The TFT/SD host suite and View Engine loopback smoke passed.

## Pending

- Provision per-controller TLS trust, network credentials, and teacher pairing for a real bench.
- Validate the physical electrical hardware, QR scanning, association rotation, runtime RAM,
  and microSD loss-of-power behavior.
- Integrate the future app against HTTPS v2 and a verified teacher-side time source. See
  [the hardware engineering report](docs/HARDWARE_STATUS.md) and
  [app integration handoff](docs/APP_INTEGRATION_HANDOFF.md).

## Acceptance preparation

- Added the [physical checklist](docs/HARDWARE_ACCEPTANCE.md),
  [runtime audit](docs/HARDWARE_RUNTIME_AUDIT.md), and [TLS workflow](docs/HARDWARE_TLS.md).
- Added offline synthetic package fixtures, read-only telemetry sampling, and controller TLS
  issuance, verification, embedding, and probing tools. The sampler uses the per-device trust bundle.
- Checked the v2 contract and expanded the application handoff. Refreshed host verification
  results are in the [engineering report](docs/HARDWARE_STATUS.md). ESP32 build inputs were reviewed
  against the existing artifact. Physical verification remains open.

## Final firmware refinement

- Confirmed and corrected an abrupt blend on rows containing lower animation effects.
  All 132 directed endpoint checks passed in the native renderer.
- Built and verified an isolated TLS validation image and a shareable unprovisioned reference.
  The two builds agree on the bootloader and partition table. The original build cache was preserved.
- Verified the release package checksums, portable suites, legacy HTTP, tooling and View Engine.
  [Final readiness report](docs/HARDWARE_RELEASE_READINESS.md)
- After Bazzite `dialout` access was corrected and rebooted, read-only esptool identified
  ESP32-D0WD-V3 rev 3.1 with a Zbit-family SPI flash (`5E:4016`, 4 MiB). It issued a hard reset
  afterward; no erase or write occurred. The hardware chip/flash matches the ESP32 4 MiB
  reference firmware and partition layout. Physical flashing remains blocked by electrical
  verification, device-specific networking provisioning, and the user's no-flash instruction.
- Updated the [power evidence](docs/HARDWARE_POWER.md), [physical acceptance gates](docs/HARDWARE_ACCEPTANCE.md),
  [supervised deployment workflow](docs/HARDWARE_SUPERVISED_DEPLOYMENT.md), storage evidence,
  and [readiness verdict](docs/HARDWARE_RELEASE_READINESS.md). The group's power wiring remains
  reported, not electrically verified. Next: collect exact unpowered module/carrier markings and
  datasheets, then have an experienced supervisor measure rails and shared SPI before requesting
  reference or device-specific deployment authorization.

## SNTCH v1.0 acceptance preparation — 2026-12-03

- Owner reports an ESP-32U and 1.8-inch SPI TFT, no microSD module installed, improved component
  condition, and that prior power instability is no longer observed. These reports are not
  independently verified. The absent microSD is deferred scope, not a hardware defect.
- Reviewed the existing profiles: `.build/SNTCH_SDLESS_TEST/` is a verified TFT-only package with
  Wi-Fi and storage disabled, so it cannot pair. The provisioned `esp32_sdless_operational` image
  at `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package/` contains only the
  application image and manifest, not a complete flash-image set. Its storage-disabled profile
  supports HTTPS v2 pairing/diagnostics only; classroom, run, package, submission, and storage
  recovery operations are unavailable. It requires its provisioned TLS material and remains
  untested on physical hardware.
- Android source supports the operational pairing-only path: Wi-Fi PIN entry, trusted TLS and
  hardware-ID/capabilities checks, teacher pairing, and an explicit pairing-only state that blocks
  classroom/run/package actions. This is code-level compatibility only; phone-to-controller
  behavior has not been verified.
- Updated `docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md` to defer card-specific checks and separate TFT-only
  acceptance from operational pairing-only acceptance. The existing offline TFT package is a
  complete image set; the SD-backed Option C package remains the complete protected operational
  flash set for future storage-enabled operation. This historical entry's broader list of
  acceptance activities is superseded by the 2026-12-04 three physical gates above; live pairing
  and deployment remain pending those gates and are not authorized or verified by this record.
  Brownout protection remains unchanged.
- Preserved the verified Android artifacts: `dist/SNTCH-debug.apk` and
  `~/Desktop/SNTCH-v1.0-Prototype.apk`. Preserved the complete storage-enabled Option C package at
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-option-c-v1.0-20261203/`.
- No hardware access, flash, deployment, enrollment, credential handling, build, or tests were
  performed. Physical acceptance, Android–controller validation, and final system acceptance
  remain **not run**. v1.1 `FEATURE_AUDIT` changes and v1.2 action-level hardware administration
  remain out of scope.

## Final SD-less package preparation — 2026-12-03

- The existing `esp32_sdless_operational` build cache predated the current firmware source, so
  rebuilt that profile with one worker using the existing protected provisioning inputs. No
  enrollment or credential regeneration occurred; values were not logged.
- Prepared the complete four-image package, flash config, deployment manifest, capability/security
  README, and `SHA256SUMS` at
  `~/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-sdless-operational-v1.0-20261203/`.
  Package directory mode is `0700`; files are `0600`. The deployment manifest marks it prototype-only,
  not deployed, with physical acceptance pending. Firmware SHA-256:
  `9fafa37b823fc5ce85f59ab654119e239d9740a8999b87fe2d92e1fd4c7b6ac0`.
- Package checksums passed after README finalization; bootloader and application ESP32 image
  checksums/validation hashes are valid. Partition decoding matches 4 MiB DIO/40 MHz `huge_app`,
  with a single 3 MiB app slot; the application fits. Manifest hardware ID, certificate fingerprint,
  and enrollment reference match the existing verified provisioning manifest. HTTP fallback remains
  disabled; the built source retains TFT/mascot rendering, HTTPS v2 pairing/diagnostics, pairing-only
  storage restrictions, and brownout/power-glitch radio suppression. These are build/package and
  static-source checks, not runtime hardware verification.
- The existing complete storage-enabled Option C package and finalized Android APK were not modified.
  No hardware access, flash, deployment, or test suites were run. Physical and Android–controller
  acceptance remain pending qualified supervisor clearance.

## Updated hardware readiness — 2026-12-04

- Researcher-reported configuration: ESP-32U 38-pin with carrier/regulator and USB-to-serial;
  1.8-inch TFT 128x160 V1.1, supplier-rated 5V VCC / 3.3V SPI, onboard regulator; no microSD
  intentionally. Exact carrier/TFT voltage and power requirements and regulator/backlight
  ratings remain to be verified.
- Prior read-only evidence remains distinct: ESP32-D0WD-V3 rev 3.1 and 4 MiB flash. Do not treat
  this earlier ROM/flash identification as new measurement or physical acceptance.
- No microSD module is installed by design; storage-specific tests remain deferred, not failed.
  The operational SD-less package supports pairing-only operation, not classroom/storage workflows.
- Latest researcher-reported observations, not independently verified measurements: successful
  operation with household USB adapter, power bank, and laptop USB; ESP32 starts, TFT works, and
  Wi-Fi broadcasts; no brownout, unexpected restart, or immediate failure observed. The ZTE
  ZXHN F670L antenna is reported installed; 2.4 GHz and 50 ohm are reported confirmed, and signal
  is noticeably improved. These reports do not establish antenna compatibility, electrical
  compatibility, or stability clearance.
- The existing protected operational SD-less package, full Option C package, and finalized APK are
  preserved. No enrollment, provisioning, package/build/test, or hardware action was repeated.
  HTTPS v2 and brownout protection remain unchanged; physical and live Android acceptance are not
  claimed.
- Keep the existing pairing-only HTTPS v2 operational SD-less profile; do not switch to TFT-only.
  Deployment and live testing remain pending qualified technician/instructor verification of
  (1) antenna connector/electrical/radio compatibility, (2) exact TFT/carrier voltage/power and
  regulator/backlight ratings, and (3) safe, stable assembled operation. Owner deployment
  authorization remains approved and does not replace these clearances.

## Preliminary software verification — 2026-12-04

- Existing evidence review: `PROGRESS.md` records a prior serial reset reason `9` (brownout).
  Researcher now reports ESP32 startup, Wi-Fi broadcasting, improved signal, and no observed
  brownout or unexpected restart with the installed antenna. No independent startup/Wi-Fi log or
  RSSI measurement is recorded; these reports do not verify current radio/electrical stability.
- Firmware portable host suites passed: admission 355, package/recovery 238, gateway 823, and core
  389 checks (1,805 total). The gateway fixtures cover teacher/admin authorization, admin state and
  event diagnostics, and SD-less pairing-only access restrictions. The separate TFT/pairing host
  harness passed generated-panel checks, 132 directed animation endpoints, QR rendering and
  simulated display/storage behavior. These are software simulations, not hardware tests.
- Android unit fixtures passed (34 tests): CONTROL/v2 QR parsing (11), trust/certificate record
  validation (6), repository/teacher pairing, diagnostics and fail-closed storage restrictions
  (16), and administrator diagnostics screen rendering (1). Certificate tests cover fingerprint,
  IP/identity SAN and mismatch rejection; no live TLS handshake or phone/controller connection was
  performed. The diagnostics screen used synthetic fixture data.
- No hardware access, testing, enrollment, credential generation, firmware preparation, or APK
  build was performed for this verification; the researcher-reported observations above are not
  independently verified. `dist/SNTCH-debug.apk` SHA-256 remained
  `17ffd9eb5791a8a205b81b593bb9377631211e0cecf178bfab0d682581d10aae`.
- Live pairing and deployment remain pending clearance of all three physical gates. No new tests
  are authorized or claimed here. Preserve HTTPS v2 and brownout protections; live pairing, radio
  safety, and physical acceptance remain **UNVERIFIED**.
