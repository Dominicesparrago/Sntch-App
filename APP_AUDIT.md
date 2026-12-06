# SNTCH Android Application — Static Feature and Function Audit

**Audit date:** 2026-12-03  
**Scope:** Android app source, relevant approved design references, Android/hardware protocol contracts, and firmware-facing API definitions.  
**Method:** Static inspection only. No application launch, tests, build, emulator/instrumentation, hardware access, or network requests were performed. Findings below describe source paths, not observed runtime behavior.

Android source basenames below are relative to `android/app/src/main/java/com/sntch/app/`; `ui/`, `data/`, `teacher/`, and `student/` identify their respective subdirectories. Manifest, resource, documentation, and preview paths are repository-relative.

## Executive summary

The Android app contains substantial native UI, local persistence, legacy controller workflows, and a separate HTTPS v2 hardware client. Several core v2 paths are incomplete or internally inconsistent:

1. Students have no Compose flow to discover, answer, and submit a teacher-distributed v2 activity.
2. Teacher submission collection attempts final acknowledgment with a student credential, blocking the collection sequence.
3. Student submission retries can reuse an ID with changed serialized bytes.
4. Large package commits can exhaust the client’s fixed retry limit before verification completes.
5. The v2 grading destination is explicitly a placeholder despite a separate implemented submission-review screen.

Other notable gaps include an orphaned local exam after sync, unenforced v2 deadlines, incomplete classroom management/recovery, protocol/UI mismatches for classroom QR and storage health, and a legacy cleartext API path alongside HTTPS v2. The AI screen deliberately does not generate content; an AI gateway client exists but is not connected to the screen. The v2 TLS implementation does verify pinned identity in source, but no live hardware behavior was verified.

The approved design says the HTML preview is a reference, not the application shell, and specifically identifies its generated AI content and sample images as demonstrations (`DESIGN.md:60-77`). Therefore, preview-only controls/features are not automatically treated as missing product requirements. Documented firmware limitations are separated below from implementation defects.

**Status note:** The findings and evidence below describe the initial static snapshot. The post-remediation ledger near the end records current source status, changed files, external dependencies and runtime checks still required. No app, build, tests, emulator or hardware were used during remediation.

## Classification and priority

- **Status:** IMPLEMENTED, PARTIAL, UI ONLY, DISCONNECTED, MISSING, PLACEHOLDER, EXTERNALLY BLOCKED, or UNVERIFIED.
- **Priority:** **Critical** = immediate serious safety/security/data integrity issue; **High** = core workflow blocked or likely to fail; **Medium** = significant capability or reliability gap; **Low** = non-blocking UX or polish concern.
- Priorities are static risk assessments, not runtime severity measurements.

## Complete feature inventory and status matrix

