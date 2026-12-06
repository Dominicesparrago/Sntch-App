/**
 * PhoneFrame — Interactive mobile phone frame for app preview
 */

export class PhoneFrame {
  constructor(state, eventBus, simulationEngine, mockData) {
    this.state = state;
    this.eventBus = eventBus;
    this.simulationEngine = simulationEngine;
    this.mockData = mockData;
    this.frame = document.getElementById('phoneFrame');
    this.view = document.getElementById('phoneView');
    this.overlay = document.getElementById('phoneOverlay');
    this.sheet = document.getElementById('phoneSheet');
    this.toast = document.getElementById('phoneToast');
    this.navBar = document.getElementById('phoneNavBar');
    this.isVisible = false;
    this.currentApp = null;
    this.appState = {};
    this.iframe = null;

    this.setupEventListeners();
    this.createNavBar();
  }

  setupEventListeners() {
    // Close on overlay click
    this.overlay.addEventListener('click', (e) => {
      if (e.target === this.overlay) this.closeSheet();
    });

    // Hardware back button simulation (Escape key)
    document.addEventListener('keydown', (e) => {
      if (!this.isVisible) return;
      if (e.key === 'Escape') {
        if (this.overlay.classList.contains('show')) {
          this.closeSheet();
        } else if (this.currentApp && this.currentApp.onBack) {
          this.currentApp.onBack();
        }
      }
    });

    // Listen for simulation events
    this.eventBus.on('simulation:phone:*', (event) => this.handleSimulationEvent(event));
  }

  createNavBar() {
    const navItems = [
      { id: 'home', label: 'Home', icon: this.getHomeIcon() },
      { id: 'work', label: 'Work', icon: this.getWorkIcon() },
      { id: 'results', label: 'Results', icon: this.getResultsIcon() },
      { id: 'profile', label: 'Profile', icon: this.getProfileIcon() }
    ];

    this.navBar.innerHTML = navItems.map(item => `
      <button class="phone-nav-btn" data-nav="${item.id}" aria-label="${item.label}">
        <span class="nav-icon">${item.icon}</span>
        <span>${item.label}</span>
      </button>
    `).join('');

    this.navBar.querySelectorAll('.phone-nav-btn').forEach(btn => {
      btn.addEventListener('click', () => this.handleNavClick(btn.dataset.nav));
    });
  }

  getHomeIcon() {
    return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 9l9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><polyline points="9 22 9 12 15 12 15 22"/></svg>`;
  }

  getWorkIcon() {
    return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8"/><path d="M12 17v4"/></svg>`;
  }

  getResultsIcon() {
    return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><path d="M12 6v6l4 2"/></svg>`;
  }

  getProfileIcon() {
    return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/></svg>`;
  }

  handleNavClick(navId) {
    this.navBar.querySelectorAll('.phone-nav-btn').forEach(btn => {
      btn.classList.toggle('active', btn.dataset.nav === navId);
    });

    if (this.currentApp && this.currentApp.onNavChange) {
      this.currentApp.onNavChange(navId);
    }
  }

  handleSimulationEvent(event) {
    const [, , action] = event.name.split(':');
    switch (action) {
      case 'navigate':
        this.navigateTo(event.data.screen);
        break;
      case 'toast':
        this.showToast(event.data.message);
        break;
      case 'sheet':
        this.showSheet(event.data.content, event.data.actions);
        break;
      case 'nav-update':
        this.updateNavBar(event.data.activeNav);
        break;
    }
  }

  /**
   * Toggle phone frame visibility
   */
  toggle() {
    if (this.isVisible) {
      this.hide();
    } else {
      this.show();
    }
  }

  /**
   * Show phone frame
   */
  show() {
    this.frame.classList.add('show');
    this.frame.classList.remove('minimized');
    this.isVisible = true;
    this.eventBus.emit('phone:shown', {});
  }

  /**
   * Hide phone frame
   */
  hide() {
    this.frame.classList.remove('show');
    this.frame.classList.add('minimized');
    this.isVisible = false;
    this.eventBus.emit('phone:hidden', {});
  }

