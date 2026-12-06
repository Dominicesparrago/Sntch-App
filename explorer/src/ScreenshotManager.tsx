import { useEffect, useMemo, useRef, useState } from 'react'
import { useInteraction } from './interaction'
import { Camera, Download, Focus, Grid3X3, Scan, X } from 'lucide-react'
import { captureModes, detectLayout, planCapture, sequence, type Axis, type CaptureJob, type CaptureMode } from './captureLayout'
import { captureArchive, captureBounds, captureOptions, captureSize, outputName, renderCapture, safeFolder,
  type CaptureFormat, type CaptureOptions } from './captureRender'
import { clamp, id, type Project, type Rect } from './model'
import { IconButton } from './Panels'
import { download, errorMessage } from './references'

export type CaptureHighlight = { area: Rect; ids: string[] }
export type CaptureCommand = (selectedOnly?: boolean) => void

const optionsLabels = {
  labels: 'Screen titles', borders: 'Frame borders', grid: 'Background grid', text: 'Text annotations', regions: 'Annotation regions',
  markers: 'Comment markers', flows: 'Page Flow lines', selection: 'Selection outlines',
} as const

export function ScreenshotManager({ project, selected, area, picking, initial, direct, commandRef, onPick, onHighlight, onFocus, onClose, onSettings }: {
  project: Project; selected: string[]; area?: Rect; picking: boolean; initial: CaptureMode; direct: boolean;
  commandRef: React.RefObject<CaptureCommand | null>; onPick: () => void; onHighlight: (h?: CaptureHighlight) => void;
  onFocus: (r: Rect) => void; onClose: () => void; onSettings: (settings: Project['capture']) => void;
}) {
  const [mode, setMode] = useState(initial)
  const [pick, setPick] = useState('')
  const [previewIndex, setPreviewIndex] = useState(0)
  const [options, setOptions] = useState<CaptureOptions>(captureOptions)
  const [resolution, setResolution] = useState('1')
  const [combine, setCombine] = useState(false)
  const [preview, setPreview] = useState<{ job: CaptureJob; options: CaptureOptions; selected: Set<string>; model: Project; url?: string; error?: string }>()
  const [status, setStatus] = useState('')
  const [progress, setProgress] = useState<{ done: number; total: number; label: string }>()
  const [showManual, setShowManual] = useState(false)
  const active = useRef<AbortController | null>(null)
  const didAuto = useRef(false)
  const layout = useMemo(() => detectLayout(project.frames, project.capture), [project.frames, project.capture])
  const selectedIds = useMemo(() => new Set(selected), [selected])
  const jobs = useMemo(() => planCapture(layout, mode, selected, pick, combine, area), [layout, mode, selected, pick, combine, area])
  const previewJob: CaptureJob | undefined = jobs.at(Math.min(previewIndex, jobs.length - 1))
  const previewBounds = useMemo(() => previewJob ? captureBounds(previewJob, options) : undefined, [previewJob, options])
  const dims = previewBounds ? captureSize(previewBounds, options.scale) : undefined
  const oversized = useMemo(() => jobs.find(j => captureSize(captureBounds(j, options), options.scale).tooLarge), [jobs, options])
  // View-only changes must not decode/repaint the preview.
  const renderState = useMemo(() => project, [project.app, project.frames, project.annotations, project.spacing, project.flow.labels, project.capture])
  const activePreview = preview?.job === previewJob && preview?.options === options && preview?.selected === selectedIds &&
    preview?.model === renderState ? preview : undefined
  const patch = (change: Partial<CaptureOptions>) => setOptions(o => ({ ...o, ...change }))
  useEffect(() => {
    onHighlight(previewJob && previewBounds ? { area: previewBounds, ids: previewJob.frames.map(f => f.id) } : undefined)
    return () => onHighlight(undefined)
  }, [previewJob, previewBounds, onHighlight])
  useEffect(() => {
    if (!previewJob) return
    const controller = new AbortController()
    const key = { job: previewJob, options, selected: selectedIds, model: renderState }
    let url: string | undefined
    const timer = window.setTimeout(async () => {
      try {
        const blob = await renderCapture(renderState, previewJob, options, { signal: controller.signal, selected: selectedIds, preview: true })
        if (!controller.signal.aborted) { url = URL.createObjectURL(blob); setPreview({ ...key, url }) }
      } catch (error) { if (!controller.signal.aborted) setPreview({ ...key, error: errorMessage(error) }) }
    }, 110)
    return () => {
      window.clearTimeout(timer); controller.abort()
      if (url) URL.revokeObjectURL(url)
    }
  }, [renderState, previewJob, options, selectedIds])
  useEffect(() => () => { active.current?.abort() }, [])

  const activity = useInteraction()
  const execute = async (selectedOnly = false) => {
    if (active.current) return
    const kind = selectedOnly ? 'selected' : mode
    const current = selectedOnly ? planCapture(layout, 'selected', selected, '', combine, area) : jobs
    if (!current.length) { setStatus('Choose screens or draw a capture area first.'); activity.emit({ source: 'user', action: 'capture', status: 'failed' }); return }
    const controller = new AbortController()
    active.current = controller; setStatus('')
    const operationId = crypto.randomUUID()
    activity.emit({ source: 'user', action: 'capture', status: 'processing', operationId,
      screenId: current.length === 1 && current[0].frames.length === 1 ? current[0].frames[0].id : undefined })
    setProgress({ done: 0, total: current.length, label: 'Preparing capture' })
    try {
      const batch = current.length > 1 || kind === 'rows' || kind === 'columns'
      if (batch) {
        const folder = safeFolder(project.app)
        const entries = current.map(job => ({ job, file: `${folder}/Screenshots/${outputName(job, options)}`, options }))
        const blob = await captureArchive(project, layout, entries, kind, {
          signal: controller.signal, selected: selectedIds, progress: (done, total, label) => setProgress({ done, total, label }),
        })
        controller.signal.throwIfAborted()
        download(blob, `${folder}-${kind}-screenshots.zip`)
      } else {
        const blob = await renderCapture(project, current[0], options, { signal: controller.signal, selected: selectedIds })
        controller.signal.throwIfAborted()
        download(blob, outputName(current[0], options))
      }
      setStatus(`${current.length} ${current.length === 1 ? 'image' : 'images'} downloaded.`)
      activity.finish(operationId, 'completed')
    } catch (error) {
      activity.finish(operationId, 'failed')
      setStatus(controller.signal.aborted ? 'Export cancelled. No file was downloaded.' : errorMessage(error))
    } finally {
      if (active.current === controller) { active.current = null; setProgress(undefined) }
    }
  }
  commandRef.current = selectedOnly => void execute(selectedOnly)
  useEffect(() => {
    if (direct && !didAuto.current) { didAuto.current = true; commandRef.current?.(true) }
    return () => { commandRef.current = null }
  }, [direct, commandRef])
  const groupList = mode === 'row' ? layout.rows : mode === 'column' ? layout.columns : undefined
  const busy = !!progress
  return <aside className="inspector screenshot-manager" role="region" aria-label="Screenshot Manager">
    <div className="panel-title"><span><Camera size={16} /> Screenshot Manager</span>
      <IconButton label="Close Screenshot Manager" onClick={onClose}><X size={16} /></IconButton></div>
    <div className="inspector-body">
      <section className="capture-top">
        <div className="capture-summary" aria-label="Detected canvas layout">
          <div><span>Screens</span><strong data-count="screens">{layout.frames.length}</strong></div>
          <div><span>Rows</span><strong data-count="rows">{layout.rows.length}</strong></div>
          <div><span>Columns</span><strong data-count="columns">{layout.columns.length}</strong></div>
        </div>
        <fieldset disabled={busy}>
          <label className="edit-field">Capture mode<select aria-label="Capture mode" value={mode} onChange={e => {
            if (picking) onPick()
            setMode(e.target.value as CaptureMode); setPick(''); setPreviewIndex(0); setStatus('')
          }}>{Object.entries(captureModes).map(([key, name]) => <option key={key} value={key}>{name}</option>)}</select></label>
          {mode === 'individual' && <label className="edit-field">Screen<select aria-label="Capture screen" value={previewJob?.frames[0]?.id ?? ''}
            onChange={e => setPick(e.target.value)}>{layout.frames.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}</select></label>}
          {groupList && <label className="edit-field">{mode === 'row' ? 'Row' : 'Column'}<select aria-label={mode === 'row' ? 'Capture row' : 'Capture column'}
            value={groupList.find(g => g.id === pick)?.id ?? groupList[0]?.id ?? ''} onChange={e => setPick(e.target.value)}>
            {groupList.map(g => <option value={g.id} key={g.id}>{g.name} · {g.frames.length} {g.frames.length === 1 ? 'screen' : 'screens'}</option>)}</select></label>}
          {mode === 'selected' && <>
            <p className="muted">Shift-click frames on the canvas to add them.</p>
            <label className="flow-check"><input type="checkbox" checked={combine} onChange={e => { setCombine(e.target.checked); setPreviewIndex(0) }} />
              Combine selected screens in one image</label>
          </>}
          {mode === 'area' && <div className="capture-area-tools">
            <button className={`quiet${picking ? ' active' : ''}`} onClick={onPick}><Scan size={15} />
              {picking ? 'Cancel area selection' : area ? 'Redraw capture area' : 'Draw capture area'}</button>
            <p className="muted">Drag on the canvas. The capture is clipped precisely to this rectangle.</p>
          </div>}
          {jobs.length > 1 && <label className="edit-field">Preview file<select aria-label="Preview file"
            value={Math.min(previewIndex, jobs.length - 1)} onChange={e => setPreviewIndex(Number(e.target.value))}>{jobs.map((j, i) =>
              <option key={j.file} value={i}>{outputName(j, options)}</option>)}</select></label>}
        </fieldset>
      </section>
      <section className="capture-preview">
        <div className="capture-preview-top"><h3>CAPTURE PREVIEW</h3>
          {previewBounds && <IconButton label="Focus capture on canvas" onClick={() => onFocus(previewBounds)}><Focus size={15} /></IconButton>}</div>
        <div className="capture-image">
          {activePreview?.error ? <p role="alert">{activePreview.error}</p> : activePreview?.url ? <img src={activePreview.url} alt={`Screenshot preview: ${activePreview.job.label}`} /> :
            <p>{picking ? 'Drag to choose a canvas region.' : previewJob ? 'Rendering preview…' : 'Choose a capture to preview.'}</p>}
        </div>
        {previewJob && dims && <p className="capture-dimensions"><span>{dims.w} × {dims.h} px</span>
          <span>{previewJob.frames.length} {previewJob.frames.length === 1 ? 'screen' : 'screens'}</span></p>}
        {previewJob && !!previewJob.frames.length && <p className="muted capture-members">{previewJob.frames.map(f => f.name).join(' · ')}</p>}
        {oversized && <p className="notice error" role="alert">“{oversized.label}” exceeds 8,192 px per side or 24 megapixels. Reduce the scale or capture a smaller group.</p>}
      </section>
      <section>
        <h3>OUTPUT</h3>
        <fieldset disabled={busy}>
          <div className="field-grid">
            <label className="edit-field">Format<select aria-label="Image format" value={options.format} onChange={e => patch({ format: e.target.value as CaptureFormat })}>
              <option value="png">PNG (lossless)</option><option value="jpeg">JPEG</option><option value="webp">WebP</option></select></label>
            <label className="edit-field">Resolution<select aria-label="Resolution" value={resolution} onChange={e => {
              setResolution(e.target.value); if (e.target.value !== 'custom') patch({ scale: Number(e.target.value) })
            }}>{[1, 2, 3, 4].map(n => <option key={n} value={n}>{n}×</option>)}<option value="custom">Custom</option></select></label>
            {resolution === 'custom' && <NumberField label="Custom scale" value={options.scale} min={.1} max={8} step={.1} change={scale => patch({ scale })} />}
            {mode !== 'area' && <NumberField label="Padding" value={options.padding} min={0} max={400} change={padding => patch({ padding })} />}
            <label className="edit-field">Background<select aria-label="Capture background" value={options.background ? 'solid' : 'transparent'}
              onChange={e => patch({ background: e.target.value === 'solid' ? '#1b1d26' : '' })}>
              <option value="solid">Solid</option><option value="transparent">Transparent</option></select></label>
            {options.background && <label className="edit-field">Color<input aria-label="Background color" type="color" value={options.background}
              onChange={e => patch({ background: e.target.value })} /></label>}
          </div>
          {!options.background && options.format === 'jpeg' && <p className="muted">JPEG has no transparency; a white background will be used.</p>}
          <div className="capture-layers">{Object.entries(optionsLabels).map(([key, name]) => {
            const option = key as keyof typeof optionsLabels
            return <label className="flow-check" key={key}><input type="checkbox" checked={options[option]}
              onChange={e => patch({ [option]: e.target.checked })} /> {name}</label>
          })}</div>
          {options.flows && <p className="muted">Only flows between included frames (or their standalone actions) are drawn. Lines clip at the capture edge.</p>}
        </fieldset>
      </section>
      <section>
        <details className="capture-manual" onToggle={e => setShowManual(e.currentTarget.open)}>
          <summary><Grid3X3 size={14} /> Layout detection &amp; manual groups</summary>
          <NumberField label="Position tolerance" value={project.capture.tolerance} min={0} max={240} change={tolerance => onSettings({ ...project.capture, tolerance })} />
          <p className="muted">Tolerance is measured in canvas units. Manual groups override automatic membership on one axis.</p>
          {showManual && !busy && <ManualGroups project={project} frames={layout.frames} selected={selected} onSettings={onSettings} />}
        </details>
      </section>
    </div>
    <div className="capture-footer">
      {progress && <div className="capture-progress"><progress max={progress.total} value={progress.done || undefined} aria-label="Screenshot export progress" />
        <span>{progress.done}/{progress.total} · {progress.label}</span></div>}
      {status && <p role="status">{status}</p>}
      {busy ? <button className="quiet" onClick={() => active.current?.abort()}>Cancel export</button> :
        <button className="primary" disabled={!jobs.length || !!oversized || picking} onClick={() => void execute()}>
          <Download size={15} />{mode === 'rows' ? 'Export All Rows' : mode === 'columns' ? 'Export All Columns' : jobs.length > 1 ? 'Download ZIP' : 'Export screenshot'}</button>}
    </div>
  </aside>
}

