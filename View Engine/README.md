# SNTCH View Engine

**Interactive System Preview, Desktop Simulation, Hardware Visualization, and Complete UI/UX Redesign Environment**

The View Engine is a comprehensive development tool for the SNTCH offline-first classroom system. It provides a unified interactive environment to visualize, simulate, debug, and redesign the entire system — from ESP32 firmware and hardware to Android applications and backend services.

## 🚀 Quick Start

### Linux / macOS
```bash
cd "View Engine"
./run                    # Full integration mode
./run --preview          # Static preview only
./run --hardware         # Option C hardware bench on localhost:8097
./run --software         # Software simulator focus
./run --debug            # Enable debug logging
./run --stop             # Stop all processes
```

### Option C hardware bench

From the repository root, run `bash "View Engine/run" --hardware` and open
`http://127.0.0.1:8097`. The launcher uses the installed C and C++ compilers and
OpenSSL development library. It runs in the foreground and stops with Ctrl+C.
Set `SNTCH_HARDWARE_SIM_PORT` to change the port or
`SNTCH_HARDWARE_SIM_DATA` to point at a separate, empty test workspace.
The default simulated card and teacher binding are stored in
`.build/hardware_bench/card`.

The simulated display comes from the firmware's C++ TFT renderer, with the
original artwork and QR encoder. The mock browser clients call the same v2
request handler as the ESP32. USB power, the teacher clock, AP reachability,
and microSD failures are simulated. Use fictional records. This loopback tool
uses HTTP and is for development. The ESP32 uses provisioned TLS.

Open **Developer animation inspector** to pick any of the 12 firmware expressions and play a
directed transition. It uses the same sprite, overlays, easing, and scanline renderer as the
automatic hardware view. The frame count and timing are host measurements with a fake TFT.
Return to automatic states to inspect display changes during the classroom workflow.
See the [animation report](../docs/HARDWARE_ANIMATION.md) and
[reported physical power wiring](../docs/HARDWARE_POWER.md).

Pair the mock teacher, open enrollment, and queue all 15 students. Publish a
sample activity, then complete a download and readiness check to see an
individual slot refill. The bench can interrupt a package between chunks,
advance the mock clock, and reboot the controller using the same simulated
card. Re-pair the mock teacher to test recovery after power loss.

The hardware bench also includes four **conceptual power architecture** diagrams
for supervisor review: reported Option C, an independent SD regulator branch, a
dedicated peripheral supply, and a documented ESP32 carrier candidate. These are
not wiring instructions or approval to power the assembly. See
`docs/HARDWARE_POWER_OPTIONS.md` for the evidence labels, cost references,
tradeoffs and acceptance requirements. The original Option C wiring diagram is
preserved.

Run `python3 tools/host_sim/bench_smoke.py http://127.0.0.1:8097` against a
separately launched bench with an empty test data directory to verify the
HTTP and TFT adapter. The script uses a different fictional teacher binding
from the browser client.

### Windows PowerShell
```powershell
cd "View Engine"
.\run.ps1                # Full integration mode
.\run.ps1 -Mode Hardware -Debug
.\run.ps1 -Stop
```

### Windows Command Prompt
```cmd
cd "View Engine"
run.bat                  # Full integration mode
run.bat --preview
run.bat --hardware --debug
run.bat --stop
```

The View Engine will be available at **http://localhost:8080**

### Compare approved HTML with native Android renders

After running the Android Compose screenshot test, open
`http://localhost:8080/frontend/applications/mobile-app/native-renders.html`. The page places Claude's
approved interactive HTML reference beside a selectable captured Compose screen. It identifies
Robolectric captures as static screenshots; they are not a live app session. The launch script
refreshes the screenshot copies when the Android screenshot directory exists. To export manually,
run `bash tools/export_native_renders.sh` from the repository root. The hardware administrator
screen is not yet implemented and is shown as unavailable in this inventory.

## 🏗️ Architecture