  /**
   * Minimize phone frame (keep state)
   */
  minimize() {
    this.frame.classList.remove('show');
    this.frame.classList.add('minimized');
    this.isVisible = false;
  }

  /**
   * Check if phone frame is visible
   * @returns {boolean}
   */
  isVisible() {
    return this.isVisible;
  }

  /**
   * Load an app into the phone frame
   * @param {string} appUrl - URL or app identifier
   * @param {Object} options - Load options
   */
  loadApp(appUrl, options = {}) {
    // Clear current view
    this.view.innerHTML = '';

    // If loading the SNTCH redesigned app, load it directly
    if (appUrl === 'sntch-redesigned' || appUrl.includes('mobile-app')) {
      this.loadSntchRedesigned();
      return;
    }

    // Create iframe for other apps
    this.iframe = document.createElement('iframe');
    this.iframe.className = 'app-iframe';
    this.iframe.src = appUrl;
    this.iframe.onload = () => {
      this.eventBus.emit('phone:app-loaded', { url: appUrl });
      this.injectBridge();
    };
    this.iframe.onerror = () => {
      this.eventBus.emit('phone:app-error', { url: appUrl });
    };

    this.view.appendChild(this.iframe);
    this.currentApp = { url: appUrl, options, onNavChange: null, onBack: null };

    // Reset nav bar
    this.navBar.querySelectorAll('.phone-nav-btn').forEach(btn => {
      btn.classList.toggle('active', btn.dataset.nav === 'home');
    });

    this.eventBus.emit('phone:app-changed', { app: appUrl });
  }

  /**
   * Load the SNTCH redesigned mobile app (DESIGN.md Glassmorphism)
   */
  loadSntchRedesigned() {
    this.view.innerHTML = '';
    this.currentApp = { prototype: true, redesigned: true, onNavChange: null, onBack: null };

    // Load the redesigned app via iframe for proper isolation
    this.iframe = document.createElement('iframe');
    this.iframe.className = 'app-iframe';
    this.iframe.src = '../applications/mobile-app/index.html';
    this.iframe.onload = () => {
      this.eventBus.emit('phone:app-loaded', { app: 'sntch-redesigned' });
      // Set up bridge communication
      this.setupRedesignedBridge();
    };
    this.iframe.onerror = () => {
      this.eventBus.emit('phone:app-error', { app: 'sntch-redesigned' });
    };

    this.view.appendChild(this.iframe);

    // Reset nav bar - the redesigned app has its own nav
    this.navBar.style.display = 'none';

    this.eventBus.emit('phone:app-changed', { app: 'sntch-redesigned' });
  }

  /**
   * Set up bridge for redesigned app communication
   */
  setupRedesignedBridge() {
    if (!this.iframe || !this.iframe.contentWindow) return;

    // Listen for messages from the redesigned app
    window.addEventListener('message', (e) => {
      if (e.data?.type === 'sntch:ready') {
        this.eventBus.emit('phone:app-ready', { role: e.data.role });
      }
    });

    // Expose bridge to iframe
    this.iframe.contentWindow.viewEngineBridge = {
      postMessage: (data) => {
        this.iframe.contentWindow.postMessage({ source: 'view-engine', ...data }, '*');
      },
      onMessage: (handler) => {
        window.addEventListener('message', (e) => {
          if (e.data?.source === 'sntch-app') handler(e.data);
        });
      }
    };
  }

  /**
   * Load the SNTCH prototype directly (inline)
   */
  loadSntchPrototype() {
    this.view.innerHTML = '';
    this.currentApp = { prototype: true, onNavChange: null, onBack: null };

    // Create the prototype view
    const prototypeHtml = this.getSntchPrototypeHtml();
    this.view.innerHTML = prototypeHtml;

    // Initialize prototype JS
    this.initSntchPrototype();

    this.eventBus.emit('phone:app-loaded', { app: 'sntch-prototype' });
  }

