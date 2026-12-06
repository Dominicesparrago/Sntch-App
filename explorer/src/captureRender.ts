import { Zip, ZipPassThrough } from 'fflate'
import { noteRect, screenOf, type Annotation } from './annotations'
import type { CaptureJob, CaptureMode, Layout } from './captureLayout'
import { connector, graph, lanes } from './flow'
import { assetUrl, bounds, overlaps, type Frame, type Project, type Rect } from './model'

export type CaptureFormat = 'png' | 'jpeg' | 'webp'
export type CaptureOptions = {
  format: CaptureFormat; scale: number; padding: number; background: string;
  labels: boolean; borders: boolean; grid: boolean; text: boolean; regions: boolean; markers: boolean;
  flows: boolean; selection: boolean
}
export const captureOptions: CaptureOptions = {
  format: 'png', scale: 1, padding: 24, background: '#1b1d26',
  labels: true, borders: true, grid: false, text: false, regions: false, markers: false, flows: false, selection: false,
}
const maxSide = 8192, maxPixels = 24_000_000, maxArchive = 180_000_000
export const extension = (f: CaptureFormat) => f === 'jpeg' ? 'jpg' : f
export const outputName = (job: CaptureJob, options: CaptureOptions) => `${job.file}.${extension(options.format)}`
export const safeFolder = (app: string) => app.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 95) || 'frame-atlas'

export function captureBounds(job: CaptureJob, options: CaptureOptions): Rect {
  if (job.area) return job.area
  const r = bounds(job.frames)
  if (!r) throw Error('There are no frames in this capture.')
  const edge = options.selection ? 3 : options.borders ? 1 : 0
  const top = options.labels ? 26 : edge
  return { x: r.x - options.padding - edge, y: r.y - options.padding - top,
    w: r.w + options.padding * 2 + edge * 2, h: r.h + options.padding * 2 + top + edge }
}
export function captureSize(r: Rect, scale: number) {
  const w = Math.max(1, Math.ceil(r.w * scale)), h = Math.max(1, Math.ceil(r.h * scale))
  return { w, h, tooLarge: !Number.isFinite(w * h) || w > maxSide || h > maxSide || w * h > maxPixels }
}
const abort = (signal?: AbortSignal) => signal?.throwIfAborted()
const yieldRender = () => new Promise<void>(resolve => window.setTimeout(resolve, 0))

export class CaptureImages {
  private images = new Map<string, HTMLImageElement>()
  private decoded = 0
  async image(frame: Frame, signal?: AbortSignal) {
    abort(signal)
    const src = assetUrl(frame.image)
    if (!src) throw Error(`The image for “${frame.name}” is unavailable.`)
    const cached = this.images.get(src)
    if (cached) { this.images.delete(src); this.images.set(src, cached); return cached }
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const image = new Image()
      if (/^https?:\/\//i.test(src)) image.crossOrigin = 'anonymous'
      const clean = () => {
        window.clearTimeout(timer); signal?.removeEventListener('abort', cancel); image.onload = null; image.onerror = null
      }
      const fail = () => { clean(); reject(Error(`Could not render “${frame.name}”. The image may be missing, unsupported, or blocked by cross-origin rules.`)) }
      const cancel = () => { clean(); image.removeAttribute('src'); reject(signal?.reason ?? new DOMException('Cancelled', 'AbortError')) }
      const timer = window.setTimeout(fail, 12000)
      image.onload = () => { clean(); resolve(image) }
      image.onerror = fail
      signal?.addEventListener('abort', cancel, { once: true })
      image.src = src
    })
    const pixels = img.naturalWidth * img.naturalHeight
    if (!pixels) throw Error(`“${frame.name}” has no decodable image content.`)
    if (pixels <= 12_000_000) {
      while (this.images.size && (this.images.size >= 14 || this.decoded + pixels > 12_000_000)) {
        const first = this.images.keys().next().value!
        const dropped = this.images.get(first)!
        this.decoded -= dropped.naturalWidth * dropped.naturalHeight; this.images.delete(first)
      }
      this.images.set(src, img); this.decoded += pixels
    }
    return img
  }
  clear() { this.images.clear(); this.decoded = 0 }
}

