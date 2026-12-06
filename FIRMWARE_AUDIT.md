# SNTCH Firmware Audit

**Date:** 2026-12-03  
**Scope:** Maintained Option C firmware, firmware tests, and the HTTPS v2 communication boundary.
The firmware-specific review did not alter firmware sources. Android compatibility follow-up is
tracked separately below and in `PROGRESS.md`; credential/TLS contents and physical hardware were
not accessed.
One firmware-focused subagent provided a read-only review, and two agents made non-overlapping
documentation-only updates. This follow-up implements and host-tests scoped corrections; it does not
change the HTTPS v2 contract.

## Readiness summary

The portable gateway and the maintained Option C target have a well-defined HTTPS v2 contract that
matches the documented Android v2 operations for pairing, classrooms/admission, runs, package
transfer, receipts, recovery, and archive reconciliation. Firmware transports activity content as
opaque, bounded bytes, so image-bearing application packages need no firmware parser or route
change. Host coverage is broad; this follow-up reran the firmware suites and records the current
results below. Historical protocol-conformance evidence remains in
[HARDWARE_STATUS.md](docs/HARDWARE_STATUS.md).

This is **software/host readiness, not physical acceptance**. The current tree contains pre-existing
uncommitted firmware changes that this work preserved. Firmware-only local bench flashing is
permitted with a responsible adult or qualified hardware supervisor physically present, but this
does not constitute physical acceptance. Physical acceptance remains pending its documented,
qualified checks. For the current operational SD-less pairing-only
prototype, [`docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md`](docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md) is the
authoritative acceptance record; this audit provides no physical clearance. Its scope is distinct
from the maintained storage-enabled Option C firmware reviewed here and from the TFT-only,
unprovisioned test package. The checklist records current configuration separately from earlier
researcher-reported observations. microSD/storage acceptance is deferred for the intentionally
SD-less profile.

## Firmware TODO checklist

- [x] Review the current implementation and documented firmware limitations.
- [x] Compare firmware routes and response fields with the HTTPS v2 Android contract.
- [x] Verify firmware CONTROL and SESSION/classroom-locator QR roles; identify ACTIVITY as app-side.
- [x] Review opaque activity package handling and add an image-bearing byte-preservation/CRC test.
- [x] Test the activity size boundary: exactly 512 KiB accepted; 512 KiB + 1 rejected.
- [x] Review FCFS queue order, logical transfer leases, and participant capacities.
- [x] Verify idle timeout, FCFS promotion, explicit release/cancel, recovery reset, and absolute lease cap.
- [x] Review resumable package transfer, CRC verification, and receipt transitions.
- [x] Review archived-run/submission API and delivery/acknowledgment ordering.
- [x] Review teacher-anchored activity schedule and five-minute restart recovery.
- [x] Review storage-unavailable, pairing-only, and capability reporting.
- [x] Add a protected-key-only pairing/capability fallback after removable-storage failure; do not
  create a substitute HMAC key or use fallback to mask intact-card record corruption.
- [x] Show a generic storage-unavailable TFT diagnosis and make cold-start failure visible
  immediately. CONTROL QR is shown only in the explicit pairing-only profile.
- [x] Review TFT status, QR views, and mascot transition host coverage.
- [x] Rerun firmware host tests and perform a fresh isolated ESP32 compile using inert placeholders;
  the latter is toolchain evidence only, not a production/deployment artifact.
- [x] Assess protected production provisioning and identify image packaging requirements without
  reading or changing any protected values.
- [ ] Complete physical acceptance: outside this software/host audit; follow the authoritative
  [v1.0 acceptance checklist](docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md) and its evidence procedures.
  No physical clearance is given here.

## Android compatibility assessment

| Requirement | Firmware result |
|---|---|
| CONTROL QR | TFT shows `sntch://pair/v2/<hardwareId>/<invitation>` only while teacher pairing is needed. Invitation is short-lived; PIN and installation proof remain separate authenticated inputs. |
| SESSION QR | During enrollment TFT shows `sntch://class/v2/<hardwareId>/<classroomCode>`. This is a classroom locator, not an admission credential; student access requires a teacher-issued grant. |
| ACTIVITY QR | The legacy phone-admin panel offer path encodes the typed `SNTCHA|<code>` payload for its current live activity session (`firmware/src/panel_offers.h`). Firmware generates but does not interpret this payload; Android resolves it only to live activity work already joined by the signed-in student. It is distinct from both the CONTROL pairing URI and SESSION classroom locator/grant. |
| Wi-Fi setup | SD-less operational profile displays the WPA2 PIN as text, not a fourth QR. The normal Option C profile uses its provisioned passphrase. |
| Joined students | At most 15 authorized participants per classroom/run admission model. Readiness is separately capped at 15. |
| Transfer work | Five active student leases and ten waiting queue positions, ordered by insertion (FCFS). One student may have only one queue purpose at a time. |
| Teacher connection | Teacher auth is independent of logical leases. The AP allows six radio associations and advertises `teacherAssociationReserved:false`; the teacher is **not** guaranteed a reserved radio association. |
| Offline answering | Firmware stores schedule/readiness/package state and transports opaque bytes. It does not render questions, persist phone drafts, grade, or enforce the student's offline editing deadline; those are Android responsibilities. |
| Transfer completion | Client resumes at persisted `nextChunk`, retries identical bytes/IDs, polls commit while verifying, and checks chunk and package CRCs. Transport authenticity comes from TLS, not CRC. |
| Receipts | Activity download acknowledgment, exact run/rules readiness, hardware submission `persisted`, teacher `delivered`, and teacher `acknowledged` are distinct states. |
| Recovery | A persisted teacher heartbeat anchors a five-minute recovery deadline. A verified monotonic teacher clock is required after restart; failed/unverifiable recovery expires and requires fresh pairing. |
| Storage/capabilities | `capabilities` reports `storageHealthy`, `pairingOnly`, participant/slot counts, and package bounds when the gateway is available. Pairing-only reports storage unavailable and limits routes. |

