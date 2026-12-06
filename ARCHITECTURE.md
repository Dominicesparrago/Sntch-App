# SNTCH System Architecture

This document describes the phone-local academic authority and ESP32 relay design now present in
the source tree. The current Android `2.0.7` debug APK and unit suite were verified, and firmware
host suites cover the relay/display logic. The `0.3.2-relay` operational PlatformIO build is blocked
because required build credentials were not securely configured in the environment. Physical
hardware was not accessed for this source iteration; see `PROGRESS.md` for prior historical device
records.

## System overview

SNTCH is an offline-first classroom system with no required cloud service or separate backend. In
the intended design, the teacher phone's Room database is authoritative for academic records, while
student phones persist their own activity, drafts, and finalized submissions. The ESP32 hosts the
local Wi-Fi network and HTTP/JSON relay; it is not an academic-record authority and must not persist
academic records in internal flash.

The ESP32 keeps only bounded volatile metadata and a 10 KiB relay window. Relay streams can be up
to 512 KiB, larger than RAM buffering, because producer and receiver phones transfer ordered chunks
with back-pressure. A reset discards metadata and in-flight data; each phone retains its own durable
package or submission in Room so it can retry. The active `esp32_relay_operational` source excludes
the microSD adapter; historical SD-backed source is not an active PlatformIO environment.

```text
INTENDED TARGET
Teacher phone: Teacher Room (authoritative academic records)
Student phone: Student Room (activity, drafts, finalized submissions)
       │                         │
       └──── local AP / HTTP relay┴──── ESP32
                                          └─ bounded, volatile transfer chunks only

IMPLEMENTED IN SOURCE (build verification pending)
Teacher Room ⇄ local Wi-Fi / HTTPS v2 ⇄ ESP32
Student Room ⇄ local Wi-Fi / HTTPS v2 ⇄ bounded volatile relay
                                      └─ volatile metadata only; no SD payload storage

Host tests and simulator ───────────────────→ same sntch_core
Frame Atlas (optional dev tool) ─────────────→ prototype/reference assets
```

There is no central SQL database, server-side web application, or cloud authentication service.
The repository selects the button-free relay-operational ESP32 target by default; no SD-backed
profile is exposed as an active build. Teacher internet access is separate from the ESP32 local access point:
the local AP serves classroom phone-to-controller communication and does not provide internet.

## Intended phone-local authority and relay behavior

- The teacher phone's Room database is the authoritative store for academic records. Student Room
  persists student activity, drafts, and finalized submissions on the student phone.
- The ESP32 is a local connectivity and transfer relay, not an academic database. It stores no
  academic records in internal flash. Any transfer buffering is limited to bounded, volatile
  chunks; a reset loses all in-flight relay state. Clients resume or retry from their phone-local
  state, rather than relying on controller recovery of those chunks.
- Teacher internet remains independent of the classroom local AP. Connecting to the local AP must
  not be documented as internet access or as a change to the teacher's internet connection.
- The source has a 48 KiB volatile metadata adapter, request/receipt bookkeeping, and HTTP v2 relay
  routes. Academic payloads are streamed from/to phone-local Room rather than written to controller
  storage. Embedded and Android builds remain the next validation gate.
- The target's proposed capacity constraints are 6 Wi-Fi associations, 5 active leases, 10 logical
  waiters, and 3 sockets. These constraints, including any changes to them, remain unvalidated on
  hardware; they are not evidence of tested capacity.

## Repository structure before this cleanup

The audit baseline already had a modular Android/firmware/tool layout, but also kept standalone
previews and a prototype at the repository root and mixed a simulator page with deliverable
artifacts under `dist/`.

```text
android/                         Android application and tests
docs/                            system, hardware, and user documentation
dist/                            APK and firmware deliverables; also preview HTML/backup
explorer/                        separate Frame Atlas application and MCP bridge
firmware/                        ESP32/UNO firmware, shared core, and tests
hardware/                        wiring pages, assets, and preview utilities
tools/                           builds, simulator, fixtures, and test helpers
wiring-option-a/wiring.txt       staged wiring reference
audit-preview.html               standalone audit preview
feature-map.html                 standalone feature-map preview
sntch-prototype.html             browser prototype consumed by Frame Atlas
preview.webp                     standalone visual reference
```

This is the observed working-tree organization at the start of the cleanup, not a claim about an
earlier Git revision. Numerous source files were already modified, staged, deleted, or untracked;
those existing changes were preserved.

