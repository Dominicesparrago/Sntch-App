/**
 * DebugConsole — In-engine debugging and logging console
 */

export class DebugConsole {
  constructor(state, eventBus) {
    this.state = state;
    this.eventBus = eventBus;
    this.logs = [];
    this.maxLogs = 1000;
    this.filters = {
      info: true,
      warn: true,
      error: true,
      success: true,
      debug: true,
      system: true
    };
    this.windowRef = null;
    this.commandHistory = [];
    this.historyIndex = -1;
    this.customCommands = new Map();

    this.registerDefaultCommands();
    this.setupEventListeners();
  }

  registerDefaultCommands() {
    this.customCommands.set('clear', {
      description: 'Clear console output',
      usage: 'clear',
      execute: () => { this.clear(); return 'Console cleared'; }
    });

    this.customCommands.set('help', {
      description: 'Show available commands',
      usage: 'help [command]',
      execute: (args) => {
        if (args[0] && this.customCommands.has(args[0])) {
          const cmd = this.customCommands.get(args[0]);
          return `${cmd.usage} - ${cmd.description}`;
        }
        const commands = Array.from(this.customCommands.entries())
          .map(([name, cmd]) => `  ${name.padEnd(15)} ${cmd.description}`)
          .join('\n');
        return `Available commands:\n${commands}`;
      }
    });

    this.customCommands.set('events', {
      description: 'Show recent event history',
      usage: 'events [count] [filter]',
      execute: (args) => {
        const count = parseInt(args[0]) || 20;
        const filter = args[1];
        const history = this.eventBus.getHistory(filter, count);
        return history.map(e => `[${new Date(e.timestamp).toLocaleTimeString()}] ${e.name}: ${JSON.stringify(e.data)}`).join('\n');
      }
    });

    this.customCommands.set('state', {
      description: 'Show current application state',
      usage: 'state [key]',
      execute: (args) => {
        if (args[0]) {
          const keys = args[0].split('.');
          let value = this.state;
          for (const key of keys) {
            value = value?.[key];
          }
          return JSON.stringify(value, null, 2);
        }
        return JSON.stringify(this.state, (key, value) => {
          if (key === 'apps' || key === 'eventBus') return '[Circular]';
          return value;
        }, 2);
      }
    });

    this.customCommands.set('sim', {
      description: 'Simulation control',
      usage: 'sim <start|stop|pause|reset|status>',
      execute: async (args) => {
        const cmd = args[0];
        const sim = window.simulationEngine;
        if (!sim) return 'Simulation engine not available';
        switch (cmd) {
          case 'start': await sim.start(); return 'Simulation started';
          case 'stop': await sim.stop(); return 'Simulation stopped';
          case 'pause': sim.pause(); return 'Simulation paused';
          case 'reset': await sim.reset(); return 'Simulation reset';
          case 'status': return `Simulation: ${sim.running ? 'running' : 'stopped'}, time: ${sim.simulationTime.toFixed(2)}s`;
          default: return 'Usage: sim <start|stop|pause|reset|status>';
        }
      }
    });

    this.customCommands.set('app', {
      description: 'Application control',
      usage: 'app <open|close|list> [appId]',
      execute: (args) => {
        const cmd = args[0];
        const appId = args[1];
        switch (cmd) {
          case 'list':
            return Array.from(this.state.apps.entries())
              .map(([id, app]) => `${id}: ${app.name}`).join('\n');
          case 'open':
            if (!appId) return 'Usage: app open <appId>';
            window.openApp(appId);
            return `Opening ${appId}...`;
          case 'close':
            if (!appId) return 'Usage: app close <appId>';
            window.closeApp(appId);
            return `Closing ${appId}...`;
          default:
            return 'Usage: app <open|close|list> [appId]';
        }
      }
    });

    this.customCommands.set('phone', {
      description: 'Phone frame control',
      usage: 'phone <show|hide|toggle|load> [url]',
      execute: (args) => {
        const cmd = args[0];
        const phone = window.phoneFrame;
        if (!phone) return 'Phone frame not available';
        switch (cmd) {
          case 'show': phone.show(); return 'Phone frame shown';
          case 'hide': phone.hide(); return 'Phone frame hidden';
          case 'toggle': phone.toggle(); return 'Phone frame toggled';
          case 'load':
            if (args[1]) { phone.loadApp(args[1]); return `Loading ${args[1]}...`; }
            return 'Usage: phone load <url>';
          default:
            return 'Usage: phone <show|hide|toggle|load> [url]';
        }
      }
    });

    this.customCommands.set('hardware', {
      description: 'Hardware simulator control',
      usage: 'hardware <show|hide|toggle|press|state>',
      execute: (args) => {
        const cmd = args[0];
        const hw = window.hardwareSim;
        if (!hw) return 'Hardware simulator not available';
        switch (cmd) {
          case 'show': hw.show(); return 'Hardware simulator shown';
          case 'hide': hw.hide(); return 'Hardware simulator hidden';
          case 'toggle': hw.toggle(); return 'Hardware simulator toggled';
          case 'press':
            if (args[1]) { hw.pressButton(args[1]); return `Pressed ${args[1]}`; }
            return 'Usage: hardware press <button>';
          case 'state': return `Hardware state: ${JSON.stringify(hw.getState())}`;
          default:
            return 'Usage: hardware <show|hide|toggle|press|state>';
        }
      }
    });

    this.customCommands.set('design', {
      description: 'Design system control',
      usage: 'design <tokens|variant|reset>',
      execute: (args) => {
        const cmd = args[0];
        const tokens = window.designTokens;
        if (!tokens) return 'Design tokens not available';
        switch (cmd) {
          case 'tokens': return JSON.stringify(tokens.getAllTokens(), null, 2);
          case 'variant':
            if (args[1]) { tokens.setVariant(args[1]); return `Switched to ${args[1]} variant`; }
            return `Current variant: ${tokens.currentVariant}`;
          case 'reset': tokens.reset(); return 'Design tokens reset to defaults';
          default: return 'Usage: design <tokens|variant|reset>';
        }
      }
    });
  }