The AP's **six associations** are a radio limit, not the transfer queue. Since the teacher
association is not reserved, do not promise fifteen simultaneously connected phones or assume a
waiting lease means a phone remains associated. The documented fallback is controlled association
rotation; keep the teacher connected when practical and have students release/retry their radio
association as directed. Android should distinguish admission/lease state from Wi-Fi association
state and preserve local work across reconnects.

## Package format, integrity, and archive findings

- Firmware accepts opaque activities up to **512 KiB**, submissions up to **64 KiB**, in **2 KiB**
  decoded chunks. It does not inspect the inner `sntch.activity/1` or `/2` JSON or base64 image
  fields. A complete image package is compatible if its UTF-8 encoded bytes stay within 512 KiB.
- Manifests are immutable. Chunks must be ordered, retries of identical chunks are idempotent,
  changed duplicates conflict, and resume starts at `nextChunk`. Commit verifies up to eight saved
  chunks per call and returns `202` until whole-package CRC-32 matches.
- Student activity acknowledgment is CRC-bound. Student submission upload needs its original
  `runId`; one submission ID is reserved per participant/run. Teacher delivery must precede final
  acknowledgment. The controller keeps those phases separate and retries are state-idempotent.
- A completed run is archived when a subsequent run replaces it. Teacher-only routes list archived
  receipts, return manifests/chunks, and support delivery/ack reconciliation. The archive holds up
  to 32 runs. Run replacement is rejected until the current run is explicitly completed.
- Android must retain and verify package bytes locally before recording delivery, merge its local
  academic record before final ACK, and not claim that older clients can decode `/2`. Firmware has
  no inner-schema/version negotiation and cannot enforce a minimum Android version.

## Clock and recovery findings

- The controller has no RTC. Teacher heartbeat time establishes a wall-time estimate anchored to
  monotonic uptime. Run phase and start checks use that estimate; without it, the run does not
  appear started and student uploads are not authorized.
- `PUT /run` requires a future schedule within the supported 24-hour bounds. Schedule/run identity
  is immutable. The firmware does not automatically complete a run at the deadline; the teacher
  completes it explicitly.
- Firmware gates a new submission upload on run start but accepts a late upload in the current run.
  The offline answering window is an Android policy; this split is documented and must remain
  explicit in student UI and workflow.
- The recovery marker stores a five-minute deadline from the last persisted heartbeat. Checkpoints
  are coalesced (normally 15 seconds), so the usable interval after disconnection can be shorter
  than five minutes. Failed/false time verification expires the interrupted session; firmware cannot
  measure time while powered off.

## Storage, pairing-only, and display findings

- Normal Option C startup needs healthy microSD and initialized trust storage. If removable-card
  startup fails, HTTPS pairing-only capabilities are possible only when the existing protected
  digest key and pairing identity load from internal trust storage, and provisioned TLS is available.
  This fallback loads the existing key; it does not create a replacement. If trust cannot load, TLS
  is absent, or records on an intact card fail to parse or are corrupt, startup stays fail-closed.
  Android then has no received capability (`unknown`), not a fabricated `storageHealthy:false`.
- Explicit pairing-only mode reports `storageHealthy:false` and `pairingOnly:true`; classroom and
  storage operations remain unavailable. Its `used=0` and `total=0` diagnostics do not mean healthy,
  empty storage. The TFT shows a CONTROL pairing QR when an invitation is available and identifies
  pairing-only/storage unavailable; classroom data is unavailable in this mode.
- TFT storage errors use the generic `STORAGE UNAVAILABLE` message. Host renderer coverage checks QR
  quiet zones, invitation replacement/removal, status changes, queued mascot/expression transitions,
  and blend frames. These host checks do not establish physical visibility, scan reliability, or
  animation timing.
