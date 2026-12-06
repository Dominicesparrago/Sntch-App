/**
 * SNTCH View Engine — Main Application Entry Point
 * Interactive desktop environment with window management, phone frame, and integrated tools
 */

import { DesktopManager } from './desktop/DesktopManager.js';
import { PhoneFrame } from './phone/PhoneFrame.js';
import { createHardwareSimulator } from './hardware/HardwareSimulator.js';
import { ArchitectureVisualizer } from './visualizations/ArchitectureVisualizer.js';
import { EventInspector } from './visualizations/EventInspector.js';
import { SimulationTimeline } from './visualizations/SimulationTimeline.js';
import { SimulationControlCenter } from './simulations/SimulationControlCenter.js';
import { DesignComparison } from './design-variants/DesignComparison.js';
import { DebugConsole } from './engine/DebugConsole.js';
import { EventBus } from './engine/EventBus.js';
import { SimulationEngine } from './simulations/SimulationEngine.js';
import { MockDataEngine } from './mock-data/MockDataEngine.js';
import { DesignTokenManager } from './design-system/DesignTokenManager.js';

// Global state
const state = {
  apps: new Map(),
  activeWindow: null,
  zIndexCounter: 3000,
  isInitialized: false
};

// Global error handler for debugging
window.addEventListener('error', (event) => {
  console.error('Uncaught error:', event.error);
  const startupStatus = document.getElementById('startupStatus');
  const startupOverlay = document.getElementById('startupOverlay');
  if (startupStatus) {
    startupStatus.textContent = `Error: ${event.error?.message || event.message}`;
    startupStatus.style.color = 'var(--color-danger)';
  }
  if (startupOverlay) {
    startupOverlay.classList.remove('hidden');
  }
});

window.addEventListener('unhandledrejection', (event) => {
  console.error('Unhandled promise rejection:', event.reason);
  const startupStatus = document.getElementById('startupStatus');
  const startupOverlay = document.getElementById('startupOverlay');
  if (startupStatus) {
    startupStatus.textContent = `Promise Error: ${event.reason?.message || event.reason}`;
    startupStatus.style.color = 'var(--color-danger)';
  }
  if (startupOverlay) {
    startupOverlay.classList.remove('hidden');
  }
});

// Global state
const state = {
  apps: new Map(),
  activeWindow: null,
  zIndexCounter: 3000,
  isInitialized: false
};

// Initialize all systems
async function initializeViewEngine() {
  const startupOverlay = document.getElementById('startupOverlay');
  const startupProgress = document.getElementById('startupProgress');
  const startupStatus = document.getElementById('startupStatus');

  const updateProgress = (percent, status) => {
    startupProgress.style.transform = `scaleX(${percent / 100})`;
    startupStatus.textContent = status;
  };

  try {
    // Initialize core systems
    updateProgress(10, 'Initializing event bus...');
    const eventBus = new EventBus();
    window.eventBus = eventBus;

    updateProgress(20, 'Loading design tokens...');
    const designTokens = new DesignTokenManager();
    window.designTokens = designTokens;

    updateProgress(30, 'Preparing mock data...');
    const mockData = new MockDataEngine();
    window.mockData = mockData;

    updateProgress(40, 'Starting simulation engine...');
    const simulationEngine = new SimulationEngine(eventBus, mockData);
    window.simulationEngine = simulationEngine;

    updateProgress(50, 'Setting up desktop manager...');
    const desktopManager = new DesktopManager(state, eventBus);
    window.desktopManager = desktopManager;

    updateProgress(60, 'Initializing phone frame...');
    const phoneFrame = new PhoneFrame(state, eventBus, simulationEngine, mockData);
    window.phoneFrame = phoneFrame;

    updateProgress(70, 'Loading hardware simulator...');
    const hardwareSim = createHardwareSimulator(state, eventBus, simulationEngine);
    window.hardwareSim = hardwareSim;

    updateProgress(75, 'Loading architecture visualizer...');
    const archViz = new ArchitectureVisualizer(state, eventBus, simulationEngine);
    window.archViz = archViz;

    updateProgress(80, 'Loading event inspector...');
    const eventInspector = new EventInspector(state, eventBus);
    window.eventInspector = eventInspector;

    updateProgress(85, 'Loading simulation timeline...');
    const timeline = new SimulationTimeline(state, eventBus, simulationEngine);
    window.timeline = timeline;

    updateProgress(90, 'Loading control center...');
    const controlCenter = new SimulationControlCenter(state, eventBus, simulationEngine);
    window.controlCenter = controlCenter;

    updateProgress(92, 'Loading design comparison...');
    const designCompare = new DesignComparison(state, eventBus, designTokens);
    window.designCompare = designCompare;

    updateProgress(95, 'Loading debug console...');
    const debugConsole = new DebugConsole(state, eventBus);
    window.debugConsole = debugConsole;

    updateProgress(98, 'Registering applications...');
    registerApplications();

    updateProgress(100, 'Ready!');
    await new Promise(r => setTimeout(r, 500));

    startupOverlay.classList.add('hidden');
    state.isInitialized = true;

    // Start clock
    updateClock();
    setInterval(updateClock, 1000);

    // Start simulation engine
    simulationEngine.start();

    // Log startup complete
    eventBus.emit('system:ready', { timestamp: Date.now() });
    debugConsole.log('View Engine initialized successfully', 'success');

  } catch (error) {
    console.error('Failed to initialize View Engine:', error);
    startupStatus.textContent = `Error: ${error.message}`;
    startupStatus.style.color = 'var(--color-danger)';
  }
}

