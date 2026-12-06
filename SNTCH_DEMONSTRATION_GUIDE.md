# SNTCH Research Defense Demonstration Guide

**Current software candidate:** Android `v2.0.7` debug APK and operational firmware `v0.3.2-relay` compiled and packaged for software verification. Neither artifact has been physically deployed or accepted.

**Purpose:** explain and demonstrate the system accurately in a research defense.
**Evidence rule:** implemented source behavior, previously recorded software checks, researcher-reported observations, and qualified physical validation are different evidence categories. Do not present one as another.

> **Read before the demo:** Physical acceptance and independent qualified sign-off remain pending. Existing records describe firmware deployments and short serial captures, but also repeated ESP32 core-dump warnings; clean boot, sustained stability, TFT/QR usability, and phone/controller acceptance are not established. Firmware-only bench flashing during local development is permitted with a responsible adult or qualified hardware supervisor physically present; it does not count as acceptance or authorize a live demonstration. Do not claim validated hardware operation until the applicable physical checks have passed and are documented. If those checks are pending, use this guide as a source-based walkthrough and state that the live hardware demonstration is deferred.

## 1. What SNTCH is

SNTCH is a local classroom system with three cooperating parts:

1. **ESP32 controller:** provides a local Wi-Fi access point, a TLS-protected HTTPS v2 API, classroom admission and coordination, a small volatile metadata store, and a bounded in-memory transfer relay.
2. **Teacher Android app:** keeps teacher profiles, rosters, authored materials, answer keys, received work, and academic records in phone-local storage. It authenticates to a provisioned controller for supported classroom operations.
3. **Student Android app:** joins a classroom through the app, downloads verified activity packages, saves answers locally while offline, and later relays finalized submissions through the teacher phone/controller path.

The intended academic-data model is **phone-local storage with temporary controller relay**, not a controller database or microSD archive. “Offline” means answering already-downloaded work without a network; transfer, approval, and confirmation still need the relevant devices and links to be available.

### Architecture at a glance

```mermaid
flowchart LR
  T[Teacher Android<br/>Room: activities, keys, roster, results]
  C[ESP32 controller<br/>HTTPS v2 + volatile metadata]
  R[Bounded RAM relay<br/>ordered chunks + CRC]
  S[Student Android<br/>Room: package, answers, receipt]
  T <-->|TLS-protected HTTPS v2<br/>teacher auth| C
  S <-->|TLS-protected HTTPS v2<br/>admission + transfer| C
  T -. serves requested activity bytes .-> R
  R -. relays bounded chunks .-> S
  S -. finalized submission chunks .-> R
  R -. teacher retrieves and acknowledges .-> T
  S -. durable local academic copy .-> S
  T -. durable local academic copy .-> T
```

The controller is not an internet router and does not provide internet access. Phones join its local AP for controller traffic. Android requests user-approved network connection; the app does not silently switch Wi-Fi networks. The app-wide connection indicator verifies the pinned HTTPS v2 controller identity and applicable saved role session; it does not use internet validation or the legacy cleartext health endpoint. **Retry** rechecks TLS first and requests Android Wi-Fi reconnection only when the local route is unavailable. If the in-memory PIN is unavailable, the UI asks the user to re-enter it.

## 2. Evidence and feature status

Use these labels in slides and spoken answers:

| Label | Meaning in this guide |
| --- | --- |
| **Implemented in source** | The behavior, route, or control is present in the inspected firmware/app source. This alone does not prove it works on the physical unit. |
| **Software-tested (recorded)** | A prior project record reports software checks for this area. These checks are cited, not repeated for this documentation task. |
| **Researcher-reported observation** | A person reported an observation; it is not independent measurement or qualified clearance. |
| **Partial / constrained** | Some app or protocol path exists, but a dependency, limitation, or missing end-to-end capability remains. |
| **Unsupported / unavailable** | The current source explicitly blocks it, reports it unavailable, or contains no operational path. |
| **Physical validation pending** | Required physical acceptance checks have not been completed or documented; supervised bench flashing alone does not satisfy them. |

### Current status summary

