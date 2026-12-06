import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react'
import { ArrowLeft, ArrowRight, Crosshair, FlaskConical, Image, Play, RotateCcw, X } from 'lucide-react'
import raw from '../../user-resources/prototypes/sntch-prototype.html?raw'
import htmlToImageSource from 'html-to-image/dist/html-to-image.js?raw'
import { z } from 'zod'
import { assetUrl, clamp, flowActions, safeUrl, type Connection, type Frame, type Rect, type Trigger } from './model'
import { domSample, type AtlasElement } from './elements'
import { installDemoInspection } from './demoInspection'
import { useActivity, useInteraction } from './interaction'

export type DomImage = { data: string; width: number; height: number }
export type DomCapture = (screen: string, element: string | undefined, scale: number, signal?: AbortSignal) => Promise<DomImage>
const treePayload = z.object({ surface: z.object({ w: z.number().positive(), h: z.number().positive() }), items: z.array(domSample).max(451) })
const picPayload = z.object({ data: z.string().min(10).max(3_000_000).regex(/^[A-Za-z0-9+/]+={0,2}$/), width: z.number().int().positive().max(2400), height: z.number().int().positive().max(2400) })
const interactionPayload = z.object({ type: z.literal('atlas-dom-activity'), route: z.string().max(100), id: z.string().max(499),
  action: z.enum(['activate', 'click', 'double-click']), x: z.number().optional(), y: z.number().optional() })
const domPrefix = (frame: Frame) => `dom:${encodeURIComponent(frame.id)}:${frame.route}:`
function documentFor(route: string, category: string) {
  const role = category.startsWith('Teacher') ? 'teacher' : category.startsWith('Student') ? 'student' : ''
  // Only the bundled, trusted prototype runs scripts. Imported references always render as images.
  return raw.replace('</head>', `<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:"><style>
    body{margin:0;padding:0;display:block;background:#10281d;overflow:hidden}.phone{border-radius:0;box-shadow:none}
  </style></head>`).replace(/render\(\);\s*setTimeout\(\(\)=>\{if\(S\.cur==='splash'\)root\('intro'\)\},2600\);/, () => `
    const entry=${JSON.stringify(route).replace(/</g, '\\u003c')}, demoRole=${JSON.stringify(role)};
    S.cur=Object.hasOwn(V,entry)?entry:'access';S.role=demoRole;S.conn=demoRole==='teacher'?1:0;
    const scalePhone=()=>{document.querySelector('.phone').style.zoom=Math.min(innerWidth/372,innerHeight/790)};
    addEventListener('resize',scalePhone);scalePhone();
    const paint=render;
    render=function(...args){paint(...args);parent.postMessage({type:'frame-atlas-route',route:S.cur},'*')};
    addEventListener('message', e=>{if(e.source===parent && e.data?.type==='frame-atlas-back'){if($('ov').classList.contains('on'))closeOv();else back()}});
    render();
    (${installDemoInspection.toString()})(()=>S.cur);
  `).replace('</body>', () => `<script>${htmlToImageSource.replace(/<\/script/gi, '<\\/script')}</script></body>`)
}

