/**
 * SimulationControlCenter — Centralized simulation configuration and scenario management
 */

export class SimulationControlCenter {
  constructor(state, eventBus, simulationEngine) {
    this.state = state;
    this.eventBus = eventBus;
    this.simulationEngine = simulationEngine;
    this.windowRef = null;
    this.scenarios = this.defineScenarios();
    this.activeScenario = null;

    // Simulation state
    this.simState = {
      hardware: {
        esp32: { online: true, storage: 'ok', wifi: 'ok', uart: 'ok' },
        tft: { online: true },
        sdcard: { online: true, space: '1.2 GB free' },
        antenna: { connected: true, signal: -54 }
      },
      network: {
        latency: 0,
        packetLoss: 0,
        bandwidth: 'unlimited',
        offline: false
      },
      backend: {
        api: { online: true, responseTime: 50 },
        database: { online: true, space: '42% used' },
        auth: { online: true }
      },
      simulation: {
        speed: 1,
        autoRun: false,
        deterministic: true
      }
    };
  }

  defineScenarios() {
    return [
      {
        id: 'normal',
        name: 'Normal Operation',
        description: 'All systems operational, typical classroom usage',
        icon: 'check-circle',
        config: {}
      },
      {
        id: 'startup',
        name: 'System Startup',
        description: 'ESP32 boot, Wi-Fi AP start, storage mount, API ready',
        icon: 'power',
        config: {
          hardware: { esp32: { online: false }, tft: { online: false }, sdcard: { online: false } },
          sequence: [
            { delay: 0, action: 'esp32_power_on' },
            { delay: 500, action: 'tft_init' },
            { delay: 1000, action: 'sdcard_mount' },
            { delay: 1500, action: 'wifi_ap_start' },
            { delay: 2000, action: 'api_ready' }
          ]
        }
      },
      {
        id: 'device_connect',
        name: 'Device Connection',
        description: 'Teacher phone connects, scans QR, authenticates',
        icon: 'smartphone',
        config: {
          sequence: [
            { delay: 0, action: 'phone_wifi_scan' },
            { delay: 1000, action: 'phone_connect_ap' },
            { delay: 2000, action: 'phone_scan_qr' },
            { delay: 3000, action: 'teacher_login' },
            { delay: 4000, action: 'sync_state' }
          ]
        }
      },
      {
        id: 'session_lifecycle',
        name: 'Session Lifecycle',
        description: 'Create, start, pause, resume, end session with students',
        icon: 'play-circle',
        config: {
          sequence: [
            { delay: 0, action: 'create_activity' },
            { delay: 1000, action: 'publish_activity' },
            { delay: 2000, action: 'create_session' },
            { delay: 3000, action: 'start_session' },
            { delay: 5000, action: 'students_join' },
            { delay: 8000, action: 'pause_session' },
            { delay: 10000, action: 'resume_session' },
            { delay: 15000, action: 'end_session' }
          ]
        }
      },
      {
        id: 'sync_recovery',
        name: 'Sync & Recovery',
        description: 'Offline drafts, connection loss, reconnection, sync',
        icon: 'refresh-cw',
        config: {
          sequence: [
            { delay: 0, action: 'student_offline_draft' },
            { delay: 2000, action: 'connection_lost' },
            { delay: 4000, action: 'student_continues_offline' },
            { delay: 6000, action: 'connection_restored' },
            { delay: 7000, action: 'auto_sync' },
            { delay: 8000, action: 'conflict_resolution' }
          ]
        }
      },
      {
        id: 'hardware_fault',
        name: 'Hardware Fault Injection',
        description: 'SD card failure, Wi-Fi dropout, UART errors, brownout',
        icon: 'alert-triangle',
        config: {
          hardware: {
            sdcard: { online: false, error: 'MOUNT_FAILED' },
            wifi: { online: false, error: 'AP_FAILED' },
            uart: { online: false, error: 'TIMEOUT' }
          }
        }
      },
      {
        id: 'network_stress',
        name: 'Network Stress Test',
        description: 'High latency, packet loss, bandwidth limits, 10 clients',
        icon: 'wifi',
        config: {
          network: {
            latency: 200,
            packetLoss: 0.1,
            bandwidth: '1 Mbps',
            clients: 10
          }
        }
      },
      {
        id: 'exam_flow',
        name: 'Complete Exam Flow',
        description: 'Teacher creates exam → Students take exam → Auto-grade → Results',
        icon: 'clipboard',
        config: {
          sequence: [
            { delay: 0, action: 'create_exam' },
            { delay: 1000, action: 'publish_exam' },
            { delay: 2000, action: 'start_exam_session' },
            { delay: 3000, action: 'students_join_exam' },
            { delay: 5000, action: 'students_answer' },
            { delay: 15000, action: 'exam_timeout' },
            { delay: 16000, action: 'auto_grade' },
            { delay: 17000, action: 'teacher_review' },
            { delay: 18000, action: 'release_results' }
          ]
        }
      },
      {
        id: 'attendance_flow',
        name: 'Attendance Flow',
        description: 'Teacher takes attendance, mark all, individual marks, save',
        icon: 'user-check',
        config: {
          sequence: [
            { delay: 0, action: 'open_attendance' },
            { delay: 1000, action: 'mark_all_present' },
            { delay: 2000, action: 'adjust_individual' },
            { delay: 3000, action: 'save_attendance' },
            { delay: 4000, action: 'view_reports' }
          ]
        }
      },
      {
        id: 'custom',
        name: 'Custom Scenario',
        description: 'Build your own scenario with custom parameters',
        icon: 'settings',
        config: {}
      }
    ];
  }

  createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = 'control-center';
    windowEl.style.width = '480px';
    windowEl.style.height = '700px';
    windowEl.style.left = '800px';
    windowEl.style.top = '50px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="3"/><path d="M12 1v2"/><path d="M12 21v2"/><path d="M4.22 4.22l1.42 1.42"/><path d="M18.36 18.36l1.42 1.42"/><path d="M1 12h2"/><path d="M21 12h2"/><path d="M4.22 19.78l1.42-1.42"/><path d="M18.36 5.64l1.42-1.42"/></svg>
          Simulation Control Center
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg></button>
          <button class="window-control close" title="Close"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
        </div>
      </div>
      <div class="window-content" style="padding: 0; overflow: auto; max-height: 100%;">
        <!-- Quick Actions -->
        <div class="control-section" style="padding: var(--space-md); border-bottom: 1px solid var(--color-line);">
          <h4 class="control-section-title">Quick Actions</h4>
          <div style="display: flex; flex-direction: column; gap: 8px;">
            <button class="btn btn-sm" id="btnResetSim" style="text-align: left;">Reset Simulation</button>
            <button class="btn btn-sm" id="btnClearEvents" style="text-align: left;">Clear Event Log</button>
            <button class="btn btn-sm" id="btnExportState" style="text-align: left;">Export State</button>
            <button class="btn btn-sm" id="btnImportState" style="text-align: left;">Import State</button>
          </div>
        </div>

        <!-- Predefined Scenarios -->
        <div class="control-section" style="padding: var(--space-md); border-bottom: 1px solid var(--color-line);">
          <h4 class="control-section-title">Predefined Scenarios</h4>
          <div id="scenarioList" style="display: flex; flex-direction: column; gap: 6px;"></div>
        </div>

        <!-- Hardware Controls -->
        <div class="control-section" style="padding: var(--space-md); border-bottom: 1px solid var(--color-line);">
          <h4 class="control-section-title">Hardware Simulation</h4>
          <div id="hardwareControls"></div>
        </div>

        <!-- Network Conditions -->
        <div class="control-section" style="padding: var(--space-md); border-bottom: 1px solid var(--color-line);">
          <h4 class="control-section-title">Network Conditions</h4>
          <div id="networkControls"></div>
        </div>