## Improved organization

Runtime source remains in its existing subsystem directories. Non-runtime references now have a
separate home, and the Frame Atlas input path explicitly follows that move.

```text
android/
  app/src/main/java/com/sntch/app/
    data/                         protocol, local persistence, repositories, sync
    design/                       Compose design tokens and shared primitives
    ui/                           app shell, shared screens, view models
      student/                    student screens
      teacher/                    teacher screens
  app/src/test/                   Android tests and controller wire fixtures
docs/                             maintained system and user documentation
explorer/                         optional React/TypeScript Frame Atlas tool
firmware/
  include/                        board configuration and platform headers
  lib/sntch_core/                 portable classroom domain and API
  lib/sntch_panel/                reusable display/panel UI
  lib/sntch_qr/                    QR implementation
  phone_admin/                    ESP32 TFT and legacy SD adapter
  src/                            ESP32 boot, network, HTTP, and storage adapters
  test/                           core, firmware harnesses, and fixtures
  phone_admin/                    Option C TFT and microSD target
hardware/                          wiring diagrams and hardware-specific previews
tools/                             builds, native simulator, test and fixture utilities
user-resources/
  backups/                         preserved older simulator-preview backup
  design-references/               original standalone WebP reference
  prototypes/                      standalone SNTCH browser prototype
  ui-ux-previews/                  audit, feature-map, and hardware simulator previews
```

Legacy Option A/B and UNO firmware files and the Option A wiring note are preserved in the Desktop
`Sntch-NonOptionC` archive.
The active firmware build in this checkout is Option C; shared libraries and the hardware wiring
reference remain in the repository.

## Module responsibilities and dependencies

| Module | Responsibility and allowed dependencies |
| --- | --- |
| `firmware/lib/sntch_core` | Portable domain rules, JSON/API behavior, and storage interface. It must not depend on Android, Wi-Fi drivers, Arduino, or a particular filesystem. |
| `firmware/src` | Option C boot, access point, HTTP adapter, recovery, and diagnostics. It calls the core and platform APIs. |
| `firmware/phone_admin` | Option C display and SD-backed storage adapter. It implements interfaces consumed by firmware/core; it does not own classroom business rules. |
| `firmware/lib/sntch_panel`, `firmware/lib/sntch_qr`, `firmware/phone_admin` | Reusable panel/QR code and Option C display/storage adapters. |
| `tools/host_sim` | Host HTTP adapter using the same core as embedded firmware. It is a development/test service, not a production backend. |
| Android `data/` | Controller HTTP transport, wire/domain models, Room database, repositories, local preferences, and retry/outbox synchronization. |
| Android `ui/` and `design/` | Compose screens, state/view models, shared visual primitives, and design tokens. UI actions go through view models/repositories rather than calling firmware directly. |
| `explorer/` | Independent React/TypeScript interface-inspection tool and local MCP bridge. It imports the retained HTML prototype as a development fixture; it is not included in the Android APK or firmware image. |
| `hardware/` | Wiring and panel previews. These pages are engineering/reference tools, not controller-served application pages. |
| `tools/` | Explicit development, test, build, and fixture scripts. Scripts that reset their data directories must be run with disposable test data. |
| `user-resources/` | User-needed non-runtime reference material. It has no application runtime dependency except the deliberate Frame Atlas prototype fixture. |

The primary dependency direction is one-way:

```text
Android UI → Android data/repositories → HTTP API
ESP32 adapters → portable sntch_core → Storage interface
host simulator → portable sntch_core → host storage
Frame Atlas → standalone reference assets
```

The UI/data split and core/adapter split avoid a dependency cycle at the major-module level. No
additional framework or production dependency was introduced in this cleanup.

## Data flow

Source-level data flow (embedded build verification pending):

1. A teacher or student uses a Compose screen. A view model collects local Room flows and handles
   UI state.
2. The corresponding repository reads cached state and sends protocol requests through
   `ControllerApi` when the controller is reachable. Eligible deferred writes and student drafts
   are stored locally; the outbox worker retries queued operations without silently deleting
   rejected items.
3. Android connects over the controller's local Wi-Fi network. HTTPS v2 authenticates the teacher
   or participant and carries schedule metadata and relay chunks.