| Area | Classification | Defensible statement |
| --- | --- | --- |
| HTTPS v2 API, teacher auth, admission, package and submission relay logic | Implemented in source; prior firmware host suites are recorded as passed | “The protocol and core behavior have software evidence; that is not a live phone/controller acceptance result.” |
| Android local profile, classroom, activity, offline answer and receipt flows | Implemented in source; prior Android suite is recorded as passed | “The app behavior has recorded software tests; a physical phone flow remains pending.” |
| Previously recorded firmware `v0.3.1-relay` and Android `v2.0.6` artifacts | Earlier artifacts recorded in `PROGRESS.md`; physical running versions are not verified | “Those are earlier candidate artifacts, not proof of the current connected board/phone version.” |
| Android `v2.0.7` and firmware `v0.3.2-relay` | Both software artifacts are built and checksummed; firmware package is protected and Android APK copies are in `dist/` and the Desktop | “These matching protocol-v2 candidates are available for software review; no phone installation, firmware flash, or live controller handshake was performed.” |
| Firmware `v0.3.5-relay` and Android `v2.0.11` | Firmware was written and all four image hashes verified; only repeated HTTPS-ready lines were captured afterward. Android remains staged and uninstalled. | “The firmware write completed, but startup/physical acceptance is partial or pending; clean boot, core-dump status, SoftAP, ID/TLS match, TFT, and phone workflow are not established.” |
| ESP32 startup/AP/HTTPS | Short serial capture was reported after deployment; core-dump warnings were also recorded | “Startup reached AP and HTTPS-ready messages in that capture; clean boot and stable operation were not confirmed.” |
| TFT appearance, live QR scan, Wi-Fi join, TLS handshake from phone, relay under classroom load, brownout behavior | Physical validation pending | Do not call these physically validated or demonstrate until the checks are completed and documented. |
| Dec. 4 component/inspection notes | Researcher-reported only | Notes report carrier-regulator marking `1117C`, TFT U1 marking `662K`, antenna compatibility, loaded-voltage/backlight checks, and a five-point inspection marked PASS. These were not independently verified here and do not constitute qualified sign-off. |
| Firmware update, hardware signal/socket diagnostics, BLE enrollment, AI generation in this build | Unavailable or unsupported | State plainly; do not imply a control exists because a general product plan mentions it. |

The repository’s current notes say qualified physical acceptance remains pending. This source iteration passed 151 Android unit tests, 2,325 hardware-v2 host checks, and the TFT/panel host preview suite; a further five-screen screenshot rerun also passed. These are software-only checks and do not establish physical reliability. Firmware-only bench flashing is permitted with responsible adult or qualified in-person supervision, subject to the preservation rules below; it does not establish acceptance.

## 3. Hardware, network, and storage boundaries

### Hardware/runtime facts visible in source

- Active firmware environment: relay-operational HTTPS v2 profile. A separate SD-less TFT preview profile is **not** the operational classroom build and has networking disabled.
- The operational profile does not mount microSD. `VolatileStorage` provides **48 KiB** of bounded in-RAM metadata (up to 48 entries); the transfer relay provides a **10 KiB** in-flight/retry window (four 2 KiB slots plus one retry copy).
- A stream can be as large as **512 KiB** and is moved in ordered chunks with back-pressure and CRC checks; this does **not** mean 512 KiB is held in relay RAM all at once.
- SoftAP defaults in source are SSID `SNTCH-EXAM`, channel 1, visible network, six associated-client maximum, AP-only mode, and Wi-Fi sleep disabled. The operational profile creates an eight-character random session PIN for WPA2; use only the actual credential displayed on an authorized unit, never a value in a slide.
- API service is HTTPS v2 and depends on locally provisioned TLS material. Source has no HTTP fallback. Private TLS material and credentials are intentionally not included in this guide.
- Hardware API pairing requires a trusted controller identity, current invitation, and teacher PIN. The source invitation expires after two minutes; a successful teacher token lasts 15 minutes and is refreshed by authorized use.
- Brownout or power-glitch reset takes a protective path: source holds Wi-Fi off for that boot and displays `POWER UNSTABLE` / `WI-FI PAUSED`. This is code behavior, not proof that a physical brownout test passed.

### Capacity details (do not conflate these)

| Resource | Source limit | Explanation |
| --- | ---: | --- |
| SoftAP associations | 6 | Wi-Fi station limit, not the same thing as application transfer slots. |
| Classroom members | 15 | Logical admission/member cap. |
| Student transfer leases | 5 active + 10 waiting | Logical request slots. A lease is not an extra Wi-Fi association. |
| Relay RAM | 10 KiB | Four in-flight 2 KiB chunks plus one copy for retry. |
| Stream size | 512 KiB maximum | Bounded, chunked stream limit—not RAM capacity. |
| Volatile metadata | 48 KiB | Runtime-only metadata pool; it starts empty after reset. |

