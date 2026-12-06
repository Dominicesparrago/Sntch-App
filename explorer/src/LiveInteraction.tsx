import { useEffect, useRef, useState } from 'react'
import { Activity as ActivityIcon } from 'lucide-react'
import { useActivity, useInteraction, type Action, type Activity, type ActivitySettings, type Target } from './interaction'
import { download } from './references'

const verbs: Record<Action, string> = {
  hover: 'Hover', click: 'Click', 'double-click': 'Double-click', activate: 'Activate button', select: 'Select', drag: 'Drag',
  resize: 'Resize', pan: 'Pan canvas', zoom: 'Zoom canvas', navigate: 'Navigate', connect: 'Connect pages', comment: 'Create comment',
  'edit-text': 'Edit text', inspect: 'Inspect', capture: 'Capture screenshot', 'propose-change': 'Propose change',
  approve: 'Review approval', 'apply-change': 'Apply change',
}
const ongoing: Partial<Record<Action, string>> = {
  select: 'Selecting', drag: 'Dragging', resize: 'Resizing', navigate: 'Navigating', inspect: 'Inspecting',
  'apply-change': 'Applying change', 'edit-text': 'Editing', pan: 'Panning', zoom: 'Zooming',
}
const statusFor = (e: Activity) => e.status === 'awaiting-approval' ? 'Awaiting approval' :
  e.status === 'completed' ? 'Completed' : e.status === 'failed' ? 'Failed' : ongoing[e.action] ?? 'Processing'
