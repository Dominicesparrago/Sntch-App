import { createContext, useContext, useSyncExternalStore } from 'react'

export type Action = 'hover' | 'click' | 'double-click' | 'activate' | 'select' | 'drag' | 'resize' | 'pan' | 'zoom' |
  'navigate' | 'connect' | 'comment' | 'edit-text' | 'inspect' | 'capture' | 'propose-change' | 'approve' | 'apply-change'
export type Phase = 'started' | 'processing' | 'awaiting-approval' | 'completed' | 'failed'
export type Target = { screenId?: string; elementId?: string; destinationId?: string; connectionId?: string }
export type Activity = Target & {
  id: string; timestamp: number; source: 'user' | 'mcp-agent' | 'system'; action: Action;
  status: Phase; operationId?: string; revision?: number; tool?: string;
  related?: Target[];
}
export const activityDefaults = {
  enabled: true, cursor: false, click: true, hover: true, labels: true, navigation: true, mcp: true,
  agentTarget: true, history: true, autoFocus: false, reducedMotion: false, intensity: 45, duration: 1600, limit: 80,
}
export type ActivitySettings = typeof activityDefaults
const storageKey = 'frame-atlas:activity-settings'
const defaults = () => {
  const base = { ...activityDefaults }
  try {
    const raw = JSON.parse(localStorage.getItem(storageKey) ?? '{}')
    for (const key of Object.keys(base) as (keyof ActivitySettings)[]) {
      if (typeof base[key] === 'boolean' && typeof raw?.[key] === 'boolean') Object.assign(base, { [key]: raw[key] })
      if (typeof base[key] === 'number' && typeof raw?.[key] === 'number' && Number.isFinite(raw[key]))
        Object.assign(base, { [key]: Math.trunc(Math.max(key === 'duration' ? 500 : key === 'limit' ? 10 : 0,
          Math.min(key === 'duration' ? 5000 : key === 'limit' ? 200 : 100, raw[key]))) })
    }
  } catch { /* optional local settings */ }
  return base
}
type Snapshot = { settings: ActivitySettings; human?: Activity; agent?: Activity; path?: Activity; hover?: Target; history: Activity[] }
export function createInteraction() {
  let snapshot: Snapshot = { settings: defaults(), history: [] }
  const listeners = new Set<() => void>(), timers = new Map<string, ReturnType<typeof setTimeout>>()
  const active = new Map<string, Activity>()
  const set = (change: Partial<Snapshot>) => { snapshot = { ...snapshot, ...change }; listeners.forEach(fn => fn()) }
  const clearTimer = (key: string) => { clearTimeout(timers.get(key)); timers.delete(key) }
  const expire = (key: 'human' | 'agent' | 'path', id: string) => {
    clearTimer(key)
    timers.set(key, setTimeout(() => { timers.delete(key); if (snapshot[key]?.id === id) set({ [key]: undefined }) }, snapshot.settings.duration))
  }
  const emit = (event: Omit<Activity, 'id' | 'timestamp'>, record = true) => {
    const item: Activity = { ...event, id: crypto.randomUUID(), timestamp: Date.now() }
    const lane = item.source === 'mcp-agent' ? 'agent' : 'human'
    const pending = item.status === 'started' || item.status === 'processing'
    if (item.operationId && pending) active.set(item.operationId, item)
    if (item.operationId && !pending) active.delete(item.operationId)
    const latestActive = [...active.values()].reverse().find(e => (e.source === 'mcp-agent' ? 'agent' : 'human') === lane)
    const show = latestActive ?? item
    const history = record && !pending && snapshot.settings.enabled && snapshot.settings.history
      ? [...snapshot.history, item].slice(-snapshot.settings.limit) : snapshot.history
    const path = item.action === 'navigate' && (item.connectionId || item.destinationId) ? item : undefined
    set({ [lane]: show, history, ...(path ? { path } : {}) })
    clearTimer(lane)
    if (!latestActive && item.status !== 'awaiting-approval') expire(lane, item.id)
    if (path) expire('path', path.id)
  }
  return {
    get: () => snapshot,
    subscribe: (fn: () => void) => { listeners.add(fn); return () => { listeners.delete(fn) } },
    emit,
    finish: (key: string, status: Phase, target?: Target, revision?: number, record = true) => {
      const start = active.get(key)
      if (start) emit({ ...start, ...target, status, revision: revision ?? start.revision }, record)
    },
    hover: (target?: Target) => {
      if (target?.screenId === snapshot.hover?.screenId && target?.elementId === snapshot.hover?.elementId &&
          target?.connectionId === snapshot.hover?.connectionId) return
      set({ hover: target })
    },
    settings: (values: Partial<ActivitySettings>) => {
      const settings = { ...snapshot.settings, ...values }
      set({ settings, history: snapshot.history.slice(-settings.limit), ...(!settings.hover || !settings.enabled ? { hover: undefined } : {}) })
      try { localStorage.setItem(storageKey, JSON.stringify(settings)) } catch { /* optional storage */ }
    },
    clearHistory: () => set({ history: [] }),
    clearAgentApproval: () => {
      if (snapshot.agent?.status === 'awaiting-approval') set({ agent: undefined })
    },
    reset: () => {
      for (const key of timers.keys()) clearTimer(key)
      active.clear(); set({ human: undefined, agent: undefined, path: undefined, hover: undefined, history: [] })
    },
  }
}
export type InteractionStore = ReturnType<typeof createInteraction>
export const InteractionContext = createContext<InteractionStore | null>(null)
export const useInteraction = () => useContext(InteractionContext)!
export function useActivity<T>(select: (s: Snapshot) => T) {
  const store = useInteraction()
  return useSyncExternalStore(store.subscribe, () => select(store.get()))
}
