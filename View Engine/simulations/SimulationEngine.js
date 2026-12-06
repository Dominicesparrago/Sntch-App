/**
 * SimulationEngine — Core simulation coordinator
 */

export class SimulationEngine {
  constructor(eventBus, mockData) {
    this.eventBus = eventBus;
    this.mockData = mockData;
    this.running = false;
    this.paused = false;
    this.simulationTime = 0;
    this.speed = 1;
    this.startTime = null;
    this.animationId = null;
    this.eventQueue = [];
    this.deterministic = true;
    this.scenario = null;
    this.scenarioStep = 0;

    this.eventBus.on('control:*', (event) => this.handleControlEvent(event));
    this.eventBus.on('simulation:*', (event) => this.handleSimulationEvent(event));
  }

  handleControlEvent(event) {
    const action = event.name.split(':').pop();
    switch (action) {
      case 'hardware-changed':
        this.updateHardwareState(event.data.hardware);
        break;
      case 'network-changed':
        this.updateNetworkState(event.data.network);
        break;
      case 'backend-changed':
        this.updateBackendState(event.data.backend);
        break;
    }
  }

  handleSimulationEvent(event) {
    // Log simulation events for timeline
    this.eventQueue.push({
      time: this.simulationTime,
      event: event.name,
      data: event.data
    });
  }

  updateHardwareState(hardware) {
    this.hardwareState = hardware;
    this.eventBus.emit('simulation:hardware-state', { hardware });
  }

  updateNetworkState(network) {
    this.networkState = network;
    this.eventBus.emit('simulation:network-state', { network });
  }

  updateBackendState(backend) {
    this.backendState = backend;
    this.eventBus.emit('simulation:backend-state', { backend });
  }

  start() {
    if (this.running) return;
    this.running = true;
    this.paused = false;
    this.startTime = Date.now() - this.simulationTime;
    this.loop();
    this.eventBus.emit('simulation:started', { timestamp: Date.now() });
  }

  stop() {
    this.running = false;
    this.paused = false;
    if (this.animationId) cancelAnimationFrame(this.animationId);
    this.simulationTime = 0;
    this.eventBus.emit('simulation:stopped', { timestamp: Date.now() });
  }

  pause() {
    this.paused = true;
    this.eventBus.emit('simulation:paused', { timestamp: Date.now() });
  }

  resume() {
    if (!this.running) this.start();
    else this.paused = false;
    this.startTime = Date.now() - this.simulationTime;
    this.eventBus.emit('simulation:resumed', { timestamp: Date.now() });
  }

  reset() {
    this.stop();
    this.simulationTime = 0;
    this.eventQueue = [];
    this.scenario = null;
    this.scenarioStep = 0;
    this.eventBus.emit('simulation:reset', { timestamp: Date.now() });
  }

  setSpeed(speed) {
    this.speed = Math.max(0.1, Math.min(10, speed));
  }

  loop() {
    if (!this.running || this.paused) {
      this.animationId = requestAnimationFrame(() => this.loop());
      return;
    }

    const now = Date.now();
    const delta = (now - this.startTime) * this.speed - this.simulationTime;
    this.simulationTime = (now - this.startTime) * this.speed;

    // Process scenario steps
    if (this.scenario && this.scenario.config.sequence) {
      while (this.scenarioStep < this.scenario.config.sequence.length) {
        const step = this.scenario.config.sequence[this.scenarioStep];
        if (step.delay <= this.simulationTime) {
          this.executeScenarioStep(step);
          this.scenarioStep++;
        } else break;
      }
    }

    // Emit tick event
    this.eventBus.emit('simulation:tick', {
      time: this.simulationTime,
      delta
    });

    this.animationId = requestAnimationFrame(() => this.loop());
  }

  executeScenarioStep(step) {
    this.eventBus.emit(`simulation:${step.action}`, {
      timestamp: Date.now(),
      simulationTime: this.simulationTime
    });
  }

  loadScenario(scenario) {
    this.scenario = scenario;
    this.scenarioStep = 0;
    this.simulationTime = 0;
    this.startTime = Date.now();
    this.eventBus.emit('simulation:scenario-loaded', { scenario: scenario.id });
  }

  getState() {
    return {
      running: this.running,
      paused: this.paused,
      simulationTime: this.simulationTime,
      speed: this.speed,
      scenario: this.scenario?.id || null,
      eventQueueLength: this.eventQueue.length
    };
  }

  // API simulation methods
  async simulateApiRequest(endpoint, method, data, auth) {
    // Simulate network latency
    const latency = this.networkState?.latency || 0;
    if (latency > 0) await new Promise(r => setTimeout(r, latency));

    // Simulate packet loss
    if (this.networkState?.packetLoss && Math.random() < this.networkState.packetLoss) {
      throw new Error('Network packet loss');
    }

    // Simulate offline
    if (this.networkState?.offline) {
      throw new Error('Network offline');
    }

    // Route to appropriate handler
    return this.handleApiRequest(endpoint, method, data, auth);
  }

