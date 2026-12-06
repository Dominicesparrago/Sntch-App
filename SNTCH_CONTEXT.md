# SNTCH — Master Project Context

**Document purpose:** Reusable requirements and design context for generating a future Claude.ai prompt and a high-fidelity SNTCH application HTML preview. This document is context, not the final generation prompt.

**Scope:** Software UI/UX only for the eventual visual preview. Hardware details establish the behavior that the UI must represent; firmware, wiring, production backend, real API calls, real device restrictions, and live monitoring are outside that preview's scope.

**Status:** Product requirements and proposed behavior, not evidence of implemented or tested capabilities. The latest decisions in this file supersede earlier SNTCH descriptions where they conflict. Conditional features must be represented honestly and tested during future development.

## 1. Product overview

SNTCH is a mobile-first, hardware-assisted classroom activity system. It lets teachers create, distribute, supervise, collect, grade, and release classroom activities over a local network without requiring internet for core operations. Students receive activities in regulated Wi-Fi connection groups, answer offline, and synchronize finalized responses when a connection is available. A hardware-only administrator maintains SNTCH devices. Teachers and students own their locally registered profiles and records.

The application has three distinct experiences: **Hardware Administrator**, **Teacher**, and **Student**. The teacher controls academic sessions; the administrator does not control academic accounts, classroom membership, activities, or grades. The optional teacher AI Activity Assistant uses internet access separately from the local hardware connection.

## 2. Latest decisions and non-negotiable constraints

| Area | Current decision |
|---|---|
| Hardware | Option C: ESP-32U + TFT + microSD, single controller, auto-start and phone-controlled |
| Classroom target | 15 students + 1 teacher (16 participants) |
| Wi-Fi capacity | Target of 5 active student slots + 1 prioritized teacher connection; requires validation |
| Scheduling | FCFS, approximately 3 groups of 5 students; individual slots can refill as soon as transfers finish |
| Waiting pool | Up to 10 waiting students when 15 are enrolled and 5 are connected; pending approval is separate |
| Registration | One-time, offline, self-registration for teachers and students, with optional profile image and local backup/import |
| Administrator | Hardware only; no teacher/student account management or academic administration |
| Approval | Auto-Approve ON by default, manual mode available; security exceptions require review |
| Classroom identity | Reusable visible session code, saved classroom membership, separate internal activity run IDs |
| Joining | Initial custom QR or supported code entry; trusted returning devices can join via notification or saved classroom without rescanning |
| Recovery | Five-minute authenticated hardware recovery window, measured by teacher app |
| Activity processing | Offline-first, with verified downloads, local saves, original deadline, and queued submissions |
| Integrity | Device-dependent Exam Mode and event-based integrity monitoring; no automatic cheating verdicts |
| AI | Teacher-only, developer-provided API, editable drafts, optional internet over a separate network path |
| Visual deliverable | Interactive HTML UI/UX using fictional mock data and simulated state only |

### Superseded assumptions

- Do not include Arduino UNO R3, the older ESP32-WROOM-32D controller arrangement, physical Up/Down/Menu/Select buttons, inter-controller UART, or the former separate logic-level-shifter ICs in Option C.
- Do not introduce external routers, additional microcontrollers, dedicated RTC modules, or additional networking hardware.
- Do not use administrator-created teacher/student accounts, mandatory online registration, or mandatory manual approval for every ordinary join request.
- Do not require a new classroom QR scan for every activity.
- Do not display raw HTTP URLs, IP addresses, ports, credentials, or endpoints in normal teacher/student screens.

## 3. Reference files and visual identity

Use the actual uploaded files as the design authorities when generating a prompt or preview:

- `DESIGN.md`: SNTCH design system; authoritative for color, typography, spacing, radius, motion, component states, responsive behavior, and accessibility.
- `SKILL.md`: frontend design guidance; use for deliberate visual hierarchy, subject-specific layouts, restrained motion, clear interface copy, and avoiding generic generated dashboards.
- SNTCH detective-style mascot image: official character reference; preserve its appearance and identity. Use it selectively for onboarding, loading, connection, success, error, recovery, and meaningful empty states.
- Option C wiring reference image, if supplied: hardware context only, not a request to redesign the hardware or TFT firmware in the app preview.

The uploaded `DESIGN.md` specifies the Emerald / Forest Tech identity, Lora serif typography, and Glassmorphism. It takes precedence over generic style suggestions in `SKILL.md`. This context governs functionality. Preserve existing content, routes and behavior when source UI is supplied, except for explicit changes in this document.

| Design token | Value |
|---|---|
| Primary / accent | `#10b981` |
| Strong primary | `#064e3b` |
| Soft primary / muted surface | `#a7f3d0` |
| Surface | `#ecfdf5` |
| Text | `#022c22` |
| Border | `#065f46` |
| Success / warning / danger | `#16A34A` / `#D97706` / `#DC2626` |
| Main and display font | Lora, Georgia, serif |
| Monospace | ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace |
| Font weights | 400, 500, 600, 700; default 600 |
| Spacing | 4, 8, 12, 16, 24, 32, 48 px |
| Corner radii | 4, 8, 12 px |
| Motion | 120, 180, 260 ms |