| Feature area | Status | Static source finding |
|---|---|---|
| Splash and onboarding | IMPLEMENTED | Mascot splash and onboarding routes are present (`SharedScreens.kt:97-179`; `Root.kt:223-256`). |
| Returning local-profile startup | PARTIAL | Startup returns to access/role selection instead of directly recognizing a saved local profile (`Root.kt:130-135,223-248`). |
| Teacher/student registration | IMPLEMENTED IN SOURCE | Local registration uses role-specific academic IDs and a local passcode; no separate username is collected. Runtime verification remains pending. |
| Local sign-in and sign-out | IMPLEMENTED | Role-specific local authentication and sign-out exist; controller-token sessions and local-profile sessions follow distinct routes (`Root.kt:434-530`; `Profiles.kt:115-125`). Startup recognition of saved local profiles is a separate gap above. |
| Teacher profile management | PARTIAL | Teacher profile screen’s edit action only opens an explanatory notice; it does not edit local account data (`TeacherRecordScreens.kt:356-375`). |
| Student profile, photo, and passcode | PARTIAL | Student profile controls persist profile changes and image selection; the approved camera/crop flow is absent (`AuthProfileV2.kt:57-183,214-275`). |
| Terms acceptance | PLACEHOLDER | Generic clauses gate registration, but acceptance/version/timestamp is not saved with the profile (`RegistrationWizardScreen.kt:136-154,288-306`; `Root.kt:1244-1268`). |
| Teacher/student dashboards | PARTIAL | Dashboards and useful empty states exist, but first-load empty collections can appear to be confirmed empty results (`TeacherHomeScreens.kt:90-95,143-162`; `StudentScreens.kt:72-82,147-155`). |
| Hardware admin dashboard | IMPLEMENTED | Separate admin overview, device, diagnostics, logs and action screens exist; live-device behavior was not runtime-verified. |
| Hardware admin access control | IMPLEMENTED | App-admin sign-in is separate from teacher/student accounts; hardware operations additionally require provisioned trust and the controller key (`BuiltInAdminAccount.kt:7-10`; `HardwareAdminScreens.kt:99-145`). |
| Hardware registration/prototype enrollment | EXTERNALLY BLOCKED | Admin settings explicitly say device registration is provisioned outside the mobile app (`HardwareAdminScreens.kt:272-278`); no in-app hardware enrollment flow was found. |
| Floating role navigation | IMPLEMENTED | Teacher/student docks route to role destinations and preserve selected navigation state (`Root.kt:957-991,195-201`). |
| QR scanner and camera permission | IMPLEMENTED | Camera is optional, permission is requested at scan time, and manual-entry routes remain (`Qr.kt:227-302`; `JoinClassroomScreen.kt:49-59,83-121`; manifest `AndroidManifest.xml:4-16`). |
| Primary classroom join | PARTIAL | The primary join flow uses legacy session-code sign-in; HTTPS v2 admission is a separate entry point (`JoinClassroomScreen.kt:69-80,144-146`; `Root.kt:825-830`). |
| In-app notifications and navigation | IMPLEMENTED | Room-backed notifications, unread counts, mark-read and target navigation exist; refresh is tied to controller reachability. No OS-push integration was found, but no push requirement was used for this classification (`NotificationsScreen.kt:45-82`; `Root.kt:763-779,898-914`). |
| Classroom creation/management | PARTIAL | V2 classroom creation is available only while the list is empty; after one classroom exists, the UI omits creation despite the four-classroom protocol limit (`HardwareV2Screens.kt:351-398`; `docs/HARDWARE_PROTOCOL.md:55`). |
| Enrollment, approval, waiting queue | PARTIAL | V2 grant/admission, queue and teacher review APIs/screens exist, but the v2 student activity workflow is absent; classroom QR formats also disagree (findings A1, H3). |
| Session codes and legacy sessions | IMPLEMENTED | Teacher session screens and legacy student code entry exist; v1 deletion/backup handoff is a separate missing capability (finding A9). |
| Activity and exam authoring | PARTIAL | Activity builder supports multiple choice and short answer; exam authoring supports the v1-supported MC/text shapes. Editing/duplication and richer preview-only types are not available. |
| Question types and randomization | PARTIAL | Native package/authoring support is limited to MC/text; question/choice randomization is not represented. Broader HTML types are demonstrations, not established native requirements. |
| Activity image packages | MISSING | The v2 package model/serializer has no image field although the hardware protocol describes image attachments (finding A8); `DESIGN.md:76-77` separately calls preview sample images demonstrations, so the product contract needs reconciliation. |
| Activity edit/duplicate/delete | MISSING | Native edit/duplicate is explicitly unsupported; no native delete flow was found (`TeacherLearningScreens.kt:644-648`). Preview-only options are not treated as product requirements. |
| Activity archive/completion | IMPLEMENTED | Native archive action queues the controller’s complete action (`TeacherLearningScreens.kt:641-659`; `ViewModels.kt:426-429`; `TeacherRepository.kt:322-328`). |
| Teacher distribution to hardware | PARTIAL | HTTPS v2 transfer exists, but commit retry limits can reject large packages before verification finishes (finding H1). |
| Student v2 activity discovery/answering | MISSING | Repository/ViewModel functions exist, but no Compose route invokes the v2 download/answer/submit functions (finding A1). |
| Student v1 answering and submission | PARTIAL | Legacy student question and submission screens exist; v2 deadlines and idempotent retries are not enforced (findings A5-A6). |
| Offline answer persistence/autosave | PARTIAL | V2 repository writes answers to Room, but no student v2 Compose screen connects those methods to a usable workflow (`ActivityLifecycleRepository.kt:268-289`; finding A1). |
| Timers and deadlines | PARTIAL | V1 sessions use duration; v2 run schedules exist, but v2 answer saving/submission do not check the deadline (`ActivityLifecycleRepository.kt:268-327`; `docs/PROTOCOL.md:214-217`). |
| V1 grading/review | PARTIAL | V1 auto-grading and review flows exist; manual points and written feedback are explicitly unsupported by firmware (`TeacherGradingScreens.kt:227-232`). |
| V2 submission review/grading | PARTIAL | Review UI exists, but navigation goes to a placeholder; collection also fails at final acknowledgment (findings A2-A3). |
| Results/feedback release | PARTIAL | V1 results/review routes exist; V2 review routing is incomplete, and v1 manual written feedback is unsupported (`TeacherGradingScreens.kt:227-232,385-388`; `Root.kt:704-710`). |
| Attendance | IMPLEMENTED | Teacher attendance screens and repository/controller writes are present; live controller availability remains externally dependent. |
| Integrity monitoring | PARTIAL | Client lifecycle events can be reported, but comments correctly characterize them as hints, not proof (`Container.kt:115-145`). |
| AI Activity Assistant | DISCONNECTED | Form/settings and local draft persistence exist. The screen always reports generation unavailable and does not call `AiGatewayClient`; no endpoint/session token ships in the APK (`TeacherAiScreens.kt:62-110,254-284`; `AiGateway.kt:15-23,152-179`). |
| Local DB and migrations | PARTIAL | Room schema and migrations exist. Exam sync currently leaves a phantom local pending item (finding A4). |
| Import/export | PARTIAL | Import/export screens and format logic exist; session-deletion backup/reconciliation flow described in the v1 protocol is absent (finding A9). |
| Hardware identity and TLS | IMPLEMENTED | V2 source pins certificate fingerprint, checks IP SAN/hardware identity, and disables redirects (`HardwareV2Api.kt:18-42,432-449,520-551`). Runtime interoperability still needs a provisioned trust bundle/device; no live connection was tested. |
| Teacher pairing and hardware QR | IMPLEMENTED | Pairing QR is matched against trusted hardware identity before pairing (`HardwareV2Screens.kt:169-187`; `ControllerTrustSetupScreen.kt:68-81`). Runtime acceptance was not verified. |
| Wi-Fi/session connectivity | PARTIAL | Wi-Fi connector and legacy controller paths exist. Process-wide binding conflicts with the intended independent internet path for AI (finding H8). |
| V2 admission and transfer leases | PARTIAL | Lease, queue, package and receipt API operations exist; student workflow, timeout/cancellation, acknowledgment and retry gaps remain (findings A1-A2, A6, H1-H3). |
| V2 run recovery | PARTIAL | Manual recovery reports wall-clock time as verified without a persisted monotonic anchor (finding H4). |
| Archived receipts | MISSING | No archive-reconciliation methods were found (finding H5). |
| SD-less restrictions | PARTIAL | Pairing-only support exists, but UI gating branches on optional `pairingOnly` rather than required `storageHealthy` (finding H9). |
| Legacy v1 network security | PARTIAL | Legacy authenticated HTTP calls remain routed from user flows while cleartext is allowed app-wide (finding H7). |

## Detailed findings

### Academic workflows

#### A1. No student-facing v2 activity workflow

- **Role:** Student.
- **Status:** MISSING.
- **Expected:** A student discovers an assigned run, downloads its activity package, answers offline, reviews, submits, and receives a receipt.
- **Actual:** Teacher distribution is exposed, and v2 download/answer-save/submit methods exist in `StudentVm`, but the Compose navigation only reaches the v2 admission screen. No Compose screen calls those work methods.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherLearningScreens.kt:664-720`; `android/app/src/main/java/com/sntch/app/ui/Root.kt:801-830`; `android/app/src/main/java/com/sntch/app/ui/ViewModels.kt:530-605`.
- **Missing integration:** Student work discovery, package, answer, review, submission, and receipt UI connected to `StudentVm`.
- **Recommended fix:** Add the v2 student run/work screens and connect them to the existing ViewModel/repository lifecycle.
- **Priority:** **High**.

#### A2. Teacher collection acknowledges submissions with a student credential

- **Role:** Teacher.
- **Status:** PARTIAL.
- **Expected:** Teacher collection verifies and merges a submission, then uses teacher authorization for final controller acknowledgment (`docs/HARDWARE_PROTOCOL.md:111-113`).
- **Actual:** `acknowledgeSubmission()` uses `studentBearer()`. Teacher collection invokes it before local merge; a teacher-only device cannot complete the sequence.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/HardwareV2Repository.kt:380-384`; `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:149-157`.
- **Missing integration:** Teacher-authorized final acknowledgment and durable local grading data before controller handoff.
- **Recommended fix:** Use the teacher credential for this operation and reconcile already-delivered receipts on retry.
- **Priority:** **High**.

