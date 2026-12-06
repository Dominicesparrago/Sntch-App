import { useEffect, useMemo, useRef, useState } from 'react'
import { ChevronDown, ChevronRight, Crosshair, MessageSquare, Play, Scan, X } from 'lucide-react'
import { elementRect, elementTypes, type AtlasElement, type ManualElement } from './elements'
import type { Frame, Project } from './model'
import { IconButton } from './Panels'

export type ManualDraft = Pick<ManualElement, 'screenId' | 'bounds' | 'imageAspect' | 'parentId'>
export function ManualElementDialog({ draft, onSave, onClose }: {
  draft: ManualDraft; onSave: (name: string, type: ManualElement['type']) => void; onClose: () => void
}) {
  const ref = useRef<HTMLDialogElement>(null)
  const [name, setName] = useState('')
  const [type, setType] = useState<ManualElement['type']>('Button')
  useEffect(() => { ref.current?.showModal() }, [])
  return <dialog ref={ref} className="source-dialog" aria-label="Identify manual element" onCancel={e => { e.preventDefault(); onClose() }}>
    <div className="dialog-title"><div><span className="eyebrow">SCREENSHOT · MANUAL REGION</span><h2>Identify element</h2></div>
      <IconButton label="Cancel manual element" onClick={onClose}><X size={17} /></IconButton></div>
    <p className="muted">This artboard is an image. Frame Atlas only records the region and label you supply; no DOM or source file is inferred.</p>
    {draft.parentId && <p className="muted">This region will be nested under its enclosing manual element.</p>}
    <form onSubmit={e => { e.preventDefault(); if (name.trim()) onSave(name.trim(), type) }}>
      <label className="edit-field">Element name<input aria-label="Manual element name" required autoFocus maxLength={160}
        value={name} onChange={e => setName(e.target.value)} placeholder="e.g. Login button" /></label>
      <label className="edit-field">Element type<select aria-label="Manual element type" value={type} onChange={e => setType(e.target.value as ManualElement['type'])}>
        {elementTypes.map(t => <option key={t}>{t}</option>)}</select></label>
      <div className="dialog-footer"><button type="submit" className="primary">Save manual element</button></div>
    </form>
  </dialog>
}