Mobile-first layouts; stable readable surfaces for dense data, forms, questions and grading; restrained frosted panels with readable fallback surfaces; accessible contrast, semantic HTML, visible keyboard focus, reduced motion, and clear state labels rather than color alone. Avoid excessive cards, glow, decorative motion, unnecessary headings, and generic SaaS styling. Use simple sentence-case copy and direct action labels. Target WCAG 2.2 AA.

## 4. Hardware context and division of responsibilities

### Current hardware only

- ESP-32U 38-pin development board, with external antenna connection as specified in the Option C diagram.
- 1.8-inch TFT SPI 128×160 v1.1 display.
- SPI microSD module and microSD card.
- Half-size breadboard and jumper wires.
- Micro-USB cable and 5 V USB power source.

Option C logical SPI mapping from the previously supplied diagram: GPIO18 SCK, GPIO23 MOSI, GPIO19 SD MISO, GPIO22 TFT CS, GPIO21 TFT DC, GPIO17 TFT RESET, GPIO27 SD CS. TFT and SD share the bus but have separate chip selects. These are hardware reference details, not UI requirements. Verify actual module voltage, antenna, power regulator capacity and board pinout before implementation.

| Component | Responsibility |
|---|---|
| ESP-32U | Auto-boot, hardware diagnostics, local SoftAP, experimental BLE enrollment, QR generation/rendering, authenticated session access, queue scheduling, data forwarding, persistence and recovery |
| TFT | Mascot expressions, startup and status, teacher-only pairing QR, student enrollment QR, connection/waiting/joined counters, transfer and recovery status |
| microSD / internal persistent storage | Activity cache, session checkpoints, queue records, received/pending transfer records; protect sensitive records |
| Teacher app | Local profile, classroom control, activity creation, media preparation, approval decisions, timer coordination, grading, reports, AI requests and recovery timekeeping |
| Student app | Local profile, question rendering, offline answer state, supported Exam Mode, observable network and integrity events, submission queue |
| Hardware admin app | Device provisioning/configuration, technical diagnostics, hardware logs and backup only |

### Auto-start and phone control

Power connected → automatic boot → initialize TFT/storage/network → self-check → detect possible interrupted session → recover if eligible, otherwise show teacher-only QR → authenticate authorized teacher → hardware ready → teacher opens enrollment when desired.

Phone controls include open/close enrollment, regenerate invitations, manage session/connection policy, review diagnostics, request restart or safe software shutdown. Software shutdown does not physically cut USB power and cannot provide remote physical power-on with the current parts. Hardware QR/status behavior is represented in the app as simulated state; the preview is not a TFT firmware or wiring design project.

### Performance and implementation assumptions

Maintain a persistent SoftAP; avoid restarting Wi-Fi for each batch. Use event-driven/non-blocking operations, limited concurrent transfers, compact packets, chunked media transfers, shared SPI coordination, partial TFT refresh, lightweight animations, caching and event-based checkpoints. Keep grading, file extraction, AI, and integrity analysis off the ESP32. Six concurrent connections, QR readability, BLE/SoftAP coexistence, reliable credentials delivery, power stability and storage resilience are unverified targets.

## 5. User roles, offline registration and portable data

### 5.1 Hardware administrator

Only hardware dashboard, device inventory/registration, hardware configuration, network policy, hardware security provisioning, firmware information, storage status, diagnostics, technical logs, authorized restart/recovery, and configuration backup/restore. No academic account creation, class management, grades, activity answers, or student integrity review by default. Administrator authority must be independently provisioned; self-selecting a teacher or administrator role does not confer hardware privileges.

### 5.2 Teacher

Create a local profile once, manage saved classrooms and recognized devices, pair with hardware, control enrollment and connection policies, create/import activities, configure activity rules, distribute and supervise activities, collect submissions, review integrity events, grade and release results, and export eligible personal/classroom records.

### 5.3 Student

Create a local profile once, join approved classrooms, retain saved classroom membership, receive notifications when reachable, download activities, acknowledge rules, answer offline, finalize and synchronize responses, receive submission receipts and released results, and import/export eligible local records.

### 5.4 Registration wizard and profile screens

First launch checks for a local profile. New users choose Teacher or Student once; returning users are recognized automatically and may unlock their saved profile with a local PIN. Existing users can import a profile instead of registering again. No repeated role picker or online signup. Apply the corrected visual reference's four registration steps after role choice: personal, academic, account security, and review. Saving a profile locally completes authentication and opens its role dashboard; controller pairing remains a separate authenticated connection step.

| Step | Content |
|---|---|
| 1. Personal details | Full name, optional profile image |
| 2. Academic details | School and school email; teacher ID/department or student number/program/year/section |
| 3. Account | Local passcode setup and confirmation |
| 4. Review | Review/edit details, accept terms, and save locally |
| Completion | Profile saved and locally authenticated → appropriate dashboard |