  getSntchPrototypeHtml() {
    // Return the SNTCH prototype HTML structure
    return `
      <div class="prototype-app" id="prototypeApp">
        <div class="view" id="protoView"></div>
        <div id="protoNav"></div>
        <div class="ov" id="protoOv"></div>
        <div class="toast" id="protoToast"></div>
      </div>
      <style>
        .prototype-app { width: 100%; height: 100%; background: var(--color-surface); position: relative; overflow: hidden; }
        .prototype-app .view { position: absolute; top: 36px; bottom: 80px; left: 0; right: 0; overflow-y: auto; padding: 8px 16px 112px; scrollbar-width: none; }
        .prototype-app .view::-webkit-scrollbar { display: none; }
        .prototype-app .sb { position: absolute; top: 0; left: 0; right: 0; height: 36px; display: flex; justify-content: space-between; align-items: center; padding: 0 26px; font-size: 12px; font-weight: 600; z-index: 15; color: var(--color-text); }
        .prototype-app .sb:after { content: ""; position: absolute; top: 8px; left: 50%; width: 90px; height: 20px; margin-left: -45px; background: var(--color-primary-strong); border-radius: 12px; }
        .prototype-app .nav { position: absolute; left: 0; right: 0; bottom: 0; height: 80px; background: var(--color-card); border-top: 1px solid var(--color-line); display: flex; justify-content: space-around; padding-top: 8px; z-index: 10; }
        .prototype-app .nav button { flex: 1; background: none; border: 0; font-family: inherit; font-size: 11px; font-weight: 600; color: var(--color-text-muted); display: flex; flex-direction: column; align-items: center; gap: 3px; cursor: pointer; }
        .prototype-app .nav i { font-style: normal; width: 40px; height: 26px; border-radius: 13px; display: grid; place-items: center; font-size: 14px; }
        .prototype-app .nav .on { color: var(--color-primary); }
        .prototype-app .nav .on i { background: var(--color-pale); }
        .prototype-app .nav i svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
        .prototype-app .ov { position: absolute; inset: 0; background: var(--color-scrim); display: none; align-items: flex-end; z-index: 20; }
        .prototype-app .ov.on { display: flex; animation: fade-in var(--motion-fast); }
        .prototype-app .sheet { width: 100%; background: var(--color-card); border-radius: var(--radius-sheet) var(--radius-sheet) 0 0; padding: 22px 20px 30px; animation: slide-up var(--motion-sheet-rise) var(--ease-spring); }
        .prototype-app .toast { position: absolute; left: 24px; right: 24px; bottom: 96px; background: var(--color-primary-strong); color: white; border-radius: var(--radius-toast); padding: 12px 14px; font-size: 13px; opacity: 0; transform: translateY(8px); transition: opacity var(--motion-fast), transform var(--motion-fast); z-index: 30; pointer-events: none; }
        .prototype-app .toast.on { opacity: 1; transform: none; }
        .prototype-app .pg { animation: fade-in var(--motion-normal); }
        .prototype-app .center { min-height: 640px; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; }
        .prototype-app .mascot { width: 140px; height: 140px; object-fit: contain; margin-bottom: 6px; }
        .prototype-app .wm { font-size: 34px; font-weight: 700; letter-spacing: 6px; color: var(--color-primary); margin-top: 4px; }
        .prototype-app .c { text-align: center; }
        .prototype-app .foot { font-size: 11px; color: var(--color-text-muted); margin-top: 48px; }
        .prototype-app .h1 { font-size: 24px; line-height: 1.2; font-weight: 700; color: var(--color-primary-strong); margin: 8px 0 8px; letter-spacing: -.2px; }
        .prototype-app .sub { font-size: 14px; color: var(--color-text-muted); margin-bottom: 16px; line-height: 1.5; }
        .prototype-app h3 { font-size: 14px; color: var(--color-primary-strong); font-weight: 700; margin: 24px 0 8px; line-height: 1.3; }
        .prototype-app .top { display: flex; align-items: center; justify-content: space-between; height: 46px; }
        .prototype-app .top b { font-size: 16px; }
        .prototype-app .ib { width: 44px; height: 44px; border-radius: 12px; border: 1px solid var(--color-line); background: var(--color-card); font-size: 18px; color: var(--color-primary); cursor: pointer; font-family: inherit; }
        .prototype-app .card { background: var(--color-card); border: 1px solid var(--color-line); border-radius: var(--radius-card); padding: 16px; margin-bottom: 16px; box-shadow: var(--shadow-sm); }
        .prototype-app .rowc { display: flex; align-items: center; gap: 10px; justify-content: space-between; }
        .prototype-app .left { justify-content: flex-start; }
        .prototype-app .grow { flex: 1; min-width: 0; }
        .prototype-app .rs { font-size: 13px; color: var(--color-text-muted); margin-top: 4px; line-height: 1.45; }
        .prototype-app .row { display: flex; align-items: center; gap: 12px; padding: 12px 2px; border-bottom: 1px solid var(--color-line); }
        .prototype-app .row[onclick] { cursor: pointer; }
        .prototype-app .row b { font-size: 14px; }
        .prototype-app .av { width: 38px; height: 38px; border-radius: 50%; background: var(--color-pale); color: var(--color-primary); display: grid; place-items: center; font-weight: 700; font-size: 13px; flex: none; }
        .prototype-app .pill { font-size: 11px; font-weight: 600; padding: 3px 9px; border-radius: var(--radius-pill); background: var(--color-pale); color: var(--color-primary); white-space: nowrap; }
        .prototype-app .pill.warn { background: var(--color-warning-bg); color: var(--color-warning); }
        .prototype-app .pill.bad { background: var(--color-danger-bg); color: var(--color-danger); }
        .prototype-app .tag { font-size: 12px; font-weight: 600; color: var(--color-primary); }
        .prototype-app .stats { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin-bottom: 16px; }
        .prototype-app .stats .card { margin: 0; }
        .prototype-app .stat b { display: block; font-size: 24px; color: var(--color-primary); }
        .prototype-app .stat span { font-size: 12px; color: var(--color-text-muted); }
        .prototype-app .qa { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
        .prototype-app .qa button { background: var(--color-card); border: 1px solid var(--color-line); border-radius: var(--radius-card); padding: 16px 12px; text-align: left; font-size: 14px; font-weight: 600; color: var(--color-primary); font-family: inherit; cursor: pointer; }
        .prototype-app .btn { width: 100%; height: 50px; border: 0; border-radius: var(--radius-card); background: var(--color-primary); color: white; font-size: 15px; font-weight: 600; font-family: inherit; cursor: pointer; margin-top: 8px; display: block; }
        .prototype-app .btn.ghost { background: var(--color-card); color: var(--color-primary); border: 1px solid var(--color-line); }
        .prototype-app .btn:disabled { background: var(--color-pale); color: var(--color-text-muted); border: 0; cursor: default; }
        .prototype-app .btns { display: flex; gap: 10px; margin-top: 8px; }
        .prototype-app .btns .btn { flex: 1; margin-top: 0; width: auto; }
        .prototype-app input, .prototype-app textarea { width: 100%; border: 1px solid var(--color-line); border-radius: var(--radius-control); padding: 12px 14px; font-family: inherit; font-size: 15px; background: var(--color-card); color: var(--color-text); margin-bottom: 12px; outline: none; resize: none; }
        .prototype-app input:focus, .prototype-app textarea:focus { border-color: var(--color-primary); }
        .prototype-app label { display: block; font-size: 12px; font-weight: 600; color: var(--color-text-muted); margin: 0 0 6px; }
        .prototype-app .err { color: var(--color-danger); font-size: 12px; min-height: 18px; margin-bottom: 8px; }
        .prototype-app .chips { display: flex; gap: 8px; overflow-x: auto; margin-bottom: 12px; scrollbar-width: none; }
        .prototype-app .chip { border: 1px solid var(--color-line); background: var(--color-card); border-radius: var(--radius-pill); padding: 0 16px; min-height: 44px; display: inline-flex; align-items: center; font-size: 13px; color: var(--color-text-muted); white-space: nowrap; font-family: inherit; cursor: pointer; }
        .prototype-app .chip.on { background: var(--color-primary); color: white; border-color: var(--color-primary); }
      </style>
    `;
  }

