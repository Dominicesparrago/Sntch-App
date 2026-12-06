/**
 * DesktopManager — Window management and desktop environment
 */

export class DesktopManager {
  constructor(state, eventBus) {
    this.state = state;
    this.eventBus = eventBus;
    this.windows = new Map();
    this.draggedWindow = null;
    this.dragOffset = { x: 0, y: 0 };
    this.resizedWindow = null;
    this.resizeStart = { x: 0, y: 0, width: 0, height: 0 };
    this.windowContainer = document.getElementById('windowContainer');
    this.taskbarApps = document.getElementById('taskbarApps');
    this.desktopIcons = document.getElementById('desktopIcons');

    this.setupEventListeners();
    this.setupDesktopIcons();
  }

  setupEventListeners() {
    // Global mouse events for drag/resize
    document.addEventListener('mousemove', this.handleMouseMove.bind(this));
    document.addEventListener('mouseup', this.handleMouseUp.bind(this));

    // Keyboard shortcuts
    document.addEventListener('keydown', this.handleKeyDown.bind(this));

    // Window focus on click
    this.windowContainer.addEventListener('mousedown', (e) => {
      const windowEl = e.target.closest('.window');
      if (windowEl) this.focusWindow(windowEl);
    });

    // Taskbar app clicks
    this.taskbarApps.addEventListener('click', (e) => {
      const btn = e.target.closest('.taskbar-app');
      if (btn) {
        const appId = btn.dataset.app;
        this.toggleApp(appId);
      }
    });

    // Start button
    document.getElementById('startBtn')?.addEventListener('click', () => {
      this.showStartMenu();
    });

    // Close start menu on outside click
    document.addEventListener('click', (e) => {
      if (!e.target.closest('.start-menu') && !e.target.closest('#startBtn')) {
        this.hideStartMenu();
      }
    });
  }

  setupDesktopIcons() {
    this.desktopIcons.addEventListener('dblclick', (e) => {
      const icon = e.target.closest('.desktop-icon');
      if (icon) {
        const appId = icon.dataset.app;
        this.openApp(appId);
      }
    });

    this.desktopIcons.addEventListener('click', (e) => {
      const icon = e.target.closest('.desktop-icon');
      if (icon) {
        document.querySelectorAll('.desktop-icon').forEach(i => i.classList.remove('selected'));
        icon.classList.add('selected');
      } else {
        document.querySelectorAll('.desktop-icon').forEach(i => i.classList.remove('selected'));
      }
    });
  }

  handleKeyDown(e) {
    // Alt+Tab for window switching
    if (e.altKey && e.key === 'Tab') {
      e.preventDefault();
      this.cycleWindows(e.shiftKey ? -1 : 1);
    }

    // Escape to close modals/start menu
    if (e.key === 'Escape') {
      this.hideStartMenu();
    }

    // Win+D to show desktop
    if (e.metaKey && e.key === 'd') {
      e.preventDefault();
      this.toggleShowDesktop();
    }
  }

  handleMouseMove(e) {
    if (this.draggedWindow) {
      const x = e.clientX - this.dragOffset.x;
      const y = e.clientY - this.dragOffset.y;
      this.draggedWindow.style.left = `${Math.max(0, Math.min(x, window.innerWidth - 200))}px`;
      this.draggedWindow.style.top = `${Math.max(0, Math.min(y, window.innerHeight - 200))}px`;
    }

    if (this.resizedWindow) {
      const width = this.resizeStart.width + (e.clientX - this.resizeStart.x);
      const height = this.resizeStart.height + (e.clientY - this.resizeStart.y);
      this.resizedWindow.style.width = `${Math.max(320, width)}px`;
      this.resizedWindow.style.height = `${Math.max(240, height)}px`;
    }
  }

  handleMouseUp() {
    this.draggedWindow = null;
    this.resizedWindow = null;
  }