Include progress indicator, back/continue navigation, step validation, accessible error messages, retained unfinished draft, optional camera/gallery image selection, crop/preview/replace/remove, initials fallback, and profile editor. Actual photo selection is simulated in the visual preview, using fictional avatars.

The final HTML also shows age and a separate username. Neither is defined by the accepted profile requirements or the current profile schema. The native app therefore omits age and uses the persisted role-specific academic ID for sign-in until the profile requirements explicitly authorize adding those fields.

### 5.5 Identity and backup

- Use a stable profile ID plus school/academic identifier and a per-installation device identifier/key. IP and MAC addresses may change and are not permanent identity credentials.
- Teacher retains previously recognized profile-device associations. An imported profile retains its stable identity but a replacement installation requires new device verification. Do not copy private device keys into ordinary export files.
- Detect conflicting active/pending requests, duplicate student numbers or profile identities within the teacher's records, and unrecognized devices. Detection is limited to known records, not a global identity database.
- Provide profile import/export, teacher activity library import/export, permitted session/record exports, selective/full eligible backups, restore preview, version checks, integrity validation, duplicate detection, merge/conflict resolution and explicit restore confirmation. `.sntch` is a proposed extension, not a finalized format.
- Protect actual exported sensitive data and credentials in future implementation; do not expose raw identifiers, passwords or tokens in ordinary UI.

## 6. Teacher pairing, persistent classrooms and student admission

### 6.1 Teacher-first pairing

On normal startup, hardware displays a custom teacher-only QR. Only an authorized teacher may acquire the active control session. Teacher authorization requires provisioned trust and cannot rely solely on a locally selected role. Keep one teacher control connection prioritized. Student enrollment remains closed until teacher opens it. Teacher UI includes scanner, verification, connection success/failure, hardware control center, diagnostics and recovery.

### 6.2 Reusable session codes and notifications

A persistent classroom has a stable, human-readable session code (mock example `SNT-7K29`), name, teacher, recognized membership and device associations. Each activity run has its own internal ID, activity version, deadlines, readiness, submissions and integrity events. A classroom code is a locator, not a password or authentication token. Preserve membership across activities and support regeneration/revocation when necessary.

First join: scan custom QR or supported code entry → discover/authenticate → approval policy → save membership → enter queue. Returning join: open saved classroom or tap **Join activity** notification → verify existing authorization → queue. Avoid unnecessary QR scans for trusted devices. A new phone, expired/revoked authorization, reset classroom access or failed verification can require a fresh approval/pairing.

Notifications are available only over an actual communication path: connected Wi-Fi, tested BLE discovery/notification, or next synchronization. No immediate push is promised to a fully disconnected device without internet. Display pending/missed notifications and manual refresh/check availability. A one-click action initiates joining; it does not bypass authentication, approval, or queue capacity.

### 6.3 Approval policy

| Request | Auto-Approve ON (default) | Auto-Approve OFF |
|---|---|---|
| Recognized, eligible student | Auto-approve | Teacher approval |
| Eligible first-time participant | Auto-approve | Teacher approval |
| Changed phone / unrecognized device for known profile | Teacher review | Teacher review |
| Duplicate or conflicting identity | Hold for review | Hold for review |
| Invalid authentication or revoked credential | Deny or review under policy; no silent admission | Same |
| Routine authorized rotation/reconnect | Retain current session authorization | Same |

Teacher can approve/reject eligible requests, review changed devices, resolve conflicting sessions, bulk approve eligible requests, inspect approval history and revoke access. Device replacement approval should revoke the old session authorization. Duplicate active identities cannot silently join together. Student UI must show pending, approved, denied, conflict and new-device review states.

### 6.4 Secure QR workflow

Use custom app-specific session QR payloads, not standard Wi-Fi QR codes with the password. Actual credentials delivered only after authorization through a protected channel; no static shared app secret. Generate random session Wi-Fi credentials and expiring invitations; retain credentials during normal batch rotation to avoid disconnecting the teacher. Generic QR scanners may decode the invitation but should not receive credentials or access protected SNTCH services. Shared WPA2 credentials alone cannot guarantee app-exclusive Wi-Fi association if leaked; application authorization and admission controls remain essential.

Normal teacher/student screens show session code, classroom name, teacher, connection and activity state only. Hide HTTP URLs, IPs, ports, API endpoints, keys and passwords. Authorized hardware diagnostics can show non-secret technical information. Hiding addresses is not a security control.

## 7. FCFS connection regulation and transfer lifecycle

Initial target: 15 students + 1 teacher, five active student slots, one prioritized teacher connection, ten waiting when all students have joined, roughly three groups of five. Actual FCFS is rolling: release an individual slot when a verified transfer completes; do not wait for all five unless a deliberate batch mode is selected. Order by verified arrival among eligible approved requests. Pending authorization does not equal a Wi-Fi slot or a verified queue position.

