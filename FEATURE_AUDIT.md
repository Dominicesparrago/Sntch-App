# SNTCH Independent Feature Audit

**Date:** 2026-12-03  
**Method:** Static, read-only comparison of current Android and maintained firmware sources against
the current project documentation and the authoritative HTML named by `DESIGN.md`:
`user-resources/design-references/sntch-final-visual-design.html`. The older
`SNTCH_Approved_Final.html` is retained as a historical reference. Source paths and line numbers
below point to the current working tree.  
**Verification boundary:** No tests, builds, app launches, emulators, hardware, or network requests
were run for this audit. Statuses describe source-level implementation, not successful runtime
behavior. The HTML's development panel and sample records are treated as preview content unless
native requirements independently establish the feature.

## Findings

### Registration, login, and profiles

#### Local registration and sign-in — Teacher and student

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Low
- **Current implementation / gap:** Role-specific academic IDs and local passcodes are collected;
  authentication verifies the selected local profile. Returning-profile routing is present. These
  flows have not been exercised on a device.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt:191-239`;
  `android/app/src/main/java/com/sntch/app/data/Profiles.kt:169-182`;
  `android/app/src/main/java/com/sntch/app/ui/Root.kt:146-156,226-249`.
- **Recommended correction:** No source correction confirmed by this audit; verify cold start,
  profile selection, sign-in, sign-out, and role switching on supported Android versions.

#### Profile editing — Teacher and student

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Local profile screens support photo and passcode operations,
  but do not provide editing for the saved academic/name fields. Registration-time photo selection
  uses the gallery; camera and crop are available only in the profile editor.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/AuthProfileV2.kt:89-113,133-155,169-193,206-276`;
  `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt:113-125,184-189`.
- **Recommended correction:** Add only the profile fields required by the approved profile
  specification; keep directory-managed fields clearly distinct from locally editable fields.
  Verify image permission, crop, replace, and remove flows on-device.

#### Registration terms — Teacher and student

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Registration labels the displayed terms as a draft and explicitly
  says acceptance is temporary and is not saved as legal consent. School-approved terms and a
  product decision about durable consent metadata are not present.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt:126-145`;
  `DESIGN.md:77-83`.
- **Recommended correction:** Obtain approved policy text and decide whether a version/timestamp
  must be retained before describing this as durable consent.

### Teacher and administrator workflows

#### Classroom and session management — Teacher

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Medium
- **Current implementation / gap:** Classroom creation/listing, open/close and review actions, plus
  legacy session start, pause, resume, end, history, and backup-before-delete flows are connected in
  source. End-to-end behavior against a compatible controller was not verified.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherSessionScreens.kt:130-163,249-289,340-455`;
  `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherClassroomScreens.kt:195-259`;
  `android/app/src/main/java/com/sntch/app/data/TeacherRepository.kt:386-481`;
  `docs/PROTOCOL.md:96-105`.
- **Recommended correction:** No confirmed missing source feature. Verify controller responses,
  multi-classroom behavior, and session backup retry/cancel before claiming runtime acceptance.

#### Activity and exam authoring/editing — Teacher

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Local creation, question editing, reorder, preview, and
  draft/publish flows exist. Controller-backed items are read-only; the UI says post-creation
  editing/duplication is unsupported. This is an explicit firmware boundary rather than a
  disconnected button.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherLearningScreens.kt:250-349,571-690,1114-1205,1319-1408`.
- **Recommended correction:** Keep the boundary visible. If revisions are required, define a new
  version/revision workflow rather than implying an existing controller item can be edited.

#### Eleven question categories — Teacher authoring and student delivery

- **Status:** PARTIAL
- **Severity:** High
- **Current implementation / gap:** Native authoring presents all eleven categories—multiple
  choice, true/false, identification, enumeration, essay, fill-in-the-blanks, matching, ordering,
  image-based, 4 Pics One Word, and questionnaire—and stores their teacher-only metadata locally.
  The transferable package accepts only single-answer multiple choice and short text. Distribution
  is blocked for the other categories and multiple-answer MC; they are local drafts, not supported
  student-deliverable activities.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherLearningScreens.kt:773-785,1024-1103,1240-1278`;
  `android/app/src/main/java/com/sntch/app/data/QuestionAuthoring.kt:11-24,26-46,88-96`;
  `android/app/src/main/java/com/sntch/app/data/ActivityPackage.kt:39-42,87-113`;
  `docs/HARDWARE_PROTOCOL.md:100-107`.