  /**
   * Create a new window for an app
   * @param {Object} app - App configuration
   * @returns {HTMLElement} Window element
   */
  createWindow(app) {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = app.id;
    windowEl.style.left = `${50 + this.windows.size * 30}px`;
    windowEl.style.top = `${50 + this.windows.size * 30}px`;
    windowEl.style.width = '900px';
    windowEl.style.height = '600px';

    // Get app-specific content
    const content = this.getAppContent(app.id);

    windowEl.innerHTML = `
      <div class="window-header" data-drag="true">
        <div class="window-title">
          ${content.icon ? `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" class="app-icon">${content.icon}</svg>` : ''}
          <span>${app.name}</span>
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize" aria-label="Minimize">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg>
          </button>
          <button class="window-control maximize" title="Maximize" aria-label="Maximize">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="18" height="18" rx="2"/></svg>
          </button>
          <button class="window-control close" title="Close" aria-label="Close">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg>
          </button>
        </div>
      </div>
      <div class="window-content">${content.html}</div>
      <div class="window-resize-handle" data-resize="se"></div>
    `;

    this.setupWindowEvents(windowEl, app);
    this.windowContainer.appendChild(windowEl);
    this.windows.set(app.id, windowEl);

    // Trigger show animation
    requestAnimationFrame(() => windowEl.classList.add('show'));

    this.focusWindow(windowEl);
    this.updateTaskbarApp(app.id, true);

    this.eventBus.emit('window:created', { appId: app.id, window: windowEl });
    return windowEl;
  }

  getAppContent(appId) {
    const contents = {
      'desktop-app': {
        icon: '<rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8"/><path d="M12 17v4"/>',
        html: this.getDesktopAppContent()
      },
      'phone-app': {
        icon: '<rect x="5" y="2" width="14" height="20" rx="2"/><path d="M12 18h.01"/>',
        html: '<div id="desktopAppContent">Desktop app content loads here</div>'
      },
      'hardware-sim': {
        icon: '<rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8"/><path d="M12 17v4"/><path d="M2 9h20"/><circle cx="12" cy="10" r="3"/>',
        html: '<div id="hardwareSimContent">Hardware simulator loads here</div>'
      },
      'arch-visualizer': {
        icon: '<circle cx="6" cy="6" r="3"/><circle cx="18" cy="6" r="3"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="18" r="3"/><path d="M9 6h6"/><path d="M9 18h6"/><path d="M6 9v6"/><path d="M18 9v6"/>',
        html: '<div id="archVizContent" class="arch-canvas-container"></div>'
      },
      'event-inspector': {
        icon: '<path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/>',
        html: '<div id="eventInspectorContent"></div>'
      },
      'timeline': {
        icon: '<rect x="2" y="3" width="20" height="18" rx="2"/><path d="M8 21h8"/><path d="M12 17v4"/><path d="M6 9h12"/><path d="M6 14h12"/>',
        html: '<div id="timelineContent"></div>'
      },
      'control-center': {
        icon: '<circle cx="12" cy="12" r="3"/><path d="M12 1v2"/><path d="M12 21v2"/><path d="M4.22 4.22l1.42 1.42"/><path d="M18.36 18.36l1.42 1.42"/><path d="M1 12h2"/><path d="M21 12h2"/><path d="M4.22 19.78l1.42-1.42"/><path d="M18.36 5.64l1.42-1.42"/>',
        html: '<div id="controlCenterContent"></div>'
      },
      'design-compare': {
        icon: '<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>',
        html: '<div id="designCompareContent"></div>'
      },
      'debug-console': {
        icon: '<path d="M8 6h13"/><path d="M8 12h13"/><path d="M8 18h13"/><path d="M3 6h.01"/><path d="M3 12h.01"/><path d="M3 18h.01"/>',
        html: '<div id="debugConsoleContent"></div>'
      }
    };

    return contents[appId] || { html: '<div>App content not found</div>' };
  }

  getDesktopAppContent() {
    // This will load the SNTCH prototype desktop app
    return `
      <div class="desktop-app-container" style="width: 100%; height: 100%;">
        <iframe src="../applications/desktop-app/index.html" class="app-iframe" style="width: 100%; height: 100%; border: none; border-radius: 0 0 var(--radius-xl) var(--radius-xl);"></iframe>
      </div>
    `;
  }

  setupWindowEvents(windowEl, app) {
    const header = windowEl.querySelector('.window-header');
    const closeBtn = windowEl.querySelector('.window-control.close');
    const minimizeBtn = windowEl.querySelector('.window-control.minimize');
    const maximizeBtn = windowEl.querySelector('.window-control.maximize');
    const resizeHandle = windowEl.querySelector('.window-resize-handle');

    // Drag
    header.addEventListener('mousedown', (e) => {
      if (e.target.closest('.window-control')) return;
      this.startDrag(windowEl, e);
    });

    // Close
    closeBtn.addEventListener('click', () => this.closeWindow(windowEl));

    // Minimize
    minimizeBtn.addEventListener('click', () => this.minimizeWindow(windowEl));

    // Maximize
    maximizeBtn.addEventListener('click', () => this.maximizeWindow(windowEl));

    // Resize
    resizeHandle.addEventListener('mousedown', (e) => {
      e.stopPropagation();
      this.startResize(windowEl, e);
    });

    // Focus on content click
    windowEl.querySelector('.window-content').addEventListener('mousedown', () => {
      this.focusWindow(windowEl);
    });
  }

  startDrag(windowEl, e) {
    this.draggedWindow = windowEl;
    const rect = windowEl.getBoundingClientRect();
    this.dragOffset = { x: e.clientX - rect.left, y: e.clientY - rect.top };
    this.focusWindow(windowEl);
    windowEl.style.transition = 'none';
  }

  startResize(windowEl, e) {
    this.resizedWindow = windowEl;
    const rect = windowEl.getBoundingClientRect();
    this.resizeStart = { x: e.clientX, y: e.clientY, width: rect.width, height: rect.height };
    windowEl.style.transition = 'none';
    e.stopPropagation();
  }

  focusWindow(windowEl) {
    if (this.state.activeWindow === windowEl) return;

    // Remove active from previous
    if (this.state.activeWindow) {
      this.state.activeWindow.classList.remove('active');
      const prevAppId = this.state.activeWindow.dataset.appId;
      this.updateTaskbarApp(prevAppId, true, false);
    }

    // Set new active
    this.state.activeWindow = windowEl;
    windowEl.classList.add('active');
    this.state.zIndexCounter++;
    windowEl.style.zIndex = this.state.zIndexCounter;

    const appId = windowEl.dataset.appId;
    this.updateTaskbarApp(appId, true, true);

    this.eventBus.emit('window:focus', { appId, window: windowEl });
  }

  closeWindow(windowEl) {
    const appId = windowEl.dataset.appId;
    windowEl.classList.remove('show');
    windowEl.style.opacity = '0';
    windowEl.style.transform = 'scale(0.95)';

    setTimeout(() => {
      windowEl.remove();
      this.windows.delete(appId);
      this.updateTaskbarApp(appId, false);

      if (this.state.activeWindow === windowEl) {
        this.state.activeWindow = null;
        // Focus next window
        const windows = Array.from(this.windows.values());
        if (windows.length > 0) {
          this.focusWindow(windows[windows.length - 1]);
        }
      }

      this.eventBus.emit('window:closed', { appId });
    }, 200);
  }

  minimizeWindow(windowEl) {
    windowEl.classList.remove('show');
    windowEl.style.opacity = '0';
    windowEl.style.transform = 'scale(0.9)';
    windowEl.style.pointerEvents = 'none';
    windowEl.dataset.minimized = 'true';

    const appId = windowEl.dataset.appId;
    this.updateTaskbarApp(appId, true, false);
  }

  maximizeWindow(windowEl) {
    const isMaximized = windowEl.dataset.maximized === 'true';

    if (isMaximized) {
      // Restore
      windowEl.style.width = windowEl.dataset.prevWidth || '900px';
      windowEl.style.height = windowEl.dataset.prevHeight || '600px';
      windowEl.style.left = windowEl.dataset.prevLeft || '100px';
      windowEl.style.top = windowEl.dataset.prevTop || '100px';
      windowEl.dataset.maximized = 'false';
    } else {
      // Maximize
      windowEl.dataset.prevWidth = windowEl.style.width;
      windowEl.dataset.prevHeight = windowEl.style.height;
      windowEl.dataset.prevLeft = windowEl.style.left;
      windowEl.dataset.prevTop = windowEl.style.top;
      windowEl.style.width = 'calc(100vw - 40px)';
      windowEl.style.height = 'calc(100vh - 100px)';
      windowEl.style.left = '20px';
      windowEl.style.top = '20px';
      windowEl.dataset.maximized = 'true';
    }
  }

  toggleApp(appId) {
    const windowEl = this.windows.get(appId);
    if (windowEl) {
      if (windowEl.dataset.minimized === 'true' || !windowEl.classList.contains('show')) {
        this.restoreWindow(windowEl);
      } else if (this.state.activeWindow === windowEl) {
        this.minimizeWindow(windowEl);
      } else {
        this.focusWindow(windowEl);
      }
    } else {
      const app = this.state.apps.get(appId);
      if (app) this.openApp(appId);
    }
  }

  restoreWindow(windowEl) {
    windowEl.style.pointerEvents = 'auto';
    windowEl.dataset.minimized = 'false';
    requestAnimationFrame(() => {
      windowEl.classList.add('show');
    });
    this.focusWindow(windowEl);
  }

  openApp(appId) {
    const app = this.state.apps.get(appId);
    if (!app) return;

    // Check single instance
    if (app.singleInstance && this.windows.has(appId)) {
      const existing = this.windows.get(appId);
      this.restoreWindow(existing);
      this.focusWindow(existing);
      return;
    }

    this.createWindow(app);
  }

  updateTaskbarApp(appId, running, active = false) {
    const btn = this.taskbarApps.querySelector(`.taskbar-app[data-app="${appId}"]`);
    if (btn) {
      btn.classList.toggle('running', running);
      btn.classList.toggle('active', active);
      btn.setAttribute('aria-selected', active);
    }
  }

  cycleWindows(direction) {
    const windows = Array.from(this.windows.values()).filter(w => w.dataset.minimized !== 'true');
    if (windows.length === 0) return;

    const currentIndex = windows.indexOf(this.state.activeWindow);
    let nextIndex = currentIndex + direction;
    if (nextIndex >= windows.length) nextIndex = 0;
    if (nextIndex < 0) nextIndex = windows.length - 1;

    this.focusWindow(windows[nextIndex]);
  }

  toggleShowDesktop() {
    const allMinimized = Array.from(this.windows.values()).every(w => w.dataset.minimized === 'true');

    if (allMinimized) {
      // Restore all
      this.windows.forEach(w => this.restoreWindow(w));
    } else {
      // Minimize all
      this.windows.forEach(w => {
        if (w.dataset.minimized !== 'true') this.minimizeWindow(w);
      });
    }
  }

  showStartMenu() {
    // TODO: Implement start menu
    console.log('Start menu clicked');
  }

  hideStartMenu() {
    const menu = document.querySelector('.start-menu');
    if (menu) menu.remove();
  }

  getWindow(appId) {
    return this.windows.get(appId);
  }

  getAllWindows() {
    return Array.from(this.windows.values());
  }
}