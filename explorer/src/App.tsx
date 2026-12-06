import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { ArrowDownToLine, Bot, Camera, ChevronDown, ChevronRight, Copy, Crosshair, Focus, Grid2X2, Grip, Hand, Keyboard, Layers3, LayoutGrid, MessageSquare, MousePointer2, PanelLeftOpen, PanelRightOpen, Play, Plus, Redo2, Route, Save, Scan, Search, Sparkles, Trash2, Type, Undo2, X } from 'lucide-react'
import { Canvas } from './Canvas'
import { discoverSntch, isSntch, sntch } from './catalog'
import { arrange, blank, bounds, clamp, fit, id, makeConnection, parseProject, zoomAt, type Connection, type FlowSettings, type Frame, type Project, type Rect, type View } from './model'
import { Explorer, IconButton, Inspector } from './Panels'
import { load, restoreProject, save } from './persistence'
import { download, errorMessage, exportOverview, exportScreens, slug } from './references'
import { SourceDialog } from './SourceDialog'
import { filterGraph, graph, type FlowSource } from './flow'
import { FlowInspector } from './FlowInspector'
import { isPrimary, primaryModifier, ShortcutHelp, typing } from './Shortcuts'
import { detachNotes, newAnnotation, noteRect, parseNotes, screenOf, type Annotation, type PromptVersion } from './annotations'
import { NoteDialog, NotesPanel, type NotePlacement, type NoteTool } from './Notes'
import type { CaptureMode } from './captureLayout'
import type { CaptureCommand, CaptureHighlight } from './ScreenshotManager'
import { anchorFor, elementRect, type AtlasElement, type ManualElement } from './elements'
import { ElementInspector, ManualElementDialog, type ManualDraft } from './ElementInspector'
import type { DomCapture } from './Prototype'
import { useAtlas } from './useAtlas'
import { createInteraction, InteractionContext, useInteraction, type Target } from './interaction'
import { LiveInteraction } from './LiveInteraction'
import { AIInspector } from './AIInspector'

const Prototype = lazy(() => import('./Prototype').then(module => ({ default: module.Prototype })))
const PromptEditor = lazy(() => import('./PromptEditor').then(module => ({ default: module.PromptEditor })))
const ScreenshotManager = lazy(() => import('./ScreenshotManager').then(module => ({ default: module.ScreenshotManager })))

function useCommand<T extends unknown[]>(fn: (...args: T) => void) {
  const current = useRef(fn)
  current.current = fn
  return useCallback((...args: T) => current.current(...args), [])
}

function Menu({ name, icon, children }: { name: string; icon?: ReactNode; children: ReactNode }) {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const dismiss = (e: PointerEvent) => { if (!ref.current?.contains(e.target as Node)) setOpen(false) }
    const escape = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false) }
    document.addEventListener('pointerdown', dismiss); document.addEventListener('keydown', escape)
    return () => { document.removeEventListener('pointerdown', dismiss); document.removeEventListener('keydown', escape) }
  }, [open])
  return <div className="menu" ref={ref}>
    <button className={`quiet${open ? ' active' : ''}`} aria-label={name} aria-expanded={open} onClick={() => setOpen(!open)}>{icon}<span>{name}</span><ChevronDown size={12} /></button>
    {open && <div className="popover" onClick={e => { if ((e.target as HTMLElement).closest('button')) setOpen(false) }}>{children}</div>}
  </div>
}