- **Recommended correction:** Make transferable versus local-only types clear while authoring and
  continue blocking incompatible distribution. Supporting additional types requires a compatible
  student package/rendering/grading contract, not merely a UI change.

#### Image attachments — Teacher and student

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Medium
- **Current implementation / gap:** JPEG, PNG, and WebP images can be attached to supported MC/text
  questions with alt text, encoded in activity format `/2`, verified with the package, and rendered
  offline. Each image is limited to 128 KiB and the complete UTF-8 package to 512 KiB. The separate
  image-based and 4 Pics One Word question categories remain blocked by the question-type contract;
  images are not automatically resized or recompressed.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherLearningScreens.kt:828-868,1005-1023`;
  `android/app/src/main/java/com/sntch/app/data/ActivityPackage.kt:39-85,156-178`;
  `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:302-328`;
  `docs/ACTIVITY_PACKAGE_FORMAT.md:7-14,35-47`.
- **Recommended correction:** Retain bounded validation and disclose local-only question types.
  Verify package `/2` interoperability with the oldest supported Android client before using images
  in a mixed-version classroom.

#### Scheduling and randomization — Teacher and student

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** V2 distribution supports a start delay and answering duration
  and creates an immutable start/deadline schedule. It does not expose arbitrary open/due dates in
  the authoring screen. Question-order and choice randomization shown in the HTML development
  preview have no native control and are not established as a product requirement by `DESIGN.md`;
  they are therefore not counted as a confirmed missing production feature.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherLearningScreens.kt:1220-1278`;
  `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:50-113`;
  preview-only controls at `user-resources/design-references/sntch-final-visual-design.html:478,732`;
  boundary at `DESIGN.md:77-103`.
- **Recommended correction:** Clarify the supported scheduling scope in product guidance. Do not
  implement preview-only shuffle behavior without an approved requirement and a stable student
  package/run policy.

#### Hardware-administrator dashboard and diagnostics — Administrator

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Low
- **Current implementation / gap:** Separate administrator routes show authenticated controller
  state/events and provide confirmed restart and safe software shutdown actions. Unsupported
  firmware update and device-registration functions are labeled unavailable/outside the app; no
  route mismatch was found in source.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/Root.kt:306-414,430-448`;
  `android/app/src/main/java/com/sntch/app/ui/HardwareAdminScreens.kt:168-320`;
  `android/app/src/main/java/com/sntch/app/data/HardwareV2Api.kt:238-239`;
  `firmware/lib/sntch_core/src/hardware.cpp:276-297`.
- **Recommended correction:** No source correction confirmed. Verify authenticated state, event
  display, and maintenance actions only in an authorized runtime environment.

### Student activity, exam, and result workflows

#### Activity/exam discovery and V2 route integration — Student

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Medium
- **Current implementation / gap:** Legacy available work and the V2 current run/downloaded package
  screens are connected to student navigation. This supersedes older audit statements that no V2
  student route exists. Live admission, download, and navigation have not been verified.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/Root.kt:966-997`;
  `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt:154-166,302-329`;
  `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:54-129`.
- **Recommended correction:** No missing route confirmed. Verify empty/loading/error transitions,
  package discovery, and route restoration with controller-backed state.

#### Answering and autosave — Student

- **Status:** PARTIAL
- **Severity:** High
- **Current implementation / gap:** V2 answers persist locally as the student edits. Legacy exam
  edits also save locally, but controller autosave is queued on question navigation rather than on
  each edit. The documented controller can auto-submit its last controller-saved answers at
  timeout, so recent local edits may not be present in that server-side timeout submission.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:280-350`;
  `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:346-383`;
  `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt:471-487`;
  `android/app/src/main/java/com/sntch/app/ui/ViewModels.kt:833-861`;
  `docs/PROTOCOL.md:141-146`.
- **Recommended correction:** Flush legacy exam answer changes to the controller with a bounded,
  retry-safe autosave policy and on relevant lifecycle transitions, while retaining the local draft.

#### Exam consent and integrity monitoring — Student and teacher

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Legacy exam consent, secure-window capture mitigation, and
  app-background/multi-window/navigation warning reports exist. These reports are advisory, not
  proof or managed-device kiosk enforcement. The V2 activity screen uses generic rule acceptance
  and does not use the legacy exam integrity guard.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt:388-418,461,494-512,665-681`;
  `android/app/src/main/java/com/sntch/app/MainActivity.kt:34-45`;
  `android/app/src/main/java/com/sntch/app/data/Container.kt:119-150`;
  `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:134-172`;
  `docs/PROTOCOL.md:161-167`.