export async function paintArtboard(ctx: CanvasRenderingContext2D, frame: Frame, images: CaptureImages, signal?: AbortSignal, x = frame.x, y = frame.y) {
  const img = await images.image(frame, signal)
  abort(signal)
  const s = Math.min(frame.w / img.naturalWidth, frame.h / img.naturalHeight)
  const w = img.naturalWidth * s, h = img.naturalHeight * s
  ctx.save()
  ctx.beginPath(); ctx.rect(x, y, frame.w, frame.h); ctx.clip()
  ctx.fillStyle = '#101216'; ctx.fillRect(x, y, frame.w, frame.h)
  ctx.drawImage(img, x + (frame.w - w) / 2, y + (frame.h - h) / 2, w, h)
  ctx.restore()
}

const ellipsis = (ctx: CanvasRenderingContext2D, text: string, max: number) => {
  if (ctx.measureText(text).width <= max) return text
  let lo = 0, hi = text.length
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2)
    if (ctx.measureText(`${text.slice(0, mid)}…`).width <= max) lo = mid
    else hi = mid - 1
  }
  return `${text.slice(0, lo)}…`
}
function grid(ctx: CanvasRenderingContext2D, area: Rect, spacing: number, scale: number, light: boolean) {
  const tile = document.createElement('canvas')
  tile.width = tile.height = Math.max(1, Math.ceil(spacing * scale))
  const t = tile.getContext('2d')!
  t.fillStyle = light ? '#4b527748' : '#aebbf130'
  t.beginPath(); t.arc(Math.max(1, scale), Math.max(1, scale), Math.max(.6, .85 * scale), 0, Math.PI * 2); t.fill()
  const pattern = ctx.createPattern(tile, 'repeat')
  if (pattern) {
    pattern.setTransform(new DOMMatrix().scale(spacing / tile.width))
    ctx.fillStyle = pattern; ctx.fillRect(area.x, area.y, area.w, area.h)
  }
}
function drawFlows(ctx: CanvasRenderingContext2D, frames: Frame[], labels: boolean) {
  const f = new Map(frames.map(frame => [frame.id, frame]))
  const edges = graph(frames).filter(edge => !edge.to || f.has(edge.to))
  const offsets = lanes(edges)
  for (const e of edges) {
    const route = connector(e, f.get(e.from)!, e.to ? f.get(e.to) : undefined, offsets.get(e.id) ?? 0, 1, frames.length <= 120 ? frames : undefined)
    const color = e.status === 'verified' ? '#7ab6da' : e.status === 'inferred' ? '#c3ab83' : '#929dd3'
    ctx.strokeStyle = color; ctx.lineWidth = 1.6; ctx.setLineDash(e.status === 'inferred' ? [4, 4] : [])
    ctx.stroke(new Path2D(route.path))
    ctx.fillStyle = color
    ctx.save(); ctx.translate(route.end.x, route.end.y); ctx.rotate(route.endAngle * Math.PI / 180)
    ctx.fill(new Path2D('M 0 0 L -8 -4 L -7 0 L -8 4 Z')); ctx.restore()
    if (labels) {
      ctx.font = '600 10px system-ui'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'
      const title = ellipsis(ctx, e.label, 150), w = ctx.measureText(title).width + 10
      ctx.fillStyle = '#232a3f'; ctx.fillRect(route.label.x - w / 2, route.label.y - 18, w, 15)
      ctx.fillStyle = color; ctx.fillText(title, route.label.x, route.label.y - 10)
    }
  }
  ctx.setLineDash([]); ctx.textAlign = 'left'; ctx.textBaseline = 'alphabetic'
}
function drawText(ctx: CanvasRenderingContext2D, note: Annotation, r: Rect) {
  const s = note.style, right = r.x + r.w - 7, left = r.x + 7, max = Math.max(1, right - left)
  ctx.save(); ctx.beginPath(); ctx.roundRect(r.x, r.y, r.w, r.h, 4); ctx.clip()
  if (s.background) { ctx.fillStyle = s.background; ctx.fillRect(r.x, r.y, r.w, r.h) }
  ctx.fillStyle = s.color; ctx.strokeStyle = s.color
  ctx.font = `${s.italic ? 'italic ' : ''}${s.bold ? '700 ' : ''}${s.size}px system-ui`
  ctx.textAlign = s.align; ctx.textBaseline = 'top'
  const x = s.align === 'right' ? right : s.align === 'center' ? (left + right) / 2 : left
  let y = r.y + 7
  const leading = s.size * 1.3
  const paint = (line: string) => {
    if (y + s.size > r.y + r.h) return
    ctx.fillText(line, x, y)
    if (s.underline && line) {
      const width = ctx.measureText(line).width
      const start = s.align === 'right' ? x - width : s.align === 'center' ? x - width / 2 : x
      ctx.lineWidth = 1; ctx.beginPath(); ctx.moveTo(start, y + s.size); ctx.lineTo(start + width, y + s.size); ctx.stroke()
    }
    y += leading
  }
  for (const paragraph of note.content.split(/\r?\n/)) {
    let line = ''
    for (const word of paragraph.split(/(\s+)/)) {
      if (y + s.size > r.y + r.h) break
      if (ctx.measureText(line + word).width <= max) { line += word; continue }
      if (line.trim()) paint(line.trimEnd())
      line = ''
      if (!word.trim()) continue
      if (ctx.measureText(word).width <= max) { line = word; continue }
      for (const char of word) {
        if (line && ctx.measureText(line + char).width > max) { paint(line); line = '' }
        line += char
      }
    }
    paint(line)
    if (y + s.size > r.y + r.h) break
  }
  ctx.restore()
}
function drawNotes(ctx: CanvasRenderingContext2D, project: Project, job: CaptureJob, area: Rect, options: CaptureOptions, onlyNotes?: Set<string>) {
  const notes = new Map(project.annotations.map(n => [n.id, n]))
  const frames = new Map(job.frames.map(f => [f.id, f]))
  for (const n of project.annotations) {
    if (n.anchor.elementSurface === 'prototype') continue
    if (onlyNotes && !onlyNotes.has(n.id)) continue
    const owner = screenOf(n, notes)
    if (owner ? !frames.has(owner) : !job.freeNotes) continue
    const r = noteRect(n, id => frames.get(id), notes)
    const onScreen = overlaps(r, area)
    if (onScreen && n.kind === 'text' && options.text) drawText(ctx, n, r)
    if (onScreen && n.kind === 'region' && options.regions) {
      ctx.strokeStyle = '#a795ff'; ctx.fillStyle = '#9a80fa26'; ctx.lineWidth = 1
      ctx.fillRect(r.x, r.y, r.w, r.h); ctx.setLineDash([4, 3]); ctx.strokeRect(r.x, r.y, r.w, r.h); ctx.setLineDash([])
    }
    if (options.markers && n.kind !== 'text' && overlaps(area, { x: r.x - 11, y: r.y - 11, w: 22, h: 22 })) {
      const fitReference = !!onlyNotes && !!job.area && !job.freeNotes
      const x = fitReference ? Math.min(area.x + area.w - 11, Math.max(area.x + 11, r.x)) : r.x
      const y = fitReference ? Math.min(area.y + area.h - 11, Math.max(area.y + 11, r.y)) : r.y
      ctx.fillStyle = n.resolved ? '#2e756d' : n.priority === 'critical' ? '#ac3850' : n.priority === 'high' ? '#8b4e4a' : '#534bab'
      ctx.beginPath(); ctx.arc(x, y, 10.5, 0, Math.PI * 2); ctx.fill(); ctx.strokeStyle = '#d4ccff'; ctx.lineWidth = 1; ctx.stroke()
      ctx.fillStyle = '#fff'; ctx.font = '800 10px system-ui'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'; ctx.fillText(String(n.number), x, y)
      ctx.textAlign = 'left'; ctx.textBaseline = 'alphabetic'
    }
  }
}

