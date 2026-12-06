/**
 * EventInspector — Communication and event inspection panel
 */

export class EventInspector {
  constructor(state, eventBus) {
    this.state = state;
    this.eventBus = eventBus;
    this.windowRef = null;
    this.filters = {
      hardware: true,
      software: true,
      network: true,
      database: true,
      error: true,
      warning: true
    };
    this.selectedEvent = null;
    this.maxEvents = 500;
    this.autoScroll = true;
    this.searchQuery = '';

    this.eventBus.on('*', (event) => this.addEvent(event));
  }

  createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = 'event-inspector';
    windowEl.style.width = '900px';
    windowEl.style.height = '600px';
    windowEl.style.left = '100px';
    windowEl.style.top = '100px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/></svg>
          Event Inspector
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg></button>
          <button class="window-control close" title="Close"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
        </div>
      </div>
      <div class="window-content" style="display: flex; flex-direction: column; height: 100%; padding: 0;">
        <!-- Toolbar -->
        <div class="inspector-toolbar" style="display: flex; gap: 8px; padding: 12px; background: var(--color-surface); border-bottom: 1px solid var(--color-line); flex-wrap: wrap;">
          <div class="toolbar-group" style="display: flex; gap: 4px; border-right: 1px solid var(--color-line); padding-right: 12px;">
            <button class="btn btn-sm" id="btnClear" title="Clear Events">Clear</button>
            <button class="btn btn-sm" id="btnPause" title="Pause Auto-scroll">Pause</button>
            <button class="btn btn-sm" id="btnExport" title="Export Events">Export</button>
          </div>
          <div class="toolbar-group" style="display: flex; gap: 4px; border-right: 1px solid var(--color-line); padding: 0 12px;">
            <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; cursor; cursor: pointer;"><input type="checkbox" id="filterHardware" checked> Hardware</label>
            <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; cursor: pointer;"><input type="checkbox" id="filterSoftware" checked> Software</label>
            <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; cursor: pointer;"><input type="checkbox" id="filterNetwork" checked> Network</label>
            <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; cursor: pointer;"><input type="checkbox" id="filterDatabase" checked> Database</label>
          </div>
          <div class="toolbar-group" style="display: flex; gap: 4px; border-right: 1px solid var(--color-line); padding: 0 12px;">
            <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; cursor: pointer;"><input type="checkbox" id="filterError" checked> Errors</label>
            <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; cursor: pointer;"><input type="checkbox" id="filterWarning" checked> Warnings</label>
          </div>
          <div class="toolbar-group" style="display: flex; gap: 8px; align-items: center; flex: 1; justify-content: flex-end;">
            <input type="text" id="searchEvents" class="control-input" placeholder="Search events..." style="width: 200px;">
            <span id="eventCount" style="font-size: 11px; color: var(--color-text-muted);">0 events</span>
          </div>
        </div>

        <!-- Main content -->
        <div class="inspector-main" style="display: flex; flex: 1; overflow: hidden;">
          <!-- Event List -->
          <div class="event-list-panel" style="width: 40%; min-width: 300px; max-width: 500px; border-right: 1px solid var(--color-line); display: flex; flex-direction: column; overflow: hidden;">
            <div class="event-list-header" style="padding: 8px 12px; background: var(--color-surface); border-bottom: 1px solid var(--color-line); font-size: 11px; font-weight: 600; color: var(--color-text-muted); display: flex; gap: 8px;">
              <span style="flex: 1;">Time</span>
              <span style="width: 100px;">Source</span>
              <span style="width: 80px;">Type</span>
              <span>Event</span>
            </div>
            <div class="event-list" id="eventList" style="flex: 1; overflow: auto;"></div>
          </div>

