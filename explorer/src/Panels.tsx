import { ChevronDown, ChevronRight, Eye, EyeOff, Focus, Layers3, Lock, PanelLeftClose, PanelRightClose, Plus, Search, Smartphone, Unlock, X } from 'lucide-react'
import { memo, useState, type ReactNode } from 'react'
import { clamp, makeConnection, statusLabel, type Frame } from './model'

export function IconButton({ label, children, onClick, disabled, pressed }: {
  label: string; children: ReactNode; onClick: () => void; disabled?: boolean; pressed?: boolean;
}) {
  return <button type="button" className={`icon${pressed ? ' active' : ''}`} title={label} aria-label={label} aria-pressed={pressed}
    disabled={disabled} onClick={onClick}>{children}</button>
}

export const Explorer = memo(function Explorer({ app, frames, selected, onFocus, onHide, onAdd, onClose }: {
  app: string; frames: Frame[]; selected: string[]; onFocus: (id: string, multi: boolean) => void;
  onHide: (frame: Frame) => void; onAdd: () => void; onClose: () => void;
}) {
  const [query, setQuery] = useState('')
  const [category, setCategory] = useState('')
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set())
  const categories = [...new Set(frames.map(f => f.category))]
  const picked = new Set(selected)
  const q = query.trim().toLowerCase()
  const grouped = new Map<string, Frame[]>()
  for (const f of frames) {
    if ((category && categories.includes(category) && f.category !== category) || (q && !`${f.name} ${f.group ?? ''}`.toLowerCase().includes(q))) continue
    if (!grouped.has(f.category)) grouped.set(f.category, [])
    grouped.get(f.category)!.push(f)
  }
  return <aside className="sidebar">
    <div className="panel-title"><span><Layers3 size={16} /> Screen explorer</span><IconButton label="Collapse screen explorer" onClick={onClose}><PanelLeftClose size={16} /></IconButton></div>
    <div className="side-controls">
      <label className="search-box"><Search size={15} /><input aria-label="Search screens" placeholder="Find a screen…" value={query} onChange={e => setQuery(e.target.value)} /></label>
      <select aria-label="Filter screens by category" value={categories.includes(category) ? category : ''} onChange={e => setCategory(e.target.value)}>
        <option value="">All categories</option>{categories.map(c => <option key={c}>{c}</option>)}
      </select>
    </div>
    <div className="list-caption"><span>{app}</span><span>{frames.length} screens</span></div>
    <div className="screen-list">
      {!grouped.size && <p className="muted list-empty">{frames.length ? 'No matching screens.' : 'No screens imported yet.'}</p>}
      {[...grouped].map(([c, items]) => <div key={c} className="category">
        <button className="category-heading" aria-expanded={!collapsed.has(c) || !!q} onClick={() => setCollapsed(old => {
          const next = new Set(old); if (next.has(c)) next.delete(c); else next.add(c); return next
        })}>{!collapsed.has(c) || q ? <ChevronDown size={14} /> : <ChevronRight size={14} />}<strong>{c}</strong><small>{items.length}</small></button>
        {(!collapsed.has(c) || q) && items.map(f => <div className={`screen-row${picked.has(f.id) ? ' current' : ''}${f.hidden ? ' hidden-row' : ''}`} key={f.id}>
          <button className="screen-focus" onClick={e => onFocus(f.id, e.shiftKey)} title={`${f.name} · ${statusLabel[f.status]}`}>
            <Smartphone size={14} /><span>{f.name}</span><i className={`dot ${f.status}`} />
          </button>
          <IconButton label={`${f.hidden ? 'Show' : 'Hide'} ${f.name}`} onClick={() => onHide(f)}>{f.hidden ? <EyeOff size={14} /> : <Eye size={14} />}</IconButton>
        </div>)}
      </div>)}
    </div>
    <div className="side-footer"><button className="quiet" onClick={onAdd}><Plus size={15} /> Add screen</button></div>
  </aside>
})

function EditField({ label, value, onChange, number }: { label: string; value: string | number; onChange: (v: string) => void; number?: boolean }) {
  const [draft, setDraft] = useState(String(value))
  return <label className="edit-field"><span>{label}</span><input type={number ? 'number' : 'text'} step={number ? 'any' : undefined}
    value={draft} onChange={e => setDraft(e.target.value)} onBlur={() => {
      if (draft === String(value)) return
      if (draft.trim() && (!number || Number.isFinite(Number(draft)))) onChange(draft.trim()); else setDraft(String(value))
    }} onKeyDown={e => { if (e.key === 'Enter') e.currentTarget.blur() }} /></label>
}