  initSntchPrototype() {
    // Load the prototype JS logic
    const script = document.createElement('script');
    script.textContent = this.getSntchPrototypeJS();
    document.body.appendChild(script);
  }

  getSntchPrototypeJS() {
    // This would contain the SNTCH prototype JavaScript logic
    // For brevity, returning a minimal version
    return `
      // SNTCH Prototype Logic - Simplified for View Engine
      console.log('SNTCH Prototype loaded in Phone Frame');
      window.SntchProto = {
        navigate: (screen) => console.log('Navigate to:', screen),
        showToast: (msg) => console.log('Toast:', msg),
        showSheet: (content) => console.log('Sheet:', content)
      };
    `;
  }

  /**
   * Inject communication bridge into iframe
   */
  injectBridge() {
    if (!this.iframe || !this.iframe.contentWindow) return;

    const bridge = {
      postMessage: (data) => {
        this.iframe.contentWindow.postMessage({ source: 'view-engine', ...data }, '*');
      },
      onMessage: (handler) => {
        window.addEventListener('message', (e) => {
          if (e.data?.source === 'sntch-app') handler(e.data);
        });
      }
    };

    // Expose bridge to iframe
    this.iframe.contentWindow.viewEngineBridge = bridge;
  }

  /**
   * Navigate to a screen within the current app
   * @param {string} screen - Screen identifier
   */
  navigateTo(screen) {
    if (this.iframe?.contentWindow) {
      this.iframe.contentWindow.postMessage({
        source: 'view-engine',
        action: 'navigate',
        screen
      }, '*');
    }
    this.eventBus.emit('phone:navigate', { screen });
  }

