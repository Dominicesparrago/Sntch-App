/**
 * ArchitectureVisualizer — Interactive system architecture diagram
 * Shows hardware, software, and communication components with live data flow
 */

export class ArchitectureVisualizer {
  constructor(state, eventBus, simulationEngine) {
    this.state = state;
    this.eventBus = eventBus;
    this.simulationEngine = simulationEngine;
    this.windowRef = null;
    this.canvas = null;
    this.ctx = null;
    this.view = { x: 0, y: 0, scale: 1 };
    this.dragStart = null;
    this.selectedNode = null;
    this.hoveredNode = null;
    this.hoveredEdge = null;
    this.animationId = null;
    this.showLabels = true;
    this.showFlow = true;
    this.flowMode = 'all'; // all, screen, element, hidden
    this.flowDirection = 'both';
    this.flowStatus = 'any';
    this.flowCategory = '';
    this.nodes = [];
    this.edges = [];
    this.particleSystems = [];

    this.initializeArchitecture();
    this.setupEventListeners();
  }

  initializeArchitecture() {
    // Define the SNTCH system architecture
    this.nodes = [
      // Hardware layer
      { id: 'esp32', name: 'ESP32 Controller', type: 'hardware', subtype: 'controller', x: 100, y: 300, width: 180, height: 100, status: 'online', data: { firmware: 'esp32_phone_admin', ip: '192.168.4.1', storage: 'microSD' } },
      { id: 'tft', name: 'TFT Display\n160x128', type: 'hardware', subtype: 'display', x: 100, y: 150, width: 160, height: 80, status: 'online', data: { driver: 'ST7735', rotation: 1 } },
      { id: 'sdcard', name: 'microSD Card', type: 'hardware', subtype: 'storage', x: 300, y: 150, width: 140, height: 80, status: 'online', data: { format: 'FAT32', capacity: '1.2 GB free' } },
      { id: 'antenna', name: '2.4 GHz\nAntenna', type: 'hardware', subtype: 'radio', x: 300, y: 300, width: 120, height: 80, status: 'online', data: { connector: 'U.FL/IPEX', maxClients: 10 } },

      // Firmware layer
      { id: 'sntch_core', name: 'sntch_core\nDomain Logic', type: 'firmware', subtype: 'core', x: 500, y: 150, width: 180, height: 100, status: 'online', data: { version: '0.1.0', language: 'C++' } },
      { id: 'http_adapter', name: 'HTTP Adapter\nWebServer', type: 'firmware', subtype: 'adapter', x: 500, y: 300, width: 180, height: 100, status: 'online', data: { port: 80, protocol: 'HTTP/1.1' } },
      { id: 'storage_adapter', name: 'Storage Adapter\nmicroSD', type: 'firmware', subtype: 'adapter', x: 500, y: 450, width: 180, height: 80, status: 'online', data: { filesystem: 'FAT32' } },

      // Network/Communication
      { id: 'wifi_ap', name: 'Wi-Fi Access Point\nSNTCH-EXAM', type: 'network', subtype: 'ap', x: 700, y: 300, width: 180, height: 100, status: 'online', data: { ssid: 'SNTCH-EXAM', channel: 1, encryption: 'WPA2' } },

      // Backend Services (simulated on controller)
      { id: 'api_teacher', name: 'Teacher API\n/auth, /state, /sessions', type: 'service', subtype: 'api', x: 900, y: 150, width: 200, height: 120, status: 'online', data: { endpoints: 15, auth: 'Bearer token' } },
      { id: 'api_student', name: 'Student API\n/join, /state, /submit', type: 'service', subtype: 'api', x: 900, y: 300, width: 200, height: 120, status: 'online', data: { endpoints: 8, auth: 'Bearer token' } },
      { id: 'api_public', name: 'Public API\n/health, /session/:code', type: 'service', subtype: 'api', x: 900, y: 450, width: 200, height: 80, status: 'online', data: { endpoints: 2, auth: 'none' } },

      // Database (on controller)
      { id: 'state_json', name: 'state.json\nClassroom State', type: 'database', subtype: 'file', x: 1150, y: 150, width: 160, height: 100, status: 'online', data: { format: 'JSON', size: '< 32 KB' } },
      { id: 'submissions', name: 'Submissions\n/sub/*.json', type: 'database', subtype: 'file', x: 1150, y: 300, width: 160, height: 100, status: 'online', data: { format: 'JSON', count: '≤ 400' } },
      { id: 'attempts', name: 'Exam Attempts\n/att/*.json', type: 'database', subtype: 'file', x: 1150, y: 450, width: 160, height: 80, status: 'online', data: { format: 'JSON', autosave: true } },

      // Android App
      { id: 'android_app', name: 'Android App\nTeacher + Student', type: 'application', subtype: 'mobile', x: 700, y: 550, width: 180, height: 120, status: 'online', data: { framework: 'Jetpack Compose', language: 'Kotlin' } },
      { id: 'app_teacher', name: 'Teacher UI\nDashboard, Sessions, Grading', type: 'ui', subtype: 'teacher', x: 900, y: 550, width: 200, height: 120, status: 'online', data: { screens: 12, role: 'teacher' } },
      { id: 'app_student', name: 'Student UI\nWork, Exams, Results', type: 'ui', subtype: 'student', x: 1120, y: 550, width: 200, height: 120, status: 'online', data: { screens: 8, role: 'student' } },
      { id: 'room_db', name: 'Room Database\nCache, Drafts, Outbox', type: 'database', subtype: 'local', x: 1340, y: 550, width: 180, height: 100, status: 'online', data: { type: 'SQLite', dao: 'Repositories' } },

      // Development Tools
      { id: 'host_sim', name: 'Host Simulator\nPython/Node', type: 'tool', subtype: 'simulator', x: 100, y: 550, width: 160, height: 80, status: 'offline', data: { purpose: 'E2E testing', language: 'Python/C++' } },
      { id: 'frame_atlas', name: 'Frame Atlas\nReact/TypeScript', type: 'tool', subtype: 'inspector', x: 100, y: 650, width: 160, height: 80, status: 'offline', data: { purpose: 'UI inspection', framework: 'React' } }
    ];

    // Define edges (connections)
    this.edges = [
      // Hardware connections
      { id: 'e1', from: 'esp32', to: 'tft', type: 'hardware', protocol: 'SPI', label: 'SPI (SCK, MOSI, CS, D/C, RST)', direction: 'out', status: 'verified' },
      { id: 'e2', from: 'esp32', to: 'sdcard', type: 'hardware', protocol: 'SPI', label: 'SPI (SCK, MOSI, MISO, CS)', direction: 'out', status: 'verified' },
      { id: 'e3', from: 'esp32', to: 'antenna', type: 'hardware', protocol: 'RF', label: '2.4 GHz Wi-Fi', direction: 'both', status: 'verified' },

      // Firmware internal
      { id: 'e4', from: 'esp32', to: 'sntch_core', type: 'firmware', protocol: 'function call', label: 'Core API calls', direction: 'out', status: 'verified' },
      { id: 'e5', from: 'esp32', to: 'http_adapter', type: 'firmware', protocol: 'function call', label: 'HTTP request handling', direction: 'out', status: 'verified' },
      { id: 'e6', from: 'esp32', to: 'storage_adapter', type: 'firmware', protocol: 'function call', label: 'File operations', direction: 'out', status: 'verified' },
      { id: 'e7', from: 'sntch_core', to: 'storage_adapter', type: 'firmware', protocol: 'interface', label: 'Storage interface', direction: 'both', status: 'verified' },
      { id: 'e8', from: 'http_adapter', to: 'sntch_core', type: 'firmware', protocol: 'function call', label: 'API → Core', direction: 'out', status: 'verified' },

      // Network
      { id: 'e9', from: 'esp32', to: 'wifi_ap', type: 'network', protocol: 'Wi-Fi', label: 'AP mode', direction: 'out', status: 'verified' },
      { id: 'e10', from: 'wifi_ap', to: 'android_app', type: 'network', protocol: 'HTTP/JSON', label: 'REST API', direction: 'both', status: 'verified' },

      // API to storage
      { id: 'e11', from: 'api_teacher', to: 'state_json', type: 'service', protocol: 'file I/O', label: 'Read/Write state', direction: 'both', status: 'verified' },
      { id: 'e12', from: 'api_teacher', to: 'submissions', type: 'service', protocol: 'file I/O', label: 'Submission files', direction: 'both', status: 'verified' },
      { id: 'e13', from: 'api_student', to: 'attempts', type: 'service', protocol: 'file I/O', label: 'Autosave answers', direction: 'both', status: 'verified' },
      { id: 'e14', from: 'api_student', to: 'submissions', type: 'service', protocol: 'file I/O', label: 'Final submissions', direction: 'out', status: 'verified' },
      { id: 'e15', from: 'api_public', to: 'state_json', type: 'service', protocol: 'file I/O', label: 'Session preview', direction: 'in', status: 'verified' },

      // Android app internal
      { id: 'e16', from: 'android_app', to: 'app_teacher', type: 'application', protocol: 'navigation', label: 'Teacher screens', direction: 'out', status: 'verified' },
      { id: 'e17', from: 'android_app', to: 'app_student', type: 'application', protocol: 'navigation', label: 'Student screens', direction: 'out', status: 'verified' },
      { id: 'e18', from: 'app_teacher', to: 'room_db', type: 'application', protocol: 'DAO', label: 'Cache/Outbox', direction: 'both', status: 'verified' },
      { id: 'e19', from: 'app_student', to: 'room_db', type: 'application', protocol: 'DAO', label: 'Drafts/Cache', direction: 'both', status: 'verified' },
      { id: 'e20', from: 'app_teacher', to: 'android_app', type: 'application', protocol: 'sync', label: 'Sync worker', direction: 'out', status: 'verified' },
      { id: 'e21', from: 'app_student', to: 'android_app', type: 'application', protocol: 'sync', label: 'Sync worker', direction: 'out', status: 'verified' },

      // Cross-layer
      { id: 'e22', from: 'http_adapter', to: 'api_teacher', type: 'integration', protocol: 'HTTP dispatch', label: 'Route to handler', direction: 'out', status: 'verified' },
      { id: 'e23', from: 'http_adapter', to: 'api_student', type: 'integration', protocol: 'HTTP dispatch', label: 'Route to handler', direction: 'out', status: 'verified' },
      { id: 'e24', from: 'http_adapter', to: 'api_public', type: 'integration', protocol: 'HTTP dispatch', label: 'Route to handler', direction: 'out', status: 'verified' },

      // Development
      { id: 'e25', from: 'host_sim', to: 'sntch_core', type: 'development', protocol: 'direct link', label: 'Same core library', direction: 'out', status: 'verified' },
      { id: 'e26', from: 'frame_atlas', to: 'android_app', type: 'development', protocol: 'prototype fixture', label: 'HTML prototype', direction: 'in', status: 'verified' }
    ];

    // Compute node positions for layout groups
    this.computeLayout();
  }