const toggles: Partial<Record<keyof ActivitySettings, string>> = {
  enabled: 'Enable live interaction indicator', cursor: 'Show cursor halo', click: 'Show click animation',
  hover: 'Highlight hovered elements', labels: 'Show element labels', navigation: 'Show navigation animations',
  mcp: 'Show MCP activity', agentTarget: 'Show agent target highlight', history: 'Show interaction history',
  autoFocus: 'Auto-focus MCP targets on canvas', reducedMotion: 'Reduce motion',
}
export function LiveInteraction({ mode, describe, onFocus, root, pending }: {
  mode: string; describe: (target: Target, detailed?: boolean) => string; onFocus: (target: Target) => void
  root: React.RefObject<HTMLElement | null>; pending: number
}) {
  const store = useInteraction(), state = useActivity(s => s)
  const [expanded, setExpanded] = useState(false), [filter, setFilter] = useState('all')
  const halo = useRef<HTMLDivElement>(null), pulse = useRef<HTMLDivElement>(null)
  const { settings } = state
  useEffect(() => {
    const node = root.current, ring = halo.current, flash = pulse.current
    if (!node || !ring || !flash || !settings.enabled || (!settings.cursor && !settings.click)) return
    let raf = 0, x = 0, y = 0, pointer = false, sequence: { id: number; x: number; y: number; moved: boolean } | undefined
    let animation: Animation | undefined
    const motion = matchMedia('(prefers-reduced-motion: reduce)')
    const draw = () => {
      raf = 0
      ring.style.transform = `translate3d(${x}px,${y}px,0)`
      ring.hidden = !pointer || !settings.cursor
    }
    const move = (e: PointerEvent) => {
      if (e.pointerType === 'touch') return
      pointer = !(e.target instanceof Element && e.target.closest('iframe,[data-live-panel]'))
      x = e.clientX; y = e.clientY
      if (sequence?.id === e.pointerId && Math.hypot(x - sequence.x, y - sequence.y) >= 3) sequence.moved = true
      if (!raf) raf = requestAnimationFrame(draw)
    }
    const showPulse = (x: number, y: number) => {
      if (!settings.click || settings.reducedMotion || motion.matches || settings.intensity === 0) return
      flash.style.transform = `translate3d(${x}px,${y}px,0)`
      animation?.cancel()
      animation = flash.firstElementChild?.animate([{ opacity: .4 + settings.intensity / 200, scale: .7 }, { opacity: 0, scale: 1.8 }],
        { duration: Math.min(440, settings.duration), easing: 'ease-out' })
    }
    const down = (e: PointerEvent) => { if (e.button === 0) sequence = { id: e.pointerId, x: e.clientX, y: e.clientY, moved: false } }
    const up = (e: PointerEvent) => {
      if (sequence?.id !== e.pointerId) return
      const click = !sequence.moved && Math.hypot(e.clientX - sequence.x, e.clientY - sequence.y) < 3
      sequence = undefined
      if (!click || (e.target instanceof Element && e.target.closest('[data-live-panel]'))) return
      showPulse(e.clientX, e.clientY)
    }
    const leave = () => { pointer = false; ring.hidden = true; sequence = undefined }
    const remote = (e: Event) => {
      const p = (e as CustomEvent<{ x: number; y: number }>).detail
      if (p && Number.isFinite(p.x) && Number.isFinite(p.y)) showPulse(p.x, p.y)
    }
    node.addEventListener('pointerdown', down, true); node.addEventListener('pointermove', move, true)
    node.addEventListener('pointerup', up, true); node.addEventListener('pointercancel', leave, true)
    node.addEventListener('pointerleave', leave); node.addEventListener('atlas-prototype-click', remote)
    return () => {
      node.removeEventListener('pointerdown', down, true); node.removeEventListener('pointermove', move, true)
      node.removeEventListener('pointerup', up, true); node.removeEventListener('pointercancel', leave, true)
      node.removeEventListener('pointerleave', leave); node.removeEventListener('atlas-prototype-click', remote)
      cancelAnimationFrame(raf); animation?.cancel(); ring.hidden = true
    }
  }, [root, settings.enabled, settings.cursor, settings.click, settings.reducedMotion, settings.intensity, settings.duration])
  const rows = state.history.filter(e => (filter === 'all' || filter === e.source || filter === e.action) && (settings.mcp || e.source !== 'mcp-agent'))
  const line = (e: Activity) => {
    const description = describe(e)
    return <div className="live-line" data-source={e.source} data-status={e.status}>
      <strong>{e.source === 'mcp-agent' ? 'OpenCode' : e.source === 'system' ? 'Atlas' : 'User'}</strong>
      <span>{verbs[e.action]} · {statusFor(e)}</span>
      {e.tool && <small>{e.tool.replace(/^atlas_/, '').replaceAll('_', ' ')}</small>}
      {description && <small title={description}>{description}</small>}
    </div>
  }
  return <>
    <div className="live-halo" ref={halo} hidden aria-hidden="true"><i /></div>
    <div className="live-pulse" ref={pulse} aria-hidden="true"><i /></div>
    <aside className="live-panel" data-live-panel data-reduced={settings.reducedMotion} aria-label="Live interaction">
      <button type="button" className="live-toggle" aria-expanded={expanded} onClick={() => setExpanded(v => !v)}>
        <ActivityIcon size={13} /> {settings.enabled ? 'Live Interaction' : 'Live Interaction Off'}
      </button>
      {settings.enabled && <div className="live-now" aria-label="Current activity">
        {state.human && line(state.human)}
        {settings.hover && state.hover && (!state.human || state.human.status === 'completed' && state.human.elementId !== state.hover.elementId) && <div className="live-line" data-source="user">
          <strong>User</strong><span>Hovering</span><small title={describe(state.hover, settings.labels)}>{describe(state.hover, settings.labels)}</small>
        </div>}
        {!state.human && !(settings.hover && state.hover) && <small>Status: Idle</small>}
        {settings.mcp && state.agent && line(state.agent)}
        {settings.mcp && pending > 0 && state.agent?.status !== 'awaiting-approval' && <small data-status="awaiting-approval">{pending} awaiting approval</small>}
      </div>}
      {expanded && <div className="live-expanded">
        <p className="muted">Mode: {mode}</p>
        <details open={!settings.enabled || undefined}><summary>Live Interaction Settings</summary>
          {Object.entries(toggles).map(([key, label]) => <label key={key}><input type="checkbox"
            checked={Boolean(settings[key as keyof ActivitySettings])} onChange={e => store.settings({ [key]: e.target.checked })} /> {label}</label>)}
          {([['intensity', 'Animation intensity', 0, 100], ['duration', 'Indicator duration (ms)', 500, 5000], ['limit', 'History limit', 10, 200]] as const)
            .map(([key, label, min, max]) => <label key={key}>{label} <input type="range" min={min} max={max}
              step={key === 'duration' ? 100 : 1} value={settings[key]} onChange={e => store.settings({ [key]: Number(e.target.value) })} /> {settings[key]}</label>)}
        </details>
        {settings.enabled && settings.history && <details><summary>Interaction history</summary>
          <label>Filter history <select value={filter} onChange={e => setFilter(e.target.value)}>
            <option value="all">All events</option><option value="user">User</option><option value="mcp-agent">OpenCode</option>
            {Object.entries(verbs).map(([key, label]) => <option value={key} key={key}>{label}</option>)}
          </select></label>
          <button className="quiet" onClick={store.clearHistory}>Clear history</button>
          <button className="quiet" onClick={() => download(new Blob([JSON.stringify(rows, null, 2)], { type: 'application/json' }), 'atlas-activity.json')}>Export activity JSON</button>
          <ol>{[...rows].reverse().map(e => <li key={e.id}><time>{new Date(e.timestamp).toLocaleTimeString()}</time>
            <button className="live-history-item" disabled={!e.screenId && !e.elementId} onClick={() => onFocus(e)}>{line(e)}</button>
          </li>)}</ol>
        </details>}
      </div>}
    </aside>
  </>
}
