/**
 * EventBus — Central event system for the View Engine
 * Enables decoupled communication between all modules
 */

export class EventBus {
  constructor() {
    this.listeners = new Map();
    this.onceListeners = new Map();
    this.eventHistory = [];
    this.maxHistory = 500;
    this.debug = false;
  }

  /**
   * Subscribe to an event
   * @param {string} event - Event name (supports wildcards with *)
   * @param {Function} callback - Callback function
   * @param {Object} context - Optional context for 'this'
   * @returns {Function} Unsubscribe function
   */
  on(event, callback, context = null) {
    if (!this.listeners.has(event)) {
      this.listeners.set(event, []);
    }
    const listener = { callback, context, id: this.generateId() };
    this.listeners.get(event).push(listener);
    return () => this.off(event, listener.id);
  }

  /**
   * Subscribe to an event once
   * @param {string} event - Event name
   * @param {Function} callback - Callback function
   * @param {Object} context - Optional context
   * @returns {Function} Unsubscribe function
   */
  once(event, callback, context = null) {
    if (!this.onceListeners.has(event)) {
      this.onceListeners.set(event, []);
    }
    const listener = { callback, context, id: this.generateId() };
    this.onceListeners.get(event).push(listener);
    return () => this.offOnce(event, listener.id);
  }

  /**
   * Unsubscribe from an event
   * @param {string} event - Event name
   * @param {string} listenerId - Listener ID returned from on()
   */
  off(event, listenerId) {
    const listeners = this.listeners.get(event);
    if (listeners) {
      const index = listeners.findIndex(l => l.id === listenerId);
      if (index !== -1) listeners.splice(index, 1);
    }
  }

  /**
   * Unsubscribe from a once event
   * @param {string} event - Event name
   * @param {string} listenerId - Listener ID
   */
  offOnce(event, listenerId) {
    const listeners = this.onceListeners.get(event);
    if (listeners) {
      const index = listeners.findIndex(l => l.id === listenerId);
      if (index !== -1) listeners.splice(index, 1);
    }
  }

  /**
   * Emit an event to all subscribers
   * @param {string} event - Event name
   * @param {*} data - Event data
   * @returns {Promise} Resolves when all async handlers complete
   */
  async emit(event, data = {}) {
    const eventData = {
      name: event,
      data,
      timestamp: Date.now(),
      id: this.generateId()
    };

    // Store in history
    this.eventHistory.push(eventData);
    if (this.eventHistory.length > this.maxHistory) {
      this.eventHistory.shift();
    }

    if (this.debug) {
      console.log(`[EventBus] ${event}`, data);
    }

    // Call regular listeners
    const listeners = this.listeners.get(event) || [];
    const wildcardListeners = this.listeners.get('*') || [];
    const allListeners = [...listeners, ...wildcardListeners];

    const promises = allListeners.map(listener => {
      try {
        const result = listener.callback.call(listener.context, eventData);
        return result instanceof Promise ? result : Promise.resolve(result);
      } catch (error) {
        console.error(`[EventBus] Error in listener for ${event}:`, error);
        return Promise.resolve();
      }
    });

    // Call once listeners
    const onceListeners = this.onceListeners.get(event) || [];
    onceListeners.forEach(listener => {
      try {
        const result = listener.callback.call(listener.context, eventData);
        if (result instanceof Promise) {
          promises.push(result);
        }
      } catch (error) {
        console.error(`[EventBus] Error in once listener for ${event}:`, error);
      }
    });
    this.onceListeners.delete(event);

    await Promise.all(promises);
    return eventData;
  }

  /**
   * Emit event synchronously (for high-priority events)
   * @param {string} event - Event name
   * @param {*} data - Event data
   */
  emitSync(event, data = {}) {
    const eventData = {
      name: event,
      data,
      timestamp: Date.now(),
      id: this.generateId()
    };

    this.eventHistory.push(eventData);
    if (this.eventHistory.length > this.maxHistory) {
      this.eventHistory.shift();
    }

    const listeners = this.listeners.get(event) || [];
    const wildcardListeners = this.listeners.get('*') || [];

    [...listeners, ...wildcardListeners].forEach(listener => {
      try {
        listener.callback.call(listener.context, eventData);
      } catch (error) {
        console.error(`[EventBus] Sync error in listener for ${event}:`, error);
      }
    });

    const onceListeners = this.onceListeners.get(event) || [];
    onceListeners.forEach(listener => {
      try {
        listener.callback.call(listener.context, eventData);
      } catch (error) {
        console.error(`[EventBus] Sync error in once listener for ${event}:`, error);
      }
    });
    this.onceListeners.delete(event);

    return eventData;
  }

  /**
   * Get event history
   * @param {string} [event] - Optional event name to filter
   * @param {number} [limit] - Maximum events to return
   * @returns {Array} Event history
   */
  getHistory(event = null, limit = 100) {
    let history = this.eventHistory;
    if (event) {
      history = history.filter(e => e.name === event || event === '*');
    }
    return history.slice(-limit);
  }

  /**
   * Clear event history
   */
  clearHistory() {
    this.eventHistory = [];
  }

  /**
   * Enable/disable debug logging
   * @param {boolean} enabled
   */
  setDebug(enabled) {
    this.debug = enabled;
  }

  /**
   * Remove all listeners for an event
   * @param {string} event - Event name
   */
  removeAllListeners(event) {
    this.listeners.delete(event);
    this.onceListeners.delete(event);
  }

  /**
   * Remove all listeners
   */
  removeAll() {
    this.listeners.clear();
    this.onceListeners.clear();
  }

  /**
   * Generate unique ID
   * @returns {string}
   */
  generateId() {
    return `${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;
  }

  /**
   * Create a scoped event bus with prefix
   * @param {string} prefix - Prefix for all events
   * @returns {EventBus} Scoped event bus
   */
  scope(prefix) {
    const scopedBus = new EventBus();
    const originalEmit = scopedBus.emit.bind(scopedBus);
    const originalOn = scopedBus.on.bind(scopedBus);
    const originalOnce = scopedBus.once.bind(scopedBus);
    const originalOff = scopedBus.off.bind(scopedBus);

    scopedBus.emit = async (event, data) => {
      return originalEmit(`${prefix}:${event}`, data);
    };

    scopedBus.emitSync = (event, data) => {
      return this.emitSync(`${prefix}:${event}`, data);
    };

    scopedBus.on = (event, callback, context) => {
      return this.on(`${prefix}:${event}`, callback, context);
    };

    scopedBus.once = (event, callback, context) => {
      return this.once(`${prefix}:${event}`, callback, context);
    };

    scopedBus.off = (event, listenerId) => {
      return this.off(`${prefix}:${event}`, listenerId);
    };

    return scopedBus;
  }
}

// Global event bus instance
export const globalEventBus = new EventBus();