export function Inspector({ frames, selected, zoom, onChange, onFit, onClose, onSelectConnection }: {
  frames: Frame[]; selected: Frame[]; zoom: number; onChange: (frame: Frame) => void; onFit: () => void; onClose: () => void;
  onSelectConnection: (id: string) => void;
}) {
  const f = selected[0]
  const update = (extra: Partial<Frame>) => onChange({ ...f, ...extra })
  const resize = (field: 'w' | 'h', value: string) => {
    const n = clamp(Number(value), 40, 16384), aspect = f.w / f.h
    if (!f.lockedRatio) return update({ [field]: n })
    const w = clamp(field === 'w' ? n : n * aspect, Math.max(40, 40 * aspect), Math.min(16384, 16384 * aspect))
    update({ w, h: w / aspect })
  }
  const edit = (label: string, value: string | number, fn: (v: string) => void) =>
    <EditField key={`${f.id}:${label}:${value}`} label={label} value={typeof value === 'number' ? Number(value.toFixed(2)) : value} onChange={fn} number={typeof value === 'number'} />
  return <aside className="inspector">
    <div className="panel-title"><span>Inspector</span><IconButton label="Collapse inspector" onClick={onClose}><PanelRightClose size={16} /></IconButton></div>
    {!f ? <div className="inspector-empty"><Smartphone size={25} /><strong>No screen selected</strong><p>Select a screen to edit its properties and navigation links.</p></div> :
      selected.length > 1 ? <div className="inspector-empty"><Layers3 size={25} /><strong>{selected.length} screens selected</strong>
        <p>Use Layout to group, align, or distribute your selection.</p><button className="quiet" onClick={onFit}><Focus size={15} /> Fit selection</button></div> :
      <div className="inspector-body">
        <div className="inspector-hero"><div className="inspector-symbol"><Smartphone size={21} /></div><div><strong>{f.name}</strong><span><i className={`dot ${f.status}`} />{statusLabel[f.status]}</span></div></div>
        <section><h3>IDENTITY</h3>{edit('Name', f.name, name => update({ name: name.slice(0, 120) }))}{edit('Category', f.category, category => update({ category: category.slice(0, 100) }))}
          {f.group && <p className="muted">Group: {f.group}</p>}
        </section>
        <section><h3>TRANSFORM <IconButton label={f.lockedRatio ? 'Unlock aspect ratio' : 'Lock aspect ratio'} pressed={f.lockedRatio}
          onClick={() => update({ lockedRatio: !f.lockedRatio })}>{f.lockedRatio ? <Lock size={14} /> : <Unlock size={14} />}</IconButton></h3>
          <div className="field-grid">{edit('X', f.x, x => update({ x: clamp(Number(x), -1e8, 1e8) }))}
            {edit('Y', f.y, y => update({ y: clamp(Number(y), -1e8, 1e8) }))}
            {edit('Width', f.w, w => resize('w', w))}{edit('Height', f.h, h => resize('h', h))}</div>
          <select aria-label="Frame size preset" value="" onChange={e => {
            if (!e.target.value) return
            const [w, h] = e.target.value.split('x').map(Number); update({ w, h })
          }}><option value="">Size presets</option><option value="390x844">Mobile · 390 × 844</option>
            <option value="768x1024">Tablet · 768 × 1024</option><option value="1440x900">Desktop · 1440 × 900</option></select>
          <p className="muted">Canvas scale · {Math.round(zoom * 100)}%</p>
        </section>
        <section><h3>REFERENCE</h3>
          {/^https?:\/\//i.test(f.source) ? <a href={f.source} target="_blank" rel="noreferrer">{f.source}</a> : <p>{f.source}</p>}
          {f.status === 'verified' && <p className="muted">Captured by the Android test suite, not on a device.</p>}
          {f.route && <p className="muted">Separate browser demo available.</p>}
        </section>
        <section><h3>NAVIGATION</h3>
          {f.route && <p className="muted">Verified links describe the bundled demo, not the Android app.</p>}
          {!f.connections.length && <p className="muted">No links defined.</p>}
          {f.connections.map(c => <div className="connection" key={c.id}><button className="connection-link" onClick={() => onSelectConnection(c.id)}>↳ {c.label}</button>
            <IconButton label={`Remove link to ${c.label}`} onClick={() => update({ connections: f.connections.filter(other => other.id !== c.id) })}><X size={13} /></IconButton></div>)}
          <select value="" aria-label="Add navigation link" onChange={e => {
            const target = frames.find(other => other.id === e.target.value)
            if (target) update({ connections: [...f.connections, makeConnection(target.name, target.id)] })
          }}><option value="">+ Add destination</option>{frames.filter(target => f.id !== target.id)
            .map(target => <option key={target.id} value={target.id}>{target.name}</option>)}</select>
          <button className="quiet" onClick={() => update({ connections: [...f.connections, makeConnection('Back', undefined, { action: 'go-back' })] })}>+ Add standalone action</button>
        </section>
      </div>}
  </aside>
}
