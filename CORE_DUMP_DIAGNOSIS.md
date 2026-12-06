# ESP32 core-dump warning and restart diagnosis

**Finding:** Older captures contain a flash core-dump checksum warning followed
by successful application startup. The v0.3.5 capture cannot establish whether
the controller restarted during the reported Android disconnect.

## What the saved hardware evidence shows

Reviewed the existing protected startup captures using counts of known markers
and numeric reset codes. The source files were preserved.

| Capture | Observed markers |
| --- | --- |
| v0.3.1 direct, 8 seconds | 15,158 copies of `try 0x4008059c`, one `esp_core_dump_flash` warning with `Image checksum='00000000'`, one application banner with reset reason `1` (`ESP_RST_POWERON`), one AP-up and one HTTPS-ready line. The separate nondirect capture is empty. |
| v0.3.2, 8 seconds | 14,966 copies of the same `try` line, one flash core-dump warning, one application banner with reset reason `1`, one AP-up and one HTTPS-ready line. |
| v0.3.5, 12 seconds | 419,984 identical HTTPS-ready lines (8,819,664 bytes). No application banner, reset code, AP-up line, or core-dump warning. |

None of these captures has a recognized panic, backtrace, task-watchdog or
interrupt-watchdog marker. At 115200 baud with 8N1 framing, a direct capture can
receive at most about 92 kB in 8 seconds or 138 kB in 12 seconds. All three
nonempty files exceed the relevant limit; the v0.3.5 file alone would take over
12 minutes at that rate. The repeated lines cannot be counted as independent
boot or service events, and the missing markers do not rule out a reset.
`PROGRESS.md` separately records an earlier reset reason `9`
(`ESP_RST_BROWNOUT`); no saved capture correlates that observation with the
reported disconnect.

## Flash dump interpretation

`firmware/platformio.ini` selects `esp32dev`, `espressif32@8.0.0` and
`huge_app.csv`. The existing protected v0.3.1, v0.3.2 and v0.3.5 package
partition binaries each contain a 64 KiB coredump partition at `0x3F0000`.
This verifies the packaged layouts; the flash contents were not read back.
The recorded image-map writes did not cover the coredump partition, so an older
invalid or incomplete dump could survive all three deployments. The checksum
warning does not identify when the dump was written, what invalidated it, or
whether a later crash occurred. The older captures show startup reaching AP and
HTTPS readiness after the warning. The Arduino `CORE_DEBUG_LEVEL` flag does not
configure ESP-IDF core-dump checking.

## Restart paths and diagnostic signals

- Normal AP association, HTTPS verification and pairing do not call
  `ESP.restart()` in the audited code. Network recovery retries unavailable
  services on the same boot. A lost connection alone cannot distinguish service
  recovery from a controller reset.
- The application's explicit `ESP.restart()` call follows a restart action
  accepted by either the authenticated administrator route or the
  authenticated teacher route. Shutdown instead enters standby. The command
  now logs `authorized restart` with the old boot ID before `ESP.restart()`.
- Brownout and power-glitch reset detection already hold Wi-Fi off for the
  current boot in the relay profile. Keep that protection enabled. A panic
  or a watchdog reset needs the current failure's serial output or reset
  code for attribution.

The instrumented source logs a fresh, nonpersistent `boot_id` and numeric and
named reset reason at startup. A first-loop sample and subsequent samples every
30 seconds include the same boot ID, uptime, free and minimum-ever free internal
heap, largest free internal heap block, loop-task stack high-water mark (minimum
free stack in bytes), and loop-task watchdog subscription status. Subscription
status says whether the loop task is monitored by the task watchdog; it does
not show whether the interrupt watchdog, idle tasks or HTTPS task are healthy.
A missing sample while the loop is blocked is possible.

The remaining evidence gap is one supervised, timestamped serial capture that
starts before phone association and runs through the failure and any next boot.
Check the capture byte rate and correlate the last and next boot IDs, uptime,
reset reasons and panic/watchdog markers with the phone's disconnect timestamp.
If flash diagnosis is required, compare the live partition table read-only with
the matching packaged `partitions.bin` and preserve the dump privately. No flash
erase is justified by this evidence. No live hardware, firmware build, or test
was used for this review.

## v0.3.6 supervised deployment attempt — 2026-12-04

The software package had eight previously verified checksums. No image was
written or verified on the controller. The exact identification command was:

`/home/glitchzph/.platformio/packages/tool-esptool/esptool --chip esp32 --port /dev/ttyUSB0 --baud 115200 --no-stub read-mac`

The USB bridge was detected, but the ROM-loader handshake did not complete.
Esptool exited `2` with `No more data to read from the serial port.` A following
passive 115200-baud capture yielded zero bytes in 10.01 seconds. No reset
reason, core-dump warning, boot ID, or application output was observed in this
attempt. Flashing, clean boot, and serial correlation with the reported
disconnect are all **PENDING**. The earlier warning has no new evidence
linking it to a current crash.

### Follow-up app-only write and captured startup

Exact successful write command:

`/home/glitchzph/.platformio/packages/tool-esptool/esptool --chip esp32 --port /dev/ttyUSB0 --baud 460800 --before default-reset --after hard-reset write-flash -z 0x10000 /home/glitchzph/.local/share/sntch-prototype-private/sntch-6809479c9de0/package-relay-operational-v0.3.6-20261204/firmware.bin`

Esptool verified the app image hash at `0x10000` (19.6 seconds write; 22.68
seconds overall). The core-dump partition was not written or erased. The
115200-baud capture opened before an RTS reset and collected 1,013 bytes in
18.01 seconds. It shows one `0.3.6-relay` banner, reset reason `1 (power_on)`,
boot ID `ca2227c6b174ad1d`, one ROM `try` marker, AP startup and `HTTPS ready`.
No core-dump, panic or watchdog marker was captured. **PASS** for the short
supervised startup observation only; this does not explain the old warning.

The next passive capture hit a 372,736-byte cap in 1.15 seconds, far exceeding
the UART's possible rate. It was excluded from conclusions. Sustained clean
boot and correlation with the original phone disconnect remain **PENDING**.
The exact selected serial lines and private report names are in the
[deployment handoff](SNTCH_V0_3_RELAY_DEPLOYMENT_HANDOFF.md).