#### A3. V2 grading navigation opens a placeholder

- **Role:** Teacher.
- **Status:** PLACEHOLDER.
- **Expected:** Selecting a v2 submission opens its answers and review controls.
- **Actual:** The submissions list navigates to `V2GradePlaceholderScreen`, which displays “V2 grading not yet implemented.” A `V2SubmissionScreen` with answer/review UI exists but is not connected to that route.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherGradingScreens.kt:127-131,303-402`; `android/app/src/main/java/com/sntch/app/ui/Root.kt:704-710`.
- **Missing integration:** Route the v2 submission destination to the implemented review screen and connect its receipt state.
- **Recommended fix:** Replace the placeholder route with `V2SubmissionScreen` after resolving A2 and verifying receipt reconciliation.
- **Priority:** **High**.

#### A4. Synced exams leave a phantom local “pending” record

- **Role:** Teacher.
- **Status:** PARTIAL.
- **Expected:** After controller creation, replace/remove the temporary local exam and retain the controller-backed item.
- **Actual:** Exam sync clears the local exam’s questions but does not delete its local item. Refresh preserves local items, so the pending item remains beside the synced exam.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/TeacherRepository.kt:243-269,85-86`; `android/app/src/main/java/com/sntch/app/data/Sync.kt:89-96`.
- **Missing integration:** Reconcile the local exam key after successful remote creation, as the activity-create path does.
- **Recommended fix:** Remove or re-key the local item after the controller returns its ID, preserving any intended local records.
- **Priority:** **Medium**.

#### A5. V2 answer saving and submission do not enforce the scheduled deadline

- **Role:** Student.
- **Status:** PARTIAL.
- **Expected:** Enforce the offline answering window and represent expired/late work consistently (`docs/HARDWARE_PROTOCOL.md:124-129`).
- **Actual:** Saving answers and submitting use the run/item state without checking the stored `deadlineAtMs`.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:268-289,296-327`.
- **Missing integration:** Deadline-aware editing/submission and explicit late/expired state.
- **Recommended fix:** Check the persisted run schedule during answer saves and submit, including safe policy for offline attempts.
- **Priority:** **Medium**.

#### A6. Submission retry can change bytes while reusing the same ID

- **Role:** Student.
- **Status:** PARTIAL.
- **Expected:** Retried upload reuses the same ID and byte-for-byte serialized content (`docs/HARDWARE_PROTOCOL.md:119-121`).
- **Actual:** `submit()` regenerates the package with a new `submittedAtMs` while reusing `submissionId`; the manifest/checksum can differ from an interrupted upload.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt:296-325`.
- **Missing integration:** Durable finalized payload bytes/timestamp for resumption.
- **Recommended fix:** Persist finalized submission bytes and CRC before upload and reuse them until the receipt is reconciled.
- **Priority:** **High**.

#### A7. Classroom creation disappears after the first room

- **Role:** Teacher.
- **Status:** PARTIAL.
- **Expected:** Create additional rooms within the supported maximum of four (`docs/HARDWARE_PROTOCOL.md:55`).
- **Actual:** “Create classroom” appears only for an empty classroom list. The populated-list branch has open/session actions but no create action.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/HardwareV2Screens.kt:351-398`.
- **Missing integration:** A create-room action in the populated state and handling for the four-room limit.
- **Recommended fix:** Keep the action available until the protocol limit is reached, with clear limit feedback.
- **Priority:** **Medium**.

#### A8. V2 activity package cannot carry question images

- **Role:** Teacher and student.
- **Status:** MISSING.
- **Expected:** Preserve and display image attachments when the protocol’s image-bearing activity package is used (`docs/HARDWARE_PROTOCOL.md:101-103`).
- **Actual:** `ActivityPackage` serializes question IDs, type, prompt, and options; its model has no image or asset representation.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ActivityPackage.kt:6-26,36-47`.
- **Missing integration:** Bounded image representation, integrity coverage, and student rendering.
- **Recommended fix:** Define and implement a bounded, checksummed asset representation, or reconcile the protocol’s stated image support with the actual product boundary.
- **Priority:** **Medium**.

#### A9. V1 session deletion and backup handoff are absent from Android

- **Role:** Teacher.
- **Status:** MISSING.
- **Expected:** Save a controller backup before acknowledging deletion; support recovery/cancellation (`docs/PROTOCOL.md:101-105`; `docs/SNTCH_USER_GUIDE.md:70,90`).
- **Actual:** The v1 Android API has no deletion/backup methods, and the session UI does not expose the documented deletion handoff.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ControllerApi.kt:62-128,143-205`; `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherSessionScreens.kt:171-197`.
- **Missing integration:** Delete/backup/ack/cancel endpoints and durable local backup handling.
- **Recommended fix:** Implement backup-before-ack and cancellation/recovery before presenting this documented workflow as available.
- **Priority:** **Medium**.

### UI, accounts, and navigation

#### U1. Registration data conflicts with approved native profile requirements

- **Role:** Teacher and student.
- **Status:** PARTIAL.
- **Expected:** Use role-specific academic ID and passcode; age and a separate username are not part of the approved native profile workflow unless requirements change (`DESIGN.md:70-75`).
- **Initial audit snapshot:** Registration collected age and username and persisted both in the local profile.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt:189-205,239-259,449-457`; `android/app/src/main/java/com/sntch/app/ui/Root.kt:1231-1240`; `android/app/src/main/java/com/sntch/app/data/Profiles.kt:45-46,64-65`.
- **Missing integration:** Reconciliation between the approved profile specification and registration/schema.
- **Recommended fix:** Remove those fields or formally update the approved profile requirements before treating them as required identity data.
- **Priority:** **Medium**.

