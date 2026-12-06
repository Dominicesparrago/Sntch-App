# Architecture Cleanup Report

## Scope and safety baseline

The repository had extensive pre-existing work in its index and working tree when inspected:
modified Android/firmware/hardware/docs/tools files, deleted former Android files, a deleted visual
design page, and many newly added source/tool files. Those changes were treated as user work and
preserved. The cleanup did not reset, discard, or rewrite them.

Only organization/documentation and references required by moved reference files were changed.
Core application logic, visual styling, database schemas/data, API routes, firmware protocols,
hardware behavior, and dependencies were not changed.

## Findings

- The application source was already separated into meaningful Android, firmware, hardware, and
  tooling modules. In the current Android tree, data, design, shared UI, teacher UI, and student UI
  have separate packages; firmware already has a portable core and platform adapters.
- Standalone UI previews, a browser prototype, an image reference, a hardware simulator page, and a
  backup were mixed into the root or `dist/`. This obscured the boundary between runtime source,
  developer tooling, and user reference material.
- The browser prototype is a real development-time input to Frame Atlas (`vite.config.ts`, the
  prototype viewer, and source-reference metadata), so moving it without updating those consumers
  would break the tool.
- Repository descriptions referred to `sntch-visual-design.html`, which was already deleted in the
  pre-existing working tree. That file was not restored; references now point to the retained
  prototype where appropriate.
- The active system has no separate backend or central database: the controller owns shared
  classroom state, while Android Room is local cache/draft/outbox storage.
- Major module dependency direction is one-way (Android UI → app data/API; board adapters → portable
  core; host simulator → same core). No module-level circular dependency was identified.
- Existing generated/cached directories and delivery artifacts were present. They were not cleaned
  or overwritten. Their ownership and release/runtime role was not sufficiently clear for deletion
  or relocation.
- No dependency was confirmed redundant strongly enough to remove. Package manifests and imports
  are isolated by subsystem; a dedicated dependency analyzer/linter was not configured.

## Files reorganized

| Original path | New path | Reason |
| --- | --- | --- |
| `audit-preview.html` | `user-resources/ui-ux-previews/audit-preview.html` | Standalone audit/reference page, not a runtime entry point. Its source links were made relative to the new location. |
| `feature-map.html` | `user-resources/ui-ux-previews/feature-map.html` | Standalone browser feature map. |
| `dist/index.html` | `user-resources/ui-ux-previews/hardware-simulator.html` | Self-contained preview, not an application build output. |
| `dist/index.html.bak` | `user-resources/backups/hardware-simulator.html.bak` | Preserved prior preview backup; not deleted. |
| `preview.webp` | `user-resources/design-references/preview.webp` | Standalone image reference. |
| `sntch-prototype.html` | `user-resources/prototypes/sntch-prototype.html` | Non-runtime interactive prototype; Frame Atlas consumers were updated to its new path. |
| `wiring-option-a/wiring.txt` | `user-resources/hardware-blueprints/wiring-option-a.txt` | User wiring reference. The move preserves its pre-existing staged state. |

No file was permanently deleted. No empty resource categories were created.

## References and modules updated

- `explorer/vite.config.ts` now resolves the prototype and permits its development-time file access at
  the resource path.
- `explorer/src/Prototype.tsx`, its source-reference metadata, MCP test, and `explorer/README.md`
  now identify the relocated prototype.
- `README.md`, `docs/STATUS.md`, and the Android design-token comment no longer point at the absent
  visual-design HTML file. README and testing/status summaries now reflect the current native/E2E
  counts.
- `tools/native_build.sh`'s stale header comment now accurately describes its existing behavior;
  the portable core test command is documented separately.
- `user-resources/README.md` lists the moved items, purpose, and opening instructions.
- New root `ARCHITECTURE.md` describes current module boundaries, data flow, previous observed
  layout, and organization conventions.
- New root `REFACTOR_REPORT.md` records audit findings, moves, and validation.
- No production dependency, Gradle dependency, PlatformIO library, database schema, API contract, or
  firmware protocol was modified.

## Validation

Baseline checks were run before the moves and repeated after them. Both results match:

| Check | Baseline result |
| --- | --- |
| Native firmware core/API tests | 379 checks, 0 failures |
| Host simulator HTTP end-to-end suite, including restart recovery | 112 checks, 0 failures |

Builds were directed to disposable paths where possible to avoid overwriting existing ignored
screenshots, caches, or test data.

| Check | Result |
| --- | --- |
| Native core/API tests | **Passed after move:** 379 checks, 0 failures. |
| Host simulator HTTP end-to-end suite | **Passed after move:** 112 checks, 0 failures, including restart recovery. |
| Frame Atlas TypeScript checks | **Passed:** app and MCP TypeScript projects type-checked. |
| Frame Atlas production build | **Passed** to `/tmp`; Vite reported existing vendor annotation and large-chunk advisories. |
| Frame Atlas Playwright suite | **Passed:** 35 tests, 0 failures. |
| Android unit tests | **Blocked by environment:** the JDK is available, but no Android SDK, `ANDROID_HOME`, or `sdk.dir` is configured. |
| Physical ESP32, SD/TFT, Wi-Fi, and Android-device behavior | Not run; physical hardware/device validation is outside this host-only cleanup. |

## Remaining issues and recommendations

- Review the pre-existing broad working-tree changes separately before committing; they were not
  part of this cleanup and should not be attributed to it.
- `dist/` still contains previously tracked APK/firmware deliverables. It is intentionally retained
  until the release-artifact policy and consumers are confirmed.
- Legacy root-level sketches and generated build/test outputs remain untouched where their
  documented use or ownership is unresolved.
- The existing `docs/ARCHITECTURE.md` contains deeper firmware design detail; use it together with
  this repository-wide architecture map and the current hardware/configuration documentation.
- Run the documented hardware smoke tests before claiming physical firmware, SD, TFT, or Wi-Fi
  validation.