- **Recommended correction:** Keep integrity claims advisory. If V2 exam rules require monitoring,
  connect the appropriate exam-specific warnings there without claiming kiosk-level enforcement.

#### Timers and deadline enforcement — Student

- **Status:** PARTIAL
- **Severity:** High
- **Current implementation / gap:** V2 answer edits and first submission are checked against
  same-boot elapsed time, and missing/reboot-invalidated anchors fail closed. However, the initial
  wall-time anchor is sampled from the phone at download; the current student protocol supplies no
  independent verified time sample at that point. Legacy exam timer UI reads the controller's
  `remainingSec` but does not decrement it locally while the screen stays open.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:335-340,346-383,481-553`;
  `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:200-225,352-354`;
  `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt:572-575`;
  `docs/HARDWARE_PROTOCOL.md:129-134`.
- **Recommended correction:** Add a protocol-supported trusted time sample before claiming that the
  initial V2 schedule anchor is verified. Refresh or visibly age the legacy countdown while active.

#### Submission, retry, and receipt management — Student and teacher

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Legacy submissions are stored locally and queued for sync.
  V2 finalization stores immutable bytes/ID and displays distinct local, hardware, delivered, and
  confirmed receipt stages. V2 finalized uploads are retried through an explicit UI action and are
  not integrated into the legacy automatic outbox worker; process-death recovery and receipt
  reconciliation remain runtime-unverified.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/StudentRepository.kt:242-291`;
  `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:390-468`;
  `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:372-397`;
  `android/app/src/main/java/com/sntch/app/data/Sync.kt:38-48,143-185`.
- **Recommended correction:** Add durable automatic retry/reconciliation for finalized V2 work, or
  make the manual-retry requirement and retained local state explicit and verify interrupted
  transfers.

#### Automatic and manual grading — Teacher

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Supported MC/short-text objective answers are graded
  automatically by the legacy controller or locally from V2 teacher-held keys. The teacher UI
  explicitly says manual point allocation and written feedback are unsupported; V2 review offers
  “Mark reviewed,” not score/feedback entry.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:233-269,508-526`;
  `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherGradingScreens.kt:213-232,297-389`;
  `docs/PROTOCOL.md:94,107-108`.
- **Recommended correction:** Keep manual grading/feedback unavailable unless an approved
  controller and result contract is defined. Do not imply that “Mark reviewed” assigns a grade.

#### Results release and feedback — Student and teacher

- **Status:** PARTIAL
- **Severity:** High
- **Current implementation / gap:** Legacy results and release policy are available. V2 teacher
  collection merges scores into the teacher's local academic database, but the V2 student screen
  reports receipt status and the student Results screen reads the legacy submissions flow; there is
  no V2 student result-release/feedback path for the locally collected score.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:233-269`;
  `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherGradingScreens.kt:297-389`;
  `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt:372-397`;
  `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt:789-825`;
  `docs/HARDWARE_PROTOCOL.md:45-79` (no student result-release route).
- **Recommended correction:** If V2 students must receive grades, define and connect a student-safe
  result/release/feedback workflow; otherwise label V2 as submission-receipt-only.

#### Attendance — Teacher

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Low
- **Current implementation / gap:** Teacher attendance marking and pending-sync visibility use the
  existing academic/legacy interface. No student attendance-view requirement was found. The
  maintained V2 route catalog does not define a V2 attendance endpoint, so this function remains
  separate from V2 rather than being a V2 capability.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherHomeScreens.kt:284-365`;
  `docs/HARDWARE_PROTOCOL.md:7-10,45-79`;
  `docs/ROBOTICS_OBJECTIVES.md:21-26`.
- **Recommended correction:** No confirmed missing source feature. Keep the protocol split explicit
  and verify legacy attendance synchronization in its supported configuration.

### AI, notifications, backup, and data recovery

#### AI Activity Assistant — Teacher

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** The assistant retains prompt/settings and accepts local
  reference text, but generation always reports unavailable and sends no request. The AI client and
  contract do not make successful generation available without an approved runtime gateway and
  teacher authorization. Successful draft states in the HTML are simulated preview content.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherAiScreens.kt:62-68,96-129,198-202,267-289`;
  `android/app/src/main/java/com/sntch/app/data/AiGateway.kt:15-23,152-179`;
  `docs/AI_GATEWAY_CONTRACT.md:3-10,108-117`;
  `DESIGN.md:77-103`.
- **Recommended correction:** Keep generation unavailable until the service, authorization,
  privacy/moderation policy, and release feature flag are approved and configured. Do not reproduce
  the preview's simulated successful draft.