The operational firmware’s volatile store deliberately does not restore its old contents after a reboot. Pairing identity/trust material is separate, but prior classroom/run/admission/recovery/package state and in-flight relay data do not persist in this profile. The phone databases are the durable academic records. Recovery-related code and screens exist, but must not be described as recovering classroom data across a reset in this volatile profile.

## 4. QR codes have different jobs

Do not use “the QR code” as if there were only one:

| QR type | Issued/shown by | Purpose | Not for |
| --- | --- | --- | --- |
| **CONTROL / pairing invitation** | Controller TFT | Identifies the trusted controller and carries a short-lived pairing invitation for the teacher flow. | Student classroom admission or establishing TLS trust by itself. |
| **Trust-bundle QR** | Separate authorized provisioning handoff | Carries public controller identity/certificate data for administrator trust setup. | Pairing invitation, classroom admission, or any private key. |
| **SESSION QR / grant** | Teacher app/controller flow | Student joins the intended classroom. In HTTPS v2 the grant is installation-scoped and short-lived. | Controller TLS trust or teacher pairing. |
| **ACTIVITY QR** | Controller TFT for a verified active HTTPS v2 run; legacy activity/session screen | V2 is a public locator for a scheduled activity. The signed-in student must verify the exact classroom/run/activity over authenticated HTTPS before the app opens its acceptance flow. Legacy activity QR resolves already-joined work. | Classroom admission, teacher pairing, trust setup, or authorization by QR alone. |

The student’s hardware v2 invitation screen distinguishes classroom ID/locator from the actual invitation grant. A classroom locator code is not an access credential. Student **Scan SESSION QR** is for admission and rejects CONTROL and ACTIVITY QR types; the separate v2 ACTIVITY scanner accepts only the typed v2 locator. Legacy activity flows remain separate.

## 5. End-to-end flows

### 5.1 Teacher setup and pairing

```mermaid
sequenceDiagram
  participant A as Authorized provisioning
  participant P as Teacher phone
  participant E as ESP32 controller
  A->>P: Public trust bundle (separate QR/handoff)
  P->>E: Join local SNTCH Wi-Fi (Android-approved)
  P->>E: Verify TLS identity/fingerprint over HTTPS
  E-->>P: Trusted controller identity
  E-->>P: CONTROL invitation on TFT
  P->>E: Invitation + teacher PIN + installation proof
  E-->>P: Teacher token / connection status
  P->>E: Authenticated HTTPS v2 classroom operations
```

1. The local app profile is created and signed into on the phone. This is not school SSO and does not itself authorize the controller.
2. An administrator completes trusted-controller setup from an authorized public trust bundle. A pairing QR is not a trust bundle.
3. The teacher joins controller Wi-Fi through Android’s approval flow (or supported manual settings path on older Android).
4. From **Classroom hardware**, the teacher scans **CONTROL QR** or enters the current invitation, enters the teacher PIN, then pairs over trusted HTTPS. Wi-Fi alone does not pair the teacher. The QR scanner supports tap-to-focus and supported light/exposure controls; physical camera usability still needs device testing.
5. If pairing succeeds, teacher operations can open classrooms, manage admission, schedule a run, and relay packages, subject to the active firmware/profile limits.

### 5.2 Classroom creation, student admission, and approval

1. Teacher opens hardware/classroom controls, creates or opens a classroom, and opens enrollment.
2. Teacher chooses automatic or manual approval. In manual mode, new requests appear under the app’s admission review for **Approve** or **Deny**. Approved installations can later be **Revoked**.
3. Student uses the app’s **Join by invitation** HTTPS v2 path. The student presents their installation-specific enrollment code to the teacher; teacher issues a short-lived grant, then student scans the SESSION grant or enters the relevant fields. An ACTIVITY locator does not enroll a student.
4. Student sees admission/transfer state such as pending/authorized and active/waiting/none. The teacher may have to coordinate connection turns; a logical lease does not mean multiple devices can all associate beyond the AP limit.
5. Legacy session-code join remains a separate compatibility path. Do not conflate it with HTTPS v2 invitation/admission.