```
View Engine/
├── run / run.ps1 / run.bat     # Unified launchers
├── README.md                   # This file
├── config/                     # Configuration files
├── engine/                     # Core engine modules
│   ├── EventBus.js            # Central event system
│   ├── DebugConsole.js        # In-engine debugging console
│   └── SimulationEngine.js    # Core simulation coordinator
├── frontend/                   # Web-based frontend
│   ├── index.html             # Main desktop environment
│   ├── main.js                # Application entry point
│   ├── desktop/               # Desktop environment manager
│   ├── phone/                 # Mobile phone frame
│   ├── hardware/              # Hardware simulator (TFT, buttons, expressions)
│   ├── visualizations/        # Architecture, events, timeline
│   ├── simulations/           # Control center, integration
│   ├── design-system/         # Design tokens & variants
│   ├── design-variants/       # Design comparison tools
│   ├── mock-data/             # Mock data engine
│   └── assets/                # Static assets
├── backend/                    # Node.js backend (optional)
├── simulations/                # Simulation modules
│   ├── hardware/              # Hardware simulation
│   ├── software/              # Software simulation
│   ├── communication/         # Protocol simulation
│   └── integration/           # Cross-system integration
├── design-system/             # Centralized design tokens
├── design-variants/           # Alternative design concepts
├── mock-data/                 # Test data generators
├── adapters/                  # Firmware/software adapters
├── assets/                    # Images, fonts, icons
├── logs/                      # Runtime logs
└── tests/                     # Test suites
```

## 🎯 Features

### Interactive Desktop Environment
- Realistic desktop with wallpaper, icons, and taskbar
- Draggable, resizable windows with full window management
- Taskbar with running application indicators
- Keyboard shortcuts (Alt+Tab, Win+D, Escape)

### Mobile Application Integration
- Toggleable phone frame (372×790px, realistic device frame)
- Status bar, navigation bar, bottom sheets, toasts
- Touch/click interactions, keyboard navigation
- State preservation when minimized

### Hardware Simulation (ESP32 TFT)
- **160×128 TFT display** with pixel-perfect rendering
- **12 facial expressions** with smooth SDF-based morphing animations
- **Device menu system** (9 items: status, QR codes, session, storage, etc.)
- **QR code generator** (real, scannable QR codes)
- **Four hardware buttons** (Up, Down, Menu, Select) with press/hold/combo detection
- **Power management** (standby/wake with 3s hold, restart with 2.5s hold)
- **Simulation modes**: Demo playback, manual control, keyboard/mouse/touch

### Software Simulation (Android App)
- Complete teacher/student app flows
- Teacher: dashboard, classroom, attendance, learning, sessions, grading, records
- Student: dashboard, work, exams, results, profile
- Offline-first behavior with sync simulation
- Connection state management

### System Architecture Visualizer
- Interactive node/edge diagram of all system components
- **Component categories**: Hardware, Firmware, Network, Services, Database, Application, Tools
- **Connection types**: SPI, UART, HTTP/JSON, Wi-Fi, File I/O, DAO, Sync
- Live data flow particles on active connections
- Minimap, zoom/pan, search/filter, side panel details

### Live Event Inspector
- Real-time event stream with filtering
- Categories: Hardware, Software, Network, Database, Errors, Warnings
- Search, export, copy JSON, related events
- Sensitive data masking (passwords, tokens, PINs)

### Simulation Timeline
- Event timeline with category lanes
- Play/pause/step/restart controls
- Variable playback speed (0.25x–8x)
- Bookmarks, seek by click/drag
- Event triggering at timeline position

### Simulation Control Center
- **Predefined scenarios**: Normal, Startup, Device Connect, Session Lifecycle, Sync Recovery, Hardware Fault, Network Stress, Exam Flow, Attendance Flow
- **Hardware controls**: ESP32, TFT, SD card, Wi-Fi, UART, antenna signal
- **Network conditions**: Latency, packet loss, bandwidth, offline mode
- **Backend services**: API, database, auth with response times
- **Simulation settings**: Speed, deterministic mode, auto-run