Enrollment when Wi-Fi is full requires an available channel: short BLE-assisted registration/status exchange is experimental; fallback to an initial enrollment phase or teacher-assisted queue if coexistence fails. No promise of live queue updates to fully disconnected devices. Preserve queue position during eligible short interruptions; reject duplicate entries; allow cancellation; use retry/backoff and timeout handling.

Counters and states: teacher connected, joined `X/15`, active student Wi-Fi `X/5`, waiting `X/10` (initial model), pending approval, downloaded, ready, answering offline, pending submission, received. Do not count students in mutually exclusive states twice; distinguish membership, network state, activity state, and transfer state. The maximum six simultaneous Wi-Fi connections is a target, not a verified guarantee or hard security reservation.

Distribution: transfer questions/media in chunks, validate complete receipt, acknowledge download, then release slot when appropriate. Readiness acknowledgment and a common scheduled start/deadline must reach each participating student before they disconnect. If all students cannot be reached, show readiness and teacher-approved alternatives, rather than falsely starting everybody remotely. Submission uses a new regulated upload queue, stable submission IDs and confirmed receipts.

## 8. Activity creation and supported question types

Teacher workflow: choose manual builder or AI-assisted draft → title/instructions → add/reorder questions → configure type-specific content, scoring and media → configure timing and integrity rules → preview student view → save draft/library → publish/distribute to selected classroom.

| Activity/question type | Student interaction / grading |
|---|---|
| Questionnaire / Survey | Choice, scale or text response; response summary rather than mandatory scoring |
| Multiple choice | Single or multiple selection; objective scoring |
| Identification | Short term/text; configurable accepted answers |
| Enumeration | Several answer fields; configurable required count, order rules and partial credit/manual review |
| Essay | Extended text; manual/rubric grading |
| 4 Pics One Word | Four image clues in a 2×2 layout with word/letter input; objective scoring |
| True or false | Binary choice; objective scoring |
| Matching | Pair items; objective or partial scoring |
| Fill in the blanks | Inline blank inputs; accepted responses/manual review as appropriate |
| Ordering | Reorder list with accessible controls; objective or partial scoring |
| Image-based question | Inspect attached image; grade according to chosen answer type |
| Mixed activity | Combine question types in one activity |

Image/media features: attach one or multiple local images to questions, image-only or text/image choices, four required image slots for 4 Pics One Word, preview/replace/remove, student zoom, accessible descriptions where appropriate, size indication, compression on teacher device, chunked transfer, offline caching and verified downloads. Use mock visual assets in preview. Keep media size bounded in eventual implementation; image-heavy activities are a higher ESP32/SD transfer load than text activities.

Question editor includes title/stem, instructions, response configuration, points, accepted answers or rubric as appropriate; teacher-side preview and validation; save, reorder and remove controls. Never distribute correct answers in the student activity packet during an active assessment.

## 9. Teacher AI Activity Assistant and AI Internet Access

### 9.1 AI creation module (teacher only)

Developer-provided API; teachers do not need to supply an API key. Future real implementation uses a secure developer-controlled gateway rather than embedding a shared provider secret in client code. Provider/model and quotas are not finalized. AI is optional; the manual builder and local activities remain usable offline.

- Prompt-based question/activity generation.
- Reference uploads: PDF, DOCX, TXT, Markdown; PPTX slide text and PNG/JPG OCR if supported. Also pasted text.
- Extract readable text, indicate extraction progress/errors, preview and edit extracted content, let teacher select what to send. Disclose external AI processing and avoid sending student records or sensitive documents unnecessarily.
- Configure activity/question types, count, difficulty, language (English, Filipino, Taglish), points and optional instructions.
- Generate structured editable draft with proposed correct answers, distractors, points, and essay rubrics. Image-based questions can require teacher-provided image assets; text generation alone does not supply actual images.
- Individual question regeneration, full draft regeneration, edit/reorder/remove, duplicate detection, required-field/type validation, teacher review and explicit approval before saving/distributing.
- Local activity library and AI generation history; availability, loading, failure, retry, usage limits and retained prompt/extracted-text/draft states.
- No automatic publication, grading decisions, or private student monitoring by AI.

### 9.2 Dedicated AI Internet Access feature

Problem: local SNTCH Wi-Fi has no internet, but external AI needs internet. Proposed **Dual-Path Network Management** keeps hardware communication over local Wi-Fi and AI requests over teacher-authorized mobile data (or other supported internet path) on compatible native devices. No additional hardware. ESP32 does not process AI or provide internet to students.

Place **AI Internet Access** under Teacher Settings → AI & Connectivity, show a compact status in AI Assistant and a summary in Hardware Control Center.

| UI element | Behavior |
|---|---|
| SNTCH hardware status | Connected/disconnected independently of AI internet |
| AI internet status | Available, checking, unavailable, error or unsupported |
| AI network source | Mobile data, internet Wi-Fi, or unavailable |
| Allow mobile data for AI | Explicit opt-in before cellular usage; teacher can disable |
| Compatibility check | Explain whether simultaneous routing is supported |
| Troubleshooting / retry | Explain no internet, permission disabled, unsupported routing or API failure |
| AI data use | Show own AI-related usage if measurable; disclose possible mobile charges |
| Manual mode fallback | Open manual activity builder and preserve draft |

