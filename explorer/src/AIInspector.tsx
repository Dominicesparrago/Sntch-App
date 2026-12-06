import { useState } from 'react'
import { Bot, Clipboard, Link, RefreshCw, X } from 'lucide-react'
import { IconButton } from './Panels'
import type { useAtlas } from './useAtlas'

export function AIInspector({ atlas, onClose, onFocus }: {
  atlas: ReturnType<typeof useAtlas>; onClose: () => void; onFocus: (screen?: string, element?: string) => void
}) {
  const [token, setToken] = useState('')
  const [port, setPort] = useState('7345')
  const [copied, setCopied] = useState(false)
  const [scope, setScope] = useState('view')
  const [chatId, setChatId] = useState('')
  const state = atlas.proposals.some(p => p.status === 'pending') && atlas.status === 'Connected' ? 'Awaiting Approval' :
    atlas.request && atlas.status === 'Connected' ? 'Analyzing · awaiting client' : atlas.status
  const run = (s: string, goal?: 'propose') => { setScope(s); atlas.startInspection(s, goal) }
  const agentText = `Use the frame-atlas MCP tools through Code Mode. Target browser session ${atlas.sessionId}. Read atlas_get_inspection_request, then combine page/element context and relevant PNGs pinned to that request's revision. Publish findings with expectedRevision set to the evidence revision. Distinguish measured facts from assumptions. Inspect and report only unless the request explicitly asks for a proposal; do not apply edits.`
  return <aside className="inspector ai-inspector" aria-label="AI Inspector">
    <div className="panel-title"><span><Bot size={16} /> AI Inspector</span><IconButton label="Close AI Inspector" onClick={onClose}><X size={16} /></IconButton></div>
    <div className="inspector-body">
      <section>
        <h3>LOCAL MCP</h3><p><strong data-testid="atlas-status">{state}</strong></p>
        <p className="muted" data-testid="atlas-session">Session: {atlas.sessionId}</p>
        <p className="muted" aria-live="polite">{atlas.detail}</p>
        {atlas.status !== 'Connected' && <form onSubmit={e => { e.preventDefault(); atlas.connect(token.trim(), Number(port)); setToken('') }}>
          <label className="edit-field">Browser pairing code<input aria-label="Browser pairing code" type="password" autoComplete="off"
            value={token} onChange={e => setToken(e.target.value)} required /></label>
          <label className="edit-field">Loopback port<input aria-label="Loopback port" type="number" min={1024} max={65535}
            value={port} onChange={e => setPort(e.target.value)} /></label>
          <button type="submit" className="primary"><Link size={14} /> Connect MCP</button>
        </form>}
        {(atlas.status === 'Connected' || atlas.status === 'Connecting' || atlas.status === 'Error') &&
          <button className="quiet" onClick={atlas.disconnect}>Disconnect browser</button>}
        <label className="edit-field">Permission<select aria-label="MCP permission" value={atlas.mode}
          onChange={e => atlas.setMode(e.target.value as typeof atlas.mode)}>
          <option value="read-only">Read Only</option><option value="suggest">Suggest Changes</option><option value="approved">Approved Editing</option>
        </select></label>
        <p className="muted">The browser shares workspace context only after pairing. Approved Editing still requires per-proposal approval.</p>
        {atlas.chat ? <>
          <p className="muted">Linked OpenCode chat: <code>{atlas.chat}</code></p>
          <button className="quiet" onClick={() => atlas.linkChat('')}>Unlink OpenCode chat</button>
        </> : <form onSubmit={e => { e.preventDefault(); atlas.linkChat(chatId) }}>
          <label className="edit-field">OpenCode session ID<input value={chatId} onChange={e => setChatId(e.target.value)}
            placeholder="ses…" required maxLength={128} autoComplete="off" /></label>
          <button type="submit" className="quiet"><Link size={14} /> Link OpenCode chat</button>
        </form>}
        <p className="muted">Link a chat opened at the repository root to send inspections automatically. The click does not approve edits.</p>
      </section>
      <section>
        <h3>INSPECT</h3>
        <div className="ai-controls">
          {([['view', 'Inspect current view'], ['screen', 'Analyze selected screen'], ['element', 'Analyze selected element'],
            ['flows', 'Check page flows'], ['comments', 'Review unresolved comments']] as const).map(([s, label]) =>
            <button key={s} className="quiet" disabled={atlas.delivery === 'sending'} onClick={() => run(s)}>{label}</button>)}
          <button className="quiet" disabled={atlas.delivery === 'sending'} onClick={() => run(scope, 'propose')}>Generate fix proposal</button>
          <button className="quiet" disabled={atlas.delivery === 'sending'} onClick={() => run(scope)}><RefreshCw size={13} /> Reinspect after changes</button>
          <button className="quiet" onClick={() => { void navigator.clipboard?.writeText(agentText).then(() => setCopied(true)).catch(() => setCopied(false)) }}>
            <Clipboard size={13} /> {copied ? 'Copied OpenCode instructions' : 'Copy OpenCode instructions'}</button>
        </div>
        {atlas.request && <p className="muted">Pending {atlas.request.goal} request: {atlas.request.scope}. {atlas.delivery === 'manual' ?
          'Copy the instructions into OpenCode for manual handoff.' : 'You don’t need to type a message.'}</p>}
      </section>
      {atlas.report && <section>
        <h3>{atlas.report.source === 'deterministic' ? 'DETERMINISTIC FINDINGS' : 'CLIENT-PROVIDED FINDINGS'}</h3>
        {atlas.report.evidenceRevision !== undefined && atlas.report.evidenceRevision !== atlas.revision &&
          <p role="status">Earlier view · Evidence revision {atlas.report.evidenceRevision}; current revision {atlas.revision}. Reinspect before using these findings to make changes.</p>}
        {!!atlas.report.unresolved?.length && <p>{atlas.report.unresolved.length} unresolved comments or regions in scope.</p>}
        {!atlas.report.findings.length && <p>No findings from these checks. This does not verify runtime behavior.</p>}
        {atlas.report.findings.map((f, i) => <details className="ai-finding" key={`${i}:${f.title}`}>
          <summary>{f.title}</summary>
          <p>{f.status} · {f.severity} · {Math.round(f.confidence * 100)}% confidence</p><p>{f.description}</p>
          <ul>{f.evidence.map((e, i) => <li key={i}>{e}</li>)}</ul><p>{f.suggestedFix}</p>
          {(f.screenId || f.elementId) && <button className="quiet" onClick={() => onFocus(f.screenId, f.elementId)}>Focus finding</button>}
        </details>)}
        {atlas.report.limitations?.map(l => <p className="muted" key={l}>{l}</p>)}
      </section>}
      {!!atlas.proposals.length && <section>
        <h3>CHANGE PROPOSALS</h3>
        {[...atlas.proposals].reverse().map(p => {
          const stale = p.expectedRevision !== atlas.revision
          return <details className="ai-proposal" open={p.status === 'pending'} key={p.id} data-proposal={p.id}>
            <summary>{p.title}</summary><p>{p.status}{stale && p.status !== 'applied' ? ' · stale revision' : ''}</p>
            <p>Preview · revision {p.expectedRevision} · validated allowlisted operations</p>
            {p.changes.map((c, i) => <div key={i}><strong>{c.kind}: {c.id}</strong>
              <details><summary>Before / after</summary><pre>{JSON.stringify({ before: c.before, after: c.after }, null, 2)}</pre></details></div>)}
            {(p.status === 'pending' || p.status === 'approved') && <div className="ai-controls">
              {p.status === 'pending' && <button className="quiet" disabled={stale || atlas.mode !== 'approved'} onClick={() => atlas.decision(p.id, 'approved')}>Approve proposal</button>}
              {p.status === 'approved' && <button className="primary" disabled={stale || atlas.mode !== 'approved'} onClick={() => atlas.decision(p.id, 'apply')}>Apply approved changes</button>}
              <button className="quiet" onClick={() => atlas.decision(p.id, 'rejected')}>Reject proposal</button></div>}
          </details>
        })}
      </section>}
    </div>
  </aside>
}