#### U2. Returning local-profile users are not routed directly to profile unlock

- **Role:** Teacher and student.
- **Status:** PARTIAL.
- **Expected:** Detect a saved local profile at startup and route to its unlock/sign-in flow; avoid an unnecessary repeated role picker (`SNTCH_CONTEXT.md:117-127`).
- **Actual:** Without a controller token, startup returns to splash and then role/access selection. Local profiles are checked only after entering a role-specific login route.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/Root.kt:130-135,223-248,1025-1050`.
- **Missing integration:** Startup profile lookup and a profile-switch path for multiple profiles.
- **Recommended fix:** Route returning users to the appropriate local-profile unlock while retaining explicit role/profile switching.
- **Priority:** **Medium**.

#### U3. Teacher “Edit profile” does not edit the local profile

- **Role:** Teacher.
- **Status:** UI ONLY.
- **Expected:** Edit the signed-in local teacher’s profile and, where supported, photo/passcode.
- **Actual:** The route renders `TeacherAccountScreen`; “Edit profile” opens a notice directing the teacher to school IT. It has no local editing, photo, or passcode-change controls.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/Root.kt:780-788`; `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherRecordScreens.kt:356-375`.
- **Missing integration:** Teacher profile route to the local profile editor and local credential actions.
- **Recommended fix:** Connect the teacher route to the saved local profile editor, keeping external school-directory changes clearly separate.
- **Priority:** **Medium**.

#### U4. Terms are generic placeholder copy and acceptance is not persisted

- **Role:** Teacher and student.
- **Status:** PLACEHOLDER.
- **Expected:** Present approved terms and retain the accepted version/evidence when the product requires consent.
- **Actual:** Four generic clauses gate creation, but only a temporary registration draft flag is set. The saved profile has no terms version or timestamp. The HTML itself labels the terms draft as needing school-approved replacement.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt:136-154,288-306,357-360`; `android/app/src/main/java/com/sntch/app/ui/Root.kt:1244-1268`; `sntch-emerald-preview (1).html:503`.
- **Missing integration:** Approved terms content and durable acceptance metadata.
- **Recommended fix:** Replace with approved policy and persist version/timestamp if consent is required; otherwise label the current copy as draft.
- **Priority:** **Medium**.

#### U5. Profile-photo flow lacks camera capture and crop

- **Role:** Teacher and student.
- **Status:** PARTIAL.
- **Expected:** Camera/gallery selection, crop/confirmation, preview, replace, and remove (`SNTCH_CONTEXT.md:129`).
- **Actual:** Student registration/profile supports gallery picker, preview, replacement, and removal. No camera capture/crop exists; teacher profiles do not reach the local editor (U3).
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt:123-135,202-207,380-437`; `android/app/src/main/java/com/sntch/app/ui/AuthProfileV2.kt:73-108,129-173`.
- **Missing integration:** Camera and crop workflow, plus teacher access to profile-photo controls.
- **Recommended fix:** Add capture/crop confirmation and expose the same editor to teacher local profiles.
- **Priority:** **Medium**.

#### U6. Primary student join and HTTPS v2 admission are separate workflows

- **Role:** Student.
- **Status:** DISCONNECTED.
- **Expected:** Make the supported classroom invitation/admission path clear, including queue/approval and trusted returning-device behavior (`SNTCH_CONTEXT.md:145-166`).
- **Actual:** The primary join form calls legacy controller sign-in. HTTPS v2 admission is a separate button/route; the UI does not unify the two flows.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/student/JoinClassroomScreen.kt:69-80,144-146`; `android/app/src/main/java/com/sntch/app/ui/Root.kt:825-830`; `android/app/src/main/java/com/sntch/app/data/StudentRepository.kt:44-59`.
- **Missing integration:** One clearly identified production join route, or explicit labels and limitations for the two protocols.
- **Recommended fix:** Select the supported route and connect the primary QR/code flow to its admission/approval lifecycle, or clearly identify legacy join.
- **Priority:** **Medium**.

#### U7. First-load empty dashboards can be mistaken for confirmed empty data

- **Role:** Teacher and student.
- **Status:** PARTIAL.
- **Expected:** Distinguish loading, disconnected/not-yet-synced, and confirmed-empty states (`DESIGN.md:42-46`).
- **Actual:** Collections begin with `emptyList()` and screens immediately render empty states. The connection indicator exists, but empty content is not initially differentiated from confirmed empty data.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherHomeScreens.kt:90-95,143-162`; `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt:72-82,147-155`.
- **Missing integration:** First-load state and data-sync status in dashboard content.
- **Recommended fix:** Add loading and disconnected/not-synced states before showing a definitive empty state.
- **Priority:** **Low**.

### Hardware and software integration gaps

#### H1. Fixed commit retry limit rejects some valid maximum-size packages

- **Role:** Teacher distributing activities.
- **Status:** PARTIAL.
- **Expected:** Repeat commit while the controller reports `verifying`; contract verification processes at most eight chunks per call.
- **Actual:** The client permits 16 commit attempts. A 512 KiB package can contain 256 chunks and need 32 verification calls, so it can be rejected while still verifying.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/HardwareV2Repository.kt:426-435,528`; protocol transfer/chunk contract in `docs/HARDWARE_PROTOCOL.md`.
- **Missing integration:** Bounded retry logic based on manifest chunk count, deadline, and cancellation/backoff.
- **Recommended fix:** Continue verification for a contract-aligned bounded duration and handle transient errors without treating an intermediate `verifying` response as terminal.
- **Priority:** **High**.

#### H2. Queue wait timeout is shorter than the protocol wait budget

- **Role:** Student waiting for a transfer lease.
- **Status:** PARTIAL.
- **Expected:** Respect the documented ten-minute waiting budget and five simultaneous active leases.
- **Actual:** `awaitTransferLease()` defaults to 90 seconds and cancels the queue request on timeout; cancellation/other exceptions during polling do not reliably run the explicit cancel path.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/HardwareV2Repository.kt:323-339`; queue/lease contract in `docs/HARDWARE_PROTOCOL.md`.
- **Missing integration:** Contract-aligned timeout and cancellation-safe queue cleanup/resumption.
- **Recommended fix:** Align the wait policy to the protocol budget and clean up in a cancellation-safe path while preserving resumable state.
- **Priority:** **Medium**.