### Design System & Comparison
- **Centralized tokens**: Colors, typography, spacing, radius, motion, shadows, glassmorphism recipes
- **4 design variants**: Original, Refined Original, Modern Redesign, Complete Reimagination
- **Interactive switcher** with live preview
- **Side-by-side comparison** across mobile, desktop, hardware views
- **Screenshot capture** for design evaluation

## 🔧 Launch Modes

| Mode | Description | Backend Required |
|------|-------------|------------------|
| `--preview` | Static HTML preview only | No |
| `--simulation` | Simulation engine with timeline/inspector | Optional |
| `--hardware` | Hardware simulator focus | No |
| `--software` | Software/app simulator focus | Optional |
| `--integration` | Full system (default) | Yes (Node.js) |
| `--debug` | Enable debug logging | Yes |

## 🌐 Supported Platforms

| Platform | Launcher | Backend | Notes |
|----------|----------|---------|-------|
| Linux | `./run` | Node.js | Full support |
| macOS | `./run` | Node.js | Full support |
| Windows | `run.bat` / `.\run.ps1` | Node.js | Full support |

## 📋 Requirements

### Minimum
- Modern web browser (Chrome 90+, Firefox 88+, Safari 14+, Edge 90+)
- No installation required for preview mode

### Full Integration
- **Node.js 18+** (for backend server)
- **Python 3.8+** (optional, for advanced simulation)

## 🎨 Design Compliance

The View Engine strictly follows the **SNTCH Design System** defined in `DESIGN.md`:
- **Color palette**: Forest Green brand (#14532D, #059669, #34D399)
- **Typography**: Roboto Condensed, 500 weight default
- **Spacing**: 4/8/12/16/24/32/48px scale
- **Radius**: 4/8/12/14/16/18/24/34/48px
- **Motion**: 120/180/260/340ms with cubic-bezier(0.16, 1, 0.3, 1)
- **Style**: Glassmorphism with frosted panels, backdrop blur, subtle borders

## 🔌 Extending the View Engine

### Adding New Applications
1. Create app folder in `frontend/applications/`
2. Register in `main.js` `registerApplications()`
3. Add desktop icon and taskbar button in `index.html`

### Adding Hardware Devices
1. Create simulator in `frontend/hardware/`
2. Follow `HardwareSimulator.js` pattern
3. Register in `main.js` and add to taskbar

### Adding Simulation Scenarios
1. Add to `SimulationControlCenter.js` `defineScenarios()`
2. Implement action handlers in `executeAction()`

### Adding Design Variants
1. Define tokens in `DesignTokenManager.js` `getVariantTokens()`
2. Add to `variants` array in `DesignComparison.js`

## 📝 Development

### Project Structure
- **ES Modules** for all JavaScript (`<script type="module">`)
- **CSS Custom Properties** for all design tokens
- **Event-driven architecture** via `EventBus`
- **No build step required** — runs directly in browser

### Debugging
- Open Debug Console from taskbar
- Commands: `help`, `events`, `state`, `sim`, `app`, `phone`, `hardware`, `design`
- JavaScript evaluation supported

### Logs
- Frontend: `logs/frontend.log`
- Backend: `logs/backend.log`
- Backend errors: `logs/backend.err`

## 🧪 Testing

```bash
# Run tests (when implemented)
cd "View Engine"
npm test              # Unit tests
npm run test:e2e      # End-to-end tests
npm run test:visual   # Visual regression tests
```

## 📚 Related Documentation

- **Root DESIGN.md** — Design system specification
- **Root ARCHITECTURE.md** — System architecture overview
- **Root README.md** — SNTCH project overview
- **docs/FIRMWARE.md** — ESP32 firmware documentation
- **docs/PROTOCOL.md** — Local HTTP/JSON protocol
- **docs/DUAL_HARDWARE.md** — Hardware wiring guides

## 🤝 Contributing

1. Follow the existing code style (ES Modules, CSS custom properties)
- Maintain DESIGN.md compliance
- Add tests for new features
- Update documentation

## 📄 License

Part of the SNTCH project. See root repository for license information.

---

**Built for the SNTCH offline-first classroom system** — *School Network for Teaching and Classroom Hub*
