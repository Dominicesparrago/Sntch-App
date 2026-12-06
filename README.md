# SNTCH — offline-first classroom controller

SNTCH is an offline-first classroom activity, attendance, examination and session system. The
selected hardware uses an **ESP-32U development board** and TFT. Teacher and student phones keep
academic packages and submissions in local Room databases; the ESP32 provides the local network and
a bounded, volatile relay. No internet, router, Raspberry Pi or cloud service is required.

The active source target is the relay-operational Option C firmware with HTTPS v2. It uses bounded
volatile metadata and a 10 KiB relay window; phone-to-phone transfers can be up to 512 KiB and move
in acknowledged chunks. Historical microSD source is not exposed as an active PlatformIO build
environment. Version `0.3.0-relay` compiles for ESP32-WROOM; supervised physical acceptance remains
pending, and no hardware has been accessed.

## Selected hardware

Use [Option C’s wiring diagram](hardware/wiring.html#phone-admin) and
[setup guide](docs/FIRMWARE.md) for the button-free ESP32 build. The firmware target is
`esp32_relay_operational`, now the PlatformIO default. It requires configured TLS material and
private build inputs. Attach a compatible external 2.4 GHz antenna before Wi-Fi use. Legacy Option
A/B and UNO source files are preserved in the Desktop `Sntch-NonOptionC` archive.

## Layout

```
firmware/                     Option C ESP32 PlatformIO target
  lib/sntch_core/             portable domain + HTTP/JSON API, no Arduino dependencies
  src/                        SoftAP, HTTPS glue, diagnostics
  phone_admin/                Option C TFT code and historical microSD adapter
  test/core_tests.cpp         native test suite for core + API
android/                      Android app (teacher + student roles in one APK)
  app/src/main/java/...       protocol client, repositories, Compose UI
  app/src/test/java/...       JVM tests against a loopback controller
tools/host_sim/               host HTTP server that runs the same core
tools/e2e_test.py             end-to-end HTTP test, including restart recovery
tools/capture_fixtures.py     records real controller payloads for the Android wire tests
explorer/                     separate Frame Atlas UI and local MCP bridge
user-resources/               non-runtime previews, prototype, and wiring reference
docs/                         architecture, protocol, firmware, Android, testing, status
```

**User guides:** [Visual offline guide](docs/SNTCH_VISUAL_USER_GUIDE.html) ·
[Markdown guide](docs/SNTCH_USER_GUIDE.md)

**Design references:** [Browser prototype](user-resources/prototypes/sntch-prototype.html) ·
[User resources index](user-resources/README.md)

`Freebuff Creation/` is not part of this implementation and was left untouched.

## Quick start

**Option C firmware:** Provision a unique TLS certificate and set the private build credentials.
The relay-operational target does not initialize or use microSD.

```bash
pio run -d firmware -e esp32_relay_operational
bash tools/hardware_v2_test.sh
bash "View Engine/run" --hardware
```

The View Engine runs the shared gateway and TFT renderer on loopback. Use the
[hardware protocol and fixtures](docs/HARDWARE_PROTOCOL.md) to integrate future clients.

**Android**:

```bash
export JAVA_HOME="C:/Program Files/Java/jdk-25"   # this machine's jdk-21 path is broken
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

**No hardware?** Run the simulator and the whole protocol end to end:

```bash
bash tools/native_build.sh          # builds the host simulator and runs the HTTP end-to-end suite
# or manually:
python tools/e2e_test.py            # 112 HTTP checks, including a restart

# Render the app's screens to PNGs without a phone or an emulator
bash tools/visual_test.sh           # android/app/build/screenshots/
```

The Android app can point at `http://<this-PC-IP>:8080` when the phone is on the same network
as the simulator, but the simulator is a test harness, not an access point. See
`docs/TESTING.md` §9 for what the off-device screenshots do and do not prove.

## Historical v1 verification

Current v2 results and physical acceptance gaps are in the [engineering report](docs/HARDWARE_STATUS.md).

| Item | Status |
|---|---|
| Portable core + API | implemented, compiled, 389 native checks passing |
| HTTP end-to-end teacher/student workflows | verified over real sockets, 112 checks, restart included |
| Relay-operational ESP32 firmware | Native relay routes pass host tests; embedded build blocked by missing private AP/PIN and TLS configuration; **no firmware image produced, not flashed or run on hardware** |
| Android app | Debug APK built; 141 JVM tests passing; **not installed on a device** |
| GitScribe MCP | unavailable in this environment; see `docs/STATUS.md` |

Known ceiling: the configured ESP32 access point supports up to 10 stations, so one controller can
serve about 8–10 simultaneously connected phones even though the data model holds 50 students.
`docs/FIRMWARE.md` explains the selected Option C build.

See `docs/STATUS.md` for the precise implemented/compiled/tested matrix and remaining work.