  /**
   * Show a toast message
   * @param {string} message - Toast message
   * @param {number} duration - Duration in ms
   */
  showToast(message, duration = 1900) {
    this.toast.textContent = message;
    this.toast.classList.add('show');
    setTimeout(() => this.toast.classList.remove('show'), duration);
  }

  /**
   * Show a bottom sheet
   * @param {string|HTMLElement} content - Sheet content
   * @param {Array} actions - Action buttons
   */
  showSheet(content, actions = []) {
    this.sheet.innerHTML = '';

    if (typeof content === 'string') {
      this.sheet.innerHTML = content;
    } else {
      this.sheet.appendChild(content);
    }

    if (actions.length > 0) {
      const actionRow = document.createElement('div');
      actionRow.className = 'btns';
      actionRow.style.marginTop = '18px';
      actions.forEach(action => {
        const btn = document.createElement('button');
        btn.className = `btn ${action.primary ? '' : 'ghost'} ${action.destructive ? 'destructive' : ''}`;
        btn.textContent = action.label;
        btn.onclick = () => { action.onClick?.(); this.closeSheet(); };
        actionRow.appendChild(btn);
      });
      this.sheet.appendChild(actionRow);
    }

    this.overlay.classList.add('show');
  }

  /**
   * Close the bottom sheet
   */
  closeSheet() {
    this.overlay.classList.remove('show');
  }

  /**
   * Update nav bar active state
   * @param {string} navId - Active nav ID
   */
  updateNavBar(navId) {
    this.navBar.querySelectorAll('.phone-nav-btn').forEach(btn => {
      btn.classList.toggle('active', btn.dataset.nav === navId);
    });
  }

  /**
   * Get current app state
   * @returns {Object}
   */
  getState() {
    return {
      visible: this.isVisible,
      currentApp: this.currentApp,
      appState: this.appState
    };
  }

  /**
   * Set app state (for persistence)
   * @param {Object} state - State to restore
   */
  setState(state) {
    this.appState = { ...state.appState };
    if (state.currentApp) {
      this.loadApp(state.currentApp.url, state.currentApp.options);
    }
  }
}