function registerApplications() {
  const apps = [
    {
      id: 'desktop-app',
      name: 'Desktop Application',
      icon: 'monitor',
      component: 'DesktopAppWindow',
      singleInstance: true
    },
    {
      id: 'phone-app',
      name: 'Mobile Application',
      icon: 'smartphone',
      component: 'PhoneAppWindow',
      singleInstance: true
    },
    {
      id: 'hardware-sim',
      name: 'Hardware Simulator',
      icon: 'cpu',
      component: 'HardwareSimWindow',
      singleInstance: true
    },
    {
      id: 'arch-visualizer',
      name: 'Architecture Visualizer',
      icon: 'git-branch',
      component: 'ArchVisualizerWindow',
      singleInstance: true
    },
    {
      id: 'event-inspector',
      name: 'Event Inspector',
      icon: 'activity',
      component: 'EventInspectorWindow',
      singleInstance: true
    },
    {
      id: 'timeline',
      name: 'Simulation Timeline',
      icon: 'clock',
      component: 'TimelineWindow',
      singleInstance: true
    },
    {
      id: 'control-center',
      name: 'Simulation Control Center',
      icon: 'sliders',
      component: 'ControlCenterWindow',
      singleInstance: true
    },
    {
      id: 'design-compare',
      name: 'Design Comparison',
      icon: 'layout',
      component: 'DesignCompareWindow',
      singleInstance: true
    },
    {
      id: 'debug-console',
      name: 'Debug Console',
      icon: 'terminal',
      component: 'DebugConsoleWindow',
      singleInstance: true
    }
  ];

  apps.forEach(app => state.apps.set(app.id, app));
}

function updateClock() {
  const now = new Date();
  const time = now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  const clock = document.getElementById('taskbarClock');
  if (clock) clock.textContent = time;
}

// Global window management functions
window.openApp = function(appId) {
  const app = state.apps.get(appId);
  if (!app) return;

  // Check if already running
  const existingWindow = document.querySelector(`.window[data-app-id="${appId}"]`);
  if (existingWindow) {
    window.desktopManager.focusWindow(existingWindow);
    return;
  }

  // Create new window
  const windowEl = window.desktopManager.createWindow(app);
  window.desktopManager.focusWindow(windowEl);

  // Update taskbar
  updateTaskbarApp(appId, true);
};

window.closeApp = function(appId) {
  const windowEl = document.querySelector(`.window[data-app-id="${appId}"]`);
  if (windowEl) {
    window.desktopManager.closeWindow(windowEl);
  }
  updateTaskbarApp(appId, false);
};

window.togglePhoneFrame = function() {
  window.phoneFrame.toggle();
  const taskbarBtn = document.querySelector('.taskbar-app[data-app="phone-app"]');
  if (taskbarBtn) {
    taskbarBtn.classList.toggle('active', window.phoneFrame.isVisible());
  }
};

function updateTaskbarApp(appId, running) {
  const btn = document.querySelector(`.taskbar-app[data-app="${appId}"]`);
  if (btn) {
    btn.classList.toggle('running', running);
    btn.classList.toggle('active', running);
  }
}

// Initialize on DOM ready
document.addEventListener('DOMContentLoaded', initializeViewEngine);

// Export for modules
export { state, initializeViewEngine };