### 5.3 Author, distribute, answer, collect

```mermaid
sequenceDiagram
  participant T as Teacher phone
  participant C as Controller
  participant S as Student phone
  T->>T: Author activity and keep answer key locally
  T->>C: Schedule run + student-safe package manifest
  S->>C: Request activity / receive transfer lease
  C->>T: Relay student request
  T->>C: Serve ordered activity chunks
  C->>S: Relay chunks; student verifies and saves locally
  S->>S: Answer offline; save as-you-go in phone storage
  S->>C: Finalized submission chunks + CRC
  C->>T: Relay submission manifest/chunks
  T->>T: Persist locally, verify, merge academic record, acknowledge
  T->>C: Delivery confirmation
  S->>C: Check teacher receipt
```

- Teacher creates and publishes supported activities on the phone, schedules a classroom run, and uses the activity controls to serve requests and collect relay submissions. While authenticated and in a supported active run phase, the controller may display an ACTIVITY locator; it carries no grant and is revoked from the display when the run or teacher-authenticated state no longer qualifies.
- For current HTTPS v2 distribution, student-safe package bytes are relayed in chunks; answer keys remain on the teacher phone and are not sent in the student package.
- Student accepts activity rules before the app requests a relay lease. Acceptance is persisted against the student profile, run, activity, and rules version; reconnecting does not require re-acceptance for an unchanged version, while a new version requires review. The ACTIVITY locator is checked against a fresh authenticated HTTPS run response before the acceptance screen opens.
- Student **Save and exit safely** retains answers but does not submit. **Finalize and submit** locks the answers. If upload is interrupted, **Resume upload safely** reuses the saved bytes and submission ID.
- Status proceeds through local finalization, controller receipt, teacher delivery/confirmation; student can **Check teacher receipt**. A relay/controller receipt is not the same as a teacher-confirmed receipt.
- Teacher’s phone is where submissions are retained/merged and scoring is computed from teacher-local keys. Results release is not a v2 controller endpoint; use only the app’s existing results workflow where supported. Do not describe **Complete run** as grade release.
- Legacy exams and session-code flows coexist in the app. Identify which path you are describing; do not present legacy ACTIVITY QR as the v2 assignment mechanism.

### 5.4 Results and review limits

- The current teacher app can inspect supported answer sheets and mark activity submissions **Reviewed**.
- Legacy exams can auto-grade supported multiple-choice/identification questions. Teacher UI states manual scoring and written feedback are not supported by current firmware.
- HTTPS v2 submission score is computed/kept locally by the teacher app. The controller carries opaque package bytes and receipt state, not the answer key or a gradebook.
- Students see results only after the teacher’s results/release flow exposes them. V2 does not itself provide a results-release route.

### 5.5 Administrator flow and limits

The app has a hardware administrator path, separate from teacher pairing. Its **Diagnostics** screen labels two counters **microSD used** and **microSD capacity**; however, the active relay profile fills those same fields from `VolatileStorage` (the 48 KiB RAM metadata pool), not a physical microSD card. Treat those screen labels as a UI mismatch for this profile:

1. Validate the controller trust identity using the separate trust-bundle flow. An optional CONTROL QR scan checks that the invitation names the trusted, live controller; it does not authenticate an administrator.
2. Authenticate with the provisioned hardware administrator key. This credential remains separate from teacher pairing and student admission.
3. Dashboard tabs are **Overview**, **Devices**, **Diagnostics**, and **Settings**. Source-visible diagnostics include hardware ID/protocol, storage health, Wi-Fi association count, free heap, storage counters, reset reason, and a bounded event list where the firmware returns them.
4. Source-visible device actions are **Restart device** and **Safe software shutdown** (confirmation required). Shutdown stops software services; it does not switch off USB power.
5. The app explicitly marks **Firmware updates** and **Signal and socket diagnostics** unavailable on this firmware. Device registration is provisioned outside the app.

The controller does not contain a full academic-data backup in this relay profile. Admin diagnostics and UI presence are not evidence that the values have been validated on a physical board.

## 6. Suggested 7–9 minute Taglish defense walkthrough

**Use only a cleared, supervised setup for a live device demo.** If that condition is not met, deliver the same talk track with diagrams/source and identify all hardware steps as intended/source-implemented—not demonstrated or validated.