#### Notifications — Teacher and student

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Low
- **Current implementation / gap:** Room-backed in-app notifications include unread state,
  mark-read, navigation, and notifications derived from refreshed submissions/results. No OS push
  delivery is established; the source describes refresh-based behavior.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/NotificationsScreen.kt:45-82`;
  `android/app/src/main/java/com/sntch/app/ui/Root.kt:1051-1067`;
  `android/app/src/main/java/com/sntch/app/data/StudentRepository.kt:153-196`.
- **Recommended correction:** No missing source feature confirmed. Keep offline/push expectations
  accurate and verify notification navigation after real refresh events.

#### Backup, import, and export — Teacher and student

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Teacher session deletion uses verified backup-before-ack with
  retry/cancel. Roster CSV import and report/CSV export exist. A general full-profile/app backup
  import/export flow is not established in native source; the HTML backup/import panel is a preview,
  not a working native backup implementation.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/TeacherRepository.kt:386-481`;
  `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherSessionScreens.kt:89-127,293-335`;
  `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherClassroomScreens.kt:129-145,402-440`;
  `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherRecordScreens.kt:116-140`;
  preview-only panel at `user-resources/design-references/sntch-final-visual-design.html:352-359,402`.
- **Recommended correction:** State which datasets are covered by CSV and session-deletion backups.
  Add a general backup/import workflow only if it is an approved product requirement; do not present
  the HTML preview panel as implemented.

#### Local persistence and offline synchronization — Teacher and student

- **Status:** PARTIAL
- **Severity:** Medium
- **Current implementation / gap:** Room persists profile-owned academic data, questions, drafts,
  V2 packages, submissions, and migrations. Legacy outbox synchronization exists. V2 finalized
  submissions remain local and can be manually retried, but do not use the automatic legacy outbox.
  Runtime process-death and long-offline recovery were not verified in this audit.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/Db.kt:655-694,825-874`;
  `android/app/src/main/java/com/sntch/app/data/AppPrefs.kt:89-103,236-254`;
  `android/app/src/main/java/com/sntch/app/data/Sync.kt:24-48,314-357`;
  `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:295-343,390-468`.
- **Recommended correction:** Add durable V2 retry/reconciliation or explicitly keep it manual; verify
  retained local work after process death, profile switch, controller interruption, and migration.

### UI, firmware, and compatibility

#### HTML-to-Android visual and interaction parity

- **Status:** VISUAL ONLY
- **Severity:** Medium
- **Current implementation / gap:** Android has native routes and controls, and documented screenshot
  comparisons cover selected screens. Final-reference pixel parity, complete screen/state parity,
  touch behavior, and animation playback have not been established. Multiple captures are explicitly
  labeled native-only or preview-only; browser glass blur has no exact Compose equivalent.
- **Evidence:** `docs/ANDROID_VISUAL_AUDIT.md:51-64,88-96,124-137,162-190`;
  `DESIGN.md:47-75,85-103`;
  reference-only and native-only states in
  `user-resources/design-references/sntch-final-visual-design.html:352-406`.
- **Recommended correction:** Keep parity claims scoped to the states actually compared. When
  authorized, compare refreshed native captures against the current reference and separately test
  interaction/accessibility; do not treat preview sample data as production behavior.

#### Navigation, buttons, sheets, and animations

- **Status:** IMPLEMENTED BUT UNVERIFIED
- **Severity:** Low
- **Current implementation / gap:** Navigation routes, callback-backed actions, confirmation
  sheets, reduced-motion handling, and list/button motion exist in source. Android navigation uses
  280/360 ms transitions while the reference defines 120/180/260/350 ms tokens; source timing is not
  evidence of actual playback or interruption behavior.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/Root.kt:185-223,261-279`;
  `android/app/src/main/java/com/sntch/app/design/Motion.kt:24-66`;
  `user-resources/design-references/sntch-final-visual-design.html:9,25-33,63-70`;
  `docs/ANDROID_VISUAL_AUDIT.md:129-137`.
- **Recommended correction:** Reconcile timings only where parity is intended, then verify
  interruption, reduced-motion, touch targets, and accessibility on supported devices.

#### Hardware administrator features and unavailable operations