  handleApiRequest(endpoint, method, data, auth) {
    // Teacher endpoints
    if (endpoint.startsWith('/api/teacher/')) {
      return this.handleTeacherApi(endpoint, method, data, auth);
    }
    // Student endpoints
    if (endpoint.startsWith('/api/student/')) {
      return this.handleStudentApi(endpoint, method, data, auth);
    }
    // Public endpoints
    if (endpoint.startsWith('/api/')) {
      return this.handlePublicApi(endpoint, method, data);
    }
    return { ok: false, error: { code: 'NOT_FOUND', message: 'Endpoint not found' } };
  }

  handleTeacherApi(endpoint, method, data, auth) {
    // Validate teacher token
    if (!auth || !auth.startsWith('Bearer ')) {
      return { ok: false, error: { code: 'UNAUTHORIZED', message: 'Missing teacher token' } };
    }

    if (endpoint === '/api/teacher/state' && method === 'GET') {
      return { ok: true, ...this.mockData.simulateTeacherState() };
    }

    if (endpoint === '/api/teacher/students' && method === 'POST') {
      // Upsert students
      return { ok: true, added: data.students?.length || 0, updated: 0 };
    }

    if (endpoint.startsWith('/api/teacher/sessions/') && method === 'POST') {
      const action = endpoint.split('/').pop();
      const sessionId = parseInt(endpoint.split('/')[4]);
      return this.handleSessionAction(action, sessionId);
    }

    return { ok: false, error: { code: 'NOT_FOUND', message: 'Teacher endpoint not found' } };
  }

  handleStudentApi(endpoint, method, data, auth) {
    if (!auth || !auth.startsWith('Bearer ')) {
      return { ok: false, error: { code: 'UNAUTHORIZED', message: 'Missing student token' } };
    }

    if (endpoint === '/api/student/join' && method === 'POST') {
      return this.mockData.simulateJoinSession(data.code, data.studentNumber);
    }

    if (endpoint === '/api/student/state' && method === 'GET') {
      // Extract student from token (simplified)
      return { ok: true, ...this.mockData.simulateStudentState('2024-0101') };
    }

    if (endpoint.startsWith('/api/student/exams/') && method === 'POST') {
      const examId = parseInt(endpoint.split('/')[4]);
      return { ok: true, questions: this.mockData.exams.find(e => e.id === examId)?.questions || [], remainingSec: 1800 };
    }

    if (endpoint === '/api/student/submit' && method === 'POST') {
      return this.mockData.simulateSubmitExam(data.refId, 1, data.answers);
    }

    return { ok: false, error: { code: 'NOT_FOUND', message: 'Student endpoint not found' } };
  }

  handlePublicApi(endpoint, method, data) {
    if (endpoint === '/api/health' && method === 'GET') {
      return {
        ok: true,
        fw: '0.1.0',
        uptimeMs: this.simulationTime,
        students: this.mockData.students.length,
        activeSessions: this.mockData.sessions.filter(s => s.state === 'live').length,
        freeHeap: 200000,
        storageUsed: 42
      };
    }

    if (endpoint.startsWith('/api/session/') && method === 'GET') {
      const code = endpoint.split('/').pop();
      const session = this.mockData.getSessionByCode(code);
      if (!session) return { ok: false, error: { code: 'NOT_FOUND', message: 'Session not found' } };
      return { ok: true, code: session.code, title: 'Session', refType: session.refType, target: session.target, state: session.state, expiresInSec: 1800 };
    }

    if (endpoint === '/api/teacher/login' && method === 'POST') {
      // In real firmware, PIN is checked against build config
      return { ok: true, token: 'teacher-token-' + Math.random().toString(36).substr(2, 16), expiresIn: 28800 };
    }

    return { ok: false, error: { code: 'NOT_FOUND', message: 'Public endpoint not found' } };
  }

  handleSessionAction(action, sessionId) {
    const session = this.mockData.sessions.find(s => s.id === sessionId);
    if (!session) return { ok: false, error: { code: 'NOT_FOUND', message: 'Session not found' } };

    switch (action) {
      case 'start':
        if (session.state !== 'ready') return { ok: false, error: { code: 'CONFLICT', message: 'Session not ready' } };
        session.state = 'live';
        return { ok: true };
      case 'pause':
        if (session.state !== 'live') return { ok: false, error: { code: 'CONFLICT', message: 'Session not live' } };
        session.state = 'paused';
        return { ok: true };
      case 'resume':
        if (session.state !== 'paused') return { ok: false, error: { code: 'CONFLICT', message: 'Session not paused' } };
        session.state = 'live';
        return { ok: true };
      case 'end':
        session.state = 'ended';
        return { ok: true };
      default:
        return { ok: false, error: { code: 'BAD_REQUEST', message: 'Invalid action' } };
    }
  }
}