  computeLayout() {
    // Apply grouped layout
    const groups = {
      hardware: { x: 100, y: 100, nodes: ['esp32', 'tft', 'sdcard', 'antenna'] },
      firmware: { x: 500, y: 100, nodes: ['sntch_core', 'http_adapter', 'storage_adapter'] },
      network: { x: 700, y: 100, nodes: ['wifi_ap'] },
      services: { x: 900, y: 100, nodes: ['api_teacher', 'api_student', 'api_public'] },
      database: { x: 1150, y: 100, nodes: ['state_json', 'submissions', 'attempts'] },
      application: { x: 700, y: 500, nodes: ['android_app', 'app_teacher', 'app_student', 'room_db'] },
      tools: { x: 100, y: 500, nodes: ['host_sim', 'frame_atlas'] }
    };

    // Nodes already have positions, this is for reference
    this.groups = groups;
  }

  setupEventListeners() {
    this.eventBus.on('simulation:*', (event) => this.handleSimulationEvent(event));
    this.eventBus.on('hardware:*', (event) => this.handleHardwareEvent(event));
    this.eventBus.on('phone:*', (event) => this.handlePhoneEvent(event));
  }

  handleSimulationEvent(event) {
    // Create particle animation for data flow
    const action = event.name.split(':').pop();
    this.createFlowAnimation(event.data);
  }