export function ElementInspector({ project, frame, elements, selected, live, drawing, onDraw, onSelect, onHover, onComment, onLive, canLive, onClose }: {
  project: Project; frame?: Frame; elements: AtlasElement[]; selected: string[]; live: boolean; drawing: boolean;
  onDraw: () => void; onSelect: (id: string, multiple?: boolean) => void; onHover: (id?: string) => void;
  onComment: (e: AtlasElement) => void; onLive: () => void; canLive: boolean; onClose: () => void;
}) {
  const [query, setQuery] = useState('')
  const [closed, setClosed] = useState<Set<string>>(new Set())
  const byId = useMemo(() => new Map(elements.map(e => [e.id, e])), [elements])
  const active = byId.get(selected.at(-1) ?? '')
  const wanted = elements.filter(e => e.screenId === frame?.id && (live ? e.sourceType === 'dom' : e.sourceType === 'manual-region'))
  const counts = useMemo(() => {
    const map = new Map<string, number>()
    for (const n of project.annotations) if (n.anchor.elementId && !n.resolved) map.set(n.anchor.elementId, (map.get(n.anchor.elementId) ?? 0) + 1)
    return map
  }, [project.annotations])
  const q = query.trim().toLowerCase()
  const included = new Set(wanted.map(e => e.id))
  const children = new Map<string, AtlasElement[]>()
  for (const e of wanted) {
    const key = e.parentId && included.has(e.parentId) ? e.parentId : ''
    if (!children.has(key)) children.set(key, [])
    children.get(key)!.push(e)
  }
  const toggle = (id: string) => setClosed(old => {
    const next = new Set(old); if (next.has(id)) next.delete(id); else next.add(id); return next
  })
  const row = (e: AtlasElement, depth: number): React.ReactNode => <div key={e.id}>
    <div className={`element-row${selected.includes(e.id) ? ' current' : ''}`} style={{ paddingLeft: Math.min(depth, 10) * 11 }}>
      {children.has(e.id) && !q && <button aria-label={closed.has(e.id) ? `Expand ${e.name}` : `Collapse ${e.name}`} onClick={() => toggle(e.id)}>
        {closed.has(e.id) ? <ChevronRight size={12} /> : <ChevronDown size={12} />}</button>}
      <button className="element-name" onClick={ev => onSelect(e.id, ev.shiftKey)} onMouseEnter={() => onHover(e.id)} onMouseLeave={() => onHover(undefined)}>
        <span>{e.name}</span><small>{e.type}{counts.has(e.id) ? ` · ${counts.get(e.id)} unresolved` : ''}</small></button>
    </div>
    {!q && depth < 30 && !closed.has(e.id) && children.get(e.id)?.map(child => row(child, depth + 1))}
  </div>
  const hierarchy: AtlasElement[] = []
  for (let e = active; e && hierarchy.length < 30 && !hierarchy.includes(e); e = byId.get(e.parentId ?? '')) hierarchy.unshift(e)
  const rect = active && frame && active.screenId === frame.id ? elementRect(active, frame) : undefined
  const notes = active ? project.annotations.filter(n => n.anchor.elementId === active.id) : []
  const flows = active && frame?.id === active.screenId ? frame.connections.filter(c => c.sourceElementId === active.id ||
    (active.sourceType === 'dom' && c.to === project.frames.find(f => f.route === active.toRoute && active.toRoute)?.id && !!c.to) ||
    (active.sourceType === 'dom' && c.sourceElement === active.name && c.trigger === 'click')) : []
  return <aside className="inspector element-inspector">
    <div className="panel-title"><span><Crosshair size={16} /> Element Inspector</span>
      <IconButton label="Close Element Inspector" onClick={onClose}><X size={16} /></IconButton></div>
    <div className="inspector-body">
      <section>
        <h3>ELEMENT TREE</h3><p>{frame?.name ?? 'Select a screen first'}</p>
        <p className="muted">{live ? 'Measured live prototype DOM. Not the Android app.' : 'Screenshot artboard. Only explicit manual regions are listed.'}</p>
        {canLive && !live && <button className="quiet" onClick={onLive}><Play size={14} /> Inspect live prototype DOM</button>}
        {!live && frame && <button className={`quiet${drawing ? ' active' : ''}`} onClick={onDraw}><Scan size={14} />{drawing ? 'Cancel region drawing' : 'Draw manual element'}</button>}
        <input aria-label="Search elements" value={query} onChange={e => setQuery(e.target.value)} placeholder="Search name or type…" />
        <div className="element-tree">{q ? wanted.filter(e => `${e.name} ${e.type}`.toLowerCase().includes(q)).map(e => row(e, 0)) :
          children.get('')?.map(e => row(e, 0))}
          {!wanted.length && <p className="muted">{live ? 'Waiting for live DOM…' : 'Drag a region to define an element.'}</p>}</div>
      </section>
      {active && <section>
        <h3>IDENTITY {selected.length > 1 && <span>{selected.length} selected</span>}</h3>
        <strong>{active.name}</strong><p>{active.type} · {active.sourceType === 'dom' ? 'Live DOM' : 'Manual Region'}</p>
        <dl><dt>Element ID</dt><dd data-testid="element-id">{active.id}</dd><dt>Screen ID</dt><dd>{active.screenId}</dd>
          <dt>Parent component</dt><dd>{byId.get(active.parentId ?? '')?.name ?? 'Screen'}</dd></dl>
        <div className="element-breadcrumb">{hierarchy.map(e => <button key={e.id} onClick={() => onSelect(e.id)}>{e.name}</button>)}</div>
        <button className="quiet" onClick={() => onComment(active)}><MessageSquare size={14} /> Comment on element</button>
        {active.sourceType === 'dom' ? <>
          <h3>COMPUTED PROPERTIES</h3><dl>{Object.entries(active.properties).map(([name, value]) =>
            <div key={name}><dt>{name}</dt><dd>{typeof value === 'number' ? Number(value.toFixed(2)) : String(value)}</dd></div>)}</dl>
          <h3>PROTOTYPE / SOURCE</h3><p>{active.action ?? 'No event metadata'}{active.disabled !== undefined ? ` · ${active.disabled ? 'disabled' : 'enabled'}` : ''}</p>
          {active.toRoute && <p>Route: {active.toRoute}</p>}{active.url && <p>{active.url}</p>}
          <p>{active.sourceReference.filePath} · {active.sourceReference.componentName}</p>
        </> : rect ? <><h3>MEASURED REGION</h3><p>{Math.round(rect.w)} × {Math.round(rect.h)} canvas units · X {Math.round(rect.x)}, Y {Math.round(rect.y)}</p>
          <p className="muted">No computed styles or event data for an image.</p></> : null}
        <h3>LINKED CONTEXT</h3>
        {flows.map(c => <p key={c.id}>{c.label} → {project.frames.find(f => f.id === c.to)?.name ?? c.action} · {c.status}</p>)}
        {notes.map(n => <p key={n.id}>#{n.number} · {n.resolved ? 'Resolved' : 'Unresolved'} · {n.content}</p>)}
        {!flows.length && !notes.length && <p className="muted">No linked flows or comments.</p>}
      </section>}
    </div>
  </aside>
}