  setupEventListeners() {
    // Listen for system events to log
    this.eventBus.on('*', (event) => {
      if (event.name.startsWith('console:') || event.name.startsWith('debug:')) return;
      this.log(`[${event.name}]`, 'debug', event.data);
    });
  }

  /**
   * Log a message to the console
   * @param {string} message - Message to log
   * @param {string} level - Log level (info, warn, error, success, debug, system)
   * @param {*} data - Optional data object
   */
  log(message, level = 'info', data = null) {
    if (!this.filters[level]) return;

    const entry = {
      id: Date.now() + Math.random(),
      timestamp: Date.now(),
      level,
      message,
      data
    };

    this.logs.push(entry);
    if (this.logs.length > this.maxLogs) {
      this.logs.shift();
    }

    // Update window if open
    if (this.windowRef) {
      this.appendToWindow(entry);
    }

    // Also log to browser console
    const style = this.getConsoleStyle(level);
    console.log(`%c[${level.toUpperCase()}] ${message}`, style, data || '');
  }

  getConsoleStyle(level) {
    const styles = {
      info: 'color: #6CB6F2',
      warn: 'color: #F2C94C',
      error: 'color: #EF5B5B',
      success: 'color: #34D399',
      debug: 'color: #8FA99B',
      system: 'color: #34D399; font-weight: bold'
    };
    return styles[level] || styles.info;
  }

  appendToWindow(entry) {
    const output = this.windowRef.querySelector('.console-output');
    if (!output) return;

    const line = document.createElement('div');
    line.className = `console-line ${entry.level}`;
    const time = new Date(entry.timestamp).toLocaleTimeString();
    line.textContent = `[${time}] ${entry.message}`;
    output.appendChild(line);
    output.scrollTop = output.scrollHeight;
  }

  clear() {
    this.logs = [];
    if (this.windowRef) {
      const output = this.windowRef.querySelector('.console-output');
      if (output) output.innerHTML = '';
    }
  }

  setFilter(level, enabled) {
    this.filters[level] = enabled;
  }

  getLogs(filter = null, limit = 100) {
    let logs = this.logs;
    if (filter) {
      logs = logs.filter(l => l.level === filter);
    }
    return logs.slice(-limit);
  }