#### H3. Classroom QR parser does not accept the documented locator URI

- **Role:** Student.
- **Status:** PARTIAL.
- **Expected:** Accept `sntch://class/v2/<hardwareId>/<classroomCode>` as classroom locator, then obtain a separate installation-scoped enrollment grant.
- **Actual:** Scanner accepts a custom `SNTCH2|classroomId|grant` shape and describes the grant as the classroom invitation; a documented locator QR is rejected.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/HardwareV2Screens.kt:479-489,579-587,703-709`; contract in `docs/HARDWARE_PROTOCOL.md`.
- **Missing integration:** Locator parser and separate trusted grant handoff.
- **Recommended fix:** Support the documented URI and keep classroom discovery separate from enrollment authorization.
- **Priority:** **Medium**.

#### H4. Recovery labels wall-clock time as verified without a clock anchor

- **Role:** Teacher recovering a classroom after disconnect/restart.
- **Status:** PARTIAL.
- **Expected:** Use a same-installation verified time anchor and monotonic elapsed time; report `timeVerified:false` when reliability cannot be established (`docs/HARDWARE_PROTOCOL.md:159-169`).
- **Actual:** Manual UI recovery supplies `System.currentTimeMillis()` with `true`. No persisted anchor or monotonic calculation was found; heartbeat API is exposed but no heartbeat workflow is wired.
- **Evidence:** `android/app/src/main/java/com/sntch/app/ui/HardwareV2Screens.kt:393-397`; `android/app/src/main/java/com/sntch/app/data/HardwareV2Repository.kt:164-171`.
- **Missing integration:** Heartbeat/anchor persistence and verified elapsed-time computation.
- **Recommended fix:** Persist and validate a clock anchor; otherwise submit unverified recovery and show that uncertainty.
- **Priority:** **Medium**.

#### H5. Archived submissions cannot be reconciled from Android

- **Role:** Teacher.
- **Status:** MISSING.
- **Expected:** Retrieve and acknowledge archived submissions before another run replaces the active run (`docs/HARDWARE_PROTOCOL.md:70-74,131-133`).
- **Actual:** Current-run submission listing and package methods exist, but no archive list/read/ack API or repository workflow was found.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/V2Transport.kt:63-73`; `android/app/src/main/java/com/sntch/app/data/HardwareV2Api.kt:303-360`; `android/app/src/main/java/com/sntch/app/data/HardwareV2Repository.kt:273-279`.
- **Missing integration:** Archive retrieval and durable receipt reconciliation.
- **Recommended fix:** Add archive endpoints/workflow before replacing runs or claiming archive recovery is supported.
- **Priority:** **Medium**.

#### H6. V2 bearer tokens are stored in ordinary private preferences

- **Role:** Teacher and student.
- **Status:** PARTIAL.
- **Expected:** Protect bearer credentials with the platform’s secure storage, consistent with the app’s secure installation-secret handling.
- **Actual:** V2 teacher/student credentials are plain string values in app-private `SharedPreferences`; installation ID/key use `DeviceSecretStore`. App backup is disabled, which reduces but does not eliminate local exposure.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/AppPrefs.kt:67-82`; `android/app/src/main/java/com/sntch/app/data/DeviceSecretStore.kt:15-17`; backup disabled at `android/app/src/main/AndroidManifest.xml:18-22`.
- **Missing integration:** Keystore-backed storage and migration/removal of plaintext preference values.
- **Recommended fix:** Store V2 bearer material through the secure store and clear migrated preference values.
- **Priority:** **Medium**.

#### H7. Legacy authenticated HTTP path remains exposed alongside HTTPS v2

- **Role:** Teacher and student.
- **Status:** PARTIAL.
- **Expected:** Protect authenticated hardware operations in transit; v2 contract requires HTTPS identity verification. Legacy protocol is documented as retained for regression coverage.
- **Actual:** Legacy teacher/student sign-in and authenticated operations remain wired through `HttpURLConnection` against a configurable controller URL, while cleartext is allowed app-wide.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/ControllerApi.kt:43-53,143-161,209-229`; `android/app/src/main/AndroidManifest.xml:25-28`; `android/app/src/main/res/xml/network_security_config.xml:2-6`; routes in `android/app/src/main/java/com/sntch/app/ui/Root.kt:453-466,491-504`.
- **Missing integration:** Enforced TLS/pinning for production authenticated calls or strict isolation/deprecation of the legacy path.
- **Recommended fix:** Migrate production calls to the trusted HTTPS contract or isolate/deprecate legacy access; avoid global cleartext allowance if not required.
- **Priority:** **High**.

#### H8. Process-wide Wi-Fi binding conflicts with separate AI internet path