export async function renderCapture(project: Project, job: CaptureJob, options: CaptureOptions,
  args: { selected?: Set<string>; signal?: AbortSignal; images?: CaptureImages; preview?: boolean; onlyNotes?: Set<string> } = {}) {
  const { signal, selected, preview, onlyNotes } = args
  const area = captureBounds(job, options)
  const scale = preview ? Math.min(options.scale, 680 / area.w, 460 / area.h) : options.scale
  const { w, h, tooLarge } = captureSize(area, scale)
  if (tooLarge) throw Error(`“${job.label}” would be ${w.toLocaleString()} × ${h.toLocaleString()} px. Use a lower scale or capture smaller groups (maximum ${maxSide} px per side and 24 megapixels).`)
  const canvas = document.createElement('canvas')
  canvas.width = w; canvas.height = h
  const images = args.images ?? new CaptureImages()
  try {
    abort(signal)
    const ctx = canvas.getContext('2d')
    if (!ctx) throw Error('The browser could not allocate the export surface. Use a lower scale or a smaller capture.')
    const background = options.background || (options.format === 'jpeg' ? '#ffffff' : '')
    const light = background ? [1, 3, 5].reduce((sum, at) => sum + parseInt(background.slice(at, at + 2), 16), 0) / 3 > 142 : false
    if (background) { ctx.fillStyle = background; ctx.fillRect(0, 0, w, h) }
    ctx.setTransform(scale, 0, 0, scale, -area.x * scale, -area.y * scale)
    ctx.beginPath(); ctx.rect(area.x, area.y, area.w, area.h); ctx.clip()
    ctx.imageSmoothingQuality = 'high'
    if (options.grid) grid(ctx, area, project.spacing, scale, light)
    if (options.flows) drawFlows(ctx, job.frames, project.flow.labels)
    const scope = new Set(job.frames.map(f => f.id))
    const stack = project.frames.filter(f => scope.has(f.id)).sort((a, b) => Number(!!selected?.has(a.id)) - Number(!!selected?.has(b.id)))
    for (const [i, f] of stack.entries()) {
      await paintArtboard(ctx, f, images, signal)
      if (options.borders) { ctx.strokeStyle = '#575c72'; ctx.lineWidth = 1; ctx.strokeRect(f.x, f.y, f.w, f.h) }
      if (options.labels) {
        ctx.fillStyle = light ? '#343953' : '#d5d9eb'; ctx.font = '600 15px system-ui'
        ctx.fillText(ellipsis(ctx, f.name, f.w), f.x, f.y - 8)
      }
      if (options.selection && selected?.has(f.id)) {
        ctx.strokeStyle = '#748fff'; ctx.lineWidth = 2; ctx.strokeRect(f.x, f.y, f.w, f.h)
        ctx.fillStyle = '#e3e9ff'
        for (const x of [f.x, f.x + f.w]) for (const y of [f.y, f.y + f.h]) ctx.fillRect(x - 2.5, y - 2.5, 5, 5)
      }
      if (i % 4 === 3) { await yieldRender(); abort(signal) }
    }
    if (options.text || options.regions || options.markers) drawNotes(ctx, project, job, area, options, onlyNotes)
    abort(signal)
    const mime = `image/${preview ? 'png' : options.format}`
    const blob = await new Promise<Blob>((resolve, reject) => {
      canvas.toBlob(b => b?.type === mime ? resolve(b) : reject(Error(`The browser could not encode ${mime}. Select PNG or try a smaller capture.`)), mime, .93)
    })
    abort(signal)
    return blob
  } catch (error) {
    if (error instanceof DOMException && error.name === 'SecurityError')
      throw Error(`“${job.label}” contains an image that cannot be exported (cross-origin access denied). Upload a local copy instead.`)
    throw error
  } finally {
    canvas.width = canvas.height = 0
    if (!args.images) images.clear()
  }
}

