# Option C phone-admin firmware

The maintained ESP-32U and ST7735 controller setup is in the
[Option C firmware guide](../../docs/FIRMWARE.md). The
[wiring diagram](../../hardware/wiring.html#phone-admin) shows the shared display wiring.

The relay-operational v2 firmware uses per-controller TLS provisioning, bounded volatile metadata
and a 10 KiB transfer window. Academic packages and submissions remain in the phones' Room
databases. The microSD adapter and its first-boot marker remain only as historical source and
regression fixtures; they are not included in the active operational firmware.

[Provision and build](../../docs/FIRMWARE.md#provision-and-build) describes build inputs.
Use the [hardware protocol](../../docs/HARDWARE_PROTOCOL.md) and
[app integration handoff](../../docs/APP_INTEGRATION_HANDOFF.md) for client development.

The temporary `esp32_sdless_test` build is a TFT-only development profile. It skips the SD mount,
uses no internal-flash substitute, and keeps Wi-Fi and all storage-dependent APIs disabled. See
[`HARDWARE_SDLESS_TEST.md`](../../docs/HARDWARE_SDLESS_TEST.md) for build, verification and
deployment limits. Legacy SD-based firmware configurations are not active PlatformIO environments.
