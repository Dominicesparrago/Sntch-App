import { FileImage, FileText, Globe, Plus, Sparkles, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { makeFrame, type Frame } from './model'
import { errorMessage, fetchImage, generateSpec, httpUrl, importImage, renderSpec, specFromDescription } from './references'

const tabs = [{ id: 'upload', title: 'Upload', icon: FileImage }, { id: 'url', title: 'Image URL', icon: Globe },
  { id: 'description', title: 'Description', icon: FileText }, { id: 'ai', title: 'AI', icon: Sparkles }] as const
type Tab = (typeof tabs)[number]['id']
export function SourceDialog({ app, unknown, replacing, onClose, onAdd, onBlank }: {
  app: string; unknown: boolean; replacing: boolean; onClose: () => void; onAdd: (frames: Frame[]) => void; onBlank: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [tab, setTab] = useState<Tab>('upload')
  const [category, setCategory] = useState('')
  const [source, setSource] = useState('')
  const [files, setFiles] = useState<File[]>([])
  const [name, setName] = useState('')
  const [url, setUrl] = useState('')
  const [description, setDescription] = useState('')
  const [key, setKey] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  useEffect(() => { dialog.current?.showModal() }, [])
  const title = (s: string) => s.replace(/\.[^.]+$/, '').replace(/^\d+[-_ ]+/, '').replace(/[-_]+/g, ' ').replace(/^./, c => c.toUpperCase())
  async function submit() {
    setBusy(true); setError('')
    try {
      const cat = category.trim().slice(0, 100) || 'Imported screens'
      const label = name.trim().slice(0, 120)
      const reference = source.trim() ? httpUrl(source.trim()) : ''
      if (tab === 'upload') {
        if (!files.length) throw Error('Choose one or more screen images first.')
        const screens: Frame[] = []
        for (const file of files) screens.push(await importImage(file, (files.length === 1 && label) || title(file.name) || 'Imported screen', reference || `Uploaded image · ${file.name}`, cat))
        onAdd(screens)
      } else if (tab === 'url') {
        if (!url.trim()) throw Error('Enter a direct image URL.')
        onAdd([await fetchImage(url.trim(), label || 'Imported screen', cat)])
      } else {
        if (!label || !description.trim()) throw Error('Enter a screen name and describe the UI first.')
        if (tab === 'ai' && !key.trim()) throw Error('An OpenAI API key is required for AI generation.')
        const spec = tab === 'ai' ? await generateSpec(key.trim(), app, label, description.trim()) : specFromDescription(label, description)
        onAdd([makeFrame(label, renderSpec(spec), reference || (tab === 'ai' ? 'OpenAI · generated from a supplied description' : 'User-supplied design description'),
          { w: 360, h: 780 }, { category: category.trim() ? cat : 'Reconstructed screens', status: tab === 'ai' ? 'generated' : 'inferred' })])
      }
    } catch (error) { setError(errorMessage(error)) }
    finally { setBusy(false) }
  }
  return <dialog ref={dialog} className="source-dialog" onCancel={e => { e.preventDefault(); if (!busy) onClose() }}>
    <div className="dialog-title"><div><span className="eyebrow">SCREEN SOURCES</span><h2>{unknown ? `Explore ${app}` : 'Add a screen'}</h2></div>
      <button className="icon" aria-label="Close dialog" onClick={onClose} disabled={busy}><X size={19} /></button></div>
    <p className="muted">{unknown ? 'No matching app is in the local catalog. Provide a screenshot, Figma export, URL, or design description. An app name alone cannot verify its screens.' :
      'Add a visual reference or create a clearly labeled approximation.'}</p>
    {replacing && <p className="notice">Adding references for a different app starts a new workspace. The change can be undone.</p>}
    <div className="source-tabs" aria-label="Reference source">{tabs.map(({ id, title, icon: Icon }) =>
      <button className={tab === id ? 'active' : ''} aria-pressed={tab === id} key={id} disabled={busy} onClick={() => { setTab(id); setError('') }}><Icon size={15} /> {title}</button>)}</div>
    <form onSubmit={e => { e.preventDefault(); if (!busy) void submit() }}>
      {tab === 'upload' && <label className="dropzone" onDragOver={e => e.preventDefault()} onDrop={e => {
        e.preventDefault(); if (!busy) setFiles(Array.from(e.dataTransfer.files))
      }}><FileImage size={23} /><strong>{files.length ? `${files.length} ${files.length === 1 ? 'image' : 'images'} selected` : 'Choose images or drop them here'}</strong>
        <span>App screenshots and Figma PNG, JPG, or SVG exports</span>
        <input aria-label="Screen images" type="file" multiple accept="image/png,image/jpeg,image/webp,image/svg+xml,image/avif,image/gif"
          disabled={busy} onChange={e => setFiles(Array.from(e.target.files ?? []))} /></label>}
      <div className="field-grid">
        <label className="edit-field">Screen name<input value={name} onChange={e => setName(e.target.value)} placeholder={tab === 'upload' ? 'Use filename by default' : 'e.g. Dashboard'} maxLength={120} /></label>
        <label className="edit-field">Category<input value={category} onChange={e => setCategory(e.target.value)} placeholder="e.g. Onboarding" maxLength={100} /></label>
      </div>
      {tab === 'url' ? <label className="edit-field">Direct image URL<input type="url" placeholder="https://example.com/screen.png" value={url} onChange={e => setUrl(e.target.value)} />
        <span className="muted">For a documentation page, Figma link, or source repository, upload a rendered image and add the source URL in Upload.</span></label> :
        <label className="edit-field">Source URL (optional)<input type="url" maxLength={1800} placeholder="Figma, official docs, or UI source repository" value={source} onChange={e => setSource(e.target.value)} /></label>}
      {(tab === 'description' || tab === 'ai') && <label className="edit-field">Design description
        <textarea rows={4} maxLength={4000} value={description} onChange={e => setDescription(e.target.value)}
          placeholder={'Describe the screen’s purpose.\nSection title: What it contains\nAnother section: What it does'} />
      </label>}
      {tab === 'ai' && <label className="edit-field">OpenAI API key<input aria-label="OpenAI API key" type="password" autoComplete="off" value={key} onChange={e => setKey(e.target.value)} />
        <span className="muted">The name and description are sent to OpenAI. The key is not saved. Results are approximations and may incur API charges.</span></label>}
      {error && <p className="notice error" role="alert">{error}</p>}
      <div className="dialog-footer">{unknown && <button type="button" className="quiet" onClick={onBlank} disabled={busy}>Start empty workspace</button>}
        <button type="submit" className="primary" disabled={busy}><Plus size={15} />{busy ? 'Working…' : tab === 'ai' ? 'Generate approximation' : 'Add to workspace'}</button></div>
    </form>
  </dialog>
}
