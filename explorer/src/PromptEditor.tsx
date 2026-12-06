import { useEffect, useMemo, useRef, useState } from 'react'
import { ArrowDown, ArrowUp, Check, Clipboard, Download, FileArchive, Maximize2, RefreshCcw, Save, Sparkles, X } from 'lucide-react'
import { screenOf, type PromptVersion } from './annotations'
import { id, type Project, type Rect } from './model'
import { IconButton } from './Panels'
import { buildPrompt, promptSections, referencePath, type PromptOptions, type PromptScope } from './prompt'
import { download, errorMessage, slug, suggestPromptImprovements } from './references'
import { detectLayout, groupJob } from './captureLayout'
import { captureArchive, captureOptions, type CaptureEntry } from './captureRender'

const scopes: Record<PromptScope, string> = {
  workspace: 'Entire Workspace', current: 'Current Screen Only', selected: 'Selected Screens',
  area: 'Selected Area', unresolved: 'Unresolved Comments Only', priority: 'High-Priority Changes Only', element: 'Specific Element',
}
export function PromptEditor({ project, selected, noteId, area, elementId, onClose, onSave, onDelete }: {
  project: Project; selected: string[]; noteId?: string; area?: Rect; onClose: () => void;
  elementId?: string;
  onSave: (v: PromptVersion) => Promise<void>; onDelete: (id: string) => void;
}) {
  const ref = useRef<HTMLDialogElement>(null)
  const field = useRef<HTMLTextAreaElement>(null)
  const notes = useMemo(() => new Map(project.annotations.map(n => [n.id, n])), [project.annotations])
  const selectedNote = noteId ? notes.get(noteId) : undefined
  const contributor = selectedNote && screenOf(selectedNote, notes)
  const [opts, setOpts] = useState<PromptOptions>(() => ({
    scope: 'workspace', screen: contributor ?? selected[0] ?? project.frames[0]?.id,
    selected: selected.length ? selected : contributor ? [contributor] : [], area, areaId: selectedNote?.kind === 'region' ? noteId : undefined,
    elementId: elementId ?? selectedNote?.anchor.elementId, globals: true,
  }))
  const [excluded, setExcluded] = useState<Set<string>>(new Set())
  const result = useMemo(() => buildPrompt(project, opts, excluded), [project, opts, excluded])
  const [edited, setEdited] = useState<string>()
  const [version, setVersion] = useState<string>()
  const [title, setTitle] = useState(`${project.app} implementation prompt`.slice(0, 150))
  const [reviewed, setReviewed] = useState<Set<string>>(new Set())
  const [draftReviewed, setDraftReviewed] = useState(false)
  const [status, setStatus] = useState('')
  const [busy, setBusy] = useState(false)
  const [expanded, setExpanded] = useState(false)
  const [key, setKey] = useState('')
  const [markRefs, setMarkRefs] = useState(true)
  const [refMode, setRefMode] = useState<'screens' | 'rows' | 'both' | 'none'>('screens')
  const [refScale, setRefScale] = useState(2)
  const [renderingBundle, setRenderingBundle] = useState(false)
  const bundleJob = useRef<AbortController | null>(null)
  const [suggestions, setSuggestions] = useState('')
  const [epoch, setEpoch] = useState(0)
  const scopeEpoch = useRef(0)
  const text = edited ?? result.text
  const loaded = project.promptVersions.find(v => v.id === version)
  const unsettled = result.conflicts.filter(c => !reviewed.has(c.id))
  const pendingReview = loaded ? !!loaded.needsReview && !draftReviewed : unsettled.length > 0
  const sections = useMemo(() => promptSections(text), [text])
  const screenIds = loaded?.screenIds ?? result.contributors.map(f => f.id)
  const instructionCount = loaded?.instructionCount ?? result.items.length
  useEffect(() => { ref.current?.showModal(); return () => { bundleJob.current?.abort() } }, [])
  function reset() {
    setEdited(undefined); setVersion(undefined); setSuggestions(''); setStatus(''); setDraftReviewed(false)
    scopeEpoch.current++; setEpoch(scopeEpoch.current)
  }
  function configure(values: Partial<PromptOptions>) {
    setOpts(old => ({ ...old, ...values }))
    setReviewed(new Set()); reset()
  }
  function exclude(id: string) {
    setExcluded(old => new Set([...old, id])); reset()
  }
  async function save(final: boolean) {
    if (!text.trim() || (final && (pendingReview || !instructionCount))) return
    const entry: PromptVersion = {
      id: !final && loaded && !loaded.final ? loaded.id : id(), title: title.trim() || 'Implementation prompt',
      text, final, createdAt: new Date().toISOString(), instructionCount, screenIds, needsReview: pendingReview,
      references: loaded?.references ?? Object.fromEntries(screenIds.map(id => [id, referencePath(project, id)])),
    }
    setBusy(true)
    try {
      await onSave(entry)
      setStatus(final ? 'Finalized version saved locally. No code was changed.' : 'Draft saved locally.')
    } catch (error) { setStatus(errorMessage(error)) }
    finally { setBusy(false) }
  }
  function restore(savedId: string) {
    reset()
    const v = project.promptVersions.find(v => v.id === savedId)
    if (v) { setVersion(v.id); setEdited(v.text); setTitle(v.title); setStatus(v.final ? 'Finalized version loaded.' : 'Saved draft loaded.') }
  }
  async function copy() {
    try {
      await navigator.clipboard.writeText(text); setStatus('Prompt copied.')
    } catch {
      field.current?.focus(); field.current?.select()
      if (document.execCommand('copy')) setStatus('Prompt copied.')
      else setStatus('Clipboard unavailable. The full prompt is selected; use your system Copy shortcut.')
    }
  }
  async function bundle() {
    if (bundleJob.current) return
    const controller = new AbortController()
    bundleJob.current = controller
    setRenderingBundle(true); setBusy(true)
    try {
      const contributing = new Set(screenIds)
      const layout = detectLayout(project.frames.map(f => f.hidden && contributing.has(f.id) ? { ...f, hidden: false } : f), project.capture)
      const included = !loaded && markRefs
      const opts = { ...captureOptions, scale: refScale, text: included, regions: included, markers: included }
      const entries: CaptureEntry[] = []
      if (refMode === 'screens' || refMode === 'both') for (const frame of layout.frames) {
        if (!contributing.has(frame.id)) continue
        const path = loaded?.references && Object.hasOwn(loaded.references, frame.id) ? loaded.references[frame.id] : referencePath(project, frame.id)
        entries.push({ job: { file: '', label: frame.name, frames: [frame],
          area: { x: frame.x, y: frame.y, w: frame.w, h: frame.h } }, file: path,
          options: { ...opts, labels: false, borders: false, padding: 0, background: '' } })
      }
      const rows = refMode === 'rows' || refMode === 'both' ? layout.rows.flatMap(group => {
        const frames = group.frames.filter(f => contributing.has(f.id))
        if (!frames.length) return []
        const job = groupJob(group, 'rows', frames)
        return [{ job, file: `references/${job.file}.png`, options: opts }]
      }) : []
      entries.push(...rows)
      // Remove only the generator's optional-image lines for files not present in this package.
      const present = new Set(entries.map(e => e.file))
      let packaged = text.replace(/^[-] Optional image: `(references\/[^`\r\n]+)` \(only supplied if you attach the reference ZIP\)\.\r?\n/gm,
        (line, path: string) => present.has(path) ? line : '')
      if (rows.length) packaged = `${packaged.trimEnd()}\n\n## Row screenshot references supplied in this ZIP\n\n${rows.map(({ job, file }) =>
        `- \`${file}\` — ${job.frames.map(f => `${f.name.replace(/[\r\n]+/g, ' ')} (ID: ${f.id.replace(/[\r\n]+/g, ' ')})`).join('; ')}`).join('\n')}\n`
      const blob = await captureArchive(project, layout, entries, 'prompt', { signal: controller.signal, prompt: packaged,
        onlyNotes: new Set(result.items.map(n => n.id)),
        progress: (done, total, label) => { if (total) setStatus(`Rendering references · ${done}/${total} · ${label}`) } })
      controller.signal.throwIfAborted()
      download(blob, `${slug(project.app)}-prompt.zip`)
      setStatus(entries.length ? 'Prompt and reference ZIP downloaded.' : 'Prompt ZIP downloaded without screenshots.')
    } catch (error) { setStatus(controller.signal.aborted ? 'Export cancelled. No file was downloaded.' : errorMessage(error)) }
    finally { bundleJob.current = null; setRenderingBundle(false); setBusy(false) }
  }
  async function enhance() {
    if (!key.trim() || !text.trim()) return
    const request = epoch
    setBusy(true); setSuggestions(''); setStatus('')
    try {
      const answer = await suggestPromptImprovements(key.trim(), text)
      if (request === scopeEpoch.current) setSuggestions(answer)
    } catch (error) { setStatus(errorMessage(error)) }
    finally { setBusy(false) }
  }
  const moveSection = (index: number, direction: -1 | 1) => {
    const after = index + direction
    if (after < 1 || after >= sections.length) return
    const next = [...sections]
    ;[next[index], next[after]] = [next[after], next[index]]
    setEdited(next.map(s => s.text.trimEnd()).join('\n\n') + '\n')
  }
  return <dialog className={`source-dialog prompt-dialog${expanded ? ' expanded' : ''}`} ref={ref}
    aria-label="Prompt Generator" onCancel={e => { e.preventDefault(); onClose() }}>
    <div className="dialog-title"><div><span className="eyebrow">EXPORT · NO CODE EXECUTION</span><h2>Finalize to Prompt</h2></div>
      <div className="flow-actions"><IconButton label={expanded ? 'Shrink prompt editor' : 'Expand prompt editor'} onClick={() => setExpanded(v => !v)}><Maximize2 size={16} /></IconButton>
        <IconButton label="Close prompt generator" onClick={onClose}><X size={18} /></IconButton></div></div>
    <div className="prompt-layout">
      <div className="prompt-options">
        <label className="edit-field">Scope<select aria-label="Prompt scope" value={opts.scope}
          onChange={e => configure({ scope: e.target.value as PromptScope })}>
          {Object.entries(scopes).map(([v, label]) => <option key={v} value={v}>{label}</option>)}</select></label>
        {opts.scope === 'current' && <label className="edit-field">Screen<select aria-label="Prompt screen" value={opts.screen ?? ''}
          onChange={e => configure({ screen: e.target.value })}>
          <option value="">Select a screen</option>{project.frames.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}</select></label>}
        {opts.scope === 'selected' && <fieldset className="prompt-screen-picker"><legend>Selected screens</legend>
          {project.frames.map(f => <label className="flow-check" key={f.id}><input type="checkbox" checked={opts.selected.includes(f.id)}
            onChange={e => configure({ selected: e.target.checked ? [...opts.selected, f.id] : opts.selected.filter(id => id !== f.id) })} /> {f.name}</label>)}</fieldset>}
        {opts.scope === 'area' && <label className="edit-field">Area<select aria-label="Prompt area" value={opts.areaId ?? ''}
          onChange={e => configure({ areaId: e.target.value || undefined })}>
          <option value="">{opts.area ? 'Last canvas marquee' : 'Select a region'}</option>{project.annotations.filter(n => n.kind === 'region').map(n =>
            <option key={n.id} value={n.id}>#{n.number} {n.content.slice(0, 50)}</option>)}</select></label>}
        {opts.scope === 'element' && <label className="edit-field">Element<select aria-label="Prompt element" value={opts.elementId ?? ''}
          onChange={e => configure({ elementId: e.target.value || undefined })}>
          <option value="">Select an element</option>{[...new Map(project.annotations.flatMap(n => n.anchor.elementId ?
            [[n.anchor.elementId, `${n.anchor.element ?? 'Element'} · ${project.frames.find(f => f.id === n.anchor.screenId)?.name ?? 'Canvas'}`] as const] : []))]
            .map(([key, name]) => <option key={key} value={key}>{name}</option>)}</select></label>}
        <label className="flow-check"><input type="checkbox" checked={opts.globals} onChange={e => configure({ globals: e.target.checked })} /> Include global instructions</label>
        <label className="flow-check"><input type="checkbox" checked={!loaded && markRefs} disabled={!!loaded}
          onChange={e => setMarkRefs(e.target.checked)} /> Mark annotations in reference ZIP</label>
        <label className="edit-field">Screenshots in ZIP<select aria-label="Screenshots in prompt ZIP" value={refMode}
          disabled={renderingBundle} onChange={e => setRefMode(e.target.value as typeof refMode)}>
          <option value="screens">Individual screens</option><option value="rows">Contributing screens by row</option>
          <option value="both">Individual screens and rows</option><option value="none">No screenshots</option></select></label>
        {refMode !== 'none' && <label className="edit-field">Reference image resolution<select aria-label="Reference image resolution" value={refScale}
          disabled={renderingBundle} onChange={e => setRefScale(Number(e.target.value))}>
          {[1, 2, 3, 4].map(n => <option value={n} key={n}>{n}×</option>)}</select></label>}
        {(refMode === 'rows' || refMode === 'both') && <p className="muted">The packaged prompt lists the actual row images. Only contributing screens are included.</p>}
        {edited !== undefined && <p className="muted">Scope changes regenerate the preview. Save a draft to keep manual edits.</p>}
        <h3>{instructionCount} included {instructionCount === 1 ? 'instruction' : 'instructions'}</h3>
        {!!screenIds.length && <p className="muted">{screenIds.map(s => project.frames.find(f => f.id === s)?.name ?? s).join(' · ')}</p>}
        {!loaded && !!result.duplicates && <p className="muted">{result.duplicates} exact {result.duplicates === 1 ? 'duplicate' : 'duplicates'} consolidated.</p>}
        {!loaded && <details className="prompt-included"><summary>Included notes</summary>
          {result.items.map(n => <label className="flow-check" key={n.id}><input type="checkbox" checked onChange={() => exclude(n.id)} />
            <span>#{n.number} {n.content.slice(0, 75)}</span></label>)}
          {excluded.size > 0 && <button type="button" className="quiet" onClick={() => { setExcluded(new Set()); reset() }}>Restore session exclusions</button>}
        </details>}
        <label className="edit-field">Saved drafts and versions<select aria-label="Saved prompt versions" value={version ?? ''} onChange={e => restore(e.target.value)}>
          <option value="">Current annotations</option>{[...project.promptVersions].reverse().map(v =>
            <option key={v.id} value={v.id}>{v.final ? 'Final' : 'Draft'} · {v.title} · {new Date(v.createdAt).toLocaleString()}</option>)}</select></label>
        {loaded && <button className="quiet" onClick={() => { if (window.confirm('Delete this saved prompt version?')) { onDelete(loaded.id); reset() } }}>Delete this version</button>}
      </div>
      <div className="prompt-document">
        {loaded?.needsReview && <section className="prompt-conflicts" aria-label="Potential conflicts">
          <strong>This draft was saved with unreviewed conflicts.</strong>
          <p>Review the conflicts section in the draft or regenerate from your current notes to resolve them one by one.</p>
          <label className="flow-check"><input type="checkbox" checked={draftReviewed}
            onChange={e => setDraftReviewed(e.target.checked)} /> I reviewed the conflicts in this draft</label>
        </section>}
        {!loaded && !!result.conflicts.length && <section className="prompt-conflicts" aria-label="Potential conflicts">
          <strong>Potential conflicts ({result.conflicts.length})</strong>
          <p>Review each pair before finalizing. Keep both for explicit review or exclude one from this prompt only.</p>
          {result.conflicts.map(c => <div key={c.id}><b>#{c.a.number} vs #{c.b.number} · {c.reason}</b>
            <blockquote>{c.a.content}</blockquote><blockquote>{c.b.content}</blockquote>
            {!!c.additional.length && <p>Related instructions also appear in {c.additional.map(n => `#${n}`).join(', ')}
              {c.additionalCount > c.additional.length ? ' and other included notes' : ''}.</p>}
            <div className="prompt-conflict-actions">
              <button className="quiet" onClick={() => exclude(c.a.id)}>Exclude #{c.a.number}</button>
              <button className="quiet" onClick={() => exclude(c.b.id)}>Exclude #{c.b.number}</button>
              <label className="flow-check"><input type="checkbox" checked={reviewed.has(c.id)} onChange={e => setReviewed(old => {
                const next = new Set(old); if (e.target.checked) next.add(c.id); else next.delete(c.id); return next
              })} /> Reviewed — keep both</label></div>
          </div>)}
        </section>}
        <label className="edit-field">Prompt title<input aria-label="Prompt title" maxLength={150} value={title} onChange={e => setTitle(e.target.value)} /></label>
        <label className="edit-field prompt-field">Prompt Preview<textarea ref={field} value={text} aria-label="Prompt Preview" onChange={e => setEdited(e.target.value)} spellCheck={false} /></label>
        <details className="prompt-order"><summary>Reorder sections</summary>{sections.slice(1).map((s, i) => <div key={`${i}:${s.title}`}>
          <span>{s.title}</span><IconButton label={`Move ${s.title} up`} disabled={i === 0} onClick={() => moveSection(i + 1, -1)}><ArrowUp size={13} /></IconButton>
          <IconButton label={`Move ${s.title} down`} disabled={i === sections.length - 2} onClick={() => moveSection(i + 1, 1)}><ArrowDown size={13} /></IconButton></div>)}</details>
        <details className="prompt-ai"><summary><Sparkles size={14} /> Optional AI suggestions</summary>
          <p className="muted">Standard mode is offline. This optional action sends the current prompt to OpenAI using your key. The key is not saved. Suggestions are not requirements.</p>
          <label className="edit-field">OpenAI API key<input aria-label="Prompt OpenAI API key" type="password" autoComplete="off" value={key} onChange={e => setKey(e.target.value)} /></label>
          <button className="quiet" disabled={busy || !key.trim()} onClick={() => void enhance()}>Request optional suggestions</button>
          {suggestions && <div><pre>{suggestions}</pre><button className="quiet" onClick={() => {
            setEdited(`${text.trimEnd()}\n\n## AI suggestions — not requirements\n\n${suggestions}\n`)
            setSuggestions('')
          }}>Append as suggestions</button></div>}
        </details>
      </div>
    </div>
    <div className="prompt-controls">
      <button className="quiet" onClick={reset}><RefreshCcw size={14} /> Regenerate</button>
      <button className="quiet" onClick={() => void copy()}><Clipboard size={14} /> Copy Prompt</button>
      <button className="quiet" onClick={() => download(new Blob([text], { type: 'text/markdown;charset=utf-8' }), `${slug(title)}.md`)}><Download size={14} /> Markdown</button>
      <button className="quiet" onClick={() => download(new Blob([text], { type: 'text/plain;charset=utf-8' }), `${slug(title)}.txt`)}>Plain text</button>
      <button className="quiet" disabled={busy || (!screenIds.length && refMode !== 'none')} onClick={() => void bundle()}><FileArchive size={14} /> Reference ZIP</button>
      {renderingBundle && <button className="quiet" onClick={() => bundleJob.current?.abort()}>Cancel ZIP export</button>}
      <button className="quiet" disabled={busy || !text.trim()} onClick={() => void save(false)}><Save size={14} /> Save draft</button>
      <button className="primary" disabled={busy || pendingReview || !instructionCount || !text.trim()} onClick={() => void save(true)}><Check size={14} /> Finalize version</button>
    </div>
    {status && <p className="prompt-status" role="status">{status}</p>}
  </dialog>
}