export function manifestFor(project: Project, layout: Layout, entries: { job: CaptureJob; file: string; options: CaptureOptions }[], mode: CaptureMode | 'prompt') {
  const membership = (groups: Layout['rows']) => groups.map(g => ({
    index: g.index, name: g.name, manual: g.manual, frameIds: g.frames.map(f => f.id),
  }))
  const rows = new Map(layout.rows.flatMap(g => g.frames.map(f => [f.id, g.index] as const)))
  const columns = new Map(layout.columns.flatMap(g => g.frames.map(f => [f.id, g.index] as const)))
  const ids = new Set(entries.flatMap(({ job }) => job.frames.map(f => f.id)))
  return {
    project: project.app, exportedAt: new Date().toISOString(), mode, tolerance: project.capture.tolerance, screenCount: ids.size,
    layoutScreenCount: layout.frames.length, rows: membership(layout.rows), columns: membership(layout.columns),
    files: entries.map(({ job, file, options }) => {
      const area = captureBounds(job, options), { w, h } = captureSize(area, options.scale)
      return { file, label: job.label, row: job.row, column: job.column, worldBounds: area, format: options.format, scale: options.scale,
        width: w, height: h, options, frames: job.frames.map(f => ({ id: f.id, name: f.name,
          x: f.x, y: f.y, width: f.w, height: f.h, row: rows.get(f.id), column: columns.get(f.id) })) }
    }),
  }
}