  handleHardwareEvent(event) {
    this.updateNodeStatus('esp32', event.name.includes('shown') ? 'online' : 'offline');
    this.updateNodeStatus('tft', event.name.includes('shown') ? 'online' : 'offline');
  }

  handlePhoneEvent(event) {
    this.updateNodeStatus('android_app', event.name.includes('shown') || event.name.includes('loaded') ? 'online' : 'offline');
    this.updateNodeStatus('app_teacher', event.name.includes('loaded') ? 'active' : 'idle');
    this.updateNodeStatus('app_student', event.name.includes('loaded') ? 'active' : 'idle');
  }

  updateNodeStatus(nodeId, status) {
    const node = this.nodes.find(n => n.id === nodeId);
    if (node) {
      node.status = status;
      this.render();
    }
  }

  createFlowAnimation(data) {
    // Find relevant edge and create particle
    if (data.from && data.to) {
      const edge = this.edges.find(e => e.from === data.from && e.to === data.to);
      if (edge) {
        this.particleSystems.push({
          edgeId: edge.id,
          progress: 0,
          speed: 0.02,
          color: data.success ? '#34D399' : '#EF5B5B',
          startTime: Date.now(),
          data: data
        });
      }
    }
  }

  /**
   * Create the visualizer window
   */
  createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = 'arch-visualizer';
    windowEl.style.width = '1200px';
    windowEl.style.height = '800px';
    windowEl.style.left = '50px';
    windowEl.style.top = '50px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="6" cy="6" r="3"/><circle cx="18" cy="6" r="3"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="18" r="3"/><path d="M9 6h6"/><path d="M9 18h6"/><path d="M6 9v6"/><path d="M18 9v6"/></svg>
          Architecture Visualizer
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg></button>
          <button class="window-control close" title="Close"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
        </div>
      </div>
      <div class="window-content" style="padding: 0; overflow: hidden; position: relative; height: 100%;">
        <div class="arch-toolbar">
          <button class="btn btn-sm" id="btnFitAll" title="Fit All">Fit All</button>
          <button class="btn btn-sm" id="btnFitSelection" title="Fit Selection" disabled>Fit Selection</button>
          <select id="flowMode" class="control-select" style="min-width: 140px;">
            <option value="all">Show All Flows</option>
            <option value="screen">Selected Screen Flow</option>
            <option value="element">Selected Element Flow</option>
            <option value="hidden">Hide Flow</option>
          </select>
          <select id="flowDirection" class="control-select" style="min-width: 140px;">
            <option value="both">Both Directions</option>
            <option value="incoming">Incoming Only</option>
            <option value="outgoing">Outgoing Only</option>
          </select>
          <select id="flowStatus" class="control-select" style="min-width: 120px;">
            <option value="any">Any Status</option>
            <option value="verified">Verified</option>
            <option value="inferred">Inferred</option>
            <option value="manual">Manual</option>
          </select>
          <input type="text" id="flowCategory" class="control-input" placeholder="Filter category..." style="min-width: 140px;">
          <label style="display: flex; align-items: center; gap: 4px; font-size: 12px; color: var(--color-text-muted);"><input type="checkbox" id="flowLabels" checked> Labels</label>
          <label style="display: flex; align-items: center; gap: 4px; font-size: 12px; color: var(--color-text-muted);"><input type="checkbox" id="flowFollow"> Follow</label>
        </div>
        <div class="arch-canvas-container" id="canvasContainer">
          <canvas class="arch-canvas" id="archCanvas"></canvas>
          <div class="arch-minimap" id="minimap"></div>
        </div>
        <div class="arch-panel" id="sidePanel">
          <div class="arch-panel-header">
            <span class="panel-title">Details</span>
            <button class="window-control" id="closePanel"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
          </div>
          <div class="arch-panel-tabs">
            <button class="arch-panel-tab active" data-tab="info">Info</button>
            <button class="arch-panel-tab" data-tab="connections">Connections</button>
            <button class="arch-panel-tab" data-tab="events">Events</button>
          </div>
          <div class="arch-panel-content" id="panelContent"></div>
        </div>
      </div>
    `;

    this.windowRef = windowEl;
    this.canvas = windowEl.querySelector('#archCanvas');
    this.ctx = this.canvas.getContext('2d');
    this.setupCanvasEvents();
    this.setupToolbarEvents();
    this.setupPanelEvents();
    this.resizeCanvas();
    this.render();

    return windowEl;
  }

  setupCanvasEvents() {
    const container = this.windowRef.querySelector('#canvasContainer');

    // Mouse events for panning
    container.addEventListener('mousedown', (e) => {
      if (e.target === container || e.target === this.canvas) {
        this.dragStart = { x: e.clientX, y: e.clientY, viewX: this.view.x, viewY: this.view.y };
        container.style.cursor = 'grabbing';
      }
    });

    container.addEventListener('mousemove', (e) => {
      if (this.dragStart) {
        this.view.x = this.dragStart.viewX + (e.clientX - this.dragStart.x);
        this.view.y = this.dragStart.viewY + (e.clientY - this.dragStart.y);
        this.render();
      } else {
        // Check hover
        this.checkHover(e.clientX, e.clientY);
      }
    });

    container.addEventListener('mouseup', () => {
      this.dragStart = null;
      container.style.cursor = 'default';
    });

    container.addEventListener('mouseleave', () => {
      this.dragStart = null;
      this.hoveredNode = null;
      this.hoveredEdge = null;
      container.style.cursor = 'default';
      this.render();
    });

    // Wheel for zoom
    container.addEventListener('wheel', (e) => {
      e.preventDefault();
      const rect = container.getBoundingClientRect();
      const mouseX = e.clientX - rect.left;
      const mouseY = e.clientY - rect.top;
      const factor = e.deltaY > 0 ? 0.9 : 1.1;
      this.zoomAt(mouseX, mouseY, factor);
    }, { passive: false });

    // Click for selection
    container.addEventListener('click', (e) => {
      if (this.hoveredNode) {
        this.selectNode(this.hoveredNode);
      } else if (this.hoveredEdge) {
        this.selectEdge(this.hoveredEdge);
      } else {
        this.clearSelection();
      }
    });

    // Double-click to focus
    container.addEventListener('dblclick', (e) => {
      if (this.hoveredNode) {
        this.focusOnNode(this.hoveredNode);
      }
    });

    // Keyboard
    document.addEventListener('keydown', (e) => {
      if (!this.windowRef || !this.windowRef.classList.contains('show')) return;
      if (e.key === 'Delete' || e.key === 'Backspace') {
        // Could delete selection
      }
      if (e.key === '0') this.fitAll();
      if (e.key === '1') this.resetZoom();
    });
  }

  setupToolbarEvents() {
    const w = this.windowRef;
    w.querySelector('#btnFitAll').addEventListener('click', () => this.fitAll());
    w.querySelector('#btnFitSelection').addEventListener('click', () => this.fitSelection());
    w.querySelector('#flowMode').addEventListener('change', (e) => { this.flowMode = e.target.value; this.render(); });
    w.querySelector('#flowDirection').addEventListener('change', (e) => { this.flowDirection = e.target.value; this.render(); });
    w.querySelector('#flowStatus').addEventListener('change', (e) => { this.flowStatus = e.target.value; this.render(); });
    w.querySelector('#flowCategory').addEventListener('input', (e) => { this.flowCategory = e.target.value; this.render(); });
    w.querySelector('#flowLabels').addEventListener('change', (e) => { this.showLabels = e.target.checked; this.render(); });
    w.querySelector('#flowFollow').addEventListener('change', (e) => { this.flowFollow = e.target.checked; });
  }

  setupPanelEvents() {
    const w = this.windowRef;
    w.querySelector('#closePanel').addEventListener('click', () => {
      w.querySelector('#sidePanel').style.display = 'none';
    });
    w.querySelectorAll('.arch-panel-tab').forEach(tab => {
      tab.addEventListener('click', () => {
        w.querySelectorAll('.arch-panel-tab').forEach(t => t.classList.remove('active'));
        tab.classList.add('active');
        this.renderPanel(tab.dataset.tab);
      });
    });
  }

  resizeCanvas() {
    const container = this.windowRef.querySelector('#canvasContainer');
    this.canvas.width = container.clientWidth;
    this.canvas.height = container.clientHeight;
  }

  checkHover(clientX, clientY) {
    const container = this.windowRef.querySelector('#canvasContainer');
    const rect = container.getBoundingClientRect();
    const x = (clientX - rect.left - this.view.x) / this.view.scale;
    const y = (clientY - rect.top - this.view.y) / this.view.scale;

    this.hoveredNode = null;
    this.hoveredEdge = null;

    // Check nodes (reverse order for top-most)
    for (let i = this.nodes.length - 1; i >= 0; i--) {
      const node = this.nodes[i];
      if (x >= node.x && x <= node.x + node.width && y >= node.y && y <= node.y + node.height) {
        this.hoveredNode = node;
        break;
      }
    }

    // Check edges if no node hovered
    if (!this.hoveredNode) {
      for (const edge of this.edges) {
        if (this.isPointNearEdge(x, y, edge)) {
          this.hoveredEdge = edge;
          break;
        }
      }
    }

    container.style.cursor = this.hoveredNode || this.hoveredEdge ? 'pointer' : 'default';
  }

  isPointNearEdge(x, y, edge) {
    const from = this.nodes.find(n => n.id === edge.from);
    const to = this.nodes.find(n => n.id === edge.to);
    if (!from || !to) return false;

    const x1 = from.x + from.width / 2;
    const y1 = from.y + from.height / 2;
    const x2 = to.x + to.width / 2;
    const y2 = to.y + to.height / 2;

    // Distance from point to line segment
    const dx = x2 - x1;
    const dy = y2 - y1;
    const len = Math.sqrt(dx * dx + dy * dy);
    if (len === 0) return false;

    const t = Math.max(0, Math.min(1, ((x - x1) * dx + (y - y1) * dy) / (len * len)));
    const projX = x1 + t * dx;
    const projY = y1 + t * dy;
    const dist = Math.sqrt((x - projX) ** 2 + (y - projY) ** 2);

    return dist < 10 / this.view.scale;
  }

  selectNode(node) {
    this.selectedNode = node;
    this.selectedEdge = null;
    this.windowRef.querySelector('#sidePanel').style.display = 'flex';
    this.renderPanel('info');
    this.render();
  }

  selectEdge(edge) {
    this.selectedEdge = edge;
    this.selectedNode = null;
    this.windowRef.querySelector('#sidePanel').style.display = 'flex';
    this.renderPanel('connections');
    this.render();
  }

  clearSelection() {
    this.selectedNode = null;
    this.selectedEdge = null;
    this.windowRef.querySelector('#sidePanel').style.display = 'none';
    this.render();
  }

  focusOnNode(node) {
    const container = this.windowRef.querySelector('#canvasContainer');
    const cx = node.x + node.width / 2;
    const cy = node.y + node.height / 2;
    this.view.x = container.clientWidth / 2 - cx * this.view.scale;
    this.view.y = container.clientHeight / 2 - cy * this.view.scale;
    this.render();
  }

  fitAll() {
    const container = this.windowRef.querySelector('#canvasContainer');
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    this.nodes.forEach(node => {
      minX = Math.min(minX, node.x);
      minY = Math.min(minY, node.y);
      maxX = Math.max(maxX, node.x + node.width);
      maxY = Math.max(maxY, node.y + node.height);
    });
    const width = maxX - minX;
    const height = maxY - minY;
    const scale = Math.min(container.clientWidth / width, container.clientHeight / height) * 0.9;
    this.view.scale = Math.max(0.1, Math.min(3, scale));
    this.view.x = container.clientWidth / 2 - (minX + width / 2) * this.view.scale;
    this.view.y = container.clientHeight / 2 - (minY + height / 2) * this.view.scale;
    this.render();
  }

  fitSelection() {
    if (!this.selectedNode) return;
    this.focusOnNode(this.selectedNode);
  }

  resetZoom() {
    this.view.scale = 1;
    this.view.x = 0;
    this.view.y = 0;
    this.render();
  }

  zoomAt(x, y, factor) {
    const newScale = Math.max(0.1, Math.min(3, this.view.scale * factor));
    const container = this.windowRef.querySelector('#canvasContainer');
    this.view.x = x - (x - this.view.x) * (newScale / this.view.scale);
    this.view.y = y - (y - this.view.y) * (newScale / this.view.scale);
    this.view.scale = newScale;
    this.render();
  }

  render() {
    this.resizeCanvas();
    const ctx = this.ctx;
    const { width, height } = this.canvas;

    // Clear
    ctx.clearRect(0, 0, width, height);

    // Draw background grid
    this.drawGrid(ctx);

    // Transform
    ctx.save();
    ctx.translate(this.view.x, this.view.y);
    ctx.scale(this.view.scale, this.view.scale);

    // Draw edges
    this.edges.forEach(edge => this.drawEdge(ctx, edge));

    // Draw nodes
    this.nodes.forEach(node => this.drawNode(ctx, node));

    // Draw particles
    this.drawParticles(ctx);

    ctx.restore();

    // Draw minimap
    this.drawMinimap();
  }

  drawGrid(ctx) {
    const { width, height } = this.canvas;
    const gridSize = 50 / this.view.scale;
    ctx.strokeStyle = 'rgba(220, 233, 224, 0.3)';
    ctx.lineWidth = 1 / this.view.scale;

    ctx.beginPath();
    for (let x = -this.view.x % (gridSize * this.view.scale); x < width; x += gridSize * this.view.scale) {
      ctx.moveTo(x, 0);
      ctx.lineTo(x, height);
    }
    for (let y = -this.view.y % (gridSize * this.view.scale); y < height; y += gridSize * this.view.scale) {
      ctx.moveTo(0, y);
      ctx.lineTo(width, y);
    }
    ctx.stroke();
  }

  drawNode(ctx, node) {
    const isSelected = this.selectedNode === node;
    const isHovered = this.hoveredNode === node;

    // Status colors
    const statusColors = {
      online: { bg: '#ECFDF5', border: '#34D399', text: '#065F46' },
      active: { bg: '#E0F2FE', border: '#059669', text: '#065F46' },
      idle: { bg: '#F2F8F4', border: '#DCE9E0', text: '#60766A' },
      offline: { bg: '#FEF2F2', border: '#EF9A9A', text: '#B91C1C' }
    };
    const colors = statusColors[node.status] || statusColors.offline;

    // Node background
    ctx.fillStyle = colors.bg;
    ctx.strokeStyle = isSelected ? '#14532D' : (isHovered ? '#34D399' : colors.border);
    ctx.lineWidth = isSelected ? 3 / this.view.scale : (isHovered ? 2 / this.view.scale : 1.5 / this.view.scale);
    this.roundRect(ctx, node.x, node.y, node.width, node.height, 12 / this.view.scale);
    ctx.fill();
    ctx.stroke();

    // Type indicator
    const typeColors = {
      hardware: '#14532D',
      firmware: '#059669',
      network: '#B45309',
      service: '#7C3AED',
      database: '#EC4899',
      application: '#0891B2',
      ui: '#059669',
      tool: '#6B7280'
    };
    ctx.fillStyle = typeColors[node.type] || '#6B7280';
    ctx.beginPath();
    ctx.arc(node.x + 12, node.y + 12, 8 / this.view.scale, 0, Math.PI * 2);
    ctx.fill();

    // Node name
    ctx.fillStyle = colors.text;
    ctx.font = `600 ${13 / this.view.scale}px var(--font-family)`;
    ctx.textAlign = 'left';
    const lines = node.name.split('\n');
    lines.forEach((line, i) => {
      ctx.fillText(line, node.x + 30, node.y + 20 + i * 18 / this.view.scale);
    });

    // Status indicator
    ctx.fillStyle = colors.border;
    ctx.beginPath();
    ctx.arc(node.x + node.width - 12, node.y + 12, 6 / this.view.scale, 0, Math.PI * 2);
    ctx.fill();
  }

  drawEdge(ctx, edge) {
    const from = this.nodes.find(n => n.id === edge.from);
    const to = this.nodes.find(n => n.id === edge.to);
    if (!from || !to) return;

    const isSelected = this.selectedEdge === edge;
    const isHovered = this.hoveredEdge === edge;

    // Check visibility filters
    if (this.flowMode === 'hidden') return;
    if (this.flowDirection !== 'both' && edge.direction !== this.flowDirection && edge.direction !== 'both') return;
    if (this.flowStatus !== 'any' && edge.status !== this.flowStatus) return;
    if (this.flowCategory && edge.type !== this.flowCategory) return;

    const x1 = from.x + from.width / 2;
    const y1 = from.y + from.height / 2;
    const x2 = to.x + to.width / 2;
    const y2 = to.y + to.height / 2;

    // Edge color by type
    const typeColors = {
      hardware: '#14532D',
      firmware: '#059669',
      network: '#B45309',
      service: '#7C3AED',
      database: '#EC4899',
      application: '#0891B2',
      integration: '#EC4899',
      development: '#6B7280'
    };
    const color = typeColors[edge.type] || '#6B7280';

    // Draw curved line
    const cpX = (x1 + x2) / 2;
    const cpY = Math.min(y1, y2) - 40;

    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.quadraticCurveTo(cpX, cpY, x2, y2);
    ctx.strokeStyle = isSelected ? '#14532D' : (isHovered ? color : color + '80');
    ctx.lineWidth = isSelected ? 3 / this.view.scale : (isHovered ? 2.5 / this.view.scale : 1.5 / this.view.scale);
    ctx.stroke();

    // Arrow head
    const angle = Math.atan2(y2 - cpY, x2 - cpX);
    const arrowSize = 10 / this.view.scale;
    ctx.beginPath();
    ctx.moveTo(x2, y2);
    ctx.lineTo(x2 - arrowSize * Math.cos(angle - Math.PI / 6), y2 - arrowSize * Math.sin(angle - Math.PI / 6));
    ctx.lineTo(x2 - arrowSize * Math.cos(angle + Math.PI / 6), y2 - arrowSize * Math.sin(angle + Math.PI / 6));
    ctx.closePath();
    ctx.fillStyle = ctx.strokeStyle;
    ctx.fill();

    // Label
    if (this.showLabels && edge.label) {
      const labelX = cpX;
      const labelY = cpY - 10;
      ctx.fillStyle = '#60766A';
      ctx.font = `${10 / this.view.scale}px var(--font-family)`;
      ctx.textAlign = 'center';
      ctx.fillText(edge.label, labelX, labelY);
    }

    // Protocol badge
    if (edge.protocol) {
      const badgeX = cpX;
      const badgeY = cpY + 15;
      ctx.fillStyle = color + '20';
      ctx.strokeStyle = color;
      ctx.lineWidth = 1 / this.view.scale;
      const text = edge.protocol;
      const padding = 6 / this.view.scale;
      const textWidth = ctx.measureText(text).width;
      this.roundRect(ctx, badgeX - textWidth / 2 - padding, badgeY - 8 / this.view.scale, textWidth + padding * 2, 16 / this.view.scale, 4 / this.view.scale);
      ctx.fill();
      ctx.stroke();
      ctx.fillStyle = color;
      ctx.fillText(text, badgeX, badgeY + 4 / this.view.scale);
    }
  }

  drawParticles(ctx) {
    const now = Date.now();
    this.particleSystems = this.particleSystems.filter(ps => {
      const edge = this.edges.find(e => e.id === ps.edgeId);
      if (!edge) return false;

      const from = this.nodes.find(n => n.id === edge.from);
      const to = this.nodes.find(n => n.id === edge.to);
      if (!from || !to) return false;

      const x1 = from.x + from.width / 2;
      const y1 = from.y + from.height / 2;
      const x2 = to.x + to.width / 2;
      const y2 = to.y + to.height / 2;
      const cpX = (x1 + x2) / 2;
      const cpY = Math.min(y1, y2) - 40;

      ps.progress += ps.speed;
      if (ps.progress >= 1) return false;

      // Quadratic bezier point
      const t = ps.progress;
      const x = (1 - t) * (1 - t) * x1 + 2 * (1 - t) * t * cpX + t * t * x2;
      const y = (1 - t) * (1 - t) * y1 + 2 * (1 - t) * t * cpY + t * t * y2;

      ctx.beginPath();
      ctx.arc(x, y, 4 / this.view.scale, 0, Math.PI * 2);
      ctx.fillStyle = ps.color;
      ctx.fill();

      // Trail
      for (let i = 1; i <= 5; i++) {
        const tt = Math.max(0, t - i * 0.05);
        const tx = (1 - tt) * (1 - tt) * x1 + 2 * (1 - tt) * tt * cpX + tt * tt * x2;
        const ty = (1 - tt) * (1 - tt) * y1 + 2 * (1 - tt) * tt * cpY + tt * tt * y2;
        ctx.beginPath();
        ctx.arc(tx, ty, (4 - i * 0.5) / this.view.scale, 0, Math.PI * 2);
        ctx.fillStyle = ps.color + Math.floor((1 - i * 0.2) * 255).toString(16).padStart(2, '0');
        ctx.fill();
      }

      return true;
    });
  }

  drawMinimap() {
    const minimap = this.windowRef.querySelector('#minimap');
    if (!minimap) return;
    const ctx = minimap.getContext('2d');
    const { width, height } = minimap;
    ctx.clearRect(0, 0, width, height);

    // Find bounds
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    this.nodes.forEach(node => {
      minX = Math.min(minX, node.x);
      minY = Math.min(minY, node.y);
      maxX = Math.max(maxX, node.x + node.width);
      maxY = Math.max(maxY, node.y + node.height);
    });

    const scaleX = width / (maxX - minX + 100);
    const scaleY = height / (maxY - minY + 100);
    const scale = Math.min(scaleX, scaleY);

    ctx.save();
    ctx.translate(-minX * scale + 50 * scale, -minY * scale + 50 * scale);
    ctx.scale(scale, scale);

    // Draw nodes
    this.nodes.forEach(node => {
      const colors = { online: '#34D399', active: '#059669', idle: '#DCE9E0', offline: '#EF9A9A' };
      ctx.fillStyle = colors[node.status] || colors.offline;
      ctx.fillRect(node.x, node.y, node.width, node.height);
    });

    // Viewport indicator
    const container = this.windowRef.querySelector('#canvasContainer');
    const vpX = -this.view.x / this.view.scale;
    const vpY = -this.view.y / this.view.scale;
    const vpW = container.clientWidth / this.view.scale;
    const vpH = container.clientHeight / this.view.scale;
    ctx.strokeStyle = '#34D399';
    ctx.lineWidth = 2 / scale;
    ctx.strokeRect(vpX, vpY, vpW, vpH);

    ctx.restore();
  }

  renderPanel(tab) {
    const content = this.windowRef.querySelector('#panelContent');
    if (!content) return;

    if (tab === 'info') {
      if (this.selectedNode) {
        content.innerHTML = this.renderNodeInfo(this.selectedNode);
      } else if (this.selectedEdge) {
        content.innerHTML = this.renderEdgeInfo(this.selectedEdge);
      } else {
        content.innerHTML = '<p style="color: var(--color-text-muted); padding: var(--space-md);">Select a node or connection to view details</p>';
      }
    } else if (tab === 'connections') {
      content.innerHTML = this.renderConnectionsPanel();
    } else if (tab === 'events') {
      content.innerHTML = this.renderEventsPanel();
    }
  }

  renderNodeInfo(node) {
    return `
      <div style="padding: var(--space-md);">
        <div style="display: flex; align-items: center; gap: var(--space-md); margin-bottom: var(--space-lg);">
          <div style="width: 48px; height: 48px; border-radius: 12px; background: ${this.getTypeColor(node.type)}; display: flex; align-items: center; justify-content: center; color: white; font-size: 20px;">${this.getTypeIcon(node.type)}</div>
          <div>
            <h3 style="font-size: var(--font-size-lg); font-weight: 700; color: var(--color-text);">${node.name.replace('\n', ' ')}</h3>
            <span class="badge badge-${node.status === 'online' ? 'success' : node.status === 'active' ? 'success' : 'neutral'}">${node.status}</span>
          </div>
        </div>
        <div style="display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-sm); font-size: var(--font-size-sm);">
          ${Object.entries(node.data || {}).map(([key, value]) => `
            <div style="color: var(--color-text-muted);">${key}</div>
            <div style="color: var(--color-text); font-weight: 500;">${value}</div>
          `).join('')}
        </div>
        <div style="margin-top: var(--space-lg); padding-top: var(--space-lg); border-top: 1px solid var(--color-line);">
          <h4 style="font-size: var(--font-size-sm); font-weight: 600; color: var(--color-text-muted); margin-bottom: var(--space-sm);">Connections</h4>
          <div style="display: flex; flex-direction: column; gap: var(--space-xs); font-size: var(--font-size-xs);">
            ${this.edges.filter(e => e.from === node.id).map(e => {
              const to = this.nodes.find(n => n.id === e.to);
              return `<div><span style="color: var(--color-primary);">→</span> ${to?.name || e.to} <span style="color: var(--color-text-muted);">(${e.protocol})</span></div>`;
            }).join('')}
            ${this.edges.filter(e => e.to === node.id).map(e => {
              const from = this.nodes.find(n => n.id === e.from);
              return `<div><span style="color: var(--color-primary);">←</span> ${from?.name || e.from} <span style="color: var(--color-text-muted);">(${e.protocol})</span></div>`;
            }).join('')}
          </div>
        </div>
      </div>
    `;
  }

  renderEdgeInfo(edge) {
    const from = this.nodes.find(n => n.id === edge.from);
    const to = this.nodes.find(n => n.id === edge.to);
    return `
      <div style="padding: var(--space-md);">
        <h3 style="font-size: var(--font-size-lg); font-weight: 700; margin-bottom: var(--space-md);">${edge.label || 'Connection'}</h3>
        <div style="display: flex; align-items: center; gap: var(--space-md); margin-bottom: var(--space-lg); padding: var(--space-md); background: var(--color-surface); border-radius: var(--radius-md);">
          <div style="font-weight: 600; color: var(--color-text);">${from?.name || edge.from}</div>
          <svg viewBox="0 0 24 24" fill="none" stroke="var(--color-primary)" stroke-width="2" style="width: 24px; height: 24px;"><path d="M5 12h14"/><path d="M12 5l7 7-7 7"/></svg>
          <div style="font-weight: 600; color: var(--color-text);">${to?.name || edge.to}</div>
        </div>
        <div style="display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-sm); font-size: var(--font-size-sm);">
          <div style="color: var(--color-text-muted);">Type</div>
          <div style="color: var(--color-text);">${edge.type}</div>
          <div style="color: var(--color-text-muted);">Protocol</div>
          <div style="color: var(--color-text);">${edge.protocol}</div>
          <div style="color: var(--color-text-muted);">Direction</div>
          <div style="color: var(--color-text);">${edge.direction}</div>
          <div style="color: var(--color-text-muted);">Status</div>
          <div style="color: var(--color-text);"><span class="badge badge-${edge.status === 'verified' ? 'success' : 'neutral'}">${edge.status}</span></div>
        </div>
      </div>
    `;
  }

  renderConnectionsPanel() {
    return `
      <div style="padding: var(--space-md); max-height: 400px; overflow: auto;">
        <h4 style="font-size: var(--font-size-sm); font-weight: 600; color: var(--color-text-muted); margin-bottom: var(--space-md);">All Connections</h4>
        <div style="display: flex; flex-direction: column; gap: var(--space-xs); font-size: var(--font-size-xs);">
          ${this.edges.map(edge => {
            const from = this.nodes.find(n => n.id === edge.from);
            const to = this.nodes.find(n => n.id === edge.to);
            return `
              <div style="display: flex; align-items: center; gap: var(--space-sm); padding: var(--space-xs) var(--space-sm); background: var(--color-surface); border-radius: var(--radius-sm);">
                <span style="color: var(--color-text-muted); flex: 1; text-align: right; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${from?.name || edge.from}</span>
                <span style="color: var(--color-primary);">→</span>
                <span style="color: var(--color-text-muted); flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${to?.name || edge.to}</span>
                <span class="badge badge-neutral" style="font-size: 10px;">${edge.protocol}</span>
              </div>
            `;
          }).join('')}
        </div>
      </div>
    `;
  }

  renderEventsPanel() {
    const history = this.eventBus.getHistory(null, 20);
    return `
      <div style="padding: var(--space-md); max-height: 400px; overflow: auto;">
        <h4 style="font-size: var(--font-size-sm); font-weight: 600; color: var(--color-text-muted); margin-bottom: var(--space-md);">Recent Events</h4>
        <div style="display: flex; flex-direction: column; gap: var(--space-xs); font-size: var(--font-size-xs); font-family: var(--font-family-mono);">
          ${history.slice().reverse().map(e => `
            <div style="padding: var(--space-xs) var(--space-sm); background: var(--color-surface); border-radius: var(--radius-sm); border-left: 3px solid var(--color-primary);">
              <span style="color: var(--color-text-muted);">[${new Date(e.timestamp).toLocaleTimeString()}]</span>
              <span style="color: var(--color-primary); margin-left: var(--space-sm);">${e.name}</span>
            </div>
          `).join('')}
        </div>
      </div>
    `;
  }

  getTypeColor(type) {
    const colors = { hardware: '#14532D', firmware: '#059669', network: '#B45309', service: '#7C3AED', database: '#EC4899', application: '#0891B2', ui: '#059669', tool: '#6B7280' };
    return colors[type] || '#6B7280';
  }

  getTypeIcon(type) {
    const icons = { hardware: '🔧', firmware: '⚙️', network: '📡', service: '🔌', database: '💾', application: '📱', ui: '🖥️', tool: '🛠️' };
    return icons[type] || '📦';
  }

  roundRect(ctx, x, y, w, h, r) {
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.lineTo(x + w - r, y);
    ctx.quadraticCurveTo(x + w, y, x + w, y + r);
    ctx.lineTo(x + w, y + h - r);
    ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
    ctx.lineTo(x + r, y + h);
    ctx.quadraticCurveTo(x, y + h, x, y + h - r);
    ctx.lineTo(x, y + r);
    ctx.quadraticCurveTo(x, y, x + r, y);
    ctx.closePath();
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
    this.startAnimation();
  }

  hide() {
    if (this.windowRef) {
      this.windowRef.classList.remove('show');
      this.windowRef.style.display = 'none';
    }
    this.stopAnimation();
  }

  toggle() {
    if (this.windowRef && this.windowRef.classList.contains('show')) this.hide(); else this.show();
  }

  startAnimation() {
    if (this.animationId) return;
    const animate = () => {
      this.particleSystems = this.particleSystems.filter(ps => ps.progress < 1);
      this.render();
      this.animationId = requestAnimationFrame(animate);
    };
    animate();
  }

  stopAnimation() {
    if (this.animationId) cancelAnimationFrame(this.animationId);
    this.animationId = null;
  }
}