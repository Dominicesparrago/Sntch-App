# User Resources

This directory preserves useful material that is not needed by the SNTCH runtime. Previews and
references here are intentionally separate from Android and firmware source. Nothing in this
directory is packaged into the Android app or flashed to a controller.

## Contents

| Folder | Purpose | Current files |
| --- | --- | --- |
| `ui-ux-previews/` | Standalone pages for browsing design, features, and audit notes. | `audit-preview.html`, `feature-map.html`, `hardware-simulator.html` |
| `prototypes/` | Interactive browser mockups used for design reference and optional tooling. | `sntch-prototype.html` |
| `design-references/` | Static visual reference images. | `preview.webp` |
| `backups/` | Preserved earlier versions of user-facing previews. | `hardware-simulator.html.bak` |

Only categories with actual files are present. Add other categories (such as experiments, research,
or manual testing) when there is a real resource to place in them rather than creating empty
directories.

## Opening and using the files

- Open an HTML file in `ui-ux-previews/` directly in a browser. The pages are standalone; the audit
  preview's source links point back into the repository.
- Open `prototypes/sntch-prototype.html` in a browser to use the interactive mockup. Frame Atlas
  also imports this file as a development fixture; its build and reference paths point here.
- `design-references/preview.webp` can be opened by any image viewer that supports WebP.
- The Option A wiring note is preserved outside the checkout at
  `Desktop/Sntch-NonOptionC/user-resources/hardware-blueprints/wiring-option-a.txt`.
- `backups/hardware-simulator.html.bak` is an older snapshot, retained for reference. Rename a copy
  to `.html` if a browser does not open the `.bak` extension directly; the original is preserved.

These are reference materials, not maintained API or hardware specifications. Confirm details
against current firmware, wiring documentation, and protocol tests before using a preview to make
implementation decisions. Do not put credentials, private configuration, or classroom records in
this directory.
