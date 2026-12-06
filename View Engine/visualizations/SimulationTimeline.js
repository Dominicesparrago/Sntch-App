/**
 * SimulationTimeline — Timeline and playback controls for simulation events
 */

export class SimulationTimeline {
  constructor(state, eventBus, simulationEngine) {
    this.state = state;
    this.eventBus = eventBus;
    this.simulationEngine = simulationEngine;
    this.windowRef = null;
    this.events = [];
    this.playing = false;
    this.currentTime = 0;
    this.playbackSpeed = 1;
    this.timeScale = 1; // pixels per second
    this.startTime = null;
    this.animationId = null;
    this.selectedEvent = null;
    this.bookmarks = [];
    this.maxEvents = 1000;

    this.eventBus.on('simulation:*', (event) => this.addEvent(event));
    this.eventBus.on('hardware:*', (event) => this.addEvent(event));
    this.eventBus.on('phone:*', (event) => this.addEvent(event));
  }

  createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = 'timeline';
    windowEl.style.width = '1000px';
    windowEl.style.height = '500px';
    windowEl.style.left = '100px';
    windowEl.style.top = '100px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="3" width="20" height="18" rx="2"/><path d="M8 21h8"/><path d="M12 17v4"/><path d="M6 9h12"/><path d="M6 14h12"/></svg>
          Simulation Timeline
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg></button>
          <button class="window-control close" title="Close"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
        </div>
      </div>
      <div class="window-content" style="display: flex; flex-direction: column; height: 100%; padding: 0;">
        <!-- Timeline Header -->
        <div class="timeline-header">
          <div class="timeline-controls" style="display: flex; align-items: center; gap: 4px;">
            <button class="timeline-control-btn" id="btnRestart" title="Restart" aria-label="Restart"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M3 12a9 9 0 1 0 9-9 9.75"/><path d="M3 9h9v6"/></svg></button>
            <button class="timeline-control-btn" id="btnStepBack" title="Step Back" aria-label="Step Back"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="11 19 2 12 11 5"/><path d="M22 19h-7"/></svg></button>
            <button class="timeline-control-btn" id="btnPlay" title="Play" aria-label="Play"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="5 3 19 12 5 21"/></svg></button>
            <button class="timeline-control-btn" id="btnPause" title="Pause" aria-label="Pause" style="display: none;"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="6" y="4" width="4" height="16"/><rect x="14" y="4" width="4" height="16"/></svg></button>
            <button class="timeline-control-btn" id="btnStepForward" title="Step Forward" aria-label="Step Forward"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="13 19 22 12 13 5"/><path d="M2 19h7"/></svg></button>
            <button class="timeline-control-btn" id="btnBookmark" title="Add Bookmark" aria-label="Add Bookmark"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z"/></svg></button>
          </div>
          <div class="timeline-speed" style="display: flex; align-items: center; gap: 8px; margin-left: 16px;">
            <span>Speed:</span>
            <select id="playbackSpeed" class="control-select" style="min-width: 80px;">
              <option value="0.25">0.25x</option>
              <option value="0.5">0.5x</option>
              <option value="1" selected>1x</option>
              <option value="2">2x</option>
              <option value="4">4x</option>
              <option value="8">8x</option>
            </select>
          </div>
          <div class="timeline-time" style="margin-left: 16px; font-family: var(--font-family-mono); font-size: 12px; color: var(--color-text-muted);">
            <span id="currentTime">0.00s</span> / <span id="totalTime">0.00s</span>
          </div>
        </div>

