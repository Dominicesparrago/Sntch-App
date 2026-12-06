import { memo, useEffect, useRef, useState, type CSSProperties } from 'react'
import { Check, Copy, Eye, EyeOff, Focus, MessageSquare, Search, Trash2, X } from 'lucide-react'
import { categories, isGlobal, noteRect, priorities, screenOf, type Annotation, type Anchor } from './annotations'
import { clamp, id, type Project, type Rect } from './model'
import { IconButton } from './Panels'
import { isPrimary, primaryModifier } from './Shortcuts'

export function Editor({ initial, project, onSave, onCancel }: {
  initial: Annotation; project: Project; onSave: (n: Annotation) => void; onCancel?: () => void
}) {
  const [n, setNote] = useState(initial)
  const [reply, setReply] = useState('')
  const patch = (change: Partial<Annotation>) => setNote(old => ({ ...old, ...change }))
  const style = (extra: Partial<Annotation['style']>) => patch({ style: { ...n.style, ...extra } })
  const field = n.kind === 'text' ? 'Text content' : n.kind === 'region' ? 'Region instructions' : 'Comment'
  const screen = project.frames.find(f => f.id === n.anchor.screenId)
  const mode = n.anchor.scope === 'global' ? 'global' : screen ? `screen:${screen.id}` : 'canvas'
  const save = () => {
    if (!n.content.trim()) return
    const element = n.anchor.element?.trim() || undefined
    const anchor = { ...n.anchor, element, elementId: element && element === initial.anchor.element ? n.anchor.elementId : undefined }
    if (anchor.screenId && n.kind !== 'region') anchor.scope = element ? 'element' : 'screen'
    onSave({ ...n, anchor, updatedAt: new Date().toISOString(), replies: reply.trim() ? [...n.replies,
      { id: id(), content: reply.trim(), createdAt: new Date().toISOString() }] : n.replies })
    setReply('')
  }
  function location(value: string) {
    const world = noteRect(n, key => project.frames.find(f => f.id === key), new Map(project.annotations.map(n => [n.id, n])))
    if (value.startsWith('screen:')) {
      const screenId = value.slice(7)
      patch({ anchor: { scope: 'screen', screenId, position: { x: .5, y: .5 } } })
    } else patch({ anchor: { scope: value === 'global' ? 'global' : 'area', position: { x: world.x, y: world.y } } })
  }
  return <form className="note-edit" onSubmit={e => { e.preventDefault(); save() }} onKeyDown={e => {
    if (e.key === 'Enter' && isPrimary(e.nativeEvent)) { e.preventDefault(); e.stopPropagation(); save() }
  }}>
    {n.kind !== 'region' && n.anchor.scope !== 'text' && <label className="edit-field">Location<select aria-label="Note location" value={mode}
      onChange={e => location(e.target.value)}><option value="canvas">Free canvas area</option><option value="global">Global Workspace</option>
      {project.frames.map(f => <option value={`screen:${f.id}`} key={f.id}>{f.name}</option>)}</select></label>}
    {screen && <label className="edit-field">Element name (optional)<input aria-label="Element name (optional)" maxLength={160}
      value={n.anchor.element ?? ''} placeholder="e.g. Login button" onChange={e => patch({ anchor: { ...n.anchor, element: e.target.value } })} /></label>}
    <label className="edit-field">{field}<textarea aria-label={field} rows={5} required maxLength={20000} value={n.content}
      placeholder="Describe the requested change…" onChange={e => patch({ content: e.target.value })} /></label>
    <div className="field-grid">
      <label className="edit-field">Category<select aria-label="Note category" value={n.category} onChange={e => patch({ category: e.target.value as Annotation['category'] })}>
        {Object.entries(categories).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
      <label className="edit-field">Priority<select aria-label="Note priority" value={n.priority} onChange={e => patch({ priority: e.target.value as Annotation['priority'] })}>
        {priorities.map(p => <option key={p} value={p}>{p[0].toUpperCase() + p.slice(1)}</option>)}</select></label>
    </div>
    <label className="flow-check"><input type="checkbox" checked={n.include} onChange={e => patch({ include: e.target.checked })} /> Include in Generated Prompt</label>
    {n.kind !== 'text' && <label className="flow-check"><input type="checkbox" checked={n.resolved} onChange={e => patch({ resolved: e.target.checked })} /> Resolved</label>}
    {n.kind === 'text' && <details className="text-style"><summary>Text appearance</summary>
      <div className="field-grid">
        <label className="edit-field">Font size<input type="number" min={8} max={240} value={n.style.size}
          onChange={e => style({ size: clamp(Number(e.target.value), 8, 240) })} /></label>
        <label className="edit-field">Alignment<select aria-label="Text alignment" value={n.style.align} onChange={e => style({ align: e.target.value as Annotation['style']['align'] })}>
          <option value="left">Left</option><option value="center">Center</option><option value="right">Right</option></select></label>
        <label className="edit-field">Text color<input type="color" value={n.style.color} onChange={e => style({ color: e.target.value })} /></label>
        <label className="edit-field">Background<input type="color" value={n.style.background || '#222947'} onChange={e => style({ background: e.target.value })} /></label>
      </div>
      <div className="style-flags">
        <label className="flow-check"><input type="checkbox" checked={!n.style.background} onChange={e => style({ background: e.target.checked ? '' : '#222947' })} /> Transparent</label>
        {(['bold', 'italic', 'underline'] as const).map(attr => <label className="flow-check" key={attr}>
          <input type="checkbox" checked={n.style[attr]} onChange={e => style({ [attr]: e.target.checked })} /> {attr}</label>)}
      </div>
    </details>}
    {n.kind !== 'text' && (initial.content || n.replies.length > 0) && <div className="note-thread">
      {n.replies.map(r => <div key={r.id}><small>{new Date(r.createdAt).toLocaleString()}</small><p>{r.content}</p>
        <IconButton label={`Delete reply from ${new Date(r.createdAt).toLocaleString()}`} onClick={() => patch({ replies: n.replies.filter(other => other.id !== r.id) })}><X size={12} /></IconButton></div>)}
      <label className="edit-field">Reply<textarea rows={2} maxLength={20000} value={reply} onChange={e => setReply(e.target.value)}
        placeholder="Add to this thread…" /></label>
    </div>}
    <div className="dialog-footer">
      {onCancel && <button type="button" className="quiet" onClick={onCancel}>Cancel</button>}
      <button type="submit" className="primary" title={`${primaryModifier}+Enter`} disabled={!n.content.trim()}><Check size={14} />
        {n.kind === 'comment' ? 'Save comment' : n.kind === 'region' ? 'Save annotation' : 'Save text'}</button>
    </div>
  </form>
}

export function NoteDialog({ note, project, onSave, onClose }: { note: Annotation; project: Project; onSave: (n: Annotation) => void; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => { ref.current?.showModal(); ref.current?.querySelector('textarea')?.focus() }, [])
  const title = `${note.content ? 'Edit' : 'Add'} ${note.kind === 'region' ? 'region annotation' : 'comment'}`
  return <dialog ref={ref} className="source-dialog" aria-label={title} onCancel={e => { e.preventDefault(); onClose() }}>
    <div className="dialog-title"><div><span className="eyebrow">NOTES & COMMENTS</span><h2>{title}</h2></div>
      <IconButton label="Close note editor" onClick={onClose}><X size={17} /></IconButton></div>
    <Editor initial={note} project={project} onSave={onSave} onCancel={onClose} />
  </dialog>
}

export function NotesPanel({ project, selected, onFocus, onSave, onDelete, onDuplicate, onClose, toggleVisibility }: {
  project: Project; selected?: string; onFocus: (n: Annotation) => void; onSave: (n: Annotation) => void;
  onDelete: () => void; onDuplicate: () => void; onClose: () => void; toggleVisibility: () => void;
}) {
  const [query, setQuery] = useState('')
  const [screen, setScreen] = useState('')
  const [status, setStatus] = useState('')
  const [priority, setPriority] = useState('')
  const [type, setType] = useState('')
  const byId = new Map(project.annotations.map(n => [n.id, n]))
  const screens = new Map(project.frames.map(f => [f.id, f.name]))
  const active = selected ? byId.get(selected) : undefined
  const groups = new Map<string, { name: string; notes: Annotation[] }>()
  for (const n of project.annotations) {
    const sid = screenOf(n, byId)
    const global = isGlobal(n, byId), key = global ? 'global' : sid ? `screen:${sid}` : 'canvas'
    if ((screen && screen !== key) || (priority && priority !== n.priority) || (type && type !== n.kind && type !== n.category) ||
      (status === 'resolved' && (n.kind === 'text' || !n.resolved)) || (status === 'unresolved' && (n.kind === 'text' || n.resolved)) ||
      (status === 'included' && !n.include) || (status === 'excluded' && n.include) ||
      (query && !`${n.content} ${n.anchor.element ?? ''} ${n.replies.map(r => r.content).join(' ')}`.toLowerCase().includes(query.toLowerCase()))) continue
    if (!groups.has(key)) groups.set(key, { name: global ? 'Global Workspace' : sid ? screens.get(sid) ?? sid : 'Free Canvas Area', notes: [] })
    groups.get(key)!.notes.push(n)
  }
  return <aside className="inspector notes-panel">
    <div className="panel-title"><span><MessageSquare size={15} /> Notes &amp; Comments</span>
      <div><IconButton label={project.showAnnotations ? 'Hide canvas annotations' : 'Show canvas annotations'} onClick={toggleVisibility}>
        {project.showAnnotations ? <Eye size={15} /> : <EyeOff size={15} />}</IconButton>
        <IconButton label="Close notes panel" onClick={onClose}><X size={16} /></IconButton></div></div>
    <div className="inspector-body">
      <section className="notes-filters">
        <p>{project.annotations.filter(n => n.include).length} included · {project.annotations.filter(n => n.kind !== 'text' && !n.resolved).length} unresolved</p>
        <label className="search-box"><Search size={14} /><input aria-label="Search notes" placeholder="Search notes…" value={query} onChange={e => setQuery(e.target.value)} /></label>
        <div className="field-grid">
          <select aria-label="Filter notes by screen" value={screen} onChange={e => setScreen(e.target.value)}><option value="">All locations</option>
            <option value="global">Global</option><option value="canvas">Free canvas</option>
            {project.frames.map(f => <option value={`screen:${f.id}`} key={f.id}>{f.name}</option>)}</select>
          <select aria-label="Filter notes by status" value={status} onChange={e => setStatus(e.target.value)}>
            <option value="">All states</option>{['unresolved', 'resolved', 'included', 'excluded'].map(s => <option key={s}>{s}</option>)}</select>
          <select aria-label="Filter notes by priority" value={priority} onChange={e => setPriority(e.target.value)}>
            <option value="">All priorities</option>{priorities.map(s => <option key={s}>{s}</option>)}</select>
          <select aria-label="Filter notes by type" value={type} onChange={e => setType(e.target.value)}>
            <option value="">All types</option>{['text', 'comment', 'region'].map(s => <option key={s}>{s}</option>)}
            {Object.entries(categories).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select>
        </div>
      </section>
      <section className="note-list">
        {!groups.size && <p className="muted">No notes match. Press T for text or C for comments.</p>}
        {[...groups].map(([key, g]) => <div key={key}><h3>{g.name}</h3>{g.notes.map(n => <div className={`note-row${selected === n.id ? ' current' : ''}`} key={n.id}>
          <button title={n.content} onClick={() => onFocus(n)}><span className={`note-index ${n.priority}`}>{n.number}</span>
            <span>{n.anchor.element && <b>{n.anchor.element}: </b>}{n.content}</span></button>
          <input type="checkbox" checked={n.include} title="Include in Generated Prompt" aria-label={`Include note ${n.number} in prompt`}
            onChange={e => onSave({ ...n, include: e.target.checked })} /></div>)}</div>)}
      </section>
      {active && <section>
        <h3>NOTE #{active.number} <span>{active.kind.toUpperCase()}</span></h3>
        <div className="note-panel-actions"><IconButton label="Focus note" onClick={() => onFocus(active)}><Focus size={15} /></IconButton>
          <IconButton label="Duplicate note" onClick={onDuplicate}><Copy size={15} /></IconButton>
          <IconButton label="Delete note" onClick={onDelete}><Trash2 size={15} /></IconButton></div>
        <p className="muted"><time dateTime={active.createdAt}>{new Date(active.createdAt).toLocaleString()}</time></p>
        <Editor key={`${active.id}:${active.updatedAt}`} initial={active} project={project} onSave={onSave} />
      </section>}
    </div>
  </aside>
}

export const CanvasNote = memo(function CanvasNote({ note, rect, selected, editing, onSelect, onEdit, onText }: {
  note: Annotation; rect: Rect; selected: boolean; editing: boolean; onSelect: (id: string) => void;
  onEdit: (id: string) => void; onText: (id: string, value: string | null) => void;
}) {
  const text = useRef<HTMLTextAreaElement>(null)
  const done = useRef(false)
  useEffect(() => { if (editing) { done.current = false; text.current?.focus(); text.current?.select() } }, [editing])
  const finish = (value: string | null) => {
    if (!done.current) { done.current = true; onText(note.id, value) }
  }
  const classes = `canvas-note ${note.kind}${selected ? ' note-selected' : ''}${editing ? ' note-editing' : ''}${note.resolved ? ' note-resolved' : ''}`
  const position = { left: rect.x, top: rect.y, width: rect.w, height: rect.h }
  if (note.kind === 'text') {
    const s = note.style
    const textStyle: CSSProperties = { color: s.color, background: s.background || (editing ? undefined : 'transparent'), fontSize: s.size,
      fontWeight: s.bold ? 700 : 400, fontStyle: s.italic ? 'italic' : 'normal', textDecoration: s.underline ? 'underline' : 'none', textAlign: s.align }
    return <article className={classes} data-note={note.id} data-kind="text" style={position} aria-label={`Text note ${note.number}`}>
      {editing ? <textarea aria-label="Canvas text" ref={text} style={textStyle} defaultValue={note.content} maxLength={20000}
        onBlur={e => finish(e.target.value)} onKeyDown={e => {
          if (e.key === 'Escape' || e.key === 'Enter' && isPrimary(e.nativeEvent)) {
            e.preventDefault(); e.stopPropagation(); finish(e.key === 'Escape' ? null : e.currentTarget.value)
          }
        }} /> : <div className="canvas-text" data-note-drag="move" style={textStyle} onDoubleClick={() => onEdit(note.id)}>{note.content}</div>}
      {selected && !editing && <button className="note-resizer" data-note-drag="resize" aria-label={`Resize text note ${note.number}`} />}
    </article>
  }
  return <div className={classes} data-note={note.id} data-kind={note.kind} style={position} aria-label={`Annotation ${note.number}`}>
    <button className={`note-marker ${note.priority}`} data-note-drag={note.kind === 'region' ? 'move' : undefined}
      aria-label={`Select ${note.kind} ${note.number}`} onClick={() => onSelect(note.id)} onDoubleClick={() => onEdit(note.id)}
      title={`${note.resolved ? 'Resolved · ' : ''}${note.content}`}>{note.number}</button>
    {note.kind === 'region' && selected && <button className="note-resizer" data-note-drag="resize" aria-label={`Resize region ${note.number}`} />}
    {selected && <div className="marker-preview">{note.anchor.element && <strong>{note.anchor.element}</strong>}{note.content}</div>}
  </div>
}, (a, b) => a.note === b.note && a.selected === b.selected && a.editing === b.editing &&
  a.onSelect === b.onSelect && a.onEdit === b.onEdit && a.onText === b.onText &&
  a.rect.x === b.rect.x && a.rect.y === b.rect.y && a.rect.w === b.rect.w && a.rect.h === b.rect.h)

export type NoteTool = 'text' | 'comment' | 'region'
export type NotePlacement = { kind: NoteTool; anchor: Anchor }