### 0:00–0:45 — Introduce the problem and system

> “Good day po. Ang SNTCH ay local classroom activity system. Tatlong bahagi ang focus: teacher phone, ESP32 controller, at student phone. Hindi kailangan ng internet para sumagot sa activity na na-download na, pero kailangan pa rin ng connection para sa admission, transfer, at confirmation.”

Point to the architecture diagram. Explain that teacher and student phones retain academic data; controller coordinates and relays bounded chunks.

### 0:45–1:45 — Explain the controller’s boundary

> “Ang controller ay local Wi-Fi access point at HTTPS v2 gateway. Hindi ito cloud server at hindi ito gradebook. May 48 KiB itong volatile metadata pool at 10 KiB relay window. Ang 512 KiB ay maximum stream size na dumadaan by chunks—hindi ibig sabihin na 512 KiB ang nakaimbak sa RAM nang sabay-sabay.”

Point out no microSD and explicitly say volatile classroom state resets empty on reboot. This is a design trade-off, not durable controller storage.

### 1:45–2:45 — Explain trust and pairing

> “Magkaiba po ang trust QR at CONTROL QR. Ang trust bundle ay para ma-verify muna ang controller identity. Pagkatapos, sasali ang teacher sa Wi-Fi, ibe-verify ang HTTPS identity, at gagamit ng kasalukuyang invitation kasama ang teacher PIN para mag-pair. Hindi sapat ang Wi-Fi connection lang.”

If the unit has not been cleared, do not scan a live QR; explain the source flow using the sequence diagram. Do not show credential values.

### 2:45–4:00 — Explain student admission and QR roles

> “Sa HTTPS v2, installation-specific ang student request. Puwedeng manual approval ng teacher o auto-approval ayon sa classroom setting. Ang SESSION grant ay para sumali; ang ACTIVITY QR ay ibang legacy use; at CONTROL QR ay para sa teacher pairing. Hindi interchangeable ang mga QR.”

Show the QR role table. Explain six AP associations versus five active and ten waiting logical transfer slots.

### 4:00–5:30 — Explain assignment, offline work, and submission

> “Teacher phone ang source ng activity package at answer key. Answer key stays local. Student phone muna ang nagda-download at nagve-verify; doon din sine-save ang answers habang offline. Kapag nag-finalize, saka iuupload sa bounded relay. Kapag naputol, puwedeng i-resume ang saved transfer, pero kailangan pa ring maibalik ang connection para makumpleto ang delivery.”

Trace the sequence diagram. Clarify that safe exit is not submission, and controller receipt is not yet teacher receipt.

### 5:30–6:30 — Discuss results and administration

> “Sa teacher phone lokal kino-compute ang score mula sa teacher-local answer key. Ang controller ay nagdadala ng submission bytes at receipt, hindi ng answer key o centralized gradebook. May review at results flow ang app, pero walang v2 results-release endpoint. Sa admin view naman, may diagnostics at authenticated restart/shutdown; wala pang firmware update o signal/socket diagnostics.”

### 6:30–8:00 — State evidence and limitations honestly

> “May recorded software test results para sa Android at firmware host-side behavior. May naiulat ding startup telemetry na umabot sa AP at HTTPS-ready, pero may core-dump warnings at hindi ito katumbas ng clean, stable acceptance. Pending pa ang qualified physical clearance at live phone/controller acceptance. Kaya ang ipinapakita ko ngayon ay source-verified flow at recorded evidence, hindi claim ng independently validated physical operation.”

Close with the research contribution: bounded local-first relay and explicit separation of academic storage from controller coordination.

### If the panel asks for a live test

Say: “May software at recorded startup evidence, pero may core-dump warnings at pending pa ang physical acceptance. Ang supervised bench flash ay hindi kapalit ng acceptance testing. Ipapakita ko ang source flow at existing software-test record; hindi ko aangking validated ang hindi pa nasusubok.” Do not improvise pairing, stress testing, or brownout tests; any bench flash must have a responsible adult or qualified hardware supervisor physically present and follow the preservation rules.

## 7. Likely defense questions and concise answers

**Q: Does the controller store student records?**
A: Not as durable academic records in this relay-operational profile. Academic data is retained on teacher/student phones; controller metadata and relay buffers are volatile RAM.