          <!-- Event Detail -->
          <div class="event-detail-panel" style="flex: 1; display: flex; flex-direction: column; overflow: hidden;">
            <div class="detail-header" style="padding: 12px; background: var(--color-surface); border-bottom: 1px solid var(--color-line); display: flex; align-items: center; justify-content: space-between;">
              <div id="detailTitle" style="font-weight: 600; color: var(--color-text);">Select an event to inspect</div>
              <div style="display: flex; gap: 8px;">
                <button class="btn btn-sm ghost" id="btnCopyEvent">Copy JSON</button>
                <button class="btn btn-sm ghost" id="btnRelatedEvents">Related Events</button>
              </div>
            </div>
            <div class="event-detail" id="eventDetail" style="flex: 1; overflow: auto; padding: 16px;">
              <div class="detail-placeholder" style="display: flex; flex-direction: column; align-items: center; justify-content: center; height: 100%; color: var(--color-text-muted); text-align: center;">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" style="width: 64px; height: 64px; margin-bottom: 16px; opacity: 0.5;"><path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/></svg>
                <p>Click an event in the list to view details</p>
              </div>
            </div>
          </div>
        </div>
      </div>
    `;

    this.windowRef = windowEl;
    this.setupEvents();
    return windowEl;
  }

  setupEvents() {
    const w = this.windowRef;

    w.querySelector('#btnClear').addEventListener('click', () => this.clear());
    w.querySelector('#btnPause').addEventListener('click', (e) => {
      this.autoScroll = !this.autoScroll;
      e.target.textContent = this.autoScroll ? 'Pause' : 'Resume';
    });
    w.querySelector('#btnExport').addEventListener('click', () => this.exportEvents());
    w.querySelector('#btnCopyEvent').addEventListener('click', () => this.copySelectedEvent());
    w.querySelector('#btnRelatedEvents').addEventListener('click', () => this.showRelatedEvents());

    // Filters
    ['Hardware', 'Software', 'Network', 'Database', 'Error', 'Warning'].forEach(f => {
      w.querySelector(`#filter${f}`).addEventListener('change', (e) => {
        this.filters[f.toLowerCase()] = e.target.checked;
        this.renderEventList();
      });
    });

    // Search
    w.querySelector('#searchEvents').addEventListener('input', (e) => {
      this.searchQuery = e.target.value.toLowerCase();
      this.renderEventList();
    });

    // Event list delegation
    w.querySelector('#eventList').addEventListener('click', (e) => {
      const item = e.target.closest('.event-item');
      if (item) this.selectEvent(item.dataset.eventId);
    });
  }

  addEvent(event) {
    // Determine event category
    const category = this.categorizeEvent(event);

    const entry = {
      id: event.id,
      timestamp: event.timestamp,
      name: event.name,
      category,
      source: this.extractSource(event),
      type: this.extractType(event),
      data: event.data,
      level: this.extractLevel(event)
    };

    this.events = this.events || [];
    this.events.unshift(entry);
    if (this.events.length > this.maxEvents) this.events.pop();

    if (this.windowRef) {
      this.updateEventCount();
      if (this.autoScroll || this.events.length === 1) {
        this.renderEventList();
      }
    }
  }

  categorizeEvent(event) {
    const name = event.name.toLowerCase();
    if (name.includes('hardware') || name.includes('esp32') || name.includes('tft') || name.includes('uart') || name.includes('button')) return 'hardware';
    if (name.includes('phone') || name.includes('android') || name.includes('app') || name.includes('ui') || name.includes('screen')) return 'software';
    if (name.includes('network') || name.includes('wifi') || name.includes('http') || name.includes('api') || name.includes('connection')) return 'network';
    if (name.includes('database') || name.includes('storage') || name.includes('file') || name.includes('state.json') || name.includes('submission')) return 'database';
    if (name.includes('error') || name.includes('fail') || event.data?.error) return 'error';
    if (name.includes('warn') || name.includes('retry')) return 'warning';
    return 'system';
  }

  extractSource(event) {
    if (event.data?.source) return event.data.source;
    if (event.data?.screenId) return `Screen: ${event.data.screenId}`;
    if (event.data?.from) return event.data.from;
    const parts = event.name.split(':');
    return parts[0] || 'System';
  }

  extractType(event) {
    const name = event.name.toLowerCase();
    if (name.includes('click') || name.includes('press') || name.includes('tap')) return 'Interaction';
    if (name.includes('navigate') || name.includes('route')) return 'Navigation';
    if (name.includes('data') || name.includes('sync') || name.includes('request') || name.includes('response')) return 'Data';
    if (name.includes('error') || name.includes('fail')) return 'Error';
    if (name.includes('state') || name.includes('change')) return 'State';
    return 'Event';
  }

  extractLevel(event) {
    if (event.data?.error || event.name.includes('error') || event.name.includes('fail')) return 'error';
    if (event.name.includes('warn') || event.name.includes('retry')) return 'warning';
    if (event.name.includes('success') || event.name.includes('complete')) return 'success';
    return 'info';
  }

  selectEvent(eventId) {
    const event = this.events.find(e => e.id === eventId);
    if (!event) return;

    this.selectedEvent = event;
    this.renderEventDetail(event);
    this.renderEventList(); // Update selection highlight
  }

  renderEventList() {
    const list = this.windowRef.querySelector('#eventList');
    if (!list) return;

    const filtered = this.events.filter(e => {
      if (!this.filters[e.category]) return false;
      if (this.searchQuery && !e.name.toLowerCase().includes(this.searchQuery) &&
          !e.source.toLowerCase().includes(this.searchQuery) &&
          !JSON.stringify(e.data).toLowerCase().includes(this.searchQuery)) {
        return false;
      }
      return true;
    });

    list.innerHTML = filtered.map(e => `
      <div class="event-item ${this.selectedEvent?.id === e.id ? 'selected' : ''}" data-event-id="${e.id}" style="padding: 8px 12px; border-bottom: 1px solid var(--color-line); cursor: pointer; transition: background var(--motion-fast);">
        <div style="display: flex; gap: 8px; font-size: 11px; font-family: var(--font-family-mono);">
          <span style="color: var(--color-text-muted); width: 70px; flex-shrink: 0;">${new Date(e.timestamp).toLocaleTimeString()}</span>
          <span style="color: var(--color-primary); width: 100px; flex-shrink: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">${e.source}</span>
          <span style="color: var(--color-text-muted); width: 80px; flex-shrink: 0;">${e.type}</span>
          <span style="color: var(--color-text); flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">${e.name}</span>
        </div>
        <div style="margin-top: 2px; display: flex; gap: 4px; font-size: 10px;">
          <span class="badge badge-neutral" style="font-size: 9px; padding: 1px 6px;">${e.category}</span>
          <span class="badge badge-${e.level === 'error' ? 'danger' : e.level === 'warning' ? 'warning' : e.level === 'success' ? 'success' : 'neutral'}" style="font-size: 9px; padding: 1px 6px;">${e.level}</span>
        </div>
      </div>
    `).join('') || '<div style="padding: 16px; color: var(--color-text-muted); text-align: center;">No events match current filters</div>';
  }

  updateEventCount() {
    const countEl = this.windowRef.querySelector('#eventCount');
    if (countEl) countEl.textContent = `${this.events.length} events`;
  }

  renderEventDetail(event) {
    const detail = this.windowRef.querySelector('#eventDetail');
    const title = this.windowRef.querySelector('#detailTitle');
    if (!detail || !title) return;

    title.textContent = event.name;

    const maskedData = this.maskSensitiveData(event.data);

    detail.innerHTML = `
      <div style="display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin-bottom: 16px;">
        <div>
          <h4 style="font-size: 11px; font-weight: 600; color: var(--color-text-muted); margin-bottom: 8px; text-transform: uppercase;">Event Info</h4>
          <div style="font-size: 12px; font-family: var(--font-family-mono); line-height: 1.8;">
            <div><span style="color: var(--color-text-muted);">ID:</span> ${event.id}</div>
            <div><span style="color: var(--color-text-muted);">Time:</span> ${new Date(event.timestamp).toLocaleString()}</div>
            <div><span style="color: var(--color-text-muted);">Category:</span> <span class="badge badge-neutral">${event.category}</span></div>
            <div><span style="color: var(--color-text-muted);">Level:</span> <span class="badge badge-${event.level === 'error' ? 'danger' : event.level === 'warning' ? 'warning' : event.level === 'success' ? 'success' : 'neutral'}">${event.level}</span></div>
            <div><span style="color: var(--color-text-muted);">Source:</span> ${event.source}</div>
            <div><span style="color: var(--color-text-muted);">Type:</span> ${event.type}</div>
          </div>
        </div>
        <div>
          <h4 style="font-size: 11px; font-weight: 600; color: var(--color-text-muted); margin-bottom: 8px; text-transform: uppercase;">Raw Data</h4>
          <pre style="font-size: 11px; font-family: var(--font-family-mono); background: var(--color-surface); padding: 12px; border-radius: 8px; max-height: 300px; overflow: auto; white-space: pre-wrap; word-break: break-word;">${JSON.stringify(maskedData, null, 2)}</pre>
        </div>
      </div>

      ${event.data?.stackTrace ? `
        <div style="margin-top: 16px; padding-top: 16px; border-top: 1px solid var(--color-line);">
          <h4 style="font-size: 11px; font-weight: 600; color: var(--color-text-muted); margin-bottom: 8px; text-transform: uppercase;">Stack Trace</h4>
          <pre style="font-size: 10px; font-family: var(--font-family-mono); background: var(--color-surface); padding: 12px; border-radius: 8px; max-height: 200px; overflow: auto; color: var(--color-danger);">${event.data.stackTrace}</pre>
        </div>
      ` : ''}

      ${event.data?.relatedEvents ? `
        <div style="margin-top: 16px; padding-top: 16px; border-top: 1px solid var(--color-line);">
          <h4 style="font-size: 11px; font-weight: 600; color: var(--color-text-muted); margin-bottom: 8px; text-transform: uppercase;">Related Events</h4>
          <div style="display: flex; flex-wrap: wrap; gap: 8px;">
            ${event.data.relatedEvents.map(id => `<span class="badge badge-neutral" style="font-size: 10px; cursor: pointer;" onclick="window.eventInspector.selectEvent('${id}')">${id}</span>`).join('')}
          </div>
        </div>
      ` : ''}
    `;
  }

  maskSensitiveData(data) {
    if (!data || typeof data !== 'object') return data;

    const sensitiveKeys = ['password', 'pin', 'token', 'authorization', 'credential', 'secret', 'key'];
    const masked = JSON.parse(JSON.stringify(data));

    function mask(obj, path = '') {
      for (const key of Object.keys(obj)) {
        const fullPath = path ? `${path}.${key}` : key;
        if (sensitiveKeys.some(k => key.toLowerCase().includes(k))) {
          obj[key] = '***MASKED***';
        } else if (typeof obj[key] === 'object' && obj[key] !== null) {
          mask(obj[key], fullPath);
        }
      }
    }

    mask(masked);
    return masked;
  }

  clear() {
    this.events = [];
    this.selectedEvent = null;
    this.updateEventCount();
    this.renderEventList();
    this.renderEventDetail({ name: 'Select an event to inspect' });
  }

  exportEvents() {
    const data = JSON.stringify(this.events, null, 2);
    const blob = new Blob([data], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `sntch-events-${new Date().toISOString().slice(0, 19).replace(/:/g, '-')}.json`;
    a.click();
    URL.revokeObjectURL(url);
  }

  copySelectedEvent() {
    if (!this.selectedEvent) return;
    navigator.clipboard.writeText(JSON.stringify(this.selectedEvent, null, 2));
    this.eventBus.emit('console:log', { message: 'Event copied to clipboard', level: 'success' });
  }

  showRelatedEvents() {
    if (!this.selectedEvent || !this.selectedEvent.data?.relatedEvents) return;
    // Could open a modal with related events
    console.log('Related events:', this.selectedEvent.data.relatedEvents);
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
    this.renderEventList();
    this.updateEventCount();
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