export function Prototype({ frame, frames, onActive, onExit, onUpdate, follow, onFollow, inspecting, highlightedElement, elements, onDomTree, onDomPick, onDomClear, domCapture }: {
  frame?: Frame; frames: Frame[]; onActive: (id: string) => void; onExit: () => void; onUpdate: (frame: Frame) => void;
  follow: boolean; onFollow: (value: boolean) => void;
  inspecting: boolean; highlightedElement?: string; onDomTree: (frame: string, elements: AtlasElement[]) => void;
  elements: AtlasElement[];
  onDomPick: (id: string, multi?: boolean) => void; onDomClear: (selectTool: boolean) => void; domCapture: React.RefObject<DomCapture | null>;
}) {
  const activity = useInteraction(), settings = useActivity(s => s.settings)
  const route = useActivity(s => s.path), agent = useActivity(s => s.agent)
  const [direct, setDirect] = useState(frame?.id)
  const [liveId, setLiveId] = useState(frame?.id)
  const [history, setHistory] = useState<string[]>([])
  const [restart, setRestart] = useState(0)
  const [available, setAvailable] = useState({ w: 380, h: 760 })
  const [natural, setNatural] = useState<{ key: string; w: number; h: number }>()
  const [placing, setPlacing] = useState<string>()
  const [modalId, setModalId] = useState<string>()
  const [mapped, setMapped] = useState(false)
  const [choices, setChoices] = useState<Connection[]>([])
  const [outline, setOutline] = useState<Rect>()
  const draw = useRef<{ x: number; y: number } | undefined>(undefined)
  const viewport = useRef<HTMLDivElement>(null)
  const iframe = useRef<HTMLIFrameElement>(null)
  const lastRoute = useRef<string | undefined>(undefined)
  const lastControl = useRef<{ id: string; screenId: string; at: number } | undefined>(undefined)
  const shots = useRef(new Map<string, (m: unknown) => void>())
  const byId = (id?: string) => frames.find(f => f.id === id)
  const entry = byId(direct)
  const active = byId(liveId) ?? entry
  const modal = byId(modalId)
  const shown = modal ?? active
  const native = !!entry?.route && entry.image.startsWith('sntch:')
  const doc = useMemo(() => !mapped && native && entry?.route ?
    documentFor(entry.route, entry.category) : undefined, [entry?.route, entry?.category, mapped, native])
  useEffect(() => { lastRoute.current = undefined; lastControl.current = undefined }, [doc, restart])
  useEffect(() => () => activity.hover(), [activity])

  useEffect(() => {
    if (!viewport.current) return
    const ro = new ResizeObserver(([e]) => setAvailable({ w: e.contentRect.width, h: e.contentRect.height }))
    ro.observe(viewport.current)
    return () => ro.disconnect()
  }, [])
  useEffect(() => {
    const message = (e: MessageEvent) => {
      if (e.source !== iframe.current?.contentWindow || e.data?.type !== 'frame-atlas-route') return
      if (typeof e.data.route !== 'string' || !/^[\w-]{1,100}$/.test(e.data.route)) return
      const next = entry?.route === e.data.route ? entry : frames.find(f => f.route === e.data.route && f.image.startsWith('sntch:'))
      const prev = frames.find(f => f.id === lastRoute.current)
      if (prev && prev.route !== e.data.route) {
        const control = lastControl.current?.screenId === prev.id && Date.now() - lastControl.current.at < 1500 ? lastControl.current.id : undefined
        const matches = next ? prev.connections.filter(c => c.to === next.id && c.status === 'verified') : []
        const edge = (control && matches.find(c => c.sourceElementId === control)) || (matches.length === 1 ? matches[0] : undefined)
        activity.emit({ source: 'user', action: 'navigate', status: next ? 'completed' : 'failed', screenId: prev.id,
          destinationId: next?.id, elementId: control, connectionId: edge?.id })
        activity.hover()
        lastControl.current = undefined
      }
      lastRoute.current = next?.id
      if (next) { setLiveId(next.id); onActive(next.id) }
    }
    window.addEventListener('message', message)
    return () => window.removeEventListener('message', message)
  }, [frames, entry, onActive, activity])
  useEffect(() => {
    const receive = (e: MessageEvent) => {
      if (!iframe.current?.contentWindow || e.source !== iframe.current.contentWindow) return
      const m = e.data
      if (m?.type === 'atlas-dom-image' && typeof m.request === 'string') { shots.current.get(m.request)?.(m); return }
      if (m?.type === 'atlas-dom-activity' || m?.type === 'atlas-dom-hover') {
        const origin = entry?.route === m.route ? entry : frames.find(f => f.route === m.route && !!f.route && f.image.startsWith('sntch:'))
        if (!origin?.route || modal) return
        if (m.type === 'atlas-dom-hover') {
          if (inspecting && settings.enabled && settings.hover && typeof m.id === 'string' && m.id.length < 500)
            activity.hover(m.id ? { screenId: origin.id, elementId: domPrefix(origin) + m.id } : undefined)
        } else {
          const parsed = interactionPayload.safeParse(m)
          if (!parsed.success) return
          const { id, action, x, y } = parsed.data
          const elementId = domPrefix(origin) + id
          lastControl.current = { id: elementId, screenId: origin.id, at: Date.now() }
          if (!inspecting || action === 'double-click')
            activity.emit({ source: 'user', action, status: 'completed', screenId: origin.id, elementId }, action !== 'click')
          const node = iframe.current
          if (node && x !== undefined && y !== undefined && x >= 0 && y >= 0 && x <= node.clientWidth && y <= node.clientHeight) {
            const b = node.getBoundingClientRect()
            node.dispatchEvent(new CustomEvent('atlas-prototype-click', { bubbles: true, detail: { x: b.left + x, y: b.top + y } }))
          }
        }
        return
      }
      if (!inspecting || typeof m !== 'object' || !m) return
      if (m.type === 'atlas-dom-clear') { onDomClear(m.selectTool === true); return }
      const origin = entry?.route === m.route ? entry : frames.find(f => f.route === m.route && !!f.route && f.image.startsWith('sntch:'))
      if (!origin?.route) return
      const prefix = domPrefix(origin)
      if (m.type === 'atlas-dom-pick' || m.type === 'atlas-dom-select') {
        if (typeof m.id === 'string' && m.id.length < 500) onDomPick(prefix + m.id, m.multiple === true)
      } else if (m.type === 'atlas-dom-tree') {
        const parsed = treePayload.safeParse(m)
        if (!parsed.success) return
        const { surface, items } = parsed.data
        onDomTree(origin.id, items.map(e => ({ ...e, id: prefix + e.id, parentId: e.parentId ? prefix + e.parentId : undefined,
          sampledAt: new Date().toISOString(), sourceType: 'dom', screenId: origin.id, selectable: true, surface,
          sourceReference: { filePath: 'user-resources/prototypes/sntch-prototype.html', componentName: `V.${origin.route}`, route: origin.route!, framework: 'HTML prototype' } })))
      }
    }
    window.addEventListener('message', receive)
    return () => window.removeEventListener('message', receive)
  }, [inspecting, entry, frames, onDomPick, onDomTree, onDomClear, activity, settings.enabled, settings.hover, modal])
  useEffect(() => {
    iframe.current?.contentWindow?.postMessage({ type: 'atlas-dom-mode', enabled: inspecting && !modal, hover: activity.get().settings.enabled && activity.get().settings.hover }, '*')
  }, [inspecting, doc, modal, restart, activity])
  useEffect(() => {
    iframe.current?.contentWindow?.postMessage({ type: 'atlas-dom-hover-mode', hover: settings.enabled && settings.hover,
      cursor: settings.enabled && settings.cursor && !modal }, '*')
  }, [settings.enabled, settings.hover, settings.cursor, doc, modal, restart])
  useEffect(() => {
    if (active && inspecting) iframe.current?.contentWindow?.postMessage({ type: 'atlas-dom-point',
      id: highlightedElement?.startsWith(domPrefix(active)) ? highlightedElement.slice(domPrefix(active).length) : undefined }, '*')
  }, [active, highlightedElement, inspecting])
  useEffect(() => {
    if (!doc || !active?.route || !inspecting || modal) return
    const current = shots.current
    const capture: DomCapture = (screen, element, scale, signal) => new Promise((resolve, reject) => {
      const prefix = domPrefix(active)
      if (screen !== active.id || element && !element.startsWith(prefix)) return reject(Error('The requested element is not in the active live prototype.'))
      if (signal?.aborted) return reject(Error('Capture cancelled.'))
      const frame = iframe.current?.contentWindow
      if (!frame) return reject(Error('The live prototype is unavailable.'))
      if (current.size >= 2) return reject(Error('Live capture is busy.'))
      const request = crypto.randomUUID()
      const cleanup = () => { clearTimeout(timer); signal?.removeEventListener('abort', cancel); current.delete(request) }
      const cancel = () => { cleanup(); reject(Error('Live capture cancelled.')) }
      const timer = window.setTimeout(() => { cleanup(); reject(Error('Live renderer did not respond.')) }, 8000)
      current.set(request, m => {
        cleanup()
        const parsed = picPayload.safeParse(m)
        if (parsed.success) resolve(parsed.data)
        else reject(Error(z.object({ error: z.string().max(500) }).safeParse(m).data?.error ?? 'Invalid live screenshot received.'))
      })
      signal?.addEventListener('abort', cancel, { once: true })
      frame.postMessage({ type: 'atlas-dom-capture', request, route: active.route, id: element?.slice(prefix.length), scale }, '*')
    })
    domCapture.current = capture
    return () => {
      if (domCapture.current === capture) domCapture.current = null
      for (const end of [...current.values()]) end({ error: 'The live prototype changed during capture.' })
    }
  }, [active, doc, domCapture, inspecting, modal])
  const jump = (to: string) => {
    if (!byId(to)) return
    if (active) setHistory(old => [...old, active.id])
    setPlacing(undefined)
    setModalId(undefined); setChoices([])
    setDirect(to); setLiveId(to); setRestart(v => v + 1); onActive(to)
  }
  const closeModal = (connectionId?: string) => {
    if (modal && active) activity.emit({ source: 'user', action: 'navigate', status: 'completed', screenId: modal.id, destinationId: active.id, connectionId })
    setModalId(undefined); setChoices([]); setPlacing(undefined)
    if (active) onActive(active.id)
  }
  const back = (connectionId?: string) => {
    if (modal) closeModal(connectionId)
    else if (history.length) {
      const to = history[history.length - 1]
      if (!byId(to)) { activity.emit({ source: 'user', action: 'navigate', status: 'failed', screenId: shown?.id, connectionId }); return }
      activity.emit({ source: 'user', action: 'navigate', status: 'completed', screenId: shown?.id, destinationId: to, connectionId })
      setPlacing(undefined)
      setHistory(history.slice(0, -1)); setDirect(to); setLiveId(to); setRestart(v => v + 1); onActive(to)
    } else if (iframe.current?.contentWindow) iframe.current.contentWindow.postMessage({ type: 'frame-atlas-back' }, '*')
    else if (connectionId) activity.emit({ source: 'user', action: 'navigate', status: 'failed', screenId: shown?.id, connectionId })
  }
  const execute = (c: Connection) => {
    setChoices([])
    const target = { source: 'user' as const, action: 'navigate' as const, screenId: shown?.id,
      elementId: c.sourceElementId, destinationId: c.to, connectionId: c.id }
    const needsPage = ['navigate', 'switch-tab', 'open-modal'].includes(c.action)
    if (needsPage && (!c.to || !byId(c.to))) { activity.emit({ ...target, status: 'failed' }); return }
    if (needsPage) activity.emit({ ...target, status: 'completed' })
    switch (c.action) {
      case 'navigate':
      case 'switch-tab': if (c.to) jump(c.to); break
      case 'open-modal': if (c.to && byId(c.to)) {
        setPlacing(undefined); setModalId(c.to); onActive(c.to)
      }; break
      case 'close-modal': if (modal) closeModal(c.id); break
      case 'go-back': back(c.id); break
      case 'open-url': {
        const url = safeUrl(c.url ?? '')
        if (url) window.open(url, '_blank', 'noopener,noreferrer')
        else activity.emit({ ...target, status: 'failed' })
        break
      }
    }
  }
  const runnable = (c: Connection) => c.status !== 'inferred' || !!c.approved
  const links = shown?.connections.filter(c => c.action !== 'open-modal' || c.to) ?? []
  const enabled = follow ? links.filter(runnable).filter(c => !doc || !!modal || c.status !== 'verified') : []
  const hotspots = enabled.filter(c => c.hotspot).reduce<Connection[][]>((groups, c) => {
    const found = groups.find(group => group[0].sourceElementId && group[0].sourceElementId === c.sourceElementId)
    if (found) found.push(c); else groups.push([c])
    return groups
  }, [])
  const activate = (group: Connection[], trigger: Trigger) => {
    const actions = group.filter(c => c.trigger === trigger)
    if (actions.length === 1) execute(actions[0])
    else if (actions.length > 1) setChoices(actions)
  }
  const isInteractive = !!doc && !modal
  const w = doc ? 372 : active?.w ?? 300, h = doc ? 790 : active?.h ?? 650
  const scale = Math.min(1, (available.w - 24) / w, (available.h - 12) / h)
  const modalScale = modal ? Math.min(w * .86 / modal.w, h * .82 / modal.h) : 1
  const surfaceW = modal ? modal.w * modalScale : w, surfaceH = modal ? modal.h * modalScale : h
  const imageFit = natural && natural.key === shown?.image ? Math.min(surfaceW / natural.w, surfaceH / natural.h) : 0
  const percentage = (r: Rect) => ({ left: `${r.x * 100}%`, top: `${r.y * 100}%`, width: `${r.w * 100}%`, height: `${r.h * 100}%` })
  const point = (e: PointerEvent<HTMLElement>) => {
    const bounds = e.currentTarget.getBoundingClientRect()
    return { x: clamp((e.clientX - bounds.left) / bounds.width, 0, 1), y: clamp((e.clientY - bounds.top) / bounds.height, 0, 1) }
  }
  const area = (e: PointerEvent<HTMLElement>) => {
    const a = draw.current!, b = point(e)
    return { x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.abs(a.x - b.x), h: Math.abs(a.y - b.y) }
  }
  const nav = settings.enabled && settings.navigation && route && route.destinationId === shown?.id ? route : undefined
  const target = settings.enabled && settings.mcp && settings.agentTarget && agent?.screenId === shown?.id ? agent : undefined
  const targetEl = target?.elementId ? elements.find(e => e.id === target.elementId) : undefined
  const nativeRect = targetEl?.sourceType === 'dom' && isInteractive ? targetEl.bounds : undefined
  const nativePosition = nativeRect ? { left: (10 + nativeRect.x * 352) * scale, top: (10 + nativeRect.y * 770) * scale,
    width: nativeRect.w * 352 * scale, height: nativeRect.h * 770 * scale } : undefined
  const activityStyle = nativePosition ?? (targetEl?.sourceType === 'manual-region' && !isInteractive && imageFit && natural ?
    { left: (w - natural.w * imageFit) * scale / 2 + targetEl.bounds.x * natural.w * imageFit * scale,
      top: (h - natural.h * imageFit) * scale / 2 + targetEl.bounds.y * natural.h * imageFit * scale,
      width: targetEl.bounds.w * natural.w * imageFit * scale, height: targetEl.bounds.h * natural.h * imageFit * scale } : { inset: 0 })
  return <section className="prototype" onPointerLeave={() => activity.hover()}>
    <div className="prototype-top">
      <button className="quiet" onClick={onExit}><ArrowLeft size={15} /> Canvas</button>
      <div><strong>{shown?.name ?? 'No screens'}</strong><span>{isInteractive ? 'Interactive SNTCH demo' : modal ? 'Flow modal preview' : 'Reference preview'}</span></div>
      <button className="icon" title="Restart prototype" aria-label="Restart prototype" onClick={() => {
        setDirect(frame?.id); setLiveId(frame?.id); setHistory([]); setPlacing(undefined); setModalId(undefined); setChoices([]); setRestart(v => v + 1)
        if (frame) onActive(frame.id)
      }}><RotateCcw size={16} /></button>
    </div>
    <div className="prototype-stage" ref={viewport}>
      {!shown ? <p>Import or select a screen to preview it.</p> : scale > 0 && <div className="device" style={{ width: w * scale, height: h * scale }}>
        {doc && <iframe key={`${direct}:${restart}`} ref={iframe} title="Interactive SNTCH screen" srcDoc={doc}
          onLoad={() => {
            iframe.current?.contentWindow?.postMessage({ type: 'atlas-dom-mode', enabled: inspecting, hover: settings.enabled && settings.hover }, '*')
            iframe.current?.contentWindow?.postMessage({ type: 'atlas-dom-hover-mode', hover: settings.enabled && settings.hover,
              cursor: settings.enabled && settings.cursor && !modal }, '*')
          }}
          sandbox="allow-scripts" tabIndex={modal ? -1 : undefined} aria-hidden={!!modal}
          style={{ width: w * scale, height: h * scale }} />}
        {!doc && modal && active && <img src={assetUrl(active.image)} alt="" />}
        {!isInteractive &&
          <div className={modal ? 'modal-shade' : 'reference-surface'}>
          <div className="mapped-surface" role={modal ? 'region' : undefined} aria-label={modal ? 'Flow modal contents' : undefined}
            style={modal ? { width: surfaceW * scale, height: surfaceH * scale } : undefined}>
            <img src={assetUrl(shown.image)} alt={shown.name} onLoad={e => setNatural({
              key: shown.image, w: e.currentTarget.naturalWidth, h: e.currentTarget.naturalHeight,
            })} />
            {!!imageFit && natural && <div className={`hotspot-layer${placing !== undefined ? ' placing' : ''}`}
              style={{ width: natural.w * imageFit * scale, height: natural.h * imageFit * scale }}
              onPointerDown={e => {
                if (placing === undefined || e.button !== 0) return
                draw.current = point(e); e.currentTarget.setPointerCapture(e.pointerId)
              }} onPointerMove={e => { if (draw.current) setOutline(area(e)) }}
              onPointerUp={e => {
                if (!draw.current || placing === undefined) return
                let hotspot = area(e)
                if (hotspot.w < .012 || hotspot.h < .012) {
                  const p = point(e)
                  hotspot = { x: clamp(p.x - .11, 0, .78), y: clamp(p.y - .032, 0, .936), w: .22, h: .064 }
                }
                onUpdate({ ...shown, connections: shown.connections.map(c => c.id === placing ? {
                  ...c, hotspot, imageAspect: natural.w / natural.h, sourceElement: c.sourceElement ?? c.label,
                  sourceElementId: c.sourceElementId ?? `element:${c.id}`,
                } : c) })
                draw.current = undefined; setOutline(undefined); setPlacing(undefined)
              }} onPointerCancel={() => { draw.current = undefined; setOutline(undefined) }}>
              {hotspots.map(group => {
                const { id, label, hotspot, to, action } = group[0]
                const name = action === 'navigate' ? `Navigate to ${byId(to)?.name ?? label}` : label
                return <button type="button" className="hotspot" key={id}
                  style={percentage(hotspot!)} disabled={placing !== undefined} aria-label={name} title={label}
                   onClick={e => {
                     activity.emit({ source: 'user', action: 'activate', status: 'completed', screenId: shown.id, connectionId: id }, false)
                    // Assistive activation has no pointer click count; invoke the configured action.
                    if (e.detail === 0 && !group.some(c => c.trigger === 'click')) execute(group[0])
                    else activate(group, 'click')
                   }} onDoubleClick={() => activate(group, 'double-click')} onMouseEnter={() => {
                     if (settings.enabled && settings.hover) activity.hover({ screenId: shown.id, elementId: group[0].sourceElementId, connectionId: id })
                     if (placing === undefined) activate(group, 'hover')
                   }} onMouseLeave={() => activity.hover()} />
              })}
              {outline && <span className="hotspot outline" style={percentage(outline)} />}
            </div>}
          </div></div>}
        {nav && <div className="live-prototype-border" data-live-destination={nav.destinationId} aria-hidden="true" />}
        {target && <div className={`live-outline live-agent ${target.status}`} style={activityStyle} aria-hidden="true">
          {settings.labels && <span>OpenCode · {target.status === 'awaiting-approval' ? 'Awaiting approval' : target.status === 'started' ? 'Inspecting' :
            target.status === 'processing' ? 'Processing' : target.status === 'failed' ? 'Failed' : 'Completed'}</span>}
        </div>}
      </div>}
      {nav && <div key={nav.id} className="live-prototype-route" data-live-connection={nav.connectionId} aria-hidden="true">
        <span>{byId(nav.screenId)?.name}</span>
        <i className={!settings.reducedMotion && settings.intensity > 0 ? 'motion' : ''}>→</i>
        <span>{byId(nav.destinationId)?.name}</span>
      </div>}
    </div>
    <div className="prototype-bottom">
      <small>{isInteractive ? <FlaskConical size={14} /> : <Image size={14} />}{isInteractive ? 'Demo data only · not connected to Android or the controller' : 'Reference image · modeled actions only'}</small>
      <label className="flow-check"><input type="checkbox" checked={follow} onChange={e => {
        onFollow(e.target.checked); setChoices([]); setPlacing(undefined)
      }} /> Follow Flow</label>
      {native && follow && (mapped || links.some(c => c.status !== 'verified')) &&
        <button className="quiet" onClick={() => {
          setMapped(!mapped); setPlacing(undefined); setChoices([])
          if (active) setDirect(active.id)
        }}>{mapped ? 'Use live demo' : 'Use mapped screen'}</button>}
      {(history.length > 0 || doc || modal) && <button className="quiet" onClick={() => back()}><ArrowLeft size={14} /> {modal ? 'Close modal' : 'Back'}</button>}
      {enabled.map(c => <div className="prototype-link" key={c.id}>
        <button className="quiet" onClick={() => execute(c)} title={flowActions[c.action]}>{c.label}<ArrowRight size={14} /></button>
        {!isInteractive && c.status !== 'verified' && <button className="icon" title={`${c.hotspot ? 'Move' : 'Place'} hotspot for ${c.label}`}
          aria-label={`${c.hotspot ? 'Move' : 'Place'} hotspot for ${c.label}`}
          aria-pressed={placing === c.id} onClick={() => setPlacing(placing === c.id ? undefined : c.id)}><Crosshair size={14} /></button>}
      </div>)}
      {choices.length > 0 && <div className="placement-help"><span>Choose a flow:</span>
        {choices.map(c => <button className="quiet" key={c.id} onClick={() => execute(c)}>{c.label}{c.to && ` → ${byId(c.to)?.name}`}</button>)}
        <button className="icon" aria-label="Close flow choices" onClick={() => setChoices([])}><X size={14} /></button></div>}
      {placing !== undefined && <div className="placement-help" role="status">Click or draw over the control you want to link.
        <button className="icon" aria-label="Cancel hotspot placement" onClick={() => setPlacing(undefined)}><X size={14} /></button></div>}
      {!isInteractive && shown && follow && !links.length && <small><Play size={13} /> Add a navigation link in the inspector to model a flow.</small>}
    </div>
  </section>
}