Native routing is platform/device dependent and untested. A label alone does not solve connectivity. Never disconnect the teacher automatically for AI. If dual-path routing fails, prepare AI activities before pairing or after safely ending the session; continue manual creation during active local sessions. Teacher's permitted internet use is not a student integrity incident and is not shared with students.

## 10. Activity readiness, rules and Exam Mode

After verified download, present a dedicated **Before you begin** page with activity title, teacher/class, question count, duration, points, instructions and the actual enabled conditions. Include privacy/monitoring disclosure, observable network checks, supported app-lock/capture restrictions, offline answering, automatic saving, original deadline, randomization if enabled, safe exit and submission behavior. The acknowledgment checkbox starts unchecked; require confirmation before proceeding and renewed acknowledgment when rules change. Record acknowledgment version/time, keep locally until synchronized, and show the teacher readiness state.

Check compatibility and required permissions before the activity begins. Provide teacher-approved accessible alternatives for unsupported restrictions. Acknowledge the common start schedule and deadline before releasing the connection. Exam Mode activates only when the activity officially begins, never while simply waiting in the join queue. No restrictions persist after activity completion, deadline or emergency exit merely because upload has not yet occurred.

### Configurable protection features

| Feature | Description / limitation |
|---|---|
| Local-only SNTCH network | No external internet routing via hardware; does not control the phone's other networks |
| Activity navigation lock | Restrict unrelated SNTCH navigation during activity |
| Supported system Exam Mode | Device-dependent app lock; personal Android/iOS devices may not support stronger managed-device restrictions |
| Offline Exam Mode | Maintain supported local restrictions without Wi-Fi |
| Focus monitoring | Record observable focus losses/returns, not all attempted app switches |
| Capture protection | Screenshot and recording protection where OS supports it |
| Screen sharing / split-screen | Record detectable interruptions only |
| In-app copy/paste restrictions | Limit copying questions or inserting external responses, with accessibility exceptions |
| Randomization | Shuffle question and choice order when configured |
| Safe exit | Always available; preserve locally saved answers, record relevant event without automatic penalty |
| Warning / return state | Explain recorded interruption and permit return when activity remains valid |
| Automatic release | Release supported restrictions on completion, deadline, or emergency exit |

No signal jamming, forced cellular disabling, unrelated application content inspection, continuous screen recording, or private traffic monitoring. Do not promise complete cheat prevention. The teacher reviews recorded facts and context, not automatic accusations. Monitoring must be disclosed and limited to activity-relevant events.

## 11. Integrity event logging and Adaptive Network Integrity Monitoring (ANIM)

Student application captures only observable activity-related events, stores compact records locally, and synchronizes through the normal transfer queue. ESP32 forwards records and logs its own network events; teacher application classifies, reviews and reports them. Do not continuously poll offline devices or upload screenshots/recordings.

| Event / counter | Expected details |
|---|---|
| Safe exit requested | Count openings of exit confirmation |
| Safe exit confirmed / canceled | Distinguish confirmed and canceled requests |
| Focus interruption | Observable leave/return, count and duration when measurable |
| App lock interruption | Last-known lock status and detectable interruption |
| Capture / sharing / multi-window event | Only supported observable events; unsupported is not zero |
| Unexpected SNTCH disconnection | Count, timestamps, duration when known; cause may be unknown |
| Authorized Wi-Fi rotation | Separate normal-operation counter, never an integrity violation |
| Hardware interruption | System outage/restart, distinguish from student events |
| Duplicate session request | Authentication conflict, not automatic cheating determination |
| Cellular connectivity | Detect available/selected cellular path where supported, count/duration |
| Alternative Wi-Fi | Observe network changes when supported |
| Internet availability | Observe reachable/validated network status separately from Wi-Fi association |
| Network transition | From/to observable state and timestamps |
| Clock inconsistency | Flag detectable changes or unverified timing, not intent |
| Sync status | Last successful upload, pending records, unsupported/unknown status |

ANIM uses passive native network-state observation by default. An optional minimal active connectivity probe requires disclosure, permission, an internet endpoint and possible data charges. It only proves SNTCH itself could access that endpoint, not that the student used other apps or sought answers. No speed test is required. Phones may automatically select cellular data. Do not infer browsing, intent, or cheating from connectivity availability. Track counts/durations only while observable; unavailable monitoring is shown as unknown. Normal scheduled rotations and system outages are not penalized.

Teacher Activity Integrity Dashboard / Exam Mode Monitor / Network Integrity Monitor: summary counts, per-student list, individual event counters, timestamped timeline, duration, current or last-known status, sync timestamp, filters by event category, incident review and post-activity report. Use separate indicators for normal rotation, unplanned loss, alternative network and unsupported monitoring. No automatic grade deductions or public rankings based on integrity events. Avoid alarming or punitive UI for emergency exits and network availability.