4. The core stores small session metadata in a bounded volatile adapter. Its relay applies chunk
   ordering, CRC checks, duplicate protection, and back-pressure without a `Storage` dependency.
5. Teachers and students retain academic package bytes in local Room; receivers save verified
   chunks locally before acknowledging them to the relay.
6. Native tests and the host simulator exercise core routes without physical hardware. They do not
   validate ESP32 RAM margins, TLS behavior on the board, Wi-Fi capacity, or power stability.

## Connection, scanning, and operational display states

- Android connection status probes the controller’s pinned HTTPS v2 identity and, when the active
  role has a saved v2 session, verifies that session over the same network-specific route. It does
  not infer controller availability from internet validation: the controller AP is local-only.
  Retry first repeats the secure check, then uses Android’s user-approved Wi-Fi request when needed.
- A lost `WifiNetworkSpecifier` network ends and unregisters that callback so Retry can create a
  fresh request. The reconnect PIN is memory-only, bounded to three automatic attempts, and is
  discarded on explicit disconnect or process death. Controller requests use a `Network` route;
  the app does not bind the global default network.
- The existing CameraX scanner keeps latest-frame analysis and adds tap AF/AE/AWB metering,
  visible focus feedback, supported flashlight/exposure controls, and timed recovery to automatic
  exposure/focus. Camera permission remains optional until scanning is requested.
- The controller TFT derives its operational phase from authenticated hardware status, storage,
  admission, run, and transfer facts. Wi-Fi association by itself does not reveal SESSION or
  ACTIVITY QRs. CONTROL remains a pairing invitation, not an administrator credential.
- An ACTIVITY v2 QR is the public locator
  `sntch://activity/v2/{hardwareId}/{classroomId}/{runId}/{activityId}`. It carries no authority.
  The student app validates the format and requests a fresh authenticated HTTPS run status for the
  signed-in student before opening the activity agreement. Acceptance is stored locally, scoped to
  profile/student/run/activity/rules version, before a relay request is made. A different rules
  version requires a new agreement; saved work remains profile-local.
- The firmware exposes a saturating, process-local run revision to order status snapshots. It is
  not persisted and restarts with the controller. Schedule phase changes are computed from time,
  so the revision does not itself tick at start/deadline boundaries. TFT activity publication also
  fails closed when the revision is absent, invalid, or older than an already observed revision.

## Configuration, builds, and validation boundaries

- Android configuration and dependency declarations live in `android/` Gradle files. Private
  release-signing values are external to source control.
- Firmware targets and compile-time board settings live in `firmware/platformio.ini` and
  `firmware/include/`. Private AP/PIN build values are supplied through the configured environment;
  they are not architecture-document values.
- Frame Atlas dependencies and scripts are isolated in `explorer/package.json`; no root npm
  workspace or cross-app dependency is required.
- Firmware, Android, and Frame Atlas have separate build outputs and dependency graphs. Generated
  output, dependency caches, and local data are not source modules.
- Host tests can validate the portable core and HTTP behavior. Actual Wi-Fi, SD, TFT, camera, and
  on-device Compose behavior require the corresponding physical device and are not inferred from a
  successful compile.

## Conventions and future feature guidance

- In the intended design, keep academic-record authority and business decisions with the teacher
  phone's Room-backed application; keep ESP32 core/adapters focused on local relay and protocol
  behavior. The current `sntch_core` still owns shared classroom rules and should not be mistaken
  for the target authority model.
- Keep Android transport/persistence in `data/`, screen state in view models, and rendering in
  `ui/` or shared `design/`. Add role-specific screens under `ui/student/` or `ui/teacher/`.
- Add protocol changes with core/API tests, captured wire fixtures, Android parsing tests, and
  simulator end-to-end coverage. Preserve endpoint and payload compatibility unless a versioned
  protocol change is explicitly intended.
- Give each hardware variant a named PlatformIO environment and a small adapter boundary; do not
  fork classroom rules for hardware-specific behavior.
- Keep tool-specific package manifests in their owning module. Do not add root dependencies for a
  single optional tool.
- Put required user guides in `docs/`. Put useful standalone mockups, backups, diagrams, and
  experiments in a populated `user-resources/` subfolder; do not move runtime inputs there without
  updating and validating all consumers.
- Use PascalCase for Kotlin types/files where established, lowercase underscore names for firmware
  C/C++ files, and keep each tool's existing TypeScript/HTML naming convention consistent.
