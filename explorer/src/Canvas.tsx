import { memo, useEffect, useMemo, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react'
import { Expand, ImagePlus, Layers3, Minus, Plus } from 'lucide-react'
import { assetUrl, bounds, clamp, overlaps, statusLabel, zoomAt, type Frame, type Project, type Rect, type View } from './model'
import { FlowLayer } from './FlowLayer'
import { connector, lanes, type FlowSource, type Point } from './flow'
import type { Edge } from './model'
import { CanvasNote, type NotePlacement, type NoteTool } from './Notes'
import { absolute, imageBox, noteRect, rectBetween, relative, screenOf, type Anchor, type Annotation } from './annotations'
import type { CaptureHighlight } from './ScreenshotManager'
import { elementRect, type ManualElement } from './elements'
import type { ManualDraft } from './ElementInspector'
import { useActivity, useInteraction, type Action } from './interaction'

type PointerSample = Point & { shift: boolean; alt: boolean }
type Resize = 'ne' | 'nw' | 'se' | 'sw'
type Gesture = {
  pointer: number; kind: 'pan' | 'drag' | 'resize' | 'marquee' | 'flow' | 'note' | 'region' | 'capture' | 'element'; start: Point; view: View; current: View;
  original: Frame[]; selection: string[]; anchor?: Frame; corner?: Resize; moved: boolean; axis?: 'x' | 'y';
  clickSelection?: string[]; source?: FlowSource; edgeId?: string; origin?: Point
  note?: Annotation; resizeNote?: boolean; target?: Anchor; base?: Rect
  manual?: { frame: Frame; aspect?: number; hit?: ManualElement; draw: boolean; move?: ManualElement; parent?: ManualElement }
  operationId?: string
}
type Preview = { changes?: Map<string, Rect>; marquee?: Rect; gx?: number; gy?: number; copies?: boolean;
  flow?: { start: Point; end: Point }; destination?: string; note?: Annotation; region?: Rect; capture?: Rect; manualMove?: ManualElement }
const emptyPreview: Preview = {}
const corners: Resize[] = ['nw', 'ne', 'sw', 'se']
const frameRect = (a: Point, b: Point): Rect => ({ x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.abs(a.x - b.x), h: Math.abs(a.y - b.y) })
const world = (p: Point, v: View): Point => ({ x: (p.x - v.x) / v.z, y: (p.y - v.y) / v.z })

const Artboard = memo(function Artboard({ f, rect, selected, dimmed, highlighted, captured, flowTool, source, focusedEdge, port }: {
  f: Frame; rect?: Rect; selected: boolean; dimmed?: boolean; highlighted?: boolean; flowTool?: boolean;
  source?: FlowSource; focusedEdge?: Edge; port?: Point;
  captured?: boolean;
}) {
  const r = rect ?? f
  const [ratio, setRatio] = useState(0)
  const iw = ratio ? Math.min(r.w, r.h * ratio) : r.w, ih = ratio ? iw / ratio : r.h
  const pins = flowTool ? f.connections.filter(c => c.hotspot).filter((c, i, list) =>
    list.findIndex(other => (other.sourceElementId || other.id) === (c.sourceElementId || c.id)) === i) : []
  const pin = (hotspot: Rect) => ({ left: (r.w - iw) / 2 + (hotspot.x + hotspot.w / 2) * iw, top: (r.h - ih) / 2 + (hotspot.y + hotspot.h / 2) * ih })
  const selectedPin = focusedEdge?.hotspot && pin(focusedEdge.hotspot)
  return <article className={`artboard${selected ? ' selected' : ''}${dimmed ? ' flow-dimmed' : ''}${highlighted ? ' flow-highlight' : ''}${captured ? ' capture-member' : ''}`}
    data-frame={f.id} data-capture-member={captured || undefined} aria-label={f.name}
    style={{ width: r.w, height: r.h, transform: `translate(${r.x}px,${r.y}px)` }}>
    <div className="board-label"><span className="board-symbol">▯</span> <span>{f.name}</span>{f.group && <small>{f.group}</small>}</div>
    <div className="board-image"><img src={assetUrl(f.image)} alt={f.name} draggable={false} decoding="async"
      onLoad={e => setRatio(e.currentTarget.naturalWidth / e.currentTarget.naturalHeight)} /></div>
    {f.status !== 'verified' && <div className={`board-status ${f.status}`}>{statusLabel[f.status]}</div>}
    {selected && !flowTool && corners.map(corner => <span key={corner} className={`handle ${corner}`} data-corner={corner} />)}
    {flowTool && <button className="flow-pin screen-pin" data-flow-handle="screen" title="Drag to link this screen"
      aria-label={`Connect from ${f.name}`} />}
    {flowTool && source?.hotspot && <button className="flow-pin element-pin" style={pin(source.hotspot)} data-flow-handle="element"
      title="Drag to link this source element" aria-label={`Connect from element ${source.element}`} />}
    {pins.filter(c => c.sourceElementId !== source?.elementId).map(c => <button className="flow-pin element-pin"
      key={c.id} style={pin(c.hotspot!)} data-flow-handle={c.id} title={c.sourceElement ?? c.label}
      aria-label={`Connect from element ${c.sourceElement ?? c.label}`} />)}
    {selectedPin && port && <svg className="flow-leader" width={r.w} height={r.h} aria-hidden="true">
      <line x1={selectedPin.left} y1={selectedPin.top} x2={port.x - r.x} y2={port.y - r.y} vectorEffect="non-scaling-stroke" />
    </svg>}
    {!flowTool && selectedPin && <span className="flow-pin element-pin read-only" style={selectedPin} />}
  </article>
})
const MinimapFrames = memo(function MinimapFrames({ frames, selected }: { frames: Frame[]; selected: Set<string> }) {
  return frames.map(f => <rect key={f.id} x={f.x} y={f.y} width={f.w} height={f.h} fill={selected.has(f.id) ? '#748fff' : '#626a87'} />)
})

type Props = {
  project: Project; selected: string[]; select: (ids: string[]) => void; hand: boolean; space: boolean;
  viewport: React.RefObject<HTMLDivElement | null>; setView: (view: View) => void; updateFrames: (frames: Frame[], view?: View) => void;
  zoom: (factor: number) => void; fitAll: () => void; reset: () => void; add: () => void;
  cancel: React.RefObject<(() => boolean) | null>; duplicateDrag: (ids: string[], positions: Map<string, Rect>, view: View) => void;
  flowTool: boolean; edges: Edge[]; selectedEdge?: Edge; source?: FlowSource;
  identify: (source: FlowSource) => void; connect: (source: FlowSource, target: string, view: View) => void;
  selectEdge: (id: string) => void; focusEdgeTarget: (id: string, edgeId?: string) => void; allEdges: Edge[];
  noteTool?: NoteTool; selectedNote?: string; textEdit?: Annotation;
  onNote: (placement: NotePlacement) => void; selectNote: (id: string) => void; editNote: (id: string) => void;
  onText: (id: string, text: string | null) => void; moveNote: (note: Annotation, view: View) => void;
  onArea: (r: Rect) => void;
  capturePicking: boolean; captureHighlight?: CaptureHighlight; onCaptureArea: (r: Rect) => void;
  elementTool: boolean; elementDrawing: boolean; selectedElements: string[]; hoveredElement?: string;
  pickElement: (key: string, multi?: boolean) => void; hoverElement: (key?: string) => void;
  defineElement: (draft: ManualDraft) => void;
  moveElement: (element: ManualElement) => void;
}
export function Canvas(props: Props) {
  const { project, selected, hand, space, viewport } = props
  const activity = useInteraction()
  const settings = useActivity(s => s.settings), agent = useActivity(s => s.agent), path = useActivity(s => s.path)
  const hovered = useActivity(s => s.hover)
  const human = useActivity(s => s.human)
  const [size, setSize] = useState({ w: 0, h: 0 })
  const [preview, setPreview] = useState<Preview>(emptyPreview)
  const [transientView, setTransientView] = useState<View>()
  const [panning, setPanning] = useState(false)
  const live = useRef(props); live.current = props
  const gesture = useRef<Gesture | null>(null)
  const animation = useRef(0)
  const pending = useRef<PointerSample | null>(null)
  const wheelView = useRef<View | null>(null)
  const wheelAnimation = useRef(0)
  const lastNoteClick = useRef<{ id: string; time: number } | null>(null)
  const view = transientView ?? project.view
  const manualByFrame = useMemo(() => {
    const result = new Map<string, ManualElement[]>()
    for (const e of project.elements) { const list = result.get(e.screenId) ?? []; list.push(e); result.set(e.screenId, list) }
    return result
  }, [project.elements])
  const elementAt = (f: Frame, p: Point) => (manualByFrame.get(f.id) ?? []).reduce<ManualElement | undefined>((best, e) => {
    const r = elementRect(e, f)
    return overlaps(r, { ...p, w: 0, h: 0 }) && (!best || e.bounds.w * e.bounds.h < best.bounds.w * best.bounds.h) ? e : best
  }, undefined)
  useEffect(() => {
    const node = viewport.current
    if (!node) return
    const resize = new ResizeObserver(([e]) => setSize({ w: e.contentRect.width, h: e.contentRect.height }))
    let wheelTimer = 0, wheelId: string | undefined, wheelAction: Action | undefined
    resize.observe(node)
    const wheel = (e: WheelEvent) => {
      if (e.target instanceof HTMLElement && e.target.closest('textarea')) return
      e.preventDefault()
      if (gesture.current) return
      const action = e.shiftKey && !e.ctrlKey && !e.metaKey ? 'pan' : 'zoom'
      if (wheelAction !== action) {
        if (wheelId) activity.finish(wheelId, 'completed')
        wheelId = crypto.randomUUID(); wheelAction = action
        activity.emit({ source: 'user', action, status: 'started', operationId: wheelId })
      }
      clearTimeout(wheelTimer)
      wheelTimer = window.setTimeout(() => {
        if (wheelId) activity.finish(wheelId, 'completed')
        wheelId = undefined; wheelAction = undefined
      }, 180)
      const rect = node.getBoundingClientRect()
      const v = wheelView.current ?? live.current.project.view
      const delta = e.deltaY * (e.deltaMode === 1 ? 16 : e.deltaMode === 2 ? rect.height : 1)
      if (e.shiftKey && !e.ctrlKey && !e.metaKey) wheelView.current = { ...v, x: v.x - (e.deltaX || delta) }
      else wheelView.current = zoomAt(v, e.clientX - rect.left, e.clientY - rect.top, v.z * Math.exp(-delta * .0016))
      if (!wheelAnimation.current) wheelAnimation.current = requestAnimationFrame(() => {
        const next = wheelView.current; wheelView.current = null; wheelAnimation.current = 0
        if (next) live.current.setView(next)
      })
    }
    node.addEventListener('wheel', wheel, { passive: false })
    return () => {
      resize.disconnect(); node.removeEventListener('wheel', wheel); cancelAnimationFrame(animation.current); cancelAnimationFrame(wheelAnimation.current)
      clearTimeout(wheelTimer)
      if (wheelId) activity.finish(wheelId, 'failed')
      if (gesture.current?.operationId) activity.finish(gesture.current.operationId, 'failed')
      activity.hover()
    }
  }, [viewport, activity])
  const local = (e: ReactPointerEvent): PointerSample => {
    const r = viewport.current!.getBoundingClientRect()
    return { x: e.clientX - r.left, y: e.clientY - r.top, shift: e.shiftKey, alt: e.altKey }
  }
  const beginElement = (frame: Frame, node: HTMLElement, e: ReactPointerEvent) => {
    const img = node.querySelector('img')
    if (!img?.naturalWidth || node.closest('[data-frame]')?.getAttribute('data-frame') !== frame.id) return
    const r = img.getBoundingClientRect()
    const s = Math.min(r.width / img.naturalWidth, r.height / img.naturalHeight)
    const w = img.naturalWidth * s, h = img.naturalHeight * s
    const x = (e.clientX - r.left - (r.width - w) / 2) / w, y = (e.clientY - r.top - (r.height - h) / 2) / h
    if (x < 0 || x > 1 || y < 0 || y > 1) return
    props.identify({ frame: frame.id, imageAspect: img.naturalWidth / img.naturalHeight,
      hotspot: { x: clamp(x - .10, 0, .80), y: clamp(y - .027, 0, .946), w: .20, h: .054 } })
  }
  const down = (e: ReactPointerEvent<HTMLDivElement>) => {
    const targetNode = e.target as HTMLElement
    if (props.textEdit && !targetNode.closest('textarea')) {
      viewport.current?.querySelector<HTMLTextAreaElement>('[aria-label="Canvas text"]')?.blur()
      return
    }
    const handle = targetNode.closest<HTMLElement>('[data-flow-handle]')
    const noteElement = targetNode.closest<HTMLElement>('[data-note]')
    const grip = targetNode.closest<HTMLElement>('[data-note-drag]')
    if (gesture.current || (e.button !== 0 && e.button !== 1) || targetNode.closest('textarea, input, select') ||
        (!handle && !grip && targetNode.closest('button'))) return
    const pan = e.button === 1 || hand || space
    const target = (e.target as HTMLElement).closest<HTMLElement>('[data-frame]')
    const frame = project.frames.find(f => f.id === target?.dataset.frame)
    const corner = (e.target as HTMLElement).dataset.corner as Resize | undefined
    const initial = { pointer: e.pointerId, start: local(e), view, current: view, original: project.frames, selection: selected, moved: false }
    const note = noteElement && project.annotations.find(n => n.id === noteElement.dataset.note)
    const p = world(initial.start, view)
    const img = target?.querySelector('img')
    const aspect = img?.naturalWidth ? img.naturalWidth / img.naturalHeight : undefined
    const content = frame && imageBox(frame, targetNode.closest('.board-image') ? aspect : undefined)
    const atImage = !!(content && aspect && targetNode.closest('.board-image') && overlaps(content, { ...p, w: 0, h: 0 }))
    const base = frame && (atImage ? imageBox(frame, aspect) : frame)
    const screenAnchor: Anchor = frame && base ? { scope: 'screen', screenId: frame.id, imageAspect: atImage ? aspect : undefined,
      position: relative(p, base) } : { scope: 'area', position: p }
    if (pan) { gesture.current = { ...initial, kind: 'pan' }; setPanning(true) }
    else if (props.capturePicking) gesture.current = { ...initial, kind: 'capture' }
    else if (props.elementTool) {
      if (!frame || !base) { props.select([]); return }
      const hit = elementAt(frame, p)
      const regions = manualByFrame.get(frame.id) ?? []
      const move = (e.ctrlKey || e.metaKey) && !props.elementDrawing && hit && !regions.some(r => r.parentId === hit.id) ? hit : undefined
      gesture.current = { ...initial, kind: 'element', base,
        manual: { frame, aspect: atImage ? aspect : undefined, hit: e.altKey && hit?.parentId ? project.elements.find(el => el.id === hit.parentId) ?? hit : hit,
          draw: props.elementDrawing || !hit, move, parent: move ? regions.find(r => r.id === move.parentId) : undefined } }
    }
    else if (props.noteTool === 'comment' && note && note.kind === 'text') {
      e.preventDefault()
      props.onNote({ kind: 'comment', anchor: { scope: 'text', textId: note.id,
        position: relative(p, noteRect(note, key => frameMap.get(key), notesById)) } })
      return
    } else if (note && grip && (!props.noteTool || note.kind === 'region' && props.noteTool === 'region')) {
      props.selectNote(note.id)
      const attached = note.anchor.screenId && frameMap.get(note.anchor.screenId)
      gesture.current = { ...initial, kind: 'note', note, resizeNote: grip.dataset.noteDrag === 'resize',
        base: attached ? imageBox(attached, note.anchor.imageAspect) : undefined }
    } else if (props.noteTool === 'text' || props.noteTool === 'comment') {
      e.preventDefault()
      const named = atImage && frame?.connections.find(c => c.sourceElement && c.hotspot &&
        overlaps(c.hotspot, { ...screenAnchor.position, w: 0, h: 0 }))
      const anchor: Anchor = named && props.noteTool === 'comment' ? { ...screenAnchor, scope: 'element',
        element: named.sourceElement, elementId: named.sourceElementId } : screenAnchor
      props.onNote({ kind: props.noteTool, anchor })
      return
    } else if (props.noteTool === 'region') {
      gesture.current = { ...initial, kind: 'region', target: { ...screenAnchor, scope: 'area' }, base: base || undefined }
    }
    else if (props.flowTool && frame && handle) {
      const value = handle.dataset.flowHandle
      const connection = frame.connections.find(c => c.id === value)
      const source = value === 'element' ? props.source : connection ? {
        frame: frame.id, hotspot: connection.hotspot, element: connection.sourceElement ?? connection.label,
        elementId: connection.sourceElementId, imageAspect: connection.imageAspect,
      } : { frame: frame.id }
      if (!source) return
      props.select([frame.id])
      const box = handle.getBoundingClientRect(), canvas = e.currentTarget.getBoundingClientRect()
      const origin = world({ x: box.left + box.width / 2 - canvas.left, y: box.top + box.height / 2 - canvas.top }, view)
      gesture.current = { ...initial, kind: 'flow', source, origin, edgeId: connection?.id }
    } else if (props.flowTool && frame) {
      props.select([frame.id])
      e.currentTarget.focus({ preventScroll: true })
      const image = targetNode.closest<HTMLElement>('.board-image')
      if (image) beginElement(frame, image, e)
      return
    } else if (frame && corner) gesture.current = { ...initial, kind: 'resize', anchor: frame, corner }
    else if (frame) {
      const group = frame.group ? project.frames.filter(f => f.group === frame.group && !f.hidden).map(f => f.id) : [frame.id]
      const included = group.every(id => selected.includes(id))
      const next = e.shiftKey ? included ? selected.filter(id => !group.includes(id)) : [...new Set([...selected, ...group])] :
        included ? selected : group
      const dragSelection = e.shiftKey && included ? selected : next
      props.select(dragSelection)
      gesture.current = { ...initial, selection: dragSelection, clickSelection: next, kind: 'drag', anchor: frame }
    } else {
      const next = e.shiftKey ? selected : []
      props.select(next)
      gesture.current = { ...initial, selection: next, kind: 'marquee' }
    }
    e.preventDefault()
    e.currentTarget.focus({ preventScroll: true })
    e.currentTarget.setPointerCapture(e.pointerId)
  }
  const nextPreview = (g: Gesture, point: PointerSample): Preview => {
    const { snap, grid, spacing, guides } = live.current.project
    const quantize = (n: number) => grid && snap ? Math.round(n / spacing) * spacing : n
    const cursor = world(point, g.current)
    if (g.kind === 'capture') return { capture: frameRect(world(g.start, g.view), cursor) }
    if (g.kind === 'element') {
      if (g.manual?.move) {
        const { move, frame, parent } = g.manual
        const base = imageBox(frame, move.imageAspect)
        const r = elementRect(move, frame), constraint = parent ? elementRect(parent, frame) : base
        const start = world(g.start, g.view)
        const minX = Math.max(base.x, constraint.x), minY = Math.max(base.y, constraint.y)
        const maxX = Math.min(base.x + base.w, constraint.x + constraint.w) - r.w
        const maxY = Math.min(base.y + base.h, constraint.y + constraint.h) - r.h
        if (minX > maxX || minY > maxY) return emptyPreview
        const p = relative({ x: clamp(r.x + cursor.x - start.x, minX, maxX), y: clamp(r.y + cursor.y - start.y, minY, maxY) }, base)
        return { manualMove: { ...move, bounds: { ...move.bounds, x: Math.min(1 - move.bounds.w, p.x), y: Math.min(1 - move.bounds.h, p.y) } } }
      }
      if (!g.base || !g.manual?.draw) return emptyPreview
      const a = absolute(relative(world(g.start, g.view), g.base), g.base), b = absolute(relative(cursor, g.base), g.base)
      return { region: frameRect(a, b) }
    }
    if (g.kind === 'region') {
      const start = world(g.start, g.view)
      return { region: g.base ? rectBetween(absolute(relative(start, g.base), g.base), absolute(relative(cursor, g.base), g.base)) : rectBetween(start, cursor) }
    }
    if (g.kind === 'note' && g.note) {
      const n = g.note, start = world(g.start, g.view), dx = cursor.x - start.x, dy = cursor.y - start.y
      const x = g.base ? dx / g.base.w : dx, y = g.base ? dy / g.base.h : dy
      const a = n.anchor, r = a.region
      if (r) {
        const minW = g.base ? Math.min(.05, 8 / g.base.w) : 8, minH = g.base ? Math.min(.05, 8 / g.base.h) : 8
        const w = g.resizeNote ? clamp(r.w + x, Math.min(r.w, minW), g.base ? 1 - r.x : 1e7) : r.w
        const h = g.resizeNote ? clamp(r.h + y, Math.min(r.h, minH), g.base ? 1 - r.y : 1e7) : r.h
        const p = g.resizeNote ? r : { x: clamp(r.x + x, g.base ? 0 : -1e8, g.base ? 1 - w : 1e8),
          y: clamp(r.y + y, g.base ? 0 : -1e8, g.base ? 1 - h : 1e8) }
        return { note: { ...n, anchor: { ...a, position: { x: p.x, y: p.y }, region: { x: p.x, y: p.y, w, h } } } }
      }
      if (g.resizeNote) return { note: { ...n, style: { ...n.style, w: clamp(n.style.w + dx, 70, 6000), h: clamp(n.style.h + dy, 42, 6000) } } }
      const dest = { x: a.position.x + x, y: a.position.y + y }
      return { note: { ...n, anchor: { ...a, position: g.base ? { x: clamp(dest.x, 0, 1), y: clamp(dest.y, 0, 1) } : dest } } }
    }
    if (g.kind === 'marquee') return { marquee: frameRect(world(g.start, g.view), cursor) }
    if (g.kind === 'flow') {
      let destination: string | undefined
      for (let i = g.original.length - 1; i >= 0; i--) {
        const f = g.original[i]
        if (f.id !== g.source?.frame && !f.hidden && overlaps(f, { ...cursor, w: 0, h: 0 })) { destination = f.id; break }
      }
      return { flow: { start: g.origin!, end: cursor }, destination }
    }
    const start = world(g.start, g.view)
    let dx = cursor.x - start.x, dy = cursor.y - start.y
    const f = g.anchor!
    if (g.kind === 'resize') {
      const left = g.corner!.endsWith('w'), top = g.corner!.startsWith('n')
      let w = clamp(quantize(f.w + (left ? -dx : dx)), 40, 16384), h = clamp(quantize(f.h + (top ? -dy : dy)), 40, 16384)
      if (f.lockedRatio) {
        const scale = clamp(Math.abs(w / f.w - 1) >= Math.abs(h / f.h - 1) ? w / f.w : h / f.h,
          Math.max(40 / f.w, 40 / f.h), Math.min(16384 / f.w, 16384 / f.h))
        w = f.w * scale; h = f.h * scale
      }
      return { changes: new Map([[f.id, { x: f.x + (left ? f.w - w : 0), y: f.y + (top ? f.h - h : 0), w, h }]]) }
    }
    if (point.shift && !g.axis) g.axis = Math.abs(point.x - g.start.x) >= Math.abs(point.y - g.start.y) ? 'x' : 'y'
    if (!point.shift) g.axis = undefined
    dx = g.axis === 'y' ? 0 : quantize(f.x + dx) - f.x
    dy = g.axis === 'x' ? 0 : quantize(f.y + dy) - f.y
    let gx: number | undefined, gy: number | undefined, offX = 0, offY = 0
    const moving = new Set(g.selection)
    if (grid && guides) {
      let bestX = 6 / g.view.z, bestY = bestX
      const xs = [f.x + dx, f.x + dx + f.w / 2, f.x + dx + f.w]
      const ys = [f.y + dy, f.y + dy + f.h / 2, f.y + dy + f.h]
      for (const other of g.original) {
        if (other.hidden || moving.has(other.id)) continue
        if (g.axis !== 'y') for (const a of xs) for (const b of [other.x, other.x + other.w / 2, other.x + other.w]) {
          if (Math.abs(a - b) < bestX) { bestX = Math.abs(a - b); gx = b; offX = b - a }
        }
        if (g.axis !== 'x') for (const a of ys) for (const b of [other.y, other.y + other.h / 2, other.y + other.h]) {
          if (Math.abs(a - b) < bestY) { bestY = Math.abs(a - b); gy = b; offY = b - a }
        }
      }
      if (!snap) { dx += offX; dy += offY }
    }
    const changes = new Map(g.original.filter(other => moving.has(other.id)).map(other =>
      [other.id, { x: other.x + dx, y: other.y + dy, w: other.w, h: other.h }]))
    return { changes, gx, gy, copies: point.alt }
  }
  const updateGesture = (g: Gesture, point: PointerSample) => {
    const dx = point.x - g.start.x, dy = point.y - g.start.y
    if (!g.moved && Math.hypot(dx, dy) < 3) return
    if (!g.moved) {
      g.operationId = crypto.randomUUID()
      activity.hover()
      activity.emit({ source: 'user', action: g.kind === 'resize' || g.resizeNote ? 'resize' :
        g.kind === 'pan' ? 'pan' : g.kind === 'flow' ? 'connect' : g.kind === 'marquee' ? 'select' : 'drag',
      status: 'started', operationId: g.operationId, screenId: g.anchor?.id ?? g.source?.frame ?? g.manual?.frame.id ?? g.note?.anchor.screenId,
      elementId: g.manual?.move?.id ?? g.source?.elementId ?? g.note?.anchor.elementId })
    }
    g.moved = true
    if (g.kind === 'pan') {
      g.current = { ...g.view, x: g.view.x + dx, y: g.view.y + dy }
      setTransientView(g.current)
    } else setPreview(nextPreview(g, point))
  }
  const autoPan = (g: Gesture, point: Point) => {
    if (!g.moved || !['drag', 'flow', 'resize', 'region', 'note', 'capture'].includes(g.kind)) return false
    const edge = (n: number, span: number) => (clamp((40 - n) / 40, 0, 1) - clamp((n - span + 40) / 40, 0, 1)) * 13
    if (point.x < -45 || point.y < -45 || point.x > size.w + 45 || point.y > size.h + 45) return false
    const dx = g.axis === 'y' ? 0 : edge(point.x, size.w), dy = g.axis === 'x' ? 0 : edge(point.y, size.h)
    if (!dx && !dy) return false
    g.current = { ...g.current, x: g.current.x + dx, y: g.current.y + dy }
    setTransientView(g.current)
    return true
  }
  const tick = () => {
    animation.current = 0
    const g = gesture.current, point = pending.current
    if (!g || !point) return
    updateGesture(g, point)
    if (autoPan(g, point)) animation.current = requestAnimationFrame(tick)
  }
  const move = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (!gesture.current && !space && !hand) {
      const id = (e.target as Element).closest('[data-frame]')?.getAttribute('data-frame')
      const frame = id ? frameMap.get(id) : undefined
      const manual = frame && props.elementTool && !props.elementDrawing ? elementAt(frame, world(local(e), view)) : undefined
      if (props.elementTool) props.hoverElement(manual?.id)
      if (settings.enabled && settings.hover) activity.hover(frame ? { screenId: frame.id, elementId: manual?.id } : undefined)
      return
    }
    if (gesture.current?.pointer !== e.pointerId) return
    pending.current = local(e)
    if (!animation.current) animation.current = requestAnimationFrame(tick)
  }
  const clearGesture = (finished = false) => {
    const g = gesture.current
    if (!g) return false
    if (g.operationId) activity.finish(g.operationId, finished ? 'completed' : 'failed')
    if (animation.current) cancelAnimationFrame(animation.current)
    animation.current = 0; pending.current = null; gesture.current = null
    if (viewport.current?.hasPointerCapture(g.pointer)) viewport.current.releasePointerCapture(g.pointer)
    setPanning(false); setTransientView(undefined); setPreview(emptyPreview)
    return true
  }
  props.cancel.current = clearGesture
  const finish = (e: ReactPointerEvent<HTMLDivElement>, cancel = false) => {
    const g = gesture.current
    if (!g || g.pointer !== e.pointerId) return
    const point = local(e)
    if (!cancel && (g.moved || Math.hypot(point.x - g.start.x, point.y - g.start.y) >= 3)) {
      if (!g.moved) updateGesture(g, point)
      if (g.kind === 'pan') {
        updateGesture(g, point); props.setView(g.current)
      }
      else {
        const next = nextPreview(g, point)
        const marquee = next.marquee
        if (next.manualMove) props.moveElement(next.manualMove)
        else if (next.capture && next.capture.w * g.view.z > 3 && next.capture.h * g.view.z > 3) {
          if (g.current !== g.view) props.setView(g.current)
          props.onCaptureArea(next.capture)
        } else if (g.kind === 'element' && g.manual && g.base && next.region &&
            next.region.w * g.view.z > 4 && next.region.h * g.view.z > 4) {
          const r = next.region, p = relative(r, g.base)
          const parent = (manualByFrame.get(g.manual.frame.id) ?? []).filter(child => {
            const b = elementRect(child, g.manual!.frame)
            return r.x >= b.x && r.y >= b.y && r.x + r.w <= b.x + b.w && r.y + r.h <= b.y + b.h
          }).sort((a, b) => a.bounds.w * a.bounds.h - b.bounds.w * b.bounds.h)[0]
          props.defineElement({ screenId: g.manual.frame.id, imageAspect: g.manual.aspect, parentId: parent?.id,
            bounds: { ...p, w: Math.min(1 - p.x, r.w / g.base.w), h: Math.min(1 - p.y, r.h / g.base.h) } })
        } else if (marquee) {
          props.select([...new Set([...g.selection, ...g.original.filter(f => !f.hidden && overlaps(f, marquee)).map(f => f.id)])])
          props.onArea(marquee)
        } else if (next.region && g.target && next.region.w * g.current.z > 3 && next.region.h * g.current.z > 3) {
          const p = g.base ? relative(next.region, g.base) : next.region
          const r = g.base ? { ...p, w: Math.min(1 - p.x, next.region.w / g.base.w), h: Math.min(1 - p.y, next.region.h / g.base.h) } : next.region
          if (g.current !== g.view) props.setView(g.current)
          props.onNote({ kind: 'region', anchor: { ...g.target, position: { x: r.x, y: r.y }, region: r } })
        } else if (next.note) props.moveNote(next.note, g.current)
        else if (g.kind === 'flow' && g.source) {
          if (next.destination) props.connect(g.source, next.destination, g.current)
          else {
            if (g.operationId) activity.finish(g.operationId, 'failed')
            if (g.current !== g.view) props.setView(g.current)
          }
        } else if (next.changes) {
          if (next.copies) props.duplicateDrag(g.selection, next.changes, g.current)
          else props.updateFrames(g.original.map(f => next.changes!.has(f.id) ? { ...f, ...next.changes!.get(f.id)! } : f), g.current)
        }
      }
    } else if (!cancel && g.clickSelection) props.select(g.clickSelection)
    else if (!cancel && g.edgeId) props.selectEdge(g.edgeId)
    else if (!cancel && g.manual) {
      if (g.manual.hit) props.pickElement(g.manual.hit.id, point.shift)
      else props.select([g.manual.frame.id])
    }
    else if (!cancel && g.note && !g.resizeNote) {
      const last = lastNoteClick.current, time = performance.now()
      if (last && last.id === g.note.id && time - last.time < 400) {
        lastNoteClick.current = null; props.editNote(g.note.id)
      } else lastNoteClick.current = { id: g.note.id, time }
    }
    if (!cancel && !g.moved && !g.manual?.hit && !g.edgeId && g.anchor)
      activity.emit({ source: 'user', action: 'click', status: 'completed', screenId: g.anchor.id }, false)
    // A created connection is already recorded by the commit handler.
    if (!cancel && g.kind === 'flow' && g.operationId) activity.finish(g.operationId, 'completed', undefined, undefined, false)
    clearGesture(!cancel)
  }
  const buffer = 160 / view.z
  const visibleArea = { x: -view.x / view.z - buffer, y: -view.y / view.z - buffer, w: size.w / view.z + buffer * 2, h: size.h / view.z + buffer * 2 }
  const selectedIds = useMemo(() => new Set(selected), [selected])
  const captureIds = useMemo(() => new Set(props.captureHighlight?.ids), [props.captureHighlight?.ids])
  const visible = useMemo(() => project.frames.filter(f => !f.hidden), [project.frames])
  const frameMap = useMemo(() => new Map(visible.map(f => [f.id, f])), [visible])
  const linked = useMemo(() => new Set(props.edges.flatMap(e => e.to ? [e.from, e.to] : [e.from])), [props.edges])
  const offsets = useMemo(() => lanes(props.edges), [props.edges])
  const graphChanges = preview.copies ? undefined : preview.changes
  const geometry = (id: string) => graphChanges?.get(id) ?? frameMap.get(id)
  const notesById = useMemo(() => new Map(project.annotations.map(n => [n.id, n])), [project.annotations])
  const positionedNotes = useMemo(() => {
    if (!project.showAnnotations && !props.textEdit) return []
    const notes = new Map(notesById)
    if (preview.note) notes.set(preview.note.id, preview.note)
    if (props.textEdit) notes.set(props.textEdit.id, props.textEdit)
    return [...notes.values()].flatMap(note => {
      if ((!project.showAnnotations && note.id !== props.textEdit?.id) || note.anchor.elementSurface === 'prototype') return []
      const screen = screenOf(note, notes)
      if (screen && !frameMap.has(screen)) return []
      return [{ note, rect: noteRect(note, id => graphChanges?.get(id) ?? frameMap.get(id), notes) }]
    })
  }, [project.showAnnotations, notesById, preview.note, props.textEdit, frameMap, graphChanges])
  const chosen = props.selectedEdge
  const route = settings.enabled && settings.navigation && !props.flowTool ? path : undefined
  const liveEdge = route?.connectionId ? props.allEdges.find(e => e.id === route.connectionId) : undefined
  const extraEdge = liveEdge && !props.edges.some(e => e.id === liveEdge.id) ? liveEdge : undefined
  const flowEdges = extraEdge ? [...props.edges, extraEdge] : props.edges
  const agentTarget = settings.enabled && settings.mcp && settings.agentTarget ? agent : undefined
  const agentRects = agentTarget ? [...new Map([agentTarget, ...(agentTarget.related ?? [])].map(t =>
    [`${t.screenId}:${t.elementId}`, t])).values()].flatMap(target => {
    const frame = target.screenId && frameMap.get(target.screenId)
    if (!frame) return []
    const base = geometry(frame.id) ?? frame
    const el = manualByFrame.get(frame.id)?.find(e => e.id === target.elementId)
    return [el ? elementRect(el, base) : base]
  }) : []
  const outline = (r: Rect, className: string, name?: string) => <div className={`live-outline ${className}`} aria-hidden="true"
    style={{ left: r.x, top: r.y, width: r.w, height: r.h }}>{name && <span>{name}</span>}</div>
  const owner = chosen?.hotspot && geometry(chosen.from)
  const port = owner && chosen ? connector(chosen, owner, chosen.to ? geometry(chosen.to) : undefined, offsets.get(chosen.id) ?? 0, view.z).start : undefined
  const V = visible.filter(f => !!preview.changes?.has(f.id) || overlaps(f, visibleArea))
  const gridSize = project.spacing * view.z
  const dotSize = gridSize < 10 ? gridSize * Math.ceil(10 / gridSize) : gridSize
  const b = useMemo(() => bounds(visible), [visible])
  const mapScale = b ? Math.min(138 / b.w, 78 / b.h) : 1
  const mapBox = b && { x: b.x - (144 / mapScale - b.w) / 2, y: b.y - (84 / mapScale - b.h) / 2, w: 144 / mapScale, h: 84 / mapScale }
  return <div className={`canvas${hand || space ? ' hand' : ''}${panning ? ' panning' : ''}`} ref={viewport}
    aria-label="Infinite canvas" tabIndex={0} onPointerDown={down} onPointerMove={move} onPointerUp={finishPointer => finish(finishPointer)}
    onPointerCancel={e => finish(e, true)} onLostPointerCapture={e => finish(e, true)} onPointerLeave={() => { props.hoverElement(undefined); activity.hover() }}
    onDoubleClick={e => {
      if ((e.target as Element).closest('button,input,textarea')) return
      const screenId = (e.target as Element).closest('[data-frame]')?.getAttribute('data-frame') ?? hovered?.screenId
      if (screenId) activity.emit({ source: 'user', action: 'double-click', status: 'completed', screenId, elementId: hovered?.elementId })
    }}
    onAuxClick={e => e.preventDefault()}
    style={{ backgroundSize: `${dotSize}px ${dotSize}px`, backgroundPosition: `${view.x}px ${view.y}px` }}
    data-grid={project.grid} data-zoom={view.z}
    data-tool={hand || space ? 'hand' : props.capturePicking ? 'capture' : props.elementTool ? 'element' : props.noteTool ?? (props.flowTool ? 'flow' : 'select')}>
    <div className="canvas-heading"><span className="eyebrow"><Layers3 size={14} /> SCREEN MAP</span><h1>{project.app}</h1>
      <p>{visible.length} visible {visible.length === 1 ? 'screen' : 'screens'} <span>·</span> {new Set(visible.map(f => f.category)).size} categories</p>
      {props.flowTool && <p className="flow-hint">Drag a blue handle to a screen, or click a control to name it.</p>}
      {props.noteTool && <p className="flow-hint">{props.noteTool === 'region' ? 'Draw a rectangle on a screen or empty canvas.' :
        props.noteTool === 'comment' ? 'Click a screen, control, text box, or canvas to leave a comment.' : 'Click anywhere to write. Escape cancels editing.'}</p>}
      {props.capturePicking && <p className="flow-hint">Drag a rectangle to capture this area. Escape cancels.</p>}
      {props.elementTool && <p className="flow-hint">Screenshot artboards: click a named region to select it, or draw a new one. Alt-click selects its parent.</p>}</div>
    <div className="world" style={{ transform: `translate(${view.x}px,${view.y}px) scale(${view.z})`, '--pixel': 1 / view.z } as React.CSSProperties}>
      {(flowEdges.length > 0 || preview.flow) && <FlowLayer edges={flowEdges} frames={frameMap} changes={graphChanges} offsets={offsets}
        liveEdge={liveEdge?.id} visualEdge={extraEdge?.id} animateLive={!settings.reducedMotion && settings.intensity > 0}
        selected={props.selectedEdge?.id} labels={project.flow.labels} area={visibleArea} zoom={view.z} draft={preview.flow}
        onSelect={props.selectEdge} onFocus={props.focusEdgeTarget} />}
      {V.map(f => <Artboard key={f.id} f={f} rect={preview.copies ? undefined : preview.changes?.get(f.id)} selected={selectedIds.has(f.id)}
        flowTool={props.flowTool} captured={captureIds.has(f.id)} source={props.source?.frame === f.id ? props.source : undefined}
        focusedEdge={chosen?.from === f.id ? chosen : undefined} port={chosen?.from === f.id ? port : undefined}
        highlighted={f.id === preview.destination || props.selectedEdge?.to === f.id || (linked.has(f.id) && (project.flow.mode === 'screen' || project.flow.mode === 'element'))}
        dimmed={(project.flow.mode === 'screen' || project.flow.mode === 'element') && (linked.size > 0 || selectedIds.size > 0) &&
          !linked.has(f.id) && !selectedIds.has(f.id) && preview.destination !== f.id} />)}
      {preview.copies && V.filter(f => preview.changes?.has(f.id)).map(f => <div className="flow-copy-ghost" key={f.id}
        style={{ left: preview.changes!.get(f.id)!.x, top: preview.changes!.get(f.id)!.y, width: f.w, height: f.h }}>
        <img src={assetUrl(f.image)} alt="" /></div>)}
      {preview.marquee && <span className="marquee" style={{ left: preview.marquee.x, top: preview.marquee.y, width: preview.marquee.w, height: preview.marquee.h }} />}
      {preview.region && <span className="marquee region-preview" style={{ left: preview.region.x, top: preview.region.y, width: preview.region.w, height: preview.region.h }} />}
      {settings.enabled && settings.hover && hovered?.screenId && !hovered.elementId && geometry(hovered.screenId) &&
        outline(geometry(hovered.screenId)!, 'live-hover')}
      {settings.enabled && human?.status === 'started' && (human.action === 'drag' || human.action === 'resize') &&
        human.screenId && !human.elementId && preview.changes?.has(human.screenId) && outline(preview.changes.get(human.screenId)!, 'live-drag')}
      {route && V.filter(f => f.id === route.screenId || f.id === route.destinationId).map(f =>
        <div key={`nav:${f.id}`}>{outline(geometry(f.id) ?? f, 'live-route', route.destinationId === f.id ? 'Destination' : 'Source')}</div>)}
      {liveEdge?.hotspot && geometry(liveEdge.from) && (() => {
        const base = imageBox(geometry(liveEdge.from)!, liveEdge.imageAspect), r = liveEdge.hotspot!
        return outline({ ...absolute(r, base), w: r.w * base.w, h: r.h * base.h }, 'live-route')
      })()}
      {agentRects.map((r, i) => <div key={`${agentTarget?.id}:${i}`}>{outline(r, `live-agent ${agentTarget?.status}`, settings.labels ? `OpenCode · ${
        agentTarget?.status === 'awaiting-approval' ? 'Awaiting approval' : agentTarget?.status === 'processing' ? 'Processing' :
          agentTarget?.status === 'started' ? agentTarget.action === 'apply-change' ? 'Applying' : 'Inspecting' :
            agentTarget?.status === 'failed' ? 'Failed' : 'Completed'}` : undefined)}</div>)}
      {V.flatMap(f => (manualByFrame.get(f.id) ?? []).filter(e => props.elementTool || props.selectedElements.includes(e.id) || props.hoveredElement === e.id).map(e => {
        const moved = preview.manualMove?.id === e.id ? preview.manualMove : e
        const r = elementRect(moved, geometry(f.id) ?? f), active = props.selectedElements.includes(e.id) ||
          settings.enabled && settings.hover && props.hoveredElement === e.id || moved !== e
        return <div key={e.id} aria-hidden="true" data-element-overlay={e.id} className={`element-overlay${active ? ' current' : ''}`}
          style={{ left: r.x, top: r.y, width: r.w, height: r.h }}>
          {active && (!settings.enabled || settings.labels) && <span>{e.name} · {Math.round(r.w)} × {Math.round(r.h)}</span>}</div>
      }))}
      {(preview.capture ?? (!props.capturePicking ? props.captureHighlight?.area : undefined)) &&
        <span className="capture-outline" style={(() => {
          const r = preview.capture ?? props.captureHighlight!.area
          return { left: r.x, top: r.y, width: r.w, height: r.h }
        })()} />}
      {positionedNotes.filter(({ note, rect }) => note.id === props.textEdit?.id || overlaps(rect, visibleArea)).map(({ note, rect }) =>
        <CanvasNote key={note.id} note={note} rect={rect} selected={props.selectedNote === note.id} editing={props.textEdit?.id === note.id}
          onSelect={props.selectNote} onEdit={props.editNote} onText={props.onText} />)}
    </div>
    {preview.gx !== undefined && <div className="guide vertical" style={{ left: view.x + preview.gx * view.z }} />}
    {preview.gy !== undefined && <div className="guide horizontal" style={{ top: view.y + preview.gy * view.z }} />}
    {!visible.length && <div className="empty-canvas"><ImagePlus size={32} /><h2>{project.frames.length ? 'All screens are hidden' : 'Start with a reference'}</h2>
      <p>{project.frames.length ? 'Show a screen using the eye icon in the sidebar.' : 'Import app screenshots, design exports, or add a labeled reconstruction.'}</p>
      {!project.frames.length && <button className="primary" onClick={props.add}><Plus size={16} /> Add a screen</button>}</div>}
    <div className="canvas-controls" onPointerDown={e => e.stopPropagation()}>
      <button title="Zoom out" aria-label="Zoom out" onClick={() => props.zoom(1 / 1.2)}><Minus size={15} /></button>
      <button className="zoom-readout" title="Reset zoom to 100%" onClick={props.reset}>{Math.round(view.z * 100)}%</button>
      <button title="Zoom in" aria-label="Zoom in" onClick={() => props.zoom(1.2)}><Plus size={15} /></button>
      <i className="separator" /><button title="Fit all screens" aria-label="Fit all screens" onClick={props.fitAll}><Expand size={15} /></button>
    </div>
    {mapBox && visible.length > 1 && <button className="minimap" aria-label="Canvas minimap" title="Click to pan to this area" onClick={e => {
      const rect = e.currentTarget.getBoundingClientRect()
      const x = e.detail === 0 ? mapBox.x + mapBox.w / 2 : (e.clientX - rect.left - e.currentTarget.clientLeft) / mapScale + mapBox.x
      const y = e.detail === 0 ? mapBox.y + mapBox.h / 2 : (e.clientY - rect.top - e.currentTarget.clientTop) / mapScale + mapBox.y
      props.setView({ ...view, x: size.w / 2 - x * view.z, y: size.h / 2 - y * view.z })
    }}>
      <svg width="144" height="84" viewBox={`${mapBox.x} ${mapBox.y} ${mapBox.w} ${mapBox.h}`}>
        <MinimapFrames frames={visible} selected={selectedIds} />
        <rect x={-view.x / view.z} y={-view.y / view.z} width={size.w / view.z} height={size.h / view.z}
          fill="#6586fc36" stroke="#829bff" vectorEffect="non-scaling-stroke" />
      </svg>
    </button>}
  </div>
}