- **Role:** Teacher using AI while connected to controller Wi-Fi.
- **Status:** DISCONNECTED.
- **Expected:** Keep hardware traffic on the local controller path while AI uses validated internet Wi-Fi or explicitly opted-in cellular.
- **Actual:** `SessionWifiConnector` binds the entire app process to the SNTCH network; AI status checks active validated connectivity. With local-only AP active, the screen reports unavailable, and any future configured AI request would inherit process binding.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/SessionWifiConnector.kt:45-47`; `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherAiScreens.kt:131-137,348-358`.
- **Missing integration:** Scoped per-network routing for hardware and AI internet traffic.
- **Recommended fix:** Use per-network sockets or another scoped routing strategy before enabling AI requests while connected to controller Wi-Fi.
- **Priority:** **Medium**.

#### H9. Storage-health gating depends on an optional flag

- **Role:** Teacher using hardware without healthy microSD.
- **Status:** PARTIAL.
- **Expected:** Pairing-only access when required storage is unhealthy; classroom and submission actions require healthy storage.
- **Actual:** API parsing exposes `storageHealthy`, but the screen branches on optional `pairingOnly`. If storage is unhealthy and that extension is absent, classroom actions remain visible and fail later.
- **Evidence:** `android/app/src/main/java/com/sntch/app/data/HardwareV2Api.kt:97-99,131-145`; `android/app/src/main/java/com/sntch/app/ui/HardwareV2Screens.kt:125-132,309-315`; schema `docs/protocol/hardware-v2.schema.json:48-119`.
- **Missing integration:** Gate capabilities directly on required `storageHealthy == false`.
- **Recommended fix:** Derive pairing-only mode from storage health regardless of the optional flag and explain unavailable operations.
- **Priority:** **Medium**.

## Security and data integrity concerns

- **Credential exposure surface:** V2 bearer tokens are in ordinary private preferences (H6); legacy bearer-authenticated calls use cleartext HTTP while it is allowed app-wide (H7). The v2 API’s certificate pinning and hardware identity checks are a positive control, but do not protect the separate legacy path.
- **Receipt/data-loss risk:** Teacher collection reaches the final acknowledgment before merging into the grading store, and the acknowledgment currently uses the student credential (A2). Submission retries can alter bytes under a reused ID (A6); neither issue was exercised at runtime.
- **Transfer durability:** The fixed package commit limit (H1), short queue timeout and cancellation cleanup (H2), and missing archived-receipt reconciliation (H5) can interrupt delivery/recovery across supported workflows.
- **Integrity limits:** `StudentIntegrityMonitor` reports client lifecycle events as hints, not proof of misconduct (`Container.kt:115-145`). Static source does not establish strong anti-cheating guarantees.
- **Local-account controls:** Local profile verification uses a salted PBKDF2 verifier (`Profiles.kt:265-289`); the hardware admin account is a separate local UI gate and hardware operations still require provisioned trust/controller credentials (`BuiltInAdminAccount.kt:7-10`). Runtime resistance to device compromise was not assessed.

## Nonfunctional or disconnected controls and navigation

- **Teacher “Edit profile”:** Opens a notice, not an editor (`TeacherRecordScreens.kt:356-375`) — **UI ONLY**.
- **V2 grade destination:** Opens “V2 grading not yet implemented” despite an existing review screen (`Root.kt:704-710`; `TeacherGradingScreens.kt:303-402`) — **PLACEHOLDER**.
- **Primary student join vs HTTPS v2:** Both routes work as separate flows in source, but the primary code-join action does not enter v2 admission (`JoinClassroomScreen.kt:69-80,144-146`; `Root.kt:825-830`) — **DISCONNECTED**.
- **AI “Generate draft” and “Retry”:** These controls do not call the AI client; they display the configured-gateway-unavailable state and retain the draft locally (`TeacherAiScreens.kt:254-284`) — **PLACEHOLDER**, intentionally not a simulated success.
- **Second classroom creation:** The create button disappears once one classroom exists (`HardwareV2Screens.kt:351-398`) — **PARTIAL**.
- **Registration “accept terms”:** Gates account creation, but does not persist the accepted terms version or timestamp (`RegistrationWizardScreen.kt:288-306`; `Root.kt:1244-1268`) — **PLACEHOLDER**.
- **Local “Create profile”:** It creates a local profile, not a controller account or hardware session; those are separate routes. This is a product-boundary distinction, not a no-op (`Root.kt:434-450,506-530`; `DESIGN.md:65-67`).

## Documented limitations—not counted as defects

- V1 firmware’s activity endpoint stores metadata; v1 exam questions are limited to `mc` and `text` shapes (`docs/PROTOCOL.md:91-100`). The native v2 package also currently models `mc` and `text` only. Broader HTML question types, image examples, and generated AI questions are preview demonstrations, not established native requirements (`DESIGN.md:60-77`).
- V1 does not provide absolute due timestamps; sessions use durations (`docs/PROTOCOL.md:214-217`).
- V1 editing/duplication is explicitly described as unsupported by the controller (`TeacherLearningScreens.kt:644-648`).
- V1 firmware does not support manual points or written feedback (`TeacherLearningScreens.kt:430`; `TeacherGradingScreens.kt:227-232`).
- AI generation deliberately remains unavailable in this build; no gateway endpoint or credential ships in the app, and generated questions in the HTML preview are demonstrations (`AiGateway.kt:15-23`; `DESIGN.md:76-77`).

## Prioritized implementation roadmap

1. **High — Complete v2 student work and teacher receipt path:** Add student discovery/answer/submit screens; correct teacher acknowledgment credentials; persist finalized submission bytes for retry; route v2 grading to the implemented review screen.
2. **High — Make transfers reliable at supported limits:** Scale commit verification retries to package manifests, align queue wait/cancellation behavior with the contract, and reconcile archived receipts before run replacement.
3. **High — Bound legacy cleartext exposure:** Decide the production role of the legacy API and migrate authenticated operations to trusted HTTPS or isolate/deprecate the legacy path.
4. **Medium — Enforce run policy and recovery correctness:** Gate answer saves/submission by deadline, implement verified clock anchors/heartbeat, and gate classroom operations on storage health.
5. **Medium — Reconcile protocol and UI contracts:** Support the documented classroom locator QR, expose creation up to the four-room limit, and implement image-package support only if it remains an approved hardware requirement.
6. **Medium — Repair local account and data lifecycle:** Reconcile synced exam placeholders; use academic-ID-only local registration/sign-in; provide teacher local-profile editing and persist approved terms acceptance.
7. **Medium — Clarify and secure connectivity/account flows:** Separate or clearly label legacy versus v2 student join, review token storage, and implement AI gateway/network routing only when the service is provisioned and approved.
8. **Low — Improve perceived loading:** Distinguish first-load and disconnected dashboard states from confirmed empty data.

## Post-remediation status ledger — 2026-12-03

These are source-level resolutions only. “Implemented” means the relevant path is now connected in source; it does not imply runtime or device verification.

| Finding | Status | Resolution and files changed | Remaining dependency / later verification |
|---|---|---|---|
| A1 | IMPLEMENTED | Added student v2 discovery, rules/readiness, verified download, offline answer/review, safe exit and receipt UI; wired it from Activities. `ui/student/V2ActivityScreens.kt`, `ui/student/StudentScreens.kt`, `ui/Root.kt` | Verify admission, queue, download, save and submission on supported hardware; confirm readiness/rules behavior. |
| A2 | IMPLEMENTED | Final submission ACK now uses teacher authorization; local academic merge is written before final controller ACK. `data/HardwareV2Repository.kt`, `data/ActivityLifecycleRepository.kt` | Verify retries at each receipt boundary and teacher-only collection on hardware. |
| A3 | IMPLEMENTED | V2 grading route now opens the existing submission-review screen. `ui/Root.kt`, `ui/teacher/TeacherGradingScreens.kt` | Runtime navigation and local receipt rendering remain unverified. |
| A4 | IMPLEMENTED IN SOURCE | Successful exam sync removes the temporary local item after clearing its questions. `data/Sync.kt` | Existing uncommitted source already contains the reconciliation; verify against a controller sync. |
| A5 | PARTIAL | Answer edits are locked before start/after deadline; initial finalization is deadline-gated. `data/ActivityLifecycleRepository.kt`, `data/Db.kt`, `ui/student/V2ActivityScreens.kt` | Enforcement uses device wall clock; clock manipulation/reboot behavior is not trusted or runtime-verified. |
| A6 | IMPLEMENTED | Added non-destructive Room 6→7 migration storing immutable finalized payload bytes and timestamp; retries reuse them and the same submission ID. `data/Db.kt`, `data/ActivityLifecycleRepository.kt`, `ui/student/V2ActivityScreens.kt` | Verify interrupted uploads and the migrated-state recovery path. Older `uploading` rows without saved bytes are blocked from unsafe resend and need receipt reconciliation. |
| A7 | IMPLEMENTED IN SOURCE | Classroom creation remains available up to the protocol limit; storage-health gating is handled separately. `ui/HardwareV2Screens.kt` | Verify limit and controller responses on hardware. |
| A8 | PARTIAL — IMPLEMENTED IN SOURCE | Versioned `sntch.activity/2` packages now carry bounded JPEG/PNG/WebP payloads with required alt text while preserving media-free `/1`; teacher-selected media is kept locally and rendered from the verified offline student package. `data/ActivityPackage.kt`, `ui/teacher/TeacherLearningScreens.kt`, `ui/student/V2ActivityScreens.kt`, `data/ActivityLifecycleRepository.kt` | The current implementation rejects images over 128 KiB rather than compressing them, the complete package is capped at 512 KiB, and controller interoperability/large mixed-package behavior are unverified. |
| A9 | IMPLEMENTED IN SOURCE | Added delete/list/backup/ack/cancel API methods; verified controller backup is atomically saved under app-private files before ACK; pending operations can be retried or cancelled in the teacher Sessions screen. `data/ControllerApi.kt`, `data/TeacherRepository.kt`, `ui/ViewModels.kt`, `ui/teacher/TeacherSessionScreens.kt` | Verify backup preservation across process death, storage-full cancellation, retry, restore and controller firmware interoperability. |
| U1 | UPDATED TO ACADEMIC-ID-ONLY REQUIREMENT | Registration and local sign-in use the role-specific academic ID only. Legacy username storage remains for Room compatibility but is not collected, displayed, or accepted as an authentication alias. `ui/RegistrationWizardScreen.kt`, `ui/Root.kt`, `ui/AuthProfileV2.kt`, `data/Profiles.kt` | Verify form validation and academic-ID sign-in at runtime. |
| U2 | IMPLEMENTED IN SOURCE | Persisted last-local-role/academic-ID markers route returning users to local unlock without deleting profile records. `data/AppPrefs.kt`, `ui/Root.kt` | Verify cold start, sign-out, role switching and multiple-profile selection on device. |
| U3 | PARTIAL | Teacher account now opens the local profile editor, including photo and passcode controls. `ui/teacher/TeacherRecordScreens.kt`, `ui/Root.kt`, `ui/AuthProfileV2.kt` | General name/school-directory edits remain outside the current editor; verify lookup for legacy accounts with no local profile. |
| U4 | EXTERNALLY BLOCKED | Registration labels the current text as draft/not approved and does not claim legal consent or persist acceptance. `ui/RegistrationWizardScreen.kt` | Requires school-approved terms and a product decision on durable consent/versioning. |
| U5 | PARTIAL | Local profile editor supports camera/gallery selection, square crop preview, replace and remove; camera permission is requested in context. `ui/AuthProfileV2.kt` | Registration-time capture/crop and device permission/camera behavior remain unverified. |
| U6 | IMPLEMENTED IN SOURCE | V2 admission is presented as primary and legacy session-code join is labeled as a fallback. `ui/student/JoinClassroomScreen.kt` | Verify documented locator QR, grant handoff and return-join behavior on hardware. |
| U7 | IMPLEMENTED | Teacher/student dashboards now distinguish loading and disconnected/not-synced states from confirmed empty collections. `ui/teacher/TeacherHomeScreens.kt`, `ui/student/StudentScreens.kt` | Verify first-load transitions with slow/offline controller states. |
| H1 | IMPLEMENTED IN SOURCE | Commit polling is time-bounded with backoff and cancellation rather than a fixed 16-attempt limit. `data/HardwareV2Repository.kt` | Verify maximum-size package timing and transient controller failures. |
| H2 | IMPLEMENTED IN SOURCE | Transfer queue budget matches the ten-minute contract and cancellation cleanup is explicit. `data/HardwareV2Repository.kt` | Verify cancellation/reconnect behavior with multiple devices. |
| H3 | IMPLEMENTED IN SOURCE | Documented classroom locator parsing is separate from installation-scoped enrollment grant parsing. `ui/HardwareV2Screens.kt` | Verify actual QR fixtures and approval flow on hardware. |
| H4 | IMPLEMENTED IN SOURCE | Same-boot wall/monotonic anchors and heartbeat support recovery; absent/invalid anchors are reported unverified. `data/AppPrefs.kt`, `data/HardwareV2Repository.kt`, `ui/HardwareV2Screens.kt` | Verify reboot, clock-change and heartbeat-loss scenarios on hardware. |
| H5 | PARTIAL | Archive list/read/ack transport and repository methods with integrity checks were added. `data/V2Transport.kt`, `data/HardwareV2Api.kt`, `data/HardwareV2Repository.kt` | No complete user-facing reconciliation-before-run-replacement flow is connected yet; verify archive retention and recovery. |
| H6 | IMPLEMENTED IN SOURCE | V2 bearer values migrate lazily to Keystore-backed storage; plaintext preference values are removed only after secure write. `data/AppPrefs.kt`, `data/DeviceSecretStore.kt` | Verify upgrade, Keystore-unavailable and credential-recovery behavior on target Android versions. |
| H7 | PARTIAL | App-wide cleartext is disabled; legacy HTTP is limited to the local controller host. `AndroidManifest.xml`, `res/xml/network_security_config.xml`, `data/ControllerApi.kt` | V1 authenticated traffic remains cleartext on the local link until the legacy contract is retired or upgraded. |
| H8 | IMPLEMENTED IN SOURCE | Removed process-wide Wi-Fi binding; controller requests use the selected controller network while other requests retain the default route. `data/SessionWifiConnector.kt` | Verify simultaneous controller and validated-internet routing on supported Android devices. |
| H9 | IMPLEMENTED IN SOURCE | Unhealthy required storage forces pairing-only UI regardless of optional extension flags. `data/HardwareV2Api.kt`, `ui/HardwareV2Screens.kt` | Verify healthy/unhealthy controller states on both SD-backed and SD-less hardware. |

### Remediation verification boundary

- No app launch, test, Android build/APK, emulator, instrumentation, network request or hardware access was performed.
- A static `git diff --check` completed without whitespace errors. Agent 3 independently reports the same check; neither result is a compile or runtime validation.
- Runtime checks still need provisioned TLS trust and compatible hardware. In particular verify transfer cancellation/large commits, student download/readiness/submission, teacher receipt collection/retry, archived receipts, recovery clock behavior, storage-health gating, QR admission, session backup handoff, and simultaneous local-controller/internet routing.
- The AI gateway remains intentionally unavailable until an approved runtime endpoint and short-lived teacher authorization flow exist. No key or simulated generation was added.

## Static evidence limits and external dependencies

- No runtime behavior, Android OS permission prompt behavior, actual camera, device storage state, hardware protocol interoperability, transfer timing, or certificate provisioning was verified.
- V2 TLS and identity checks are identifiable in source; successful pairing still depends on a valid operator-provisioned trust bundle and reachable compatible hardware.
- AI generation requires a runtime gateway endpoint/session token; none is shipped or wired to the UI in the inspected source.
- These findings do not claim that external services/hardware are currently reachable or unavailable at runtime.

## Agent findings and implementation roles

- **Agent 1 — UI/accounts:** Updated registration, local sign-in labels, teacher profile entry, profile-photo editing, join labels, and dashboard loading states.
- **Agent 2 — Academic workflows:** Added student v2 activity and review UI, question reorder/duplicate/edit controls, and v2 grading route target. Media data/pipeline, session deletion API and retry-safe repository work required main-agent integration.
- **Agent 3 — Hardware/connectivity/security:** Updated transfer polling/queue cleanup, locator parsing, recovery clock support, archive APIs, token storage, legacy cleartext scoping, storage-health gating and network routing. AI remains unavailable pending provisioning.
- **Main agent:** Connected root navigation and account lifecycle, added immutable submission payload persistence/deadline checks, corrected receipt ordering, and implemented v1 session backup handoff. No runtime validation was performed.

## Inspected files

### Android application source

- `android/app/src/main/AndroidManifest.xml`
- `android/app/src/main/java/com/sntch/app/data/ActivityLifecycleRepository.kt`
- `android/app/src/main/java/com/sntch/app/data/ActivityPackage.kt`
- `android/app/src/main/java/com/sntch/app/data/AiGateway.kt`
- `android/app/src/main/java/com/sntch/app/data/AppPrefs.kt`
- `android/app/src/main/java/com/sntch/app/data/BuiltInAdminAccount.kt`
- `android/app/src/main/java/com/sntch/app/data/Container.kt`
- `android/app/src/main/java/com/sntch/app/data/ControllerApi.kt`
- `android/app/src/main/java/com/sntch/app/data/Db.kt`
- `android/app/src/main/java/com/sntch/app/data/DeviceSecretStore.kt`
- `android/app/src/main/java/com/sntch/app/data/Enrollment.kt`
- `android/app/src/main/java/com/sntch/app/data/HardwareV2Api.kt`
- `android/app/src/main/java/com/sntch/app/data/HardwareV2Repository.kt`
- `android/app/src/main/java/com/sntch/app/data/Profiles.kt`
- `android/app/src/main/java/com/sntch/app/data/SessionWifiConnector.kt`
- `android/app/src/main/java/com/sntch/app/data/StudentRepository.kt`
- `android/app/src/main/java/com/sntch/app/data/Sync.kt`
- `android/app/src/main/java/com/sntch/app/data/TeacherRepository.kt`
- `android/app/src/main/java/com/sntch/app/data/V2Transport.kt`
- `android/app/src/main/java/com/sntch/app/design/Components.kt`
- `android/app/src/main/java/com/sntch/app/ui/AuthProfileV2.kt`
- `android/app/src/main/java/com/sntch/app/ui/ControllerTrustSetupScreen.kt`
- `android/app/src/main/java/com/sntch/app/ui/Export.kt`
- `android/app/src/main/java/com/sntch/app/ui/HardwareAdminScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/HardwareV2Screens.kt`
- `android/app/src/main/java/com/sntch/app/ui/NotificationsScreen.kt`
- `android/app/src/main/java/com/sntch/app/ui/Qr.kt`
- `android/app/src/main/java/com/sntch/app/ui/RegistrationWizardScreen.kt`
- `android/app/src/main/java/com/sntch/app/ui/Root.kt`
- `android/app/src/main/java/com/sntch/app/ui/SharedScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/ViewModels.kt`
- `android/app/src/main/java/com/sntch/app/ui/student/JoinClassroomScreen.kt`
- `android/app/src/main/java/com/sntch/app/ui/student/StudentScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/student/V2ActivityScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherAiScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherClassroomScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherGradingScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherHomeScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherLearningScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherRecordScreens.kt`
- `android/app/src/main/java/com/sntch/app/ui/teacher/TeacherSessionScreens.kt`
- `android/app/src/main/res/xml/network_security_config.xml`

### Specifications and protocol references

- `AGENTS.md`
- `DESIGN.md`
- `SNTCH_CONTEXT.md`
- `sntch-emerald-preview (1).html`
- `user-resources/design-references/SNTCH_Approved_Final.html`
- `docs/PROTOCOL.md`
- `docs/HARDWARE_PROTOCOL.md`
- `docs/SNTCH_USER_GUIDE.md`
- `docs/protocol/hardware-v2.schema.json`