        <!-- Backend Services -->
        <div class="control-section" style="padding: var(--space-md); border-bottom: 1px solid var(--color-line);">
          <h4 class="control-section-title">Backend Services</h4>
          <div id="backendControls"></div>
        </div>

        <!-- Simulation Settings -->
        <div class="control-section" style="padding: var(--space-md);">
          <h4 class="control-section-title">Simulation Settings</h4>
          <div id="simSettings"></div>
        </div>
      </div>
    `;

    this.windowRef = windowEl;
    this.setupControls();
    this.renderScenarios();
    this.renderHardwareControls();
    this.renderNetworkControls();
    this.renderBackendControls();
    this.renderSimSettings();
    this.setupEvents();

    return windowEl;
  }

  setupControls() {
    // Will be populated by render methods
  }

  setupEvents() {
    const w = this.windowRef;

    w.querySelector('#btnResetSim').addEventListener('click', () => this.resetSimulation());
    w.querySelector('#btnClearEvents').addEventListener('click', () => this.eventBus.emit('console:clear', {}));
    w.querySelector('#btnExportState').addEventListener('click', () => this.exportState());
    w.querySelector('#btnImportState').addEventListener('click', () => this.importState());
  }

  renderScenarios() {
    const container = this.windowRef.querySelector('#scenarioList');
    container.innerHTML = this.scenarios.map(scenario => `
      <button class="scenario-btn ${this.activeScenario === scenario.id ? 'active' : ''}" data-scenario="${scenario.id}" style="text-align: left;">
        <div style="display: flex; align-items: center; gap: 8px;">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" style="width: 16px; height: 16px; color: var(--color-primary);">${this.getScenarioIcon(scenario.icon)}</svg>
          <div>
            <div style="font-weight: 600; font-size: 13px;">${scenario.name}</div>
            <div style="font-size: 11px; color: var(--color-text-muted);">${scenario.description}</div>
          </div>
        </div>
      </button>
    `).join('');

    container.querySelectorAll('.scenario-btn').forEach(btn => {
      btn.addEventListener('click', () => this.loadScenario(btn.dataset.scenario));
    });
  }

  getScenarioIcon(name) {
    const icons = {
      'check-circle': '<circle cx="12" cy="12" r="10"/><path d="M9 12l2 2 4-4"/>',
      'power': '<circle cx="12" cy="12" r="10"/><path d="M12 6v6"/><path d="M12 16h.01"/>',
      'smartphone': '<rect x="5" y="2" width="14" height="20" rx="2"/><path d="M12 18h.01"/>',
      'play-circle': '<circle cx="12" cy="12" r="10"/><polygon points="10 8 16 12 10 16"/>',
      'refresh-cw': '<polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/>',
      'alert-triangle': '<path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0"/><path d="M12 9v4"/><path d="M12 17h.01"/>',
      'wifi': '<path d="M5 12.55a11 11 0 0 1 14.08 0"/><path d="M1.42 9a16 16 0 0 1 21.16 0"/><path d="M8.53 16.11a6 6 0 0 1 6.95 0"/><line x1="12" y1="20" x2="12.01" y2="20"/>',
      'clipboard': '<path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"/><rect x="8" y="2" width="8" height="4" rx="1" ry="1"/>',
      'user-check': '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><polyline points="17 11 19 13 23 9"/>',
      'settings': '<circle cx="12" cy="12" r="3"/><path d="M12 1v2"/><path d="M12 21v2"/><path d="M4.22 4.22l1.42 1.42"/><path d="M18.36 18.36l1.42 1.42"/><path d="M1 12h2"/><path d="M21 12h2"/><path d="M4.22 19.78l1.42-1.42"/><path d="M18.36 5.64l1.42-1.42"/>'
    };
    return icons[name] || icons['settings'];
  }

  loadScenario(scenarioId) {
    const scenario = this.scenarios.find(s => s.id === scenarioId);
    if (!scenario) return;

    this.activeScenario = scenarioId;
    this.applyScenario(scenario);
    this.renderScenarios(); // Update active state
    this.eventBus.emit('simulation:scenario-loaded', { scenario: scenarioId });
    this.eventBus.emit('console:log', { message: `Loaded scenario: ${scenario.name}`, level: 'success' });
  }

  applyScenario(scenario) {
    // Apply hardware config
    if (scenario.config.hardware) {
      Object.assign(this.simState.hardware, scenario.config.hardware);
      this.notifyHardwareChanges();
    }

    // Apply network config
    if (scenario.config.network) {
      Object.assign(this.simState.network, scenario.config.network);
      this.notifyNetworkChanges();
    }

    // Apply backend config
    if (scenario.config.backend) {
      Object.assign(this.simState.backend, scenario.config.backend);
      this.notifyBackendChanges();
    }

    // Run sequence if defined
    if (scenario.config.sequence) {
      this.runSequence(scenario.config.sequence);
    }

    // Update UI
    this.renderHardwareControls();
    this.renderNetworkControls();
    this.renderBackendControls();
  }

  runSequence(sequence) {
    sequence.forEach(step => {
      setTimeout(() => {
        this.executeAction(step.action);
      }, step.delay);
    });
  }

  executeAction(action) {
    switch (action) {
      case 'esp32_power_on':
        this.simState.hardware.esp32.online = true;
        this.notifyHardwareChanges();
        break;
      case 'tft_init':
        this.simState.hardware.tft.online = true;
        this.notifyHardwareChanges();
        break;
      case 'sdcard_mount':
        this.simState.hardware.sdcard.online = true;
        this.notifyHardwareChanges();
        break;
      case 'wifi_ap_start':
        this.simState.hardware.antenna.connected = true;
        this.notifyHardwareChanges();
        break;
      case 'api_ready':
        this.simState.backend.api.online = true;
        this.notifyBackendChanges();
        break;
      case 'phone_wifi_scan':
      case 'phone_connect_ap':
      case 'phone_scan_qr':
      case 'teacher_login':
      case 'sync_state':
      case 'create_activity':
      case 'publish_activity':
      case 'create_session':
      case 'start_session':
      case 'students_join':
      case 'pause_session':
      case 'resume_session':
      case 'end_session':
      case 'student_offline_draft':
      case 'connection_lost':
      case 'student_continues_offline':
      case 'connection_restored':
      case 'auto_sync':
      case 'conflict_resolution':
      case 'create_exam':
      case 'publish_exam':
      case 'start_exam_session':
      case 'students_join_exam':
      case 'students_answer':
      case 'exam_timeout':
      case 'auto_grade':
      case 'teacher_review':
      case 'release_results':
      case 'open_attendance':
      case 'mark_all_present':
      case 'adjust_individual':
      case 'save_attendance':
      case 'view_reports':
        this.eventBus.emit(`simulation:${action}`, { timestamp: Date.now() });
        break;
      default:
        console.log('Unknown action:', action);
    }
  }

  notifyHardwareChanges() {
    this.eventBus.emit('control:hardware-changed', { hardware: this.simState.hardware });
    if (window.hardwareSim) {
      window.hardwareSim.updateHardwareState(this.simState.hardware);
    }
  }

  notifyNetworkChanges() {
    this.eventBus.emit('control:network-changed', { network: this.simState.network });
  }

  notifyBackendChanges() {
    this.eventBus.emit('control:backend-changed', { backend: this.simState.backend });
  }

  renderHardwareControls() {
    const container = this.windowRef.querySelector('#hardwareControls');
    const hw = this.simState.hardware;

    container.innerHTML = `
      <div class="control-row">
        <span class="control-label">ESP32 Controller</span>
        <label class="control-toggle"><input type="checkbox" id="hwEsp32" ${hw.esp32.online ? 'checked' : ''}> Online</label>
      </div>
      <div class="control-row">
        <span class="control-label">Storage</span>
        <select class="control-select" id="hwStorage" style="min-width: 120px;">
          <option value="ok" ${hw.esp32.storage === 'ok' ? 'selected' : ''}>OK</option>
          <option value="full" ${hw.esp32.storage === 'full' ? 'selected' : ''}>Full</option>
          <option value="error" ${hw.esp32.storage === 'error' ? 'selected' : ''}>Error</option>
        </select>
      </div>
      <div class="control-row">
        <span class="control-label">Wi-Fi</span>
        <select class="control-select" id="hwWifi" style="min-width: 120px;">
          <option value="ok" ${hw.esp32.wifi === 'ok' ? 'selected' : ''}>OK</option>
          <option value="weak" ${hw.esp32.wifi === 'weak' ? 'selected' : ''}>Weak Signal</option>
          <option value="down" ${hw.esp32.wifi === 'down' ? 'selected' : ''}>Down</option>
        </select>
      </div>
      <div class="control-row">
        <span class="control-label">UART Link</span>
        <select class="control-select" id="hwUart" style="min-width: 120px;">
          <option value="ok" ${hw.esp32.uart === 'ok' ? 'selected' : ''}>OK</option>
          <option value="timeout" ${hw.esp32.uart === 'timeout' ? 'selected' : ''}>Timeout</option>
          <option value="error" ${hw.esp32.uart === 'error' ? 'selected' : ''}>Error</option>
        </select>
      </div>
      <div class="control-row">
        <span class="control-label">TFT Display</span>
        <label class="control-toggle"><input type="checkbox" id="hwTft" ${hw.tft.online ? 'checked' : ''}> Online</label>
      </div>
      <div class="control-row">
        <span class="control-label">microSD Card</span>
        <label class="control-toggle"><input type="checkbox" id="hwSdcard" ${hw.sdcard.online ? 'checked' : ''}> Online</label>
      </div>
      <div class="control-row">
        <span class="control-label">SD Space</span>
        <input type="text" class="control-input" id="hwSdSpace" value="${hw.sdcard.space}" style="min-width: 120px;">
      </div>
      <div class="control-row">
        <span class="control-label">Antenna Signal</span>
        <input type="number" class="control-input" id="hwSignal" value="${hw.antenna.signal}" style="min-width: 80px;" placeholder="dBm">
      </div>
    `;

    // Event listeners
    container.querySelector('#hwEsp32').addEventListener('change', (e) => { hw.esp32.online = e.target.checked; this.notifyHardwareChanges(); });
    container.querySelector('#hwStorage').addEventListener('change', (e) => { hw.esp32.storage = e.target.value; this.notifyHardwareChanges(); });
    container.querySelector('#hwWifi').addEventListener('change', (e) => { hw.esp32.wifi = e.target.value; this.notifyHardwareChanges(); });
    container.querySelector('#hwUart').addEventListener('change', (e) => { hw.esp32.uart = e.target.value; this.notifyHardwareChanges(); });
    container.querySelector('#hwTft').addEventListener('change', (e) => { hw.tft.online = e.target.checked; this.notifyHardwareChanges(); });
    container.querySelector('#hwSdcard').addEventListener('change', (e) => { hw.sdcard.online = e.target.checked; this.notifyHardwareChanges(); });
    container.querySelector('#hwSdSpace').addEventListener('change', (e) => { hw.sdcard.space = e.target.value; this.notifyHardwareChanges(); });
    container.querySelector('#hwSignal').addEventListener('change', (e) => { hw.antenna.signal = parseInt(e.target.value); this.notifyHardwareChanges(); });
  }

  renderNetworkControls() {
    const container = this.windowRef.querySelector('#networkControls');
    const net = this.simState.network;

    container.innerHTML = `
      <div class="control-row">
        <span class="control-label">Latency</span>
        <input type="number" class="control-input" id="netLatency" value="${net.latency}" min="0" max="2000" style="min-width: 80px;" placeholder="ms">
      </div>
      <div class="control-row">
        <span class="control-label">Packet Loss</span>
        <input type="number" class="control-input" id="netLoss" value="${net.packetLoss}" min="0" max="1" step="0.01" style="min-width: 80px;">
      </div>
      <div class="control-row">
        <span class="control-label">Bandwidth Limit</span>
        <input type="text" class="control-input" id="netBandwidth" value="${net.bandwidth}" style="min-width: 120px;">
      </div>
      <div class="control-row">
        <span class="control-label">Offline Mode</span>
        <label class="control-toggle"><input type="checkbox" id="netOffline" ${net.offline ? 'checked' : ''}> Enabled</label>
      </div>
    `;

    container.querySelector('#netLatency').addEventListener('change', (e) => { net.latency = parseInt(e.target.value); this.notifyNetworkChanges(); });
    container.querySelector('#netLoss').addEventListener('change', (e) => { net.packetLoss = parseFloat(e.target.value); this.notifyNetworkChanges(); });
    container.querySelector('#netBandwidth').addEventListener('change', (e) => { net.bandwidth = e.target.value; this.notifyNetworkChanges(); });
    container.querySelector('#netOffline').addEventListener('change', (e) => { net.offline = e.target.checked; this.notifyNetworkChanges(); });
  }

  renderBackendControls() {
    const container = this.windowRef.querySelector('#backendControls');
    const be = this.simState.backend;

    container.innerHTML = `
      <div class="control-row">
        <span class="control-label">API Service</span>
        <label class="control-toggle"><input type="checkbox" id="beApi" ${be.api.online ? 'checked' : ''}> Online</label>
      </div>
      <div class="control-row">
        <span class="control-label">API Response Time</span>
        <input type="number" class="control-input" id="beResponseTime" value="${be.api.responseTime}" min="0" max="5000" style="min-width: 80px;" placeholder="ms">
      </div>
      <div class="control-row">
        <span class="control-label">Database</span>
        <label class="control-toggle"><input type="checkbox" id="beDb" ${be.database.online ? 'checked' : ''}> Online</label>
      </div>
      <div class="control-row">
        <span class="control-label">DB Space Used</span>
        <input type="text" class="control-input" id="beDbSpace" value="${be.database.space}" style="min-width: 120px;">
      </div>
      <div class="control-row">
        <span class="control-label">Auth Service</span>
        <label class="control-toggle"><input type="checkbox" id="beAuth" ${be.auth.online ? 'checked' : ''}> Online</label>
      </div>
    `;

    container.querySelector('#beApi').addEventListener('change', (e) => { be.api.online = e.target.checked; this.notifyBackendChanges(); });
    container.querySelector('#beResponseTime').addEventListener('change', (e) => { be.api.responseTime = parseInt(e.target.value); this.notifyBackendChanges(); });
    container.querySelector('#beDb').addEventListener('change', (e) => { be.database.online = e.target.checked; this.notifyBackendChanges(); });
    container.querySelector('#beDbSpace').addEventListener('change', (e) => { be.database.space = e.target.value; this.notifyBackendChanges(); });
    container.querySelector('#beAuth').addEventListener('change', (e) => { be.auth.online = e.target.checked; this.notifyBackendChanges(); });
  }

  renderSimSettings() {
    const container = this.windowRef.querySelector('#simSettings');
    const sim = this.simState.simulation;

    container.innerHTML = `
      <div class="control-row">
        <span class="control-label">Simulation Speed</span>
        <input type="range" id="simSpeed" min="0.1" max="10" step="0.1" value="${sim.speed}" style="flex: 1;">
        <span id="simSpeedValue" style="min-width: 40px; text-align: right;">${sim.speed}x</span>
      </div>
      <div class="control-row">
        <span class="control-label">Deterministic Mode</span>
        <label class="control-toggle"><input type="checkbox" id="simDeterministic" ${sim.deterministic ? 'checked' : ''}> Enabled</label>
      </div>
      <div class="control-row">
        <span class="control-label">Auto-run Scenarios</span>
        <label class="control-toggle"><input type="checkbox" id="simAutoRun" ${sim.autoRun ? 'checked' : ''}> Enabled</label>
      </div>
    `;

    container.querySelector('#simSpeed').addEventListener('input', (e) => {
      sim.speed = parseFloat(e.target.value);
      container.querySelector('#simSpeedValue').textContent = `${sim.speed}x`;
      if (this.simulationEngine) this.simulationEngine.setSpeed(sim.speed);
    });
    container.querySelector('#simDeterministic').addEventListener('change', (e) => { sim.deterministic = e.target.checked; });
    container.querySelector('#simAutoRun').addEventListener('change', (e) => { sim.autoRun = e.target.checked; });
  }

  resetSimulation() {
    this.simState = {
      hardware: { esp32: { online: true, storage: 'ok', wifi: 'ok', uart: 'ok' }, tft: { online: true }, sdcard: { online: true, space: '1.2 GB free' }, antenna: { connected: true, signal: -54 } },
      network: { latency: 0, packetLoss: 0, bandwidth: 'unlimited', offline: false },
      backend: { api: { online: true, responseTime: 50 }, database: { online: true, space: '42% used' }, auth: { online: true } },
      simulation: { speed: 1, autoRun: false, deterministic: true }
    };
    this.activeScenario = null;
    this.renderHardwareControls();
    this.renderNetworkControls();
    this.renderBackendControls();
    this.renderSimSettings();
    this.renderScenarios();
    this.notifyHardwareChanges();
    this.notifyNetworkChanges();
    this.notifyBackendChanges();
    this.eventBus.emit('simulation:reset', {});
    this.eventBus.emit('console:log', { message: 'Simulation reset to defaults', level: 'success' });
  }

  exportState() {
    const state = {
      simState: this.simState,
      activeScenario: this.activeScenario,
      timestamp: Date.now()
    };
    const blob = new Blob([JSON.stringify(state, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `sntch-sim-state-${new Date().toISOString().slice(0, 19).replace(/:/g, '-')}.json`;
    a.click();
    URL.revokeObjectURL(url);
  }

  importState() {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.json';
    input.onchange = (e) => {
      const file = e.target.files[0];
      if (!file) return;
      const reader = new FileReader();
      reader.onload = (e) => {
        try {
          const state = JSON.parse(e.target.result);
          this.simState = state.simState || this.simState;
          this.activeScenario = state.activeScenario || null;
          this.renderHardwareControls();
          this.renderNetworkControls();
          this.renderBackendControls();
          this.renderSimSettings();
          this.renderScenarios();
          this.notifyHardwareChanges();
          this.notifyNetworkChanges();
          this.notifyBackendChanges();
          this.eventBus.emit('console:log', { message: 'Simulation state imported', level: 'success' });
        } catch (err) {
          this.eventBus.emit('console:log', { message: `Import failed: ${err.message}`, level: 'error' });
        }
      };
      reader.readAsText(file);
    };
    input.click();
  }

  show() {
    if (!this.windowRef) {
      this.windowRef = this.createWindow();
      document.getElementById('windowContainer').appendChild(this.windowRef);
      requestAnimationFrame(() => this.windowRef.classList.add('show'));
      window.desktopManager.focusWindow(this.windowRef);
    } else {
      this.windowRef.classList.add('show');
      this.windowRef.style.display = 'flex';
    }
  }

  hide() {
    if (this.windowRef) {
      this.windowRef.classList.remove('show');
      this.windowRef.style.display = 'none';
    }
  }

  toggle() {
    if (this.windowRef && this.windowRef.classList.contains('show')) this.hide(); else this.show();
  }
}