function NameElement({ onName, onClose }: { onName: (name: string) => void; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [name, setName] = useState('')
  useEffect(() => { dialog.current?.showModal() }, [])
  return <dialog ref={dialog} className="source-dialog" aria-label="Identify source element" onCancel={e => { e.preventDefault(); onClose() }}>
    <div className="dialog-title"><div><span className="eyebrow">PAGE FLOW</span><h2>Identify source element</h2></div>
      <IconButton label="Cancel element selection" onClick={onClose}><X size={18} /></IconButton></div>
    <p className="muted">Name the actual visible control you clicked. To link a whole screen instead, use its edge handle.</p>
    <form onSubmit={e => { e.preventDefault(); if (name.trim()) onName(name.trim()) }}>
      <label className="edit-field">Element name<input autoFocus required maxLength={100} placeholder="e.g. Sign in button"
        value={name} onChange={e => setName(e.target.value)} /></label>
      <div className="dialog-footer"><button className="primary" type="submit"><Focus size={15} /> Set source element</button></div>
    </form>
  </dialog>
}

export default function App() {
  const [activity] = useState(createInteraction)
  return <InteractionContext.Provider value={activity}><Workspace /></InteractionContext.Provider>
}

function Workspace() {
  const activity = useInteraction()
  const main = useRef<HTMLElement>(null)
  const [project, setProject] = useState<Project>(sntch)
  const [selected, setSelected] = useState<string[]>(['01-splash'])
  const [appQuery, setAppQuery] = useState('SNTCH')
  const [ready, setReady] = useState(false)
  const [saved, setSaved] = useState(false)
  const [space, setSpace] = useState(false)
  const [tool, setTool] = useState<'select' | 'hand' | 'flow' | 'element' | NoteTool>('select')
  const [elementInspector, setElementInspector] = useState(false)
  const [aiOpen, setAiOpen] = useState(false)
  const [elementIds, setElementIds] = useState<string[]>([])
  const [elementHover, setElementHover] = useState<string>()
  const [elementDraft, setElementDraft] = useState<ManualDraft>()
  const [elementDrawing, setElementDrawing] = useState(false)
  const [domTrees, setDomTrees] = useState<Record<string, AtlasElement[]>>({})
  const domCapture = useRef<DomCapture | null>(null)
  const [notesOpen, setNotesOpen] = useState(false)
  const [selectedNote, setSelectedNote] = useState<string>()
  const [editingText, setEditingText] = useState<Annotation>()
  const [editingComment, setEditingComment] = useState<Annotation>()
  const [lastArea, setLastArea] = useState<Rect>()
  const [promptOpen, setPromptOpen] = useState(false)
  const [screenshot, setScreenshot] = useState<{ mode: CaptureMode; direct: boolean }>()
  const [screenshotArea, setScreenshotArea] = useState<Rect>()
  const [screenshotPicking, setScreenshotPicking] = useState(false)
  const [captureHighlight, setCaptureHighlight] = useState<CaptureHighlight>()
  const [selectedEdge, setSelectedEdge] = useState<string>()
  const [draftSource, setDraftSource] = useState<FlowSource>()
  const [identifying, setIdentifying] = useState<FlowSource>()
  const [shortcuts, setShortcuts] = useState(false)
  const [left, setLeft] = useState(() => window.innerWidth > 620)
  const [right, setRight] = useState(() => window.innerWidth >= 1120)
  const [prototype, setPrototype] = useState<{ id?: string; key: number } | null>(null)
  const [dialog, setDialog] = useState<{ app: string; unknown: boolean } | null>(null)
  const [toast, setToast] = useState('')
  const [history, setHistory] = useState<{ past: Project[]; future: Project[] }>({ past: [], future: [] })
  const viewport = useRef<HTMLDivElement>(null)
  const cancelGesture = useRef<(() => boolean) | null>(null)
  const captureCommand = useRef<CaptureCommand | null>(null)
  const allElements = useMemo<AtlasElement[]>(() => [...project.elements, ...Object.values(domTrees).flat()], [project.elements, domTrees])
  const elementsById = useMemo(() => new Map(allElements.map(e => [e.id, e])), [allElements])
  const activeElement = elementsById.get(elementIds.at(-1) ?? '')
  const clipboard = useRef<Frame[]>([])
  const noteClipboard = useRef<Annotation | undefined>(undefined)
  const fileInput = useRef<HTMLInputElement>(null)
  const prototypeKey = useRef(0)
  const visible = useMemo(() => project.frames.filter(f => !f.hidden), [project.frames])
  const picked = useMemo(() => {
    const ids = new Set(selected)
    return project.frames.filter(f => ids.has(f.id))
  }, [project.frames, selected])
  const edges = useMemo(() => graph(project.frames), [project.frames])
  const edge = edges.find(e => e.id === selectedEdge)
  const displayedEdges = useMemo(() => filterGraph(edges, project.flow, new Set(selected), edge), [edges, project.flow, selected, edge])
  const categories = useMemo(() => [...new Set(edges.map(e => e.category))].sort(), [edges])
  const add = useCallback(() => setDialog({ app: project.app, unknown: false }), [project.app])
  const notesById = useMemo(() => new Map(project.annotations.map(n => [n.id, n])), [project.annotations])
  const note = selectedNote ? notesById.get(selectedNote) : undefined
  const noteTool = tool === 'text' || tool === 'comment' || tool === 'region' ? tool : undefined
  const framesById = useMemo(() => new Map(project.frames.map(f => [f.id, f])), [project.frames])
  const focusView = (frames: Rect[], max?: number) => {
    const v = viewport.current
    return v ? fit(frames, v.clientWidth, v.clientHeight, max) : null
  }
  const setView = useCallback((view: View) => setProject(p => ({ ...p, view })), [])
  const fitAll = () => {
    const items = project.showAnnotations ? project.annotations.filter(n => {
      const screen = screenOf(n, notesById); return !screen || !framesById.get(screen)?.hidden
    }).map(n => noteRect(n, key => framesById.get(key), notesById)) : []
    const view = focusView([...visible, ...items]); if (view) setView(view)
  }
  const fitSelected = () => {
    const view = focusView(note ? [noteRect(note, key => framesById.get(key), notesById)] : picked, 1.25)
    if (view) setView(view)
  }
  const zoom = (factor: number, exact = false) => {
    const v = viewport.current
    if (v) {
      const next = zoomAt(project.view, v.clientWidth / 2, v.clientHeight / 2, exact ? factor : project.view.z * factor)
      if (next.z !== project.view.z) activity.emit({ source: 'user', action: 'zoom', status: 'completed' })
      setView(next)
    }
  }
  const initialView = (p: Project): View => {
    const b = bounds(p.frames.slice(0, p.columns))
    const width = viewport.current?.clientWidth ?? 950
    const height = viewport.current?.clientHeight ?? 700
    if (!b) return p.view
    const z = clamp(Math.min((width - 90) / b.w, (height - 170) / b.h, .76), .09, .76)
    return { x: (width - b.w * z) / 2 - b.x * z, y: 122 - b.y * z, z }
  }
  useEffect(() => {
    let current = true
    load().then(value => {
      if (!current) return
      if (value) { setProject(value); setAppQuery(value.app); setSelected([]); setSaved(true) }
      else setProject(p => ({ ...p, view: initialView(p) }))
    }).catch(() => {
      if (current) { setProject(p => ({ ...p, view: initialView(p) })); setToast('The saved workspace could not be restored.') }
    }).finally(() => { if (current) setReady(true) })
    return () => { current = false }
  }, [])
  useEffect(() => {
    if (!ready) return
    let active = true
    setSaved(false)
    const timer = window.setTimeout(() => {
      void save(project).then(() => { if (active) setSaved(true) }).catch(() => {
        if (active) setToast('Local storage could not save the workspace. Export JSON to keep a copy.')
      })
    }, 450)
    return () => { active = false; window.clearTimeout(timer) }
  }, [project, ready])
  useEffect(() => {
    if (!toast) return
    const timer = window.setTimeout(() => setToast(''), 4700)
    return () => window.clearTimeout(timer)
  }, [toast])
  const commit = (next: Project) => {
    setHistory(h => ({ past: [...h.past.slice(-39), project], future: [] }))
    setProject(next)
  }
  const patch = (values: Partial<Project>) => commit({ ...project, ...values })
  const nextNumber = () => project.annotations.reduce((max, n) => Math.max(max, n.number), 0) + 1
  const selectNote = useCommand((id: string) => {
    setSelectedEdge(undefined); setSelectedNote(id); setNotesOpen(true); setRight(true)
    const anchor = notesById.get(id)?.anchor
    setElementIds(anchor?.elementId ? [anchor.elementId] : [])
  })
  const updateNote = (n: Annotation, view = project.view) => {
    if (project.annotations.length >= 10000 && !notesById.has(n.id)) { setToast('This workspace has reached its annotation limit.'); return }
    const saved = { ...n, updatedAt: new Date().toISOString() }
    patch({ annotations: notesById.has(n.id) ? project.annotations.map(item => item.id === n.id ? saved : item) : [...project.annotations, saved], view })
    if (!notesById.has(n.id) && n.kind !== 'text')
      activity.emit({ source: 'user', action: 'comment', status: 'completed', screenId: n.anchor.screenId, elementId: n.anchor.elementId })
  }
  const beginNote = useCommand(({ kind, anchor }: NotePlacement) => {
    const created = newAnnotation(id(), nextNumber(), kind, anchor)
    if (kind === 'text') {
      setSelectedEdge(undefined); setSelectedNote(created.id); setEditingText(created)
    } else setEditingComment(created)
  })
  const commentElement = useCommand((element: AtlasElement) => {
    beginNote({ kind: 'comment', anchor: anchorFor(element) })
  })
  const onDomTree = useCallback((key: string, elements: AtlasElement[]) => setDomTrees(trees => ({ ...trees, [key]: elements })), [])
  const pickElement = useCommand((key: string, multiple = false, silent = false) => {
    const e = elementsById.get(key)
    if (!e) { setElementIds(old => old[0] === key ? old : [key]); return }
    setElementIds(old => multiple ? old.includes(key) ? old.filter(id => id !== key) : [...old, key] : [key])
    setSelected([e.screenId]); setSelectedNote(undefined); setSelectedEdge(undefined)
    setElementInspector(true); setNotesOpen(false); setRight(true)
    if (!silent) activity.emit({ source: 'user', action: 'select', status: 'completed', screenId: e.screenId, elementId: e.id })
  })
  const saveElement = (name: string, type: ManualElement['type']) => {
    if (!elementDraft) return
    const item: ManualElement = { ...elementDraft, name, type, id: id(), sourceType: 'manual-region', selectable: true }
    patch({ elements: [...project.elements, item] })
    setElementIds([item.id]); setSelected([item.screenId]); setElementDraft(undefined); setElementDrawing(false)
    activity.emit({ source: 'user', action: 'select', status: 'completed', screenId: item.screenId, elementId: item.id })
  }
  const editNote = useCommand((key: string) => {
    const current = notesById.get(key)
    if (!current) return
    selectNote(key)
    if (current.kind === 'text') { setTool('select'); setEditingText(current) }
    else setEditingComment(current)
  })
  const finishText = useCommand((key: string, content: string | null) => {
    const draft = editingText?.id === key ? editingText : notesById.get(key)
    if (draft && content?.trim() && content !== draft.content) { updateNote({ ...draft, content }); selectNote(key) }
    else if (draft && !notesById.has(key)) setSelectedNote(undefined)
    activity.finish(`text:${key}`, content === null ? 'failed' : 'completed')
    setEditingText(current => current?.id === key ? undefined : current)
    if (tool === 'text') setTool('select')
  })
  const saveComment = (n: Annotation) => {
    updateNote(n); setEditingComment(undefined); selectNote(n.id); setTool('select')
    if (n.anchor.elementId) setElementIds([n.anchor.elementId])
  }
  const focusNote = (n: Annotation) => {
    setPrototype(null); selectNote(n.id); setTool('select')
    const r = noteRect(n, key => framesById.get(key), notesById)
    const key = screenOf(n, notesById)
    const frame = key && framesById.get(key)
    if (frame && n.anchor.elementSurface === 'prototype' && frame.route && frame.image.startsWith('sntch:')) {
      setSelected([frame.id]); setPrototype({ id: frame.id, key: ++prototypeKey.current }); setTool('element')
      return
    }
    const view = focusView(frame ? [frame] : [r], frame ? 1 : project.view.z)
    if (frame && frame.hidden || !project.showAnnotations) {
      patch({ frames: project.frames.map(f => f.id === key ? { ...f, hidden: false } : f),
        showAnnotations: true, view: view ?? project.view })
    } else if (view) setView(view)
  }
  const deleteNote = (n: Annotation) => {
    patch({ annotations: detachNotes(project.annotations, project.frames, new Set(), n.kind === 'text' ? n.id : '').filter(a => a.id !== n.id) })
    setSelectedNote(undefined)
  }
  const duplicateNote = (n: Annotation) => {
    const anchor = { ...n.anchor, position: { ...n.anchor.position } }
    const fixed = !!(anchor.screenId || anchor.textId)
    const r = anchor.region
    const delta = fixed ? .025 : 24
    anchor.position = { x: Math.min(fixed ? 1 - (r?.w ?? 0) : 1e8, anchor.position.x + delta),
      y: Math.min(fixed ? 1 - (r?.h ?? 0) : 1e8, anchor.position.y + delta) }
    if (r) anchor.region = { ...r, ...anchor.position }
    const copy = { ...n, id: id(), number: nextNumber(), anchor, createdAt: new Date().toISOString(),
      replies: n.replies.map(r => ({ ...r, id: id() })) }
    updateNote(copy); selectNote(copy.id)
  }
  const openPrompt = () => {
    cancelGesture.current?.(); setSpace(false)
    if (editingText) viewport.current?.querySelector<HTMLTextAreaElement>('[aria-label="Canvas text"]')?.blur()
    setPromptOpen(true)
  }
  const openScreenshot = (mode?: CaptureMode, direct = false) => {
    if (screenshot) {
      if (direct) captureCommand.current?.(true)
      return
    }
    if (direct && !picked.some(f => !f.hidden)) { setToast('Select visible frames to export.'); return }
    cancelGesture.current?.(); setSpace(false); setPrototype(null); setTool('select')
    if (editingText) viewport.current?.querySelector<HTMLTextAreaElement>('[aria-label="Canvas text"]')?.blur()
    setScreenshot({ mode: mode ?? (picked.length > 1 ? 'selected' : picked.length ? 'individual' : 'layout'), direct })
  }
  const closeScreenshot = () => {
    if (screenshotPicking) cancelGesture.current?.()
    setScreenshot(undefined); setScreenshotPicking(false); setCaptureHighlight(undefined)
  }
  const setCaptureArea = useCommand((area: Rect) => { setScreenshotArea(area); setScreenshotPicking(false) })
  const saveVersion = async (v: PromptVersion) => {
    const versions = project.promptVersions.some(p => p.id === v.id) ? project.promptVersions.map(p => p.id === v.id ? v : p) : [...project.promptVersions, v]
    if (versions.length > 500) throw Error('Delete an older prompt version before saving another.')
    const next = { ...project, promptVersions: versions }
    commit(next)
    await save(next)
  }
  const updateFrames = (frames: Frame[], view = project.view) => patch({ frames, view })
  const flowSettings = (options: Partial<FlowSettings>) => setProject(p => ({ ...p, flow: { ...p.flow, ...options } }))
  const chooseTool = (next: typeof tool) => {
    cancelGesture.current?.()
    setTool(next)
    if (next === 'text' || next === 'comment' || next === 'region') {
      setPrototype(null)
      if (!project.showAnnotations) setProject(p => ({ ...p, showAnnotations: true }))
    }
    if (next === 'element') {
      if (screenshot) closeScreenshot()
      setSelectedNote(undefined); setElementInspector(true); setNotesOpen(false); setAiOpen(false); setRight(true)
    } else { setElementHover(undefined); setElementDrawing(false) }
    if (next === 'flow') {
      setPrototype(null)
      if (project.flow.mode === 'hidden') flowSettings({ mode: 'all' })
    } else setDraftSource(undefined)
  }
  const chooseComment = () => activeElement && tool === 'element' ? commentElement(activeElement) : chooseTool('comment')
  const selectFrames = useCommand((ids: string[]) => {
    setSelectedEdge(undefined); setSelectedNote(undefined); setElementIds([]); setSelected(ids)
    if (ids.length && (ids.length !== selected.length || ids.some((id, i) => id !== selected[i])))
      activity.emit({ source: 'user', action: 'select', status: 'completed', screenId: ids.at(-1) })
  })
  const inspectEdge = useCommand((id: string) => {
    const item = edges.find(e => e.id === id)
    if (!item) return
    setSelectedEdge(id); setSelectedNote(undefined); setNotesOpen(false); setSelected(ids => ids.length ? ids : [item.from]); setRight(true)
    activity.emit({ source: 'user', action: 'inspect', status: 'completed', screenId: item.from, connectionId: item.id })
  })
  const updateEdge = (updated: Connection) => {
    if (!edge) return
    const source = project.frames.find(f => f.id === edge.from)
    if (source) updateFrame({ ...source, connections: source.connections.map(c => c.id === updated.id ? updated : c) })
  }
  const connect = (source: FlowSource, targetId: string, view: View) => {
    const from = project.frames.find(f => f.id === source.frame)
    const to = project.frames.find(f => f.id === targetId)
    if (!from || !to) return
    const existing = from.connections.find(c => c.to === to.id && c.action === 'navigate' && c.trigger === 'click' &&
      c.status === 'manual' && c.sourceElementId === source.elementId && c.label === (source.element || to.name))
    if (existing) {
      setView(view); inspectEdge(existing.id); return
    }
    const c = makeConnection(source.element || to.name, to.id, {
      ...(source.element ? { sourceElement: source.element, sourceElementId: source.elementId, hotspot: source.hotspot, imageAspect: source.imageAspect } : {}),
    })
    const next = project.frames.map(f => f.id === from.id ? { ...f, connections: [...f.connections, c] } : f)
    commit({ ...project, frames: next, view,
      flow: project.flow.mode === 'hidden' ? { ...project.flow, mode: 'all' } : project.flow })
    setSelected([from.id]); setSelectedEdge(c.id); setSelectedNote(undefined); setNotesOpen(false); setRight(true)
    activity.emit({ source: 'user', action: 'connect', status: 'completed', screenId: from.id, destinationId: to.id, connectionId: c.id })
  }
  const updateFrame = (f: Frame) => {
    const original = project.frames.find(item => item.id === f.id)
    if (original && JSON.stringify(original) === JSON.stringify(f)) return
    updateFrames(project.frames.map(item => {
      if (item.id === f.id) return f
      if (original?.name !== f.name && item.connections.some(c => c.to === f.id && c.label === original?.name))
        return { ...item, connections: item.connections.map(c => c.to === f.id && c.label === original?.name ? { ...c, label: f.name } : c) }
      return item
    }))
  }
  const replace = (next: Project) => {
    commit(next); setAppQuery(next.app); setSelected([]); setSelectedEdge(undefined); setDraftSource(undefined); setPrototype(null)
    setSelectedNote(undefined); setLastArea(undefined); setEditingText(undefined); setEditingComment(undefined)
    setScreenshotArea(undefined); setScreenshotPicking(false)
    setElementIds([]); setDomTrees({}); setElementDraft(undefined)
  }
  const undo = () => {
    const value = history.past.at(-1); if (!value) return
    setHistory({ past: history.past.slice(0, -1), future: [project, ...history.future] })
    setProject(value); setAppQuery(value.app); setSelected(ids => ids.filter(id => value.frames.some(f => f.id === id && !f.hidden))); setPrototype(null)
  }
  const redo = () => {
    const value = history.future[0]; if (!value) return
    setHistory({ past: [...history.past, project], future: history.future.slice(1) })
    setProject(value); setAppQuery(value.app); setSelected(ids => ids.filter(id => value.frames.some(f => f.id === id && !f.hidden))); setPrototype(null)
  }
  const remove = () => {
    if (note) { deleteNote(note); return }
    if (tool === 'element') return
    if (edge) {
      const source = project.frames.find(f => f.id === edge.from)
      if (source) updateFrame({ ...source, connections: source.connections.filter(c => c.id !== edge.id) })
      setSelectedEdge(undefined)
      return
    }
    if (!picked.length) return
    const removed = new Set(selected)
    patch({ frames: project.frames.filter(f => !removed.has(f.id)).map(f =>
      f.connections.some(c => c.to && removed.has(c.to)) ? { ...f, connections: f.connections.filter(c => !c.to || !removed.has(c.to)) } : f),
      annotations: detachNotes(project.annotations, project.frames, removed),
      elements: project.elements.filter(e => !removed.has(e.screenId)),
      capture: { ...project.capture,
        rows: project.capture.rows.map(g => ({ ...g, frameIds: g.frameIds.filter(key => !removed.has(key)) })).filter(g => g.frameIds.length),
        columns: project.capture.columns.map(g => ({ ...g, frameIds: g.frameIds.filter(key => !removed.has(key)) })).filter(g => g.frameIds.length),
      } })
    setSelected([]); setPrototype(null)
  }
  const insertCopies = (source: Frame[], positions?: Map<string, Rect>, view = project.view) => {
    if (!source.length) return
    const ids = new Map(source.map(f => [f.id, id()]))
    const available = new Set(project.frames.map(f => f.id))
    const copies = source.map(f => ({
      ...f, ...positions?.get(f.id), id: ids.get(f.id)!, name: `${f.name.slice(0, 114)} copy`,
      x: positions?.get(f.id)?.x ?? f.x + 34, y: positions?.get(f.id)?.y ?? f.y + 34, group: undefined,
      connections: f.connections.filter(c => !c.to || available.has(c.to) || ids.has(c.to)).map(c => ({
        ...c, id: id(), to: c.to ? ids.get(c.to) ?? c.to : undefined,
        sourceElementId: c.sourceElementId ? `copy:${ids.get(f.id)}:${c.sourceElementId.slice(-100)}` : undefined,
      })),
    }))
    updateFrames([...project.frames, ...copies], view); selectFrames(copies.map(f => f.id)); setPrototype(null)
  }
  const duplicate = () => note ? duplicateNote(note) : insertCopies(picked)
  const duplicateDrag = (ids: string[], positions: Map<string, Rect>, view: View) => insertCopies(
    project.frames.filter(f => positions.has(f.id) && ids.includes(f.id)), positions, view)
  const copy = () => {
    if (note) {
      noteClipboard.current = note; clipboard.current = []
      void navigator.clipboard?.writeText(JSON.stringify({ kind: 'frame-atlas-note', annotation: note })).catch(() => {})
      setToast(`Copied note #${note.number}.`); return
    }
    if (!picked.length) return
    noteClipboard.current = undefined
    clipboard.current = picked
    const ids = new Set(picked.map(f => f.id))
    const subset = picked.map(f => ({ ...f, connections: f.connections.filter(c => !c.to || ids.has(c.to)) }))
    void navigator.clipboard?.writeText(JSON.stringify({ kind: 'frame-atlas-frames', frames: subset })).catch(() => {})
    setToast(`Copied ${picked.length} ${picked.length === 1 ? 'frame' : 'frames'}.`)
  }
  const pasteExternal = useCommand((text: string) => {
    try {
      const value = JSON.parse(text)
      if (value?.kind === 'frame-atlas-note') {
        duplicateNote(parseNotes([value.annotation], new Set(project.frames.map(f => f.id)))[0]); return
      }
      if (value?.kind !== 'frame-atlas-frames') return
      insertCopies(parseProject({ ...blank(), frames: value.frames }).frames)
    } catch { setToast('The clipboard does not contain valid frames.') }
  })
  const paste = () => {
    if (noteClipboard.current) {
      const current = noteClipboard.current, a = current.anchor
      if ((a.screenId && !framesById.has(a.screenId)) || (a.textId && !notesById.has(a.textId))) {
        const area = a.region && { x: -project.view.x / project.view.z + 100, y: -project.view.y / project.view.z + 100, w: 120, h: 70 }
        duplicateNote({ ...current, anchor: { scope: 'area', position: area ?? { x: 100, y: 100 }, region: area } })
      } else duplicateNote(current)
    } else if (clipboard.current.length) insertCopies(clipboard.current)
    else void navigator.clipboard?.readText().then(pasteExternal).catch(() => {})
  }
  const nudge = (x: number, y: number) => {
    if (!picked.length || edge) return
    const ids = new Set(selected)
    updateFrames(project.frames.map(f => ids.has(f.id) ? { ...f, x: f.x + x, y: f.y + y } : f))
  }
  const toggleGrid = () => patch({ grid: !project.grid })
  const saveNow = async () => {
    if (!ready) return
    try { await save(project); setSaved(true); setToast('Workspace saved on this device.') }
    catch (error) { setToast(errorMessage(error)) }
  }
  const startPrototype = (frame?: Frame) => {
    setSelectedEdge(undefined)
    setSelectedNote(undefined)
    if (frame) setSelected([frame.id])
    setPrototype({ id: frame?.id, key: ++prototypeKey.current })
  }
  const activePrototype = useCallback((id: string) => setSelected(old => old[0] === id && old.length === 1 ? old : [id]), [])
  const onDomClear = useCommand((pageTool: boolean) => { setElementIds([]); setElementHover(undefined); if (pageTool) setTool('select') })
  const focus = useCommand((frameId: string, multi: boolean, silent = false) => {
    const f = project.frames.find(f => f.id === frameId)
    if (!f) return
    if (!silent) activity.emit({ source: 'user', action: prototype ? 'navigate' : 'select', status: 'completed',
      screenId: prototype ? selected.at(-1) : f.id, destinationId: prototype ? f.id : undefined })
    if (f.hidden) updateFrame({ ...f, hidden: false })
    if (prototype) { startPrototype(f); return }
    setSelectedEdge(undefined); setElementIds([])
    setSelectedNote(undefined)
    if (multi) { setSelected(ids => ids.includes(frameId) ? ids.filter(id => id !== frameId) : [...ids, frameId]); return }
    setSelected([frameId])
    const v = focusView([f], 1)
    if (v) setView(v)
  })
  const focusEdgeTarget = useCommand((id: string, edgeId?: string) => {
    const route = edges.find(e => e.id === (edgeId ?? selectedEdge) && e.to === id)
    if (!route) { focus(id, false); return }
    focus(id, false, true)
    activity.emit({ source: 'user', action: 'navigate', status: 'completed', screenId: route.from, destinationId: id, connectionId: route.id })
  })
  const focusAtlasElement = useCommand((id: string) => {
    const e = elementsById.get(id)
    if (!e) return
    const f = framesById.get(e.screenId)
    if (!f) return
    if (e.sourceType === 'dom') {
      if (!prototype || picked[0]?.id !== f.id) startPrototype(f)
      setTool('element'); setElementInspector(true)
    } else {
      if (prototype) setPrototype(null)
      const v = focusView([f], 1)
      if (v && !f.hidden) setView(v)
      setTool('element'); setElementInspector(true)
    }
    pickElement(id, false, true)
  })
  useEffect(() => { activity.reset() }, [activity, project.projectId])
  useEffect(() => () => activity.reset(), [activity])
  useEffect(() => {
    if (!editingText) return
    const key = `text:${editingText.id}`
    activity.emit({ source: 'user', action: 'edit-text', status: 'started', operationId: key, screenId: editingText.anchor.screenId })
    return () => activity.finish(key, 'failed')
  }, [activity, editingText])
  const visibleElements = useMemo(() => allElements.filter(e => framesById.has(e.screenId)), [allElements, framesById])
  const atlas = useAtlas({ project, selected, elementIds, elements: visibleElements, prototype: !!prototype }, { viewport, dom: domCapture },
    { commit, focus: id => focus(id, false, true), select: focusAtlasElement, reveal: target => {
      const f = target.screenId && framesById.get(target.screenId)
      const el = target.elementId && elementsById.get(target.elementId)
      const node = viewport.current
      if (!f || f.hidden || prototype || !node) return
      const r = el && el.sourceType === 'manual-region' ? elementRect(el, f) : f
      const { x, y, z } = project.view
      if (x + (r.x + r.w) * z > 0 && y + (r.y + r.h) * z > 0 && x + r.x * z < node.clientWidth && y + r.y * z < node.clientHeight) return
      const v = focusView([r], 1)
      if (v) setView(v)
    } }, activity)
  const describeActivity = (target: Target, detailed = false) => {
    const f = target.screenId ? framesById.get(target.screenId) : undefined
    const e = target.elementId ? elementsById.get(target.elementId) : undefined
    const c = target.connectionId ? edges.find(c => c.id === target.connectionId) : undefined
    const to = framesById.get(target.destinationId ?? c?.to ?? '')
    const linked = detailed && e ? f?.connections.filter(c => c.sourceElementId === e.id && c.to) ?? [] : []
    const dest = to?.name ?? (e?.sourceType === 'dom' && e.toRoute ? project.frames.find(f => f.route === e.toRoute && f.image.startsWith('sntch:'))?.name : undefined) ??
      (linked.length === 1 ? framesById.get(linked[0].to!)?.name : linked.length > 1 ? `${linked.length} mapped destinations` : undefined)
    const ancestry: string[] = []
    if (detailed && e) for (let parent = e.parentId; parent && ancestry.length < 6;) {
      const p = elementsById.get(parent); if (!p) break
      ancestry.unshift(p.name); parent = p.parentId
    }
    const r = detailed && e && f ? (e.sourceType === 'dom' ? { w: e.bounds.w * e.surface.w, h: e.bounds.h * e.surface.h } : elementRect(e, f)) : undefined
    const behavior = e?.sourceType === 'manual-region' ? `manual region · ${linked.length ? 'modeled interaction' : 'interaction unknown'}` :
      e?.disabled ? 'disabled' : e?.action ? 'interactive' : 'no recorded action'
    return [f?.name, ...ancestry, e ? `${e.name}${detailed ? ` (${e.type} · ${behavior}${r ? ` · ${Math.round(r.w)} × ${Math.round(r.h)}` : ''})` : ''}` : c?.sourceElement,
      dest ? `→ ${dest}` : undefined].filter(Boolean).join(' › ').replace(' › →', ' →')
  }
  const hide = useCommand((f: Frame) => {
    updateFrame({ ...f, hidden: !f.hidden }); if (!f.hidden) setSelected(ids => ids.filter(id => id !== f.id))
  })
  const closeExplorer = useCallback(() => setLeft(false), [])
  const addFrames = (frames: Frame[]) => {
    if (!dialog) return
    const same = dialog.app === project.app
    const base = same ? project : blank(dialog.app)
    const newScreens = arrange(frames, base.columns)
    const b = bounds(base.frames)
    const placed = b ? newScreens.map(f => ({ ...f, x: f.x + b.x, y: f.y + b.y + b.h + 96 })) : newScreens
    const view = focusView(placed, .9) ?? base.view
    commit({ ...base, frames: [...base.frames, ...placed], view })
    setAppQuery(base.app); setSelected([placed[0].id]); setDialog(null); setPrototype(null)
    setToast(`${placed.length} ${placed.length === 1 ? 'screen' : 'screens'} added.`)
  }
  const arrangeAll = () => {
    if (!visible.length) return
    const moved = arrange(visible, project.columns)
    const lookup = new Map(moved.map(f => [f.id, f]))
    patch({ frames: project.frames.map(f => lookup.get(f.id) ?? f), view: focusView(moved) ?? project.view })
  }
  const layoutSelection = (key: 'left' | 'top' | 'center' | 'middle' | 'horizontal' | 'vertical' | 'group' | 'ungroup') => {
    const b = bounds(picked)
    if (!b) return
    const byId = new Map<string, Frame>()
    const group = `Group ${id().slice(0, 5).toUpperCase()}`
    if (key === 'horizontal' || key === 'vertical') {
      const axis = key === 'horizontal' ? 'x' : 'y', size = key === 'horizontal' ? 'w' : 'h'
      const ordered = [...picked].sort((a, b) => a[axis] - b[axis])
      const gap = Math.max(0, (b[size] - ordered.reduce((n, f) => n + f[size], 0)) / (ordered.length - 1))
      let pos = b[axis]
      for (const f of ordered) { byId.set(f.id, { ...f, [axis]: pos }); pos += f[size] + gap }
    } else for (const f of picked) {
      const change = key === 'left' ? { x: b.x } : key === 'top' ? { y: b.y } : key === 'center' ? { x: b.x + (b.w - f.w) / 2 } :
        key === 'middle' ? { y: b.y + (b.h - f.h) / 2 } : { group: key === 'group' ? group : undefined }
      byId.set(f.id, { ...f, ...change })
    }
    updateFrames(project.frames.map(f => byId.get(f.id) ?? f))
  }
  const reorder = (direction: -1 | 1) => {
    const list = [...project.frames], i = list.findIndex(f => f.id === picked[0]?.id)
    if (i < 0 || i + direction < 0 || i + direction >= list.length) return
    ;[list[i], list[i + direction]] = [list[i + direction], list[i]]
    updateFrames(list)
  }
  const handleKey = useCommand((e: KeyboardEvent) => {
    if (e.defaultPrevented || e.isComposing || dialog || identifying || shortcuts || editingComment || elementDraft || promptOpen || typing(e)) return
    const key = e.key.toLowerCase(), mod = isPrimary(e)
    const run = (fn: () => void) => { e.preventDefault(); fn() }
    if (key === '?' && !mod) return run(() => { cancelGesture.current?.(); setSpace(false); setShortcuts(true) })
    if (mod && e.shiftKey && !e.altKey && key === 'p') return run(openPrompt)
    if (mod && e.shiftKey && !e.altKey && key === 's') return run(() => openScreenshot())
    if (mod && e.shiftKey && !e.altKey && key === 'e') return run(() => openScreenshot('selected', true))
    if (mod && e.shiftKey && !e.altKey && key === 'i') return run(() => chooseTool('element'))
    if (mod && !e.altKey && key === 's') return run(() => { void saveNow() })
    if (screenshot && key === 'enter' && !screenshotPicking && !(e.target instanceof HTMLButtonElement))
      return run(() => captureCommand.current?.())
    if (key === 'escape') return run(() => {
      if (cancelGesture.current?.()) { if (screenshotPicking) setScreenshotPicking(false); return }
      if (screenshotPicking) { setScreenshotPicking(false); return }
      if (screenshot) { closeScreenshot(); return }
      if (tool === 'element' && (elementDrawing || elementIds.length)) { setElementIds([]); setElementDrawing(false); setElementHover(undefined); return }
      if (prototype) setPrototype(null)
      else if (editingText) finishText(editingText.id, null)
      else if (draftSource) setDraftSource(undefined)
      else if (edge) setSelectedEdge(undefined)
      else if (note) setSelectedNote(undefined)
      else setSelected([])
    })
    if (!mod && !e.ctrlKey && !e.metaKey && !e.altKey && !e.repeat && project.singleKeys) {
      if (key === 'e') return run(() => chooseTool('element'))
      if (key === 'v') return run(() => chooseTool('select'))
      if (key === 'c' && tool === 'element' && activeElement) return run(chooseComment)
    }
    if (prototype) return
    if (key === ' ' && !(e.target instanceof HTMLButtonElement) && !mod && !e.altKey) return run(() => setSpace(true))
    if (mod && !e.altKey) {
      if (key === 'a') return run(() => selectFrames(visible.map(f => f.id)))
      if (key === 'z') return run(e.shiftKey ? redo : undo)
      if (key === 'y') return run(redo)
      if (key === 'd') return run(duplicate)
      if (key === 'c' && (picked.length || note)) return run(copy)
      if (key === 'v') return run(paste)
      return
    }
    if (e.ctrlKey || e.metaKey || e.altKey) return
    if (key === 'delete' || key === 'backspace') return run(remove)
    if (key.startsWith('arrow') && picked.length && !edge && !note && tool !== 'element') {
      const n = e.shiftKey ? 10 : 1
      return run(() => nudge(key === 'arrowleft' ? -n : key === 'arrowright' ? n : 0,
        key === 'arrowup' ? -n : key === 'arrowdown' ? n : 0))
    }
    if (key === '=' || key === '+') return run(() => zoom(1.2))
    if (key === '-') return run(() => zoom(1 / 1.2))
    if (e.repeat || !project.singleKeys) return
    if (key === 'g') return run(e.shiftKey ? () => patch({ snap: !project.snap }) : toggleGrid)
    if (key === 'v') return run(() => chooseTool('select'))
    if (key === 'h') return run(() => chooseTool('hand'))
    if (key === 'p') return run(() => chooseTool('flow'))
    if (key === 't') return run(() => chooseTool('text'))
    if (key === 'c') return run(chooseComment)
    if (key === 'r') return run(() => chooseTool('region'))
    if (key === '0') return run(fitAll)
    if (e.shiftKey && (e.code === 'Digit1' || key === '!')) return run(fitSelected)
    if (key === '1') return run(() => zoom(1, true))
    if (key === 'f' && note) return run(() => focusNote(note))
    if (key === 'f' && picked[0] && viewport.current) return run(() => {
      const [f] = picked, z = project.view.z, node = viewport.current!
      setView({ z, x: node.clientWidth / 2 - (f.x + f.w / 2) * z, y: node.clientHeight / 2 - (f.y + f.h / 2) * z })
    })
  })
  useEffect(() => {
    const up = (e: KeyboardEvent) => { if (e.code === 'Space' || e.key === ' ') setSpace(false) }
    const blur = () => setSpace(false)
    window.addEventListener('keydown', handleKey); window.addEventListener('keyup', up); window.addEventListener('blur', blur)
    return () => { window.removeEventListener('keydown', handleKey); window.removeEventListener('keyup', up); window.removeEventListener('blur', blur) }
  }, [handleKey])
  const runExport = async (action: () => Promise<void>) => {
    const operationId = id()
    activity.emit({ source: 'user', action: 'capture', status: 'processing', operationId, screenId: picked.length === 1 ? picked[0].id : undefined })
    try { await action(); activity.finish(operationId, 'completed'); setToast('Export downloaded.') }
    catch (error) { activity.finish(operationId, 'failed'); setToast(errorMessage(error)) }
  }
  const discover = (e: React.FormEvent) => {
    e.preventDefault()
    const name = appQuery.trim()
    if (!name) { setToast('Enter an application name.'); return }
    if (isSntch(name)) {
      if (project.app !== 'SNTCH' || !project.frames.some(f => f.image.startsWith('sntch:'))) {
        const p = sntch(); replace({ ...p, view: initialView(p) })
        setToast('Loaded the local SNTCH catalog. The previous workspace can be restored with Undo.')
      } else {
        const latest = sntch()
        const known = new Set(project.frames.map(f => f.id))
        const missing = latest.frames.filter(f => !known.has(f.id))
        if (missing.length) {
          const currentBounds = bounds(project.frames)
          const additions = arrange(missing, project.columns).map(f => ({
            ...f,
            x: (currentBounds?.x ?? 0) + f.x,
            y: (currentBounds?.y ?? 0) + (currentBounds?.h ?? 0) + 94 + f.y,
          }))
          replace({ ...project, frames: [...project.frames, ...additions] })
          setToast(`Added ${missing.length} current SNTCH screen renders. Existing screens and notes are preserved; Undo removes the additions.`)
        } else {
          setAppQuery('SNTCH')
          setToast(`${project.frames.length} current screens in the SNTCH workspace.`)
        }
      }
    } else setDialog({ app: name, unknown: true })
  }
  return <div className="app" onClickCapture={e => {
    const btn = (e.target as Element).closest('button')
    if (!btn || btn.closest('[data-live-panel],.hotspot-layer')) return
    activity.emit({ source: 'user', action: e.detail === 2 ? 'double-click' : 'activate', status: 'completed',
      screenId: btn.closest('[data-frame]')?.getAttribute('data-frame') ?? undefined }, false)
  }}>
    <header className="header">
      <div className="brand"><div className="brand-mark"><Layers3 size={21} strokeWidth={2.2} /></div><div><strong>Frame Atlas</strong><small>INTERFACE EXPLORER</small></div></div>
      <form className="app-search" onSubmit={discover}><Search size={16} /><input aria-label="Application name" value={appQuery} onChange={e => setAppQuery(e.target.value)} placeholder="Enter an application name" maxLength={100} />
        <button type="submit">Explore <ChevronRight size={14} /></button></form>
      <div className="header-actions">
        <span className="save-state" title="Local workspace status"><i className={saved ? 'saved' : ''} />{saved ? 'Saved locally' : 'Local workspace'}</span>
        <button className="primary prompt-launch" aria-label="Finalize to Prompt" title={`${primaryModifier}+Shift+P`} onClick={openPrompt}>
          <Sparkles size={16} /><span>Finalize to Prompt</span></button>
        <Menu name="Export" icon={<ArrowDownToLine size={15} />}>
          <button onClick={() => openScreenshot()}><Camera size={15} /> Screenshot Manager</button>
          <button disabled={!picked.length} onClick={() => void runExport(() => exportScreens(picked))}>{picked.length > 1 ? 'Selected screens (ZIP)' : 'Selected screen (PNG)'}</button>
          <button disabled={!visible.length} onClick={() => void runExport(() => exportOverview(visible, project.app))}>Canvas overview (PNG)</button>
          <button onClick={() => download(new Blob([JSON.stringify(project, null, 2)], { type: 'application/json' }), `${slug(project.app)}-workspace.json`)}>Export project JSON</button>
          <button onClick={() => fileInput.current?.click()}>Import project JSON</button>
        </Menu>
        <button className="primary" aria-label="Save project" onClick={() => void saveNow()}><Save size={15} /><span>Save project</span></button>
        <input ref={fileInput} type="file" hidden accept=".json,application/json" aria-label="Import project file" onChange={async e => {
          const file = e.currentTarget.files?.[0]; e.currentTarget.value = ''
          if (file) try {
            if (file.size > 150_000_000) throw Error('Project JSON exceeds 150 MB.')
            replace(restoreProject(JSON.parse(await file.text()))); setToast('Workspace imported.')
          } catch (error) { setToast(errorMessage(error)) }
        }} />
      </div>
    </header>
    <div className="toolbar">
      <div className="tool-cluster">
        {!left && <IconButton label="Show screen explorer" onClick={() => setLeft(true)}><PanelLeftOpen size={17} /></IconButton>}
        <IconButton label="Select (V)" pressed={tool === 'select' && !space} onClick={() => chooseTool('select')}><MousePointer2 size={17} /></IconButton>
        <IconButton label="Element Selector (E)" pressed={tool === 'element' && !space} onClick={() => chooseTool('element')}><Crosshair size={17} /></IconButton>
        <IconButton label="Hand tool (H)" pressed={tool === 'hand' || space} onClick={() => { setPrototype(null); chooseTool('hand') }}><Hand size={17} /></IconButton>
        <IconButton label="Page Flow Tool (P)" pressed={tool === 'flow' && !space} onClick={() => chooseTool('flow')}><Route size={16} /></IconButton>
        <IconButton label="Text Tool (T)" pressed={tool === 'text' && !space} onClick={() => chooseTool('text')}><Type size={16} /></IconButton>
        <IconButton label="Comment Tool (C)" pressed={tool === 'comment' && !space} onClick={chooseComment}><MessageSquare size={16} /></IconButton>
        <IconButton label="Region Annotation Tool (R)" pressed={tool === 'region' && !space} onClick={() => chooseTool('region')}><Scan size={16} /></IconButton>
        <i className="separator" />
        <IconButton label={`Undo (${primaryModifier}+Z)`} disabled={!history.past.length} onClick={undo}><Undo2 size={17} /></IconButton>
        <IconButton label={`Redo (${primaryModifier}+Shift+Z)`} disabled={!history.future.length} onClick={redo}><Redo2 size={17} /></IconButton>
        <i className="separator" />
        <button className={`quiet grid-switch${project.grid ? ' active' : ''}`} aria-pressed={project.grid} onClick={toggleGrid}><Grid2X2 size={15} /> Grid {project.grid ? 'ON' : 'OFF'}</button>
        <Menu name="Layout" icon={<Grip size={16} />}>
          <button disabled={!!prototype || !visible.length} onClick={arrangeAll}>Auto arrange screens</button>
          <label>Columns <input type="number" min={1} max={20} value={project.columns} onChange={e => {
            if (e.target.value) patch({ columns: clamp(Math.trunc(Number(e.target.value)), 1, 20) })
          }} /></label>
          <label><input type="checkbox" checked={project.snap} onChange={e => patch({ snap: e.target.checked })} /> Snap to grid</label>
          <label><input type="checkbox" checked={project.guides} onChange={e => patch({ guides: e.target.checked })} /> Smart guides</label>
          <label>Grid spacing <input type="number" min={4} max={200} value={project.spacing} onChange={e => { if (e.target.value) patch({ spacing: clamp(Number(e.target.value), 4, 200) }) }} /></label>
          <hr />
          <button disabled={!!prototype || (!picked.length && !note)} onClick={fitSelected}>Fit selection</button>
          <button disabled={picked.length < 2} onClick={() => layoutSelection('group')}>Group selection</button>
          <button disabled={!picked.some(f => f.group)} onClick={() => layoutSelection('ungroup')}>Ungroup selection</button>
          {([['left', 'Align left'], ['top', 'Align top'], ['center', 'Align horizontal centers'], ['middle', 'Align vertical centers'],
            ['horizontal', 'Distribute horizontally'], ['vertical', 'Distribute vertically']] as const).map(([key, label], i) =>
            <button key={key} disabled={picked.length < (i < 4 ? 2 : 3)} onClick={() => layoutSelection(key)}>{label}</button>)}
          <button disabled={picked.length !== 1} onClick={() => reorder(-1)}>Move earlier in list</button>
          <button disabled={picked.length !== 1} onClick={() => reorder(1)}>Move later in list</button>
        </Menu>
        <Menu name="Page Flow" icon={<Route size={15} />}>
          <label className="flow-setting">Display<select aria-label="Page Flow display" value={project.flow.mode}
            onChange={e => flowSettings({ mode: e.target.value as FlowSettings['mode'] })}>
            <option value="hidden">Hide Flow</option><option value="all">Show All Flows</option>
            <option value="screen">Selected Screen Flow</option><option value="element">Selected Element Flow</option></select></label>
          <label className="flow-setting">Direction<select aria-label="Filter flow direction" value={project.flow.direction}
            onChange={e => flowSettings({ direction: e.target.value as FlowSettings['direction'] })}>
            <option value="both">Incoming and outgoing</option><option value="incoming">Incoming only</option>
            <option value="outgoing">Outgoing only</option></select></label>
          <label className="flow-setting">Status<select aria-label="Filter flow status" value={project.flow.status}
            onChange={e => flowSettings({ status: e.target.value as FlowSettings['status'] })}>
            <option value="any">Any status</option><option value="verified">Verified</option><option value="inferred">Inferred</option>
            <option value="manual">Manual</option></select></label>
          <label className="flow-setting">Category<select aria-label="Filter navigation category" value={project.flow.category}
            onChange={e => flowSettings({ category: e.target.value })}>
            <option value="">All categories</option>{categories.map(category => <option key={category}>{category}</option>)}</select></label>
          <label><input type="checkbox" checked={project.flow.labels} onChange={e => flowSettings({ labels: e.target.checked })} /> Show labels</label>
          <label><input type="checkbox" checked={project.flow.follow} onChange={e => flowSettings({ follow: e.target.checked })} /> Follow Flow in prototype</label>
          {project.frames.some(f => f.route && f.image.startsWith('sntch:')) && <button onClick={() => {
            const next = discoverSntch(project), count = graph(next.frames).filter(c => !edges.some(e => e.id === c.id)).length
            if (count) { commit(next); setToast(`${count} source-backed demo ${count === 1 ? 'connection' : 'connections'} added.`) }
            else setToast('The bundled demo flow is already up to date.')
          }}>Discover demo flows</button>}
        </Menu>
      </div>
      <div className="mode-switch" aria-label="Display mode">
        <button className={!prototype ? 'active' : ''} aria-pressed={!prototype} onClick={() => setPrototype(null)}><LayoutGrid size={15} /><span>Overview</span></button>
        <button className={prototype ? 'active' : ''} aria-pressed={!!prototype} onClick={() => !prototype && startPrototype(picked[0] ?? visible[0])}><Play size={14} /><span>Prototype</span></button>
      </div>
      <div className="tool-cluster end">
        <IconButton label="Fit selection" disabled={!!prototype || (!picked.length && !note)} onClick={fitSelected}><Focus size={17} /></IconButton>
        <IconButton label={`Duplicate selection (${primaryModifier}+D)`} disabled={!picked.length && !note} onClick={duplicate}><Copy size={16} /></IconButton>
        <IconButton label="Delete selection" disabled={!picked.length && !edge && !note} onClick={remove}><Trash2 size={16} /></IconButton>
        <IconButton label="Notes & Comments" pressed={notesOpen && right} onClick={() => {
          setNotesOpen(aiOpen || !(notesOpen && right)); setAiOpen(false); setRight(true)
        }}><MessageSquare size={17} /></IconButton>
        <IconButton label="Screenshot / Export" pressed={!!screenshot} onClick={() => screenshot ? closeScreenshot() : openScreenshot()}><Camera size={17} /></IconButton>
        <IconButton label="AI Inspector" pressed={aiOpen} onClick={() => {
          if (screenshot) closeScreenshot()
          setAiOpen(v => !v); setRight(true)
        }}><Bot size={17} /></IconButton>
        <IconButton label="Keyboard shortcuts (?)" onClick={() => setShortcuts(true)}><Keyboard size={17} /></IconButton>
        <i className="separator" />
        <button className="quiet add-tool" aria-label="Add screen" onClick={add}><Plus size={17} /><span>Add screen</span></button>
        {!right && <IconButton label="Show inspector" onClick={() => setRight(true)}><PanelRightOpen size={17} /></IconButton>}
      </div>
    </div>
    <main ref={main} className={`workspace${left ? ' left-open' : ''}${right || screenshot ? ' right-open' : ''}${screenshot ? ' capture-open' : ''}`}>
      {left && <Explorer app={project.app} frames={project.frames} selected={selected} onFocus={focus} onHide={hide} onAdd={add} onClose={closeExplorer} />}
      {prototype ? <Suspense fallback={<section className="prototype"><p>Loading prototype…</p></section>}>
        <Prototype key={prototype.key} frame={project.frames.find(f => f.id === prototype.id)} frames={project.frames} onActive={activePrototype}
          onExit={() => { setPrototype(null); setElementIds([]) }} onUpdate={updateFrame} follow={project.flow.follow} onFollow={follow => flowSettings({ follow })}
          inspecting={tool === 'element'} highlightedElement={elementIds.at(-1)} elements={allElements}
          onDomTree={onDomTree} onDomPick={pickElement} onDomClear={onDomClear} domCapture={domCapture} />
      </Suspense> :
        <Canvas project={project} selected={selected} viewport={viewport} hand={tool === 'hand'} space={space} select={selectFrames} setView={setView}
          updateFrames={updateFrames} zoom={zoom} fitAll={fitAll} reset={() => zoom(1, true)} add={add} cancel={cancelGesture}
          duplicateDrag={duplicateDrag} flowTool={tool === 'flow'} edges={displayedEdges} selectedEdge={displayedEdges.some(e => e.id === edge?.id) ? edge : undefined}
          source={draftSource} identify={setIdentifying} connect={connect} selectEdge={inspectEdge} focusEdgeTarget={focusEdgeTarget} allEdges={edges}
          noteTool={noteTool} selectedNote={selectedNote} textEdit={editingText} onNote={beginNote} selectNote={selectNote}
          editNote={editNote} onText={finishText} moveNote={updateNote} onArea={setLastArea}
          capturePicking={screenshotPicking} captureHighlight={captureHighlight} onCaptureArea={setCaptureArea}
          elementTool={tool === 'element'} elementDrawing={elementDrawing} defineElement={setElementDraft} moveElement={item => {
            patch({ elements: project.elements.map(e => e.id === item.id ? item : e),
              annotations: project.annotations.map(n => n.anchor.scope === 'element' && n.anchor.elementId === item.id ?
                { ...n, anchor: { ...n.anchor, ...anchorFor(item) } } : n) })
            setElementIds([item.id]); setSelected([item.screenId])
          }}
          selectedElements={elementIds} hoveredElement={elementHover} pickElement={pickElement} hoverElement={setElementHover} />}
      {screenshot ? <Suspense fallback={<aside className="inspector"><p>Opening Screenshot Manager…</p></aside>}>
        <ScreenshotManager project={project} selected={selected} area={screenshotArea} picking={screenshotPicking}
          initial={screenshot.mode} direct={screenshot.direct} commandRef={captureCommand} onClose={closeScreenshot}
          onPick={() => { cancelGesture.current?.(); setPrototype(null); setTool('select'); setScreenshotPicking(v => !v) }}
          onHighlight={setCaptureHighlight} onFocus={area => { const v = focusView([area], 1); if (v) setView(v) }}
          onSettings={capture => { if (capture.tolerance !== project.capture.tolerance || capture.rows !== project.capture.rows ||
            capture.columns !== project.capture.columns) patch({ capture }) }} />
      </Suspense> : right && (aiOpen ? <AIInspector atlas={atlas} onClose={() => setAiOpen(false)}
        onFocus={(screen, element) => { setAiOpen(false); if (element) focusAtlasElement(element); else if (screen) focus(screen, false) }} />
      : !notesOpen && elementInspector && tool === 'element' && !edge ? <ElementInspector project={project}
        frame={picked[0]} elements={allElements} selected={elementIds} live={!!prototype && !!picked[0]?.route}
        drawing={elementDrawing} onDraw={() => setElementDrawing(v => !v)} onSelect={pickElement} onHover={setElementHover}
        onComment={commentElement} canLive={!!picked[0]?.route && picked[0].image.startsWith('sntch:')}
        onLive={() => startPrototype(picked[0])} onClose={() => setElementInspector(false)} />
        : notesOpen ? <NotesPanel project={project} selected={selectedNote} onFocus={focusNote} onSave={n => updateNote(n)}
        onDelete={() => { if (note) deleteNote(note) }} onDuplicate={() => { if (note) duplicateNote(note) }}
        toggleVisibility={() => setProject(p => ({ ...p, showAnnotations: !p.showAnnotations }))} onClose={() => setNotesOpen(false)} /> :
        edge ? <FlowInspector key={JSON.stringify(edge)} edge={edge} frames={project.frames} onUpdate={updateEdge}
        onDelete={remove} onFocus={focusEdgeTarget} onClose={() => setRight(false)} /> :
        <Inspector frames={project.frames} selected={picked} zoom={project.view.z} onSelectConnection={inspectEdge}
          onChange={updateFrame} onFit={fitSelected} onClose={() => setRight(false)} />)}
      <LiveInteraction root={main} mode={prototype ? 'Prototype' : tool} describe={describeActivity} pending={atlas.proposals.filter(p => p.status === 'pending').length}
        onFocus={t => t.elementId && elementsById.has(t.elementId) ? focusAtlasElement(t.elementId) : t.screenId && focus(t.screenId, false, true)} />
    </main>
    <footer className="statusbar"><span><i className="dot verified" /> {project.app} <em> / </em> {note ? `Note #${note.number} selected` : edge ? 'Connection selected' : picked.length ? `${picked.length} selected` : `${visible.length} visible`}</span>
      <span className="shortcuts"><kbd>Space</kbd> Pan <b>·</b> <kbd>Shift</kbd> Multi-select <b>·</b> Scroll to zoom</span>
      <span>{project.grid ? (project.snap ? 'Grid snapping on' : 'Free positioning') : 'Grid hidden'}</span></footer>
    {dialog && <SourceDialog {...dialog} replacing={dialog.app !== project.app && project.frames.length > 0}
      onAdd={addFrames} onClose={() => setDialog(null)} onBlank={() => { replace(blank(dialog.app)); setDialog(null) }} />}
    {identifying && <NameElement onClose={() => setIdentifying(undefined)} onName={element => {
      setDraftSource({ ...identifying, element, elementId: id() }); setIdentifying(undefined)
    }} />}
    {shortcuts && <ShortcutHelp singleKeys={project.singleKeys} onChange={singleKeys => setProject(p => ({ ...p, singleKeys }))}
      onClose={() => setShortcuts(false)} />}
    {editingComment && <NoteDialog note={editingComment} project={project} onSave={saveComment} onClose={() => setEditingComment(undefined)} />}
    {elementDraft && <ManualElementDialog draft={elementDraft} onSave={saveElement} onClose={() => setElementDraft(undefined)} />}
    {promptOpen && <Suspense fallback={<div className="toast" role="status">Opening prompt editor…</div>}>
      <PromptEditor project={project} selected={selected} noteId={selectedNote} area={lastArea} elementId={elementIds.at(-1)} onClose={() => setPromptOpen(false)}
        onSave={saveVersion} onDelete={id => patch({ promptVersions: project.promptVersions.filter(v => v.id !== id) })} />
    </Suspense>}
    {toast && <div className="toast" role="status">
      <span>{toast}</span><IconButton label="Dismiss message" onClick={() => setToast('')}><X size={15} /></IconButton>
    </div>}
  </div>
}