function NumberField({ label, value, min, max, step = 1, change }: {
  label: string; value: number; min: number; max: number; step?: number; change: (n: number) => void
}) {
  const [input, setInput] = useState(String(value))
  useEffect(() => { setInput(String(value)) }, [value])
  return <label className="edit-field">{label}<input type="number" aria-label={label} min={min} max={max} step={step}
    value={input} onChange={e => {
      const raw = e.target.value
      setInput(raw)
      const n = Number(raw)
      if (raw && n >= min && n <= max) change(n)
    }} onBlur={() => {
      const n = input ? clamp(Number(input), min, max) : value
      change(n); setInput(String(n))
    }} /></label>
}

function ManualGroups({ project, frames, selected, onSettings }: {
  project: Project; frames: Project['frames']; selected: string[]; onSettings: (settings: Project['capture']) => void
}) {
  const [axis, setAxis] = useState<Axis>('rows')
  const [groupId, setGroupId] = useState('')
  const [name, setName] = useState('')
  const [ids, setIds] = useState<string[]>([])
  const list = project.capture[axis]
  const chosen = new Set(ids)
  function reset() { setGroupId(''); setName(''); setIds([]) }
  return <div className="manual-controls">
    <div className="field-grid">
      <label className="edit-field">Axis<select aria-label="Manual group axis" value={axis} onChange={e => { setAxis(e.target.value as Axis); reset() }}>
        <option value="rows">Rows</option><option value="columns">Columns</option></select></label>
      <label className="edit-field">Group<select aria-label="Manual group" value={groupId} onChange={e => {
        const g = list.find(x => x.id === e.target.value)
        setGroupId(g?.id ?? ''); setName(g?.name ?? ''); setIds(g?.frameIds ?? [])
      }}><option value="">New group</option>{list.map(g => <option key={g.id} value={g.id}>{g.name}</option>)}</select></label>
    </div>
    <label className="edit-field">Group name<input aria-label="Manual group name" value={name} maxLength={100}
      onChange={e => setName(e.target.value)} placeholder={`Manual ${axis === 'rows' ? 'row' : 'column'} ${sequence(list.length + 1)}`} /></label>
    <div className="manual-members">{frames.map(f => <label className="flow-check" key={f.id}>
      <input type="checkbox" checked={chosen.has(f.id)} onChange={e => setIds(old => e.target.checked ? [...old, f.id] : old.filter(id => id !== f.id))} /> {f.name}</label>)}</div>
    <div className="manual-actions">
      <button className="quiet" disabled={!selected.length} onClick={() => setIds(frames.filter(f => selected.includes(f.id)).map(f => f.id))}>Use canvas selection</button>
      <button className="quiet" disabled={!ids.length} onClick={() => {
        const next = list.filter(g => g.id !== groupId).map(g => ({ ...g, frameIds: g.frameIds.filter(id => !chosen.has(id)) })).filter(g => g.frameIds.length)
        const key = groupId || `manual:${id()}`
        const title = name.trim() || `Manual ${axis === 'rows' ? 'row' : 'column'} ${sequence(list.length + 1)}`
        onSettings({ ...project.capture, [axis]: [...next, { id: key, name: title, frameIds: ids }] })
        setGroupId(key); setName(title)
      }}>Save group</button>
      {groupId && <button className="quiet" onClick={() => { onSettings({ ...project.capture, [axis]: list.filter(g => g.id !== groupId) }); reset() }}>Remove group</button>}
    </div>
  </div>
}
