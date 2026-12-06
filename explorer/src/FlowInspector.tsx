import { useState } from 'react'
import { Focus, PanelRightClose, Route, Trash2 } from 'lucide-react'
import { flowActions, safeUrl, targeted, type Connection, type Edge, type Frame } from './model'
import { IconButton } from './Panels'

export function FlowInspector({ edge, frames, onUpdate, onDelete, onFocus, onClose }: {
  edge: Edge; frames: Frame[]; onUpdate: (c: Connection) => void; onDelete: () => void; onFocus: (id: string) => void; onClose: () => void;
}) {
  const [draft, setDraft] = useState(edge)
  const [error, setError] = useState('')
  const from = frames.find(f => f.id === edge.from)
  const update = (change: Partial<Edge>) => setDraft(old => ({ ...old, ...change }))
  const native = edge.status === 'verified'
  const save = () => {
    const changesRoute = draft.to !== edge.to || draft.action !== edge.action || draft.trigger !== edge.trigger ||
      draft.sourceElement?.trim() !== edge.sourceElement
    const { from: _, ...next } = draft
    if (targeted(next.action) && !next.to && !(native && !changesRoute && next.status === 'verified' && next.action === 'open-modal')) {
      setError('Choose a destination screen.'); return
    }
    if (next.action === 'open-url') {
      const url = safeUrl(next.url ?? '')
      if (!url) { setError('Enter a complete HTTP or HTTPS URL.'); return }
      next.url = url; next.trigger = 'click'
    } else next.url = undefined
    if (!targeted(next.action)) next.to = undefined
    next.label = next.label.trim() || flowActions[next.action]
    next.category = next.category.trim() || 'Navigation'
    next.sourceElement = next.sourceElement?.trim() || undefined
    next.sourceElementId = next.sourceElement ? edge.sourceElementId ?? `element:${edge.id}` : undefined
    if (!next.sourceElement) { next.hotspot = undefined; next.imageAspect = undefined }
    if (changesRoute && native) { next.status = 'manual'; next.evidence = undefined }
    setError(''); onUpdate(next)
  }
  const dest = frames.find(f => f.id === edge.to)
  return <aside className="inspector">
    <div className="panel-title"><span>Connection inspector</span>
      <IconButton label="Collapse inspector" onClick={onClose}><PanelRightClose size={16} /></IconButton></div>
    <div className="inspector-body">
      <div className="inspector-hero"><div className="inspector-symbol"><Route size={20} /></div>
        <div><strong>{edge.label}</strong><span className="flow-capitalize">{edge.status}{edge.approved && ' · approved'}</span></div></div>
      <section><h3>ENDPOINTS</h3><p>Source: <strong>{from?.name}</strong></p>
        <p>Destination: <strong>{dest?.name ?? (edge.action === 'go-back' ? 'History' : 'No screen target')}</strong></p>
        {dest && <button className="quiet" onClick={() => onFocus(dest.id)}><Focus size={14} /> Focus destination</button>}
        {edge.evidence && <p className="muted">{edge.evidence}</p>}
      </section>
      <form onSubmit={e => { e.preventDefault(); save() }}>
        <section><h3>NAVIGATION ACTION</h3>
          <label className="edit-field">Source element<input maxLength={100} value={draft.sourceElement ?? ''} placeholder="Entire screen"
            onChange={e => update({ sourceElement: e.target.value || undefined })} /></label>
          <label className="edit-field">Action<select aria-label="Action" value={draft.action} onChange={e => {
            const action = e.target.value as Connection['action']
            update({ action, to: targeted(action) ? draft.to : undefined, trigger: action === 'open-url' ? 'click' : draft.trigger })
          }}>{Object.entries(flowActions).map(([key, name]) => <option key={key} value={key}>{name}</option>)}</select></label>
          {targeted(draft.action) && <label className="edit-field">Destination screen<select aria-label="Destination screen" value={draft.to ?? ''} onChange={e => update({ to: e.target.value || undefined })}>
            <option value="">Choose a destination</option>{frames.map(f => <option value={f.id} key={f.id}>{f.name}</option>)}</select></label>}
          {draft.action === 'open-url' && <label className="edit-field">External URL<input maxLength={1800} value={draft.url ?? ''} onChange={e => update({ url: e.target.value })} /></label>}
          <label className="edit-field">Trigger<select aria-label="Trigger" disabled={draft.action === 'open-url'} value={draft.trigger}
            onChange={e => update({ trigger: e.target.value as Connection['trigger'] })}>
            <option value="click">Click</option><option value="double-click">Double-click</option><option value="hover">Hover</option></select></label>
          <label className="edit-field">Connection status<select aria-label="Connection status" value={draft.status}
            onChange={e => update({ status: e.target.value as Edge['status'], approved: undefined })}>
            {native && <option value="verified">Verified</option>}<option value="inferred">Inferred</option><option value="manual">Manual</option></select></label>
          {draft.status === 'inferred' && <label className="flow-check"><input type="checkbox" checked={!!draft.approved}
            onChange={e => update({ approved: e.target.checked })} /> Approve this suggestion</label>}
        </section>
        <section><h3>APPEARANCE</h3>
          <label className="edit-field">Label<input maxLength={150} value={draft.label} onChange={e => update({ label: e.target.value })} /></label>
          <label className="edit-field">Navigation category<input maxLength={100} value={draft.category} onChange={e => update({ category: e.target.value })} /></label>
          <label className="edit-field">Line style<select aria-label="Line style" value={draft.style} onChange={e => update({ style: e.target.value as Edge['style'] })}>
            <option value="curved">Curved</option><option value="orthogonal">Orthogonal</option></select></label>
          {error && <p className="notice error" role="alert">{error}</p>}
          <div className="flow-actions"><button className="primary" type="submit">Apply changes</button>
            <IconButton label="Delete connection" onClick={onDelete}><Trash2 size={15} /></IconButton></div>
        </section>
      </form>
    </div>
  </aside>
}