## 12. Offline answering, time and submission

Student answering screen: activity title, question index/total, accessible question navigation, answered/unanswered indicator, type-specific inputs, images with zoom, timer, Exam Mode and offline status, save indicator, answer review and safe exit. Avoid unrelated navigation during active activity; preserve necessary accessibility and emergency controls.

Time integrity: distribute a common scheduled start and original deadline; use monotonic elapsed time where available, preserve deadline across reconnect/app restart, identify timing uncertainty after device clock changes, and do not restart timer during Wi-Fi rotation or upload queue. Teacher extensions/cancellations take effect on disconnected devices only when received. Teacher can review late joins, provide individual time extensions, and safely cancel activities. Preserve fairness and local answers; don't assume live remote control of an offline device.

Submission lifecycle: student manually finishes or original deadline expires → finalize and save locally → release supported app lock → enter upload queue → authenticate and obtain available slot → upload finalized responses and compact event records → validate data, deduplicate by stable submission ID → teacher confirms durable receipt → student receives receipt. No ordinary editing of finalized answers while waiting. Pending is not submitted; failed upload preserves local records, supports retry and does not duplicate a submission.

## 13. Grading and results

Teacher sees received, pending and failed submissions. Automatic scoring for objective types, configurable alternative accepted answers, enumeration rules, partial credit, manual grading for essays/open-ended responses, rubrics, individual feedback and manual score adjustments. Questionnaire responses can be summarized without grading. Review combined scores and relevant integrity incidents before publication. Integrity events are contextual, not proof or automatic penalties.

Teacher controls result release. Student views only own released scores and permitted feedback after actual synchronization or supported import; no claim that offline students instantly receive grades. Include results dashboard, question/section scoring breakdown, manual grading editor, release confirmation, performance reports, history and eligible export. Teacher can retain reusable classroom membership and publish the next activity under the same session code. A completed activity run remains separate from the persistent classroom.

## 14. Unexpected interruption and five-minute recovery

Hardware persists essential state before interruptions: active-session marker, clean shutdown marker, reset reason where available, owner binding, protected network/session configuration, registered participants, queue positions, activity phase/deadline, confirmed deliveries, receipts and pending transfers. Use event-based durable checkpoints, atomic/validated storage strategies and app-side copies. Reset cause plus persistent markers identify a likely interrupted session on reboot; device cannot save new information after total power disappears.

Teacher app monitors lightweight hardware heartbeat. On lost communication show disconnect notice, last known state and five-minute countdown (05:00 → 00:00), retry/reconnect status, previous session code, participants, saved activity and pending records. Teacher app is timekeeper because ESP32 cannot independently measure elapsed complete power loss with current hardware. Deadline is based on last heartbeat/detected loss as configured; the approximation should be clear. Persist deadline and do not restart it on reboot/retry. If elapsed time cannot be verified, require authorized re-pairing/manual review.

- Within window: authenticate the same teacher, restore prior session checkpoints, re-establish actual Wi-Fi associations, reconcile queue/delivery/answer receipts, resume eligible activity; avoid fresh QR unless required by authentication or OS.
- After expiry: disable automatic recovery, require new authorized pairing, keep old records and unsent student data available for safe reconciliation; do not silently delete them.
- Student app crash: restore saved answers and original deadline. Teacher app crash: restore local classroom state and recovery deadline. MicroSD missing/full/corrupt: show actionable hardware storage errors, retain available records and prevent false success acknowledgments.
- Hardware outage during answering: continue offline as permitted by original schedule, save answers and release lock at completion/deadline even if hardware remains down.

## 15. Master application lifecycle

1. First launch → new offline registration wizard or import existing profile → local profile and recognized role.
2. Hardware USB power → automatic boot, diagnostics and teacher-only QR (or recover interrupted session).
3. Teacher scans/authenticates → hardware control center → create/reuse saved classroom → open enrollment.
4. Student scans initial custom QR, enters supported session code, or taps saved classroom notification → verify profile/device → Auto-Approve default or manual review → authorized FCFS queue.
5. Teacher creates activity manually or through optional AI → edits questions/media/scoring → configures rules/timer → previews and publishes.
6. Student downloads verified questions/media through available slot → reviews conditions → compatibility check/acknowledgment → receives common start schedule → waiting room.
7. Teacher verifies readiness → official start; student enters supported Exam Mode, answers offline and saves local progress/integrity events.
8. Completion or deadline → finalize answers and unlock → submission queue → upload/verify/deduplicate → receipt.
9. Teacher reviews submissions, automatic scores and manual grading → finalizes and releases results → student synchronizes own results.
10. Save/export eligible records → end activity run or end hardware session safely → retain classroom code for next activity.

The teacher may create activities before pairing with hardware. Returning students do not need to repeat registration or QR scanning when their saved authorization remains valid. The administrator is outside the academic lifecycle.

## 16. Application UI/UX inventory