- **Status:** NOT APPLICABLE for firmware-update/device-registration controls
- **Severity:** Low
- **Current implementation / gap:** The Android admin UI labels device registration as externally
  provisioned and firmware updates/signal diagnostics unavailable on this firmware. No mobile
  updater or registration flow is part of the maintained firmware contract.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/HardwareAdminScreens.kt:279-289`;
  `docs/HARDWARE_PROTOCOL.md:49-59`.
- **Recommended correction:** No correction indicated; continue labeling unsupported operations as
  unavailable rather than simulating them.

#### TFT interface, menus, and mascot — Hardware

- **Status:** IMPLEMENTED BUT UNVERIFIED for the Option C face/QR/status interface; NOT APPLICABLE
  for its common-renderer menu views
- **Severity:** Low
- **Current implementation / gap:** The selected Option C firmware maps controller phases to
  face/QR/status presentations and implements mascot expressions/transitions. The shared renderer
  has menu/detail/off views, but Option C does not navigate those as normal controls. Host rendering
  evidence does not establish physical display behavior; physical acceptance was excluded.
- **Evidence:** `firmware/phone_admin/phone_admin_panel.cpp:108-121,171-178,236-238`;
  `firmware/lib/sntch_panel/src/PanelUi.h:10,382-396`;
  `firmware/lib/sntch_panel/src/PanelArt.h:341-352`;
  `docs/HARDWARE_ANIMATION.md:9-29,31-55`.
- **Recommended correction:** No source correction indicated for the selected button-free interface.
  Keep host-render evidence separate from any future physical acceptance.

#### Android–firmware feature compatibility

- **Status:** PARTIAL
- **Severity:** High for mixed-client V2 image rollout; Medium for the V1/V2 feature split
- **Current implementation / gap:** The Android V2 package format supports `/1` and image-bearing
  `/2`, but firmware treats package bytes as opaque and does not negotiate inner format or minimum
  Android version. Older clients that only decode `/1` cannot safely receive `/2`. Roster,
  attendance, and other academic paths remain on the separate V1 API; this is documented, not a
  discovered route mismatch. Firmware preserves legacy V1 records without automatic conversion.
- **Evidence:** `docs/HARDWARE_PROTOCOL.md:5-10,100-107`;
  `docs/ACTIVITY_PACKAGE_FORMAT.md:7-14`;
  `android/app/src/main/java/com/sntch/app/data/ActivityPackage.kt:39-45,80-85`;
  `FIRMWARE_AUDIT.md:75-91,156-164`.
- **Recommended correction:** Define a minimum-client/rollout policy before distributing `/2` in a
  mixed-version class. Keep V1 access and backups intact until any migration has an explicit,
  separately approved contract.

## Consolidated TODO checklist

### High priority

- [ ] Address legacy exam autosave gaps so the controller's timeout submission cannot omit recent
  locally saved edits.
- [ ] Add a protocol-supported trusted time sample for the initial V2 schedule anchor before
  describing the offline deadline as independently verified.
- [ ] Make local-only versus distributable question categories unmistakable; do not assign unsupported
  categories until package, student rendering, and grading contracts support them.
- [ ] Define a compatible minimum-client/rollout policy before distributing image-bearing `/2`
  packages to mixed-version students.
- [ ] Add V2 student result release/feedback or explicitly document that V2 currently supplies only
  submission receipts, not released grades.

### Medium priority

- [ ] Add retry/reconciliation for finalized V2 uploads or make manual retry and recovery behavior
  explicit; verify process-death recovery.
- [ ] Clarify supported scheduling controls and the absence of native randomization; do not adopt
  HTML development-preview controls as requirements without approval.
- [ ] Decide whether V2 exams require exam-specific integrity warnings; retain advisory language and
  do not promise kiosk enforcement.
- [ ] Decide whether manual scoring/feedback is required; current firmware supports automatic
  objective grading and review acknowledgment, not manual points/feedback.
- [ ] Obtain approved registration terms and decide whether durable acceptance metadata is required.
- [ ] Clarify general backup/import/export coverage separately from roster CSV and session-deletion
  backups.
- [ ] Complete the visual parity comparison for mapped states and separately verify touch,
  accessibility, and motion behavior.

### Low priority / verification

- [ ] Verify registration/profile, classroom/session, attendance, admin diagnostics, notifications,
  image rendering, persistence, and supported navigation on authorized runtime targets.
- [ ] Reconcile native transition durations with the reference where parity is intended.
- [ ] Keep unsupported firmware update/registration actions and preview-only HTML states labeled as
  unavailable or simulated.

## Audit exclusions and limits

Wi-Fi connectivity, association/connection rotation, network routing, TLS provisioning, hardware
enrollment, AP/PIN credentials, and physical hardware acceptance were not audited. No source,
firmware, HTML, test, or configuration files were modified; this report is the only created file.