- Brownout behavior remains enabled in the operational profile: after a brownout/power-glitch reset,
  Wi-Fi stays off for that boot. It was not altered or exercised on physical hardware.

## Host-test and build evidence

Freshly rerun for this follow-up:

- `bash tools/hardware_v2_test.sh`: **1,805 checks passed** (355 admission, 238 package/recovery,
  823 gateway, and 389 legacy core checks). New checks cover the opaque image-bearing package
  round-trip and integrity, plus acceptance at 512 KiB and rejection above the limit.
- Isolated phone-admin host harness: passed panel generation validation, 132 directed mascot
  expression endpoints, QR pixels, pairing-only/storage/recovery states, and fake microSD
  staging/recovery/capacity checks. A unique temporary output directory preserved existing
  `.build/phone_admin` artifacts.
- Fresh `esp32_phone_admin` PlatformIO compile: **success**, one job, isolated temporary build dir.
  It used inert documented AP/PIN placeholders and no production TLS header/provisioning. Its
  temporary artifact was removed; this is toolchain evidence only, **not a deployable image**.

Previously recorded, not rerun: protocol conformance reports **47 route definitions, 20 fixtures,
and 208 gateway success responses** matching documented schemas.

## Remaining firmware limitations and integration changes

1. **Physical radio capacity:** six AP associations are independent of five leases and ten waiters;
   the teacher association is not reserved. Android/operator flow must manage association rotation
   rather than equating a queue position with a live Wi-Fi connection.
2. **Storage failure visibility:** on normal cold-start SD failure, HTTPS capabilities may be
   unavailable. Android should show an unreachable/storage-unknown state rather than infer
   `storageHealthy:false` unless it received that capability. Pairing-only mode does report the
   explicit false flag.
3. **Clock authority:** no RTC exists. Android must maintain a verified teacher clock anchor across
   app restart, use monotonic elapsed time, and surface uncertainty rather than silently trusting a
   wall-clock jump. Offline deadline enforcement remains client-side.
4. **Mixed application versions:** firmware does not know whether an admitted student client
   supports activity format `/2`; Android needs a rollout/minimum-version policy before image
   packages are used in mixed-version classrooms.
5. **Legacy v1 records:** v2 firmware retains existing v1 card files but does not convert them;
   automatic migration or reconciliation is not implemented. Preserve backups and do not discard
   legacy records. Use a compatible legacy firmware/client to access them, or proceed only with an
   explicitly planned migration.
6. **Production provisioning:** a deployable package needs per-controller TLS certificate/private
   key material and the corresponding trusted anchor provisioned to authorized clients out of band.
   The certificate SAN must include the controller's AP address. The private key is embedded in
   the generated image, so protect that image as sensitive material. Provision a unique production
   WPA2 passphrase and teacher PIN; an optional distinct 64-character administrator key enables
   hardware-only diagnostics and power commands. The build also requires the generated local TLS
    header and the `SNTCH_AP_PASSWORD` and `SNTCH_TEACHER_PIN` inputs (plus
    `SNTCH_HARDWARE_ADMIN_KEY` if using that option). Missing production provisioning is distinct
    from a disposable toolchain compile: a compile without the local TLS header may check the
    toolchain, but leaves HTTPS/AP services disabled and is not a deployable flash artifact. A
    metadata-only check found the expected Git-ignored TLS header at
    `firmware/include/sntch_tls_material.local.h` with mode `0600`. AP/PIN/admin inputs are not
    present in the current shell; no protected values or header contents were read, and no
    credentials were regenerated. The external operator inventory path remains unidentified.
7. **Physical acceptance:** carrier/TFT electrical compatibility, supply margins, radio/TLS load,
   real QR scanning, display readability/timing, and power-loss/card recovery have not been
   physically accepted by this audit. For current SD-less prototype acceptance, use the
   [authoritative v1.0 acceptance checklist](docs/SNTCH_V1_ACCEPTANCE_CHECKLIST.md), including its
   linked [physical acceptance](docs/HARDWARE_ACCEPTANCE.md),
   [power/SPI](docs/HARDWARE_POWER.md), [TLS](docs/HARDWARE_TLS.md), and
    [deployment](docs/HARDWARE_DEPLOYMENT.md) evidence procedures. Preserve brownout protection and
    TLS fail-closed behavior. Bench flashing does not waive or complete those
    acceptance checks; do not claim live operation as accepted before the
    checklist evidence is recorded. A supervised v0.3.5-relay firmware-only
    bench flash was completed on 2026-12-04; see
    [`SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md`](SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md)
    for the exact commands and partial serial observations. Physical acceptance
    remains **PENDING**. microSD acceptance remains deferred for the
    intentionally SD-less profile; the TFT-only preview package is separate
    and is not the operational pairing profile.

This follow-up modified firmware startup/status/UI and firmware host tests, and added
`FIRMWARE_AUDIT.md`. It did not modify Android files, credentials, TLS provisioning material, or
physical hardware.