export type CaptureEntry = { job: CaptureJob; file: string; options: CaptureOptions }
export async function captureArchive(project: Project, layout: Layout, entries: CaptureEntry[], mode: CaptureMode | 'prompt',
  args: { signal?: AbortSignal; selected?: Set<string>; onlyNotes?: Set<string>; prompt?: string; progress?: (done: number, total: number, label: string) => void } = {}) {
  const chunks: BlobPart[] = []
  let size = 0, zipError: Error | null = null
  const archive = new Zip((error, bytes) => {
    if (error) { zipError = error; return }
    if (!bytes) return
    size += bytes.byteLength
    if (size > maxArchive) { zipError = Error('This archive would exceed 180 MB. Use a smaller batch or lower resolution.'); return }
    chunks.push(bytes as Uint8Array<ArrayBuffer>)
  })
  const images = new CaptureImages()
  const used = new Set<string>()
  const add = (path: string, data: Uint8Array) => {
    if (used.has(path)) throw Error(`Duplicate archive path: ${path}`)
    used.add(path)
    const file = new ZipPassThrough(path); archive.add(file); file.push(data, true)
    if (zipError) throw zipError
  }
  try {
    const encoder = new TextEncoder()
    if (args.prompt !== undefined) add('prompt.md', encoder.encode(args.prompt))
    for (const [i, entry] of entries.entries()) {
      abort(args.signal)
      args.progress?.(i, entries.length, entry.job.label)
      const blob = await renderCapture(project, entry.job, entry.options, { ...args, images })
      abort(args.signal); add(entry.file, new Uint8Array(await blob.arrayBuffer()))
      await yieldRender()
    }
    abort(args.signal)
    add('manifest.json', encoder.encode(JSON.stringify(manifestFor(project, layout, entries, mode), null, 2)))
    archive.end()
    if (zipError) throw zipError
    args.progress?.(entries.length, entries.length, 'Complete')
    return new Blob(chunks, { type: 'application/zip' })
  } finally { images.clear(); archive.terminate(); chunks.length = 0 }
}