**Q: Why have both 10 KiB and 512 KiB limits?**
A: 10 KiB is the relay’s working RAM window. 512 KiB is the maximum total stream moved through that window in chunks with flow control and checksums.

**Q: How many students can connect?**
A: Source distinguishes six total AP associations from application admission’s five active and ten waiting transfer slots, with 15 logical classroom members. These limits are not proof of validated physical capacity or throughput.

**Q: Is it really offline?**
A: A previously downloaded activity can be answered offline and saved locally. Pairing, joining, downloading, serving, submission transfer, and receipt confirmation require the relevant local connections.

**Q: What happens if power is lost?**
A: The source has a brownout/power-glitch holdoff path that keeps Wi-Fi off for that boot. The operational relay profile’s volatile classroom and in-flight relay state does not survive reset. Physical brownout behavior and qualified recovery are still pending.

**Q: Is recovery supported?**
A: Recovery routes/state machines exist, and app recovery paths exist for supported interrupted operations. But this volatile controller backend cannot restore classroom state after a reset. Do not claim cross-reset classroom recovery.

**Q: Are the grades stored by the ESP32?**
A: No, not in the described v2 relay path. The teacher phone has the key and computes supported scores locally. The controller transfers opaque packages/receipts.

**Q: Does “teacher receipt” mean the controller received it?**
A: No. The app distinguishes controller receipt, teacher delivery, and teacher receipt confirmation.

**Q: Are AI questions generated in this release?**
A: No. An AI assistant UI exists, but generation is unavailable without a provisioned HTTPS gateway and short-lived session. This build does not send the prompt or generate questions.

**Q: Is the TFT QR/pairing flow physically proven?**
A: Not by the evidence currently recorded. Renderer and protocol behavior exist in source and software tests, but physical TFT scanability and end-to-end phone pairing acceptance are pending.

**Q: Why no microSD?**
A: The selected relay-operational architecture intentionally keeps academic data on phones and uses only bounded volatile controller metadata and relay buffers. This avoids presenting the controller as an academic-data archive, but it means controller state is not persistent across reset.

## 8. Terms to use carefully

| Prefer | Avoid saying |
| --- | --- |
| “Implemented in source” | “Works on hardware” (unless qualified physical evidence exists) |
| “Recorded host/software checks passed” | “The device was fully tested” |
| “Researcher-reported observation” | “Independently verified measurement” |
| “Physical acceptance pending” | “Certified,” “safe,” or “qualified” |
| “Offline answering after download” | “The entire workflow works without a connection” |
| “Volatile relay; phone-local academic storage” | “ESP32 permanently stores submissions” |
| “512 KiB maximum stream through a 10 KiB window” | “512 KiB relay RAM” |
| “Software shutdown stops services” | “Power off” |
| “Pairing invitation QR” / “trust bundle QR” / “SESSION grant” / “ACTIVITY QR” | “The QR” |

## 9. Source and record references

- Firmware startup, brownout path, and service loop: `firmware/src/main.ino`
- AP setup and capacity: `firmware/src/access_point.cpp`, `firmware/include/sntch_config.h`
- HTTPS v2 adapter: `firmware/src/hardware_server.cpp`
- Runtime status and TFT rendering: `firmware/phone_admin/hardware_panel_status.h`, `firmware/phone_admin/phone_admin_panel.cpp`, `firmware/lib/sntch_panel/src/PanelUi.h`
- Volatile metadata and relay bounds: `firmware/lib/sntch_core/include/sntch/volatile_storage.hpp`, `firmware/lib/sntch_core/include/sntch/relay.hpp`, `firmware/lib/sntch_core/include/sntch/relay_broker.hpp`
- Admission limits: `firmware/lib/sntch_core/include/sntch/admission.hpp`
- Teacher/student UI and routing: `android/app/src/main/java/com/sntch/app/ui/HardwareV2Screens.kt`, `ui/SharedScreens.kt`, `ui/teacher/`, `ui/student/`, `ui/Root.kt`
- Phone-side package, relay, receipt, and result handling: `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt`, `ActivityPackage.kt`, `HardwareV2Repository.kt`, `Db.kt`
- Previously recorded versions, software checks, deployment observations, and pending acceptance: `PROGRESS.md`, `SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md`, `CORE_DUMP_DIAGNOSIS.md`

This guide was prepared from repository source and existing records. No hardware was accessed and no build or test was run for this documentation task.