        <!-- Timeline Track -->
        <div class="timeline-track" id="timelineTrack">
          <div class="timeline-ruler" id="timelineRuler"></div>
          <div class="timeline-lanes" id="timelineLanes"></div>
          <div class="timeline-playhead" id="playhead" style="display: none;"></div>
        </div>
      </div>
    `;

    this.windowRef = windowEl;
    this.setupEvents();
    this.renderLanes();
    return windowEl;
  }

  setupEvents() {
    const w = this.windowRef;

    w.querySelector('#btnPlay').addEventListener('click', () => this.play());
    w.querySelector('#btnPause').addEventListener('click', () => this.pause());
    w.querySelector('#btnRestart').addEventListener('click', () => this.restart());
    w.querySelector('#btnStepBack').addEventListener('click', () => this.step(-1));
    w.querySelector('#btnStepForward').addEventListener('click', () => this.step(1));
    w.querySelector('#btnBookmark').addEventListener('click', () => this.addBookmark());

    w.querySelector('#playbackSpeed').addEventListener('change', (e) => {
      this.playbackSpeed = parseFloat(e.target.value);
    });

    // Timeline track clicks for seeking
    w.querySelector('#timelineTrack').addEventListener('click', (e) => {
      if (e.target === w.querySelector('#timelineTrack') || e.target === w.querySelector('#timelineLanes')) {
        const rect = w.querySelector('#timelineTrack').getBoundingClientRect();
        const x = e.clientX - rect.left;
        this.seekToPosition(x);
      }
    });

    // Drag playhead
    let dragging = false;
    const playhead = w.querySelector('#playhead');
    playhead.addEventListener('mousedown', (e) => {
      dragging = true;
      e.stopPropagation();
    });
    document.addEventListener('mousemove', (e) => {
      if (dragging) {
        const track = w.querySelector('#timelineTrack');
        const rect = track.getBoundingClientRect();
        const x = e.clientX - rect.left;
        this.seekToPosition(x);
      }
    });
    document.addEventListener('mouseup', () => { dragging = false; });
  }

  addEvent(event) {
    const entry = {
      id: event.id,
      timestamp: event.timestamp,
      name: event.name,
      category: this.categorizeEvent(event),
      source: this.extractSource(event),
      type: this.extractType(event),
      data: event.data,
      level: this.extractLevel(event)
    };

    this.events.push(entry);
    if (this.events.length > this.maxEvents) this.events.shift();

    if (this.windowRef) {
      this.renderEvents();
      this.updateTimeDisplay();
    }
  }

  categorizeEvent(event) {
    const name = event.name.toLowerCase();
    if (name.includes('hardware') || name.includes('esp32') || name.includes('tft') || name.includes('uart') || name.includes('button')) return 'hardware';
    if (name.includes('phone') || name.includes('android') || name.includes('app') || name.includes('ui') || name.includes('screen')) return 'software';
    if (name.includes('network') || name.includes('wifi') || name.includes('http') || name.includes('api') || name.includes('connection')) return 'network';
    if (name.includes('database') || name.includes('storage') || name.includes('file') || name.includes('state.json') || name.includes('submission')) return 'database';
    if (name.includes('error') || name.includes('fail') || event.data?.error) return 'error';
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

  renderLanes() {
    const lanes = this.windowRef.querySelector('#timelineLanes');
    const categories = [
      { id: 'hardware', label: 'Hardware', color: '#14532D' },
      { id: 'software', label: 'Software', color: '#059669' },
      { id: 'network', label: 'Network', color: '#B45309' },
      { id: 'database', label: 'Database', color: '#7C3AED' },
      { id: 'system', label: 'System', color: '#6B7280' }
    ];

    lanes.innerHTML = categories.map(cat => `
      <div class="timeline-lane" data-category="${cat.id}" style="top: ${categories.indexOf(cat) * 40 + 24}px;">
        <span class="timeline-lane-label" style="color: ${cat.color};">${cat.label}</span>
      </div>
    `).join('');
  }

  renderEvents() {
    const lanes = this.windowRef.querySelector('#timelineLanes');
    if (!lanes) return;

    // Clear existing events (keep labels)
    lanes.querySelectorAll('.timeline-event').forEach(e => e.remove());

    if (this.events.length === 0) return;

    // Find time range
    const times = this.events.map(e => e.timestamp);
    const minTime = Math.min(...times);
    const maxTime = Math.max(...times);
    const timeRange = maxTime - minTime || 1;

    const track = this.windowRef.querySelector('#timelineTrack');
    const trackWidth = track.clientWidth;
    this.timeScale = trackWidth / (timeRange / 1000); // pixels per second

    this.events.forEach(event => {
      const lane = lanes.querySelector(`[data-category="${event.category}"]`);
      if (!lane) return;

      const timeOffset = (event.timestamp - minTime) / 1000; // seconds
      const left = timeOffset * this.timeScale;
      const width = Math.max(20, 60 / this.view.scale || 60);

      const eventEl = document.createElement('div');
      eventEl.className = `timeline-event ${event.category}`;
      eventEl.style.left = `${left}px`;
      eventEl.style.width = `${width}px`;
      eventEl.dataset.eventId = event.id;
      eventEl.title = `${event.name} (${new Date(event.timestamp).toLocaleTimeString()})`;
      eventEl.innerHTML = `
        <span style="white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${event.name}</span>
      `;

      eventEl.addEventListener('click', (e) => {
        e.stopPropagation();
        this.selectEvent(event.id);
      });

      lane.appendChild(eventEl);
    });

    this.updateRuler(minTime, maxTime);
  }

  updateRuler(minTime, maxTime) {
    const ruler = this.windowRef.querySelector('#timelineRuler');
    const trackWidth = this.windowRef.querySelector('#timelineTrack').clientWidth;
    const timeRange = maxTime - minTime;
    const seconds = timeRange / 1000;

    // Determine tick interval
    let tickInterval = 1; // seconds
    if (seconds > 120) tickInterval = 30;
    else if (seconds > 60) tickInterval = 10;
    else if (seconds > 30) tickInterval = 5;
    else if (seconds > 10) tickInterval = 2;

    const majorInterval = tickInterval * 5;

    ruler.innerHTML = '';
    for (let t = 0; t <= seconds; t += tickInterval) {
      const left = (t / seconds) * trackWidth;
      const isMajor = t % majorInterval === 0;

      const mark = document.createElement('div');
      mark.className = `timeline-ruler-mark ${isMajor ? 'major' : ''}`;
      mark.style.left = `${left}px`;
      ruler.appendChild(mark);

      if (isMajor) {
        const label = document.createElement('div');
        label.className = 'timeline-ruler-label';
        label.style.left = `${left}px`;
        label.textContent = this.formatTime(minTime + t * 1000);
        ruler.appendChild(label);
      }
    }
  }

  formatTime(ms) {
    const date = new Date(ms);
    return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  }

  updateTimeDisplay() {
    if (this.events.length === 0) return;
    const times = this.events.map(e => e.timestamp);
    const minTime = Math.min(...times);
    const maxTime = Math.max(...times);
    this.windowRef.querySelector('#totalTime').textContent = this.formatTime(maxTime).replace(/^\d+:\d+:/, '');
    this.windowRef.querySelector('#currentTime').textContent = this.formatTime(this.currentTime || minTime).replace(/^\d+:\d+:/, '');
  }

  selectEvent(eventId) {
    this.selectedEvent = this.events.find(e => e.id === eventId);
    this.windowRef.querySelectorAll('.timeline-event').forEach(el => {
      el.classList.toggle('selected', el.dataset.eventId === eventId);
    });
    if (this.selectedEvent) {
      this.eventBus.emit('timeline:event-selected', { event: this.selectedEvent });
    }
  }

  play() {
    this.playing = true;
    this.windowRef.querySelector('#btnPlay').style.display = 'none';
    this.windowRef.querySelector('#btnPause').style.display = 'flex';
    this.startTime = Date.now() - this.currentTime;
    this.animate();
  }

  pause() {
    this.playing = false;
    this.windowRef.querySelector('#btnPlay').style.display = 'flex';
    this.windowRef.querySelector('#btnPause').style.display = 'none';
    if (this.animationId) cancelAnimationFrame(this.animationId);
  }

  restart() {
    this.currentTime = 0;
    this.pause();
    this.updatePlayhead();
    if (this.events.length > 0) {
      const minTime = Math.min(...this.events.map(e => e.timestamp));
      this.currentTime = minTime;
    }
  }

  step(direction) {
    if (this.events.length === 0) return;
    const sorted = [...this.events].sort((a, b) => a.timestamp - b.timestamp);
    const currentIndex = this.selectedEvent ? sorted.findIndex(e => e.id === this.selectedEvent.id) : -1;
    const nextIndex = Math.max(0, Math.min(sorted.length - 1, currentIndex + direction));
    this.selectEvent(sorted[nextIndex].id);
    this.currentTime = sorted[nextIndex].timestamp;
    this.updatePlayhead();
  }

  addBookmark() {
    if (this.selectedEvent) {
      this.bookmarks.push({
        time: this.selectedEvent.timestamp,
        eventId: this.selectedEvent.id,
        label: this.selectedEvent.name
      });
      this.eventBus.emit('console:log', { message: `Bookmark added: ${this.selectedEvent.name}`, level: 'success' });
    }
  }

  seekToPosition(x) {
    if (this.events.length === 0) return;
    const track = this.windowRef.querySelector('#timelineTrack');
    const trackWidth = track.clientWidth;
    const ratio = Math.max(0, Math.min(1, x / trackWidth));

    const times = this.events.map(e => e.timestamp);
    const minTime = Math.min(...times);
    const maxTime = Math.max(...times);
    const timeRange = maxTime - minTime;

    this.currentTime = minTime + timeRange * ratio;
    this.updatePlayhead();

    // Find nearest event
    const nearest = this.events.reduce((prev, curr) =>
      Math.abs(curr.timestamp - this.currentTime) < Math.abs(prev.timestamp - this.currentTime) ? curr : prev
    );
    this.selectEvent(nearest.id);
  }

  updatePlayhead() {
    if (this.events.length === 0) return;
    const playhead = this.windowRef.querySelector('#playhead');
    const track = this.windowRef.querySelector('#timelineTrack');
    const trackWidth = track.clientWidth;

    const times = this.events.map(e => e.timestamp);
    const minTime = Math.min(...times);
    const maxTime = Math.max(...times);
    const timeRange = maxTime - minTime || 1;

    const ratio = (this.currentTime - minTime) / timeRange;
    const left = ratio * trackWidth;

    playhead.style.left = `${left}px`;
    playhead.style.display = 'block';
  }

  animate() {
    if (!this.playing) return;

    const now = Date.now();
    this.currentTime = now - this.startTime;
    this.updatePlayhead();
    this.updateTimeDisplay();

    // Check for events at current time
    this.events.forEach(event => {
      if (!event._played && event.timestamp <= this.currentTime) {
        event._played = true;
        this.eventBus.emit('timeline:event-triggered', { event });
      }
    });

    // Check if we've reached the end
    const maxTime = Math.max(...this.events.map(e => e.timestamp));
    if (this.currentTime >= maxTime) {
      this.pause();
      this.eventBus.emit('timeline:ended', {});
      return;
    }

    this.animationId = requestAnimationFrame(() => this.animate());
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
    this.renderEvents();
    this.updateTimeDisplay();
  }

  hide() {
    if (this.windowRef) {
      this.windowRef.classList.remove('show');
      this.windowRef.style.display = 'none';
    }
    this.pause();
  }

  toggle() {
    if (this.windowRef && this.windowRef.classList.contains('show')) this.hide(); else this.show();
  }
}