Pages below can be full screens, dialogs, sheets, or meaningful component states as appropriate. Avoid creating dozens of redundant standalone pages just to show every state. Every feature must remain discoverable in a coherent app navigation structure.

### Shared / registration / profile

- Splash, first-launch onboarding, register/import choice, one-time role selection, five-step registration, optional profile photo picker/crop, validation, review, success, local unlock, returning-user dashboard.
- Profile editor, local preferences, notifications, help/troubleshooting, import/export center, file selection, restore preview, conflict resolution, device migration, backup success/error.

### Hardware administrator

- Hardware overview, inventory, device registration/provisioning, configuration, network settings, hardware security settings, storage monitor, firmware information, diagnostics, technical logs, authorized restart/shutdown/recovery, configuration import/export.
- Suggested navigation: Overview, Devices, Configuration, Diagnostics, Logs, Settings. No academic account, class, grade, or activity administration screens.

### Teacher — classrooms, connections and hardware

- Dashboard; hardware QR scanner and verification; connected hardware control center; diagnostics; saved classrooms; create/edit classroom; reusable session code display/copy/regenerate; enrollment controls; Auto-Approve default toggle; pending requests and bulk approval; recognized/first-time/changed-device/duplicate states; approval history; participant list and revoke access.
- FCFS queue monitor, five student connection slots, waiting position, joined/connected/waiting/offline counters, transfer status, classroom notifications and publish controls.
- Hardware disconnect/recovery countdown, retry, restored, expired, new pairing, safe session termination and previous records.

### Teacher — activities, AI and grading

- Activity library, create manual or AI choice, question-type selector, mixed question builder, type-aware editors, scoring/accepted answers/rubrics, question reorder, image upload/preview/replace/remove, image choice editor, media size, student preview, rules and security settings, publish/distribution progress, readiness dashboard, scheduled start, activity monitor.
- AI Activity Assistant, prompt composer, file upload/extraction, extracted text editor, generation settings, loading/error/retry, editable generated draft, individual/full regeneration, validation, teacher approval, local generation history, AI Internet Access and separate network labels/permission/compatibility/troubleshooting/fallback.
- Integrity dashboard, Exam Mode monitor, network monitor, individual counters/timelines, last-known sync and unknown states, manual review, integrity report.
- Submissions overview, automatic grading summary, essay/enumeration/manual scoring, score adjustment, feedback, combined results, release confirmation, activity history and eligible exports.
- Suggested navigation: Home, Classrooms/Sessions, Activities, Results, Profile/Settings. Hardware controls accessible from connection summary; AI accessible from activity creation and settings.

### Student — connections and activities

- Dashboard with saved classrooms, available activities and notifications; QR scanner and session-code entry; one-click join; verification; approval pending/approved/denied; changed-device review; queue position; allocation; connecting; activity/media download and verification; offline and pending sync states.
- Instructions, dynamic rules/conditions, acknowledgment, privacy details, compatibility check, readiness/waiting room, Exam Mode question screens for all types, image viewer, timer, question navigation, saved status, review, safe exit dialog, interruption warning, deadline/completion, unlock, submission queue/progress/retry/receipt.
- Connection interruption/crash recovery, locally available activity history, released results, profile and backup/import/export.
- Suggested navigation: Home, Join/Classrooms, Activities, Results, Profile. During answering, restrict unrelated navigation according to disclosed supported settings and retain safe exit.

### Required visual state vocabulary

Use clear text plus icon and semantic color; never communicate a state with color alone. Counts and status must match shared mock data.

| State / label | Meaning |
|---|---|
| Hardware initializing / ready / disconnected | Independent hardware lifecycle |
| Teacher connected | Authorized active control session |
| Joining / verifying / approval pending | Request not yet admitted |
| Approved / denied / new device / duplicate conflict | Authorization outcome or review needed |
| Connected / waiting / joined / offline | Distinct membership and connectivity concepts |
| Wi-Fi regulated | Authorized normal operation |
| Downloading / received / ready | Verified transfer and readiness stages |
| Exam Mode active / interrupted / released / unsupported | Current or last-known supported protection |
| Safe exit requested / confirmed / canceled | Separate observable exit records |
| Focus interrupted / capture event | Detectable activity events, subject to platform support |
| Unexpected connection loss / system outage | Diagnostic event, cause may be unknown |
| Cellular detected / external Wi-Fi / internet available | Observable alternative connection, not proof of use |
| Sync pending / last synchronized / unknown | Data freshness and monitoring uncertainty |
| Locally saved / finalized / uploading / received | Distinct answer and receipt states |
| Recovering / recovery expired / restored | Five-minute recovery lifecycle |
| AI ready / checking / unavailable / unsupported | Independent AI access status |
| AI via mobile data / internet Wi-Fi | Teacher AI network source when verified |
| Offline manual creation | AI unavailable but core editor usable |
| Grading pending / graded / results released | Academic result lifecycle |

## 17. Fictional mockup dataset and consistency rules