  /**
   * Execute a command
   * @param {string} input - Command input
   * @returns {Promise<string>} Result
   */
  async executeCommand(input) {
    const trimmed = input.trim();
    if (!trimmed) return '';

    // Add to history
    this.commandHistory.push(trimmed);
    if (this.commandHistory.length > 100) this.commandHistory.shift();
    this.historyIndex = this.commandHistory.length;

    const parts = trimmed.split(/\s+/);
    const command = parts[0].toLowerCase();
    const args = parts.slice(1);

    if (this.customCommands.has(command)) {
      try {
        const result = await this.customCommands.get(command).execute(args);
        this.log(`> ${trimmed}`, 'debug');
        if (result) this.log(result, 'info');
        return result || '';
      } catch (error) {
        this.log(`Error: ${error.message}`, 'error');
        return `Error: ${error.message}`;
      }
    }

    // Try as JavaScript
    try {
      // eslint-disable-next-line no-eval
      const result = eval(trimmed);
      this.log(`> ${trimmed}`, 'debug');
      if (result !== undefined) {
        this.log(String(result), 'info');
      }
      return result;
    } catch (e) {
      this.log(`Unknown command: ${command}. Type 'help' for commands.`, 'error');
      return `Unknown command: ${command}`;
    }
  }

  /**
   * Create the console window
   * @returns {HTMLElement} Window element
   */
  createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = 'debug-console';
    windowEl.style.width = '700px';
    windowEl.style.height = '500px';
    windowEl.style.left = '100px';
    windowEl.style.top = '100px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
            <path d="M8 6h13"/><path d="M8 12h13"/><path d="M8 18h13"/>
            <path d="M3 6h.01"/><path d="M3 12h.01"/><path d="M3 18h.01"/>
          </svg>
          Debug Console
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize" aria-label="Minimize">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg>
          </button>
          <button class="window-control close" title="Close" aria-label="Close">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg>
          </button>
        </div>
      </div>
      <div class="window-content">
        <div class="console-output" id="consoleOutput"></div>
        <div class="console-input-row">
          <div style="display: flex; gap: 4px; align-items: center; color: var(--color-text-muted); font-family: var(--font-family-mono); font-size: 11px;">
            <span>>></span>
          </div>
          <input type="text" class="console-input" id="consoleInput" placeholder="Type 'help' for commands, or enter JavaScript..." aria-label="Console input" autocomplete="off">
        </div>
      </div>
    `;

    this.windowRef = windowEl;
    this.setupWindowEvents(windowEl);
    this.renderExistingLogs();

    return windowEl;
  }

  setupWindowEvents(windowEl) {
    const input = windowEl.querySelector('#consoleInput');
    const closeBtn = windowEl.querySelector('.window-control.close');
    const minimizeBtn = windowEl.querySelector('.window-control.minimize');

    input.addEventListener('keydown', async (e) => {
      if (e.key === 'Enter') {
        const value = input.value.trim();
        if (value) {
          await this.executeCommand(value);
          input.value = '';
        }
      } else if (e.key === 'ArrowUp') {
        e.preventDefault();
        if (this.historyIndex > 0) {
          this.historyIndex--;
          input.value = this.commandHistory[this.historyIndex];
        }
      } else if (e.key === 'ArrowDown') {
        e.preventDefault();
        if (this.historyIndex < this.commandHistory.length - 1) {
          this.historyIndex++;
          input.value = this.commandHistory[this.historyIndex];
        } else {
          this.historyIndex = this.commandHistory.length;
          input.value = '';
        }
      } else if (e.key === 'Tab') {
        e.preventDefault();
        this.autocomplete(input);
      }
    });

    closeBtn.addEventListener('click', () => {
      window.desktopManager.closeWindow(windowEl);
    });

    minimizeBtn.addEventListener('click', () => {
      window.desktopManager.minimizeWindow(windowEl);
    });
  }

  autocomplete(input) {
    const value = input.value.toLowerCase();
    const commands = Array.from(this.customCommands.keys());
    const matches = commands.filter(c => c.startsWith(value));
    if (matches.length === 1) {
      input.value = matches[0];
    } else if (matches.length > 1) {
      this.log(`Completions: ${matches.join(', ')}`, 'info');
    }
  }

  renderExistingLogs() {
    if (!this.windowRef) return;
    const output = this.windowRef.querySelector('.console-output');
    if (!output) return;

    output.innerHTML = '';
    this.logs.forEach(entry => this.appendToWindow(entry));
  }

  registerCommand(name, definition) {
    this.customCommands.set(name, definition);
  }
}