The eventual preview uses fictional mock data exclusively. Do not use actual student records, real credentials, personal photographs or external service calls. Sample quantities are design choices, not system limits except the initial classroom/slot target. Suggested dataset:

| Entity | Suggested samples |
|---|---|
| Administrator | 1 hardware admin profile |
| Teacher | 1 local profile |
| Students | 15 fictional profiles, avatars/initials, stable mock IDs |
| Hardware | 1 Option C device |
| Saved classrooms | 3; one active classroom of 15 students |
| Activity library | 5+ activities, with a mixed sample covering all question formats across the library |
| Active activity | 10 questions / 15 minutes as sample; configurable |
| Initial distribution scenario | 5 connected, 10 waiting, 1 teacher connected |
| Approval scenarios | Recognized, first-time, changed phone, duplicate conflict, rejected |
| Historical sessions | 5 sample records |
| Integrity examples | 8+ fictional events across normal rotation, focus, safe exit, network and unknown states |
| Notifications | 10 sample records; available, read, missed/pending |
| AI examples | Prompt-only, file-based, success, invalid draft, no internet, unsupported routing and retry |
| Recovery scenarios | Normal, restored within five minutes, expired; plus app crash/storage/transfer errors |
| Grading examples | Objective scores, manual essay/enumeration grading, pending and released results |

Use consistent mock classroom code (e.g. `SNT-7K29`), activity and student IDs across views. State transitions should change counts coherently. Separate snapshots for enrollment, answering, submission and grading; do not incorrectly show every student connected, ready, offline and submitted at once. Keep pending approvals separate from approved waiting pool. Use timestamped records with understandable last-sync labels. Use sample image clues locally or embedded, with useful alt text and offline fallback. Do not rely on actual network imagery or real API output.

## 18. Future preview deliverable constraints

This context is for generating a **high-fidelity interactive visual prototype**, not the production system. The later prompt should request HTML/CSS/JavaScript using mock state, fictional data, working navigation, forms, dialogs, menus, mock file selections, visual transitions and simulated timers. LocalStorage/IndexedDB may hold fictional preview state, not real account secrets. Provide meaningful loading, empty, error, confirmation, success, offline, permission and recovery states.

Desktop review environment: mobile-first app views, responsive viewport controls, optional phone frame toggle, page inventory/navigation, fullscreen preview, role preview switcher outside the real app, teacher/student side-by-side preview driven by shared mock session state. Keep developer simulation controls visually separate from actual product interfaces.

Required simulation scenarios:

- Registration/import, mock avatar selection and step validation; returning profile recognition.
- Hardware auto-boot, teacher pairing, open/close enrollment, saved classroom reuse, one-click join notification, Auto-Approve toggle and exception review.
- Add students, release one slot/complete batch, verified downloads, readiness and start schedule, offline answers across question types, timer expiration and lock release, queued submission and duplicate/failure retry, confirmed receipt.
- Mock unauthorized connection, changed-device and duplicate identity, focus/safe-exit/network events, normal rotation, unsupported capabilities and delayed offline event sync.
- Hardware power loss, countdown/time advance, restore within deadline, expiry/new pairing, crash recovery and reset demonstration.
- Manual/AI activity builder, mock document extraction, mock AI success/error, independent AI network and hardware state, mobile data permission, unsupported dual-path fallback, editable draft and review.
- Automatic/manual sample grading, feedback, release, results synchronization and record export/restore mock states.

No actual Wi-Fi/BLE connection, QR authentication, native device restriction, private monitoring, real document upload/extraction to external services, real API key, actual AI API request, production database, backend, hardware firmware, wiring development or physical hardware control in the HTML preview. QR codes and file inputs can be illustrative. Mark simulation controls and sample data clearly. Do not represent conditional features as proven capabilities.

When a future prompt is generated, attach this context, the actual `DESIGN.md`, `SKILL.md`, and mascot image. Use this file as the product requirements source and preserve latest decisions. If existing app code is supplied, preserve working content/routes/behavior except for explicit revisions. The final generation prompt is a separate deliverable; it has not been generated by creating this context file.

## 19. Future implementation validation priorities (not required for visual preview)

- Stable power, correct module voltage, SPI display/storage coordination, QR scan readability and automatic boot.
- One teacher + five student concurrent connections; 15 students joining/distributing/submitting without losses or duplicates; radio coexistence and fallback enrollment.
- Secure device provisioning, protected QR credential delivery, teacher authority, approval policy, classroom reuse, authentication after device migration and revocation.
- Offline download completeness, local answer recovery, common deadline, receipt durability, accessible Exam Mode and safe exit.
- Native platform limitations for focus/capture/network observation, unknown-state reporting, teacher-side review and event synchronization.
- Five-minute recovery deadline persistence, repeated reset behavior, unexpected outages and corrupted/missing storage.
- Teacher dual-path routing, AI internet permission/fallback, secure gateway and source review.
- Sustained classroom load test (initial proposed 60 minutes) with heap, connection reliability and power monitoring. Actual capacity and performance remain unverified.
