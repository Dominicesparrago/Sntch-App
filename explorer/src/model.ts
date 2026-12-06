import { parseNotes, parseVersions, type Annotation, type PromptVersion } from './annotations'
import { captureDefaults, parseCaptureSettings, type CaptureSettings } from './captureLayout'
import { readManualElements, type ManualElement } from './elements'
import { readAudit, type Audit } from './changeLog'

export type View = { x: number; y: number; z: number }
export type Rect = { x: number; y: number; w: number; h: number }
export type Status = 'verified' | 'reference' | 'inferred' | 'generated'
export const flowActions = {
  navigate: 'Navigate to screen', 'open-modal': 'Open modal', 'close-modal': 'Close modal',
  'go-back': 'Go back', 'open-url': 'Open external URL', 'switch-tab': 'Switch tab',
} as const
export type Action = keyof typeof flowActions
export type FlowStatus = 'verified' | 'inferred' | 'manual'
export type Trigger = 'click' | 'double-click' | 'hover'
export type LineStyle = 'curved' | 'orthogonal'
export type Connection = {
  id: string; to?: string; label: string; hotspot?: Rect; sourceElement?: string; sourceElementId?: string
  action: Action; trigger: Trigger; status: FlowStatus; style: LineStyle; category: string
  url?: string; evidence?: string; approved?: boolean; imageAspect?: number
}
export type Edge = Connection & { from: string }
export type FlowMode = 'hidden' | 'all' | 'screen' | 'element'
export type FlowSettings = {
  mode: FlowMode; direction: 'both' | 'incoming' | 'outgoing'; status: 'any' | FlowStatus;
  category: string; labels: boolean; follow: boolean
}
export const flowDefaults: FlowSettings = { mode: 'hidden', direction: 'both', status: 'any', category: '', labels: true, follow: true }
export const targeted = (action: Action) => action === 'navigate' || action === 'open-modal' || action === 'switch-tab'
export const safeUrl = (s: string) => {
  try { const u = new URL(s); return /^https?:$/.test(u.protocol) && !u.username && !u.password ? u.href : null }
  catch { return null }
}
export type Frame = Rect & {
  id: string; name: string; category: string; status: Status; source: string; image: string
  hidden: boolean; lockedRatio: boolean; group?: string; route?: string; connections: Connection[]
}
export type Project = {
  version: 1; app: string; frames: Frame[]; view: View; grid: boolean; snap: boolean;
  spacing: number; guides: boolean; columns: number; flow: FlowSettings; singleKeys: boolean
  annotations: Annotation[]; promptVersions: PromptVersion[]; showAnnotations: boolean; capture: CaptureSettings
  projectId: string; elements: ManualElement[]; audit: Audit[]
}
export const statusLabel: Record<Status, string> = {
  verified: 'Verified render', reference: 'Supplied reference', inferred: 'Reconstruction', generated: 'AI approximation',
}
export const id = () => crypto.randomUUID?.() ?? Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, '0')).join('')
export function makeConnection(label: string, to?: string, extra: Partial<Connection> = {}): Connection {
  return { id: id(), label, to, action: 'navigate', trigger: 'click', status: 'manual', style: 'curved', category: 'Navigation', ...extra }
}
export const blank = (app = 'Untitled'): Project => ({
  version: 1, app, frames: [], view: { x: 56, y: 65, z: 1 }, grid: true, snap: false,
  spacing: 24, guides: true, columns: 5, flow: flowDefaults, singleKeys: true,
  annotations: [], promptVersions: [], showAnnotations: true, capture: captureDefaults, projectId: id(), elements: [], audit: [],
})
export const clamp = (n: number, low: number, high: number) => Math.min(high, Math.max(low, n))
export const zoomAt = (v: View, x: number, y: number, z: number): View => {
  z = clamp(z, .04, 4)
  return { x: x - (x - v.x) * z / v.z, y: y - (y - v.y) * z / v.z, z }
}
export function bounds(frames: Rect[]): Rect | null {
  if (!frames.length) return null
  let x = Infinity, y = Infinity, right = -Infinity, bottom = -Infinity
  for (const f of frames) {
    x = Math.min(x, f.x); y = Math.min(y, f.y); right = Math.max(right, f.x + f.w); bottom = Math.max(bottom, f.y + f.h)
  }
  return { x, y, w: right - x, h: bottom - y }
}
export const overlaps = (a: Rect, b: Rect) => a.x <= b.x + b.w && a.x + a.w >= b.x && a.y <= b.y + b.h && a.y + a.h >= b.y
export function fit(frames: Rect[], w: number, h: number, max = 1.25): View | null {
  const b = bounds(frames)
  if (!b || !w || !h) return null
  const z = clamp(Math.min((w - 80) / b.w, (h - 115) / b.h), .04, max)
  return { x: (w - b.w * z) / 2 - b.x * z, y: (h - b.h * z) / 2 - b.y * z, z }
}
export function arrange(frames: Frame[], columns: number): Frame[] {
  let x = 0, y = 0, row = 0
  return frames.map((f, i) => {
    if (i % columns === 0) { if (i) y += row + 94; x = 0; row = 0 }
    const next = { ...f, x, y }
    x += f.w + 66
    row = Math.max(row, f.h)
    return next
  })
}
const imagePattern = /^data:image\/(?:png|jpeg|webp|gif|avif|svg\+xml);(?:base64|charset=utf-8),/i
const assets = import.meta.glob<string>('./assets/sntch/*.webp', { eager: true, query: '?url', import: 'default' })
export const assetUrl = (image: string) => image.startsWith('sntch:') ? assets[`./assets/sntch/${image.slice(6)}.webp`] : image
export function parseProject(value: unknown): Project {
  if (!value || typeof value !== 'object') throw Error('This is not a workspace JSON file.')
  const p = value as Project
  const number = (n: unknown, low: number, high: number): n is number =>
    typeof n === 'number' && Number.isFinite(n) && n >= low && n <= high
  const text = (v: unknown): v is string => typeof v === 'string' && v.trim().length > 0 && v.length < 2048
  if (p.version !== 1 || !text(p.app) || !Array.isArray(p.frames) || p.frames.length > 3000 ||
      !p.view || !number(p.view.x, -1e9, 1e9) || !number(p.view.y, -1e9, 1e9) || !number(p.view.z, .04, 4) ||
      !number(p.spacing, 4, 200) || !Number.isInteger(p.columns) || !number(p.columns, 1, 20) ||
      ![p.grid, p.snap, p.guides].every(v => typeof v === 'boolean')) throw Error('Unsupported or invalid workspace settings.')
  const ids = new Set<string>()
  const edgeIds = new Set<string>()
  const oldLinks = p.flow === undefined
  const settings = { ...flowDefaults, ...p.flow }
  if (!['hidden', 'all', 'screen', 'element'].includes(settings.mode) ||
      !['both', 'incoming', 'outgoing'].includes(settings.direction) ||
      !['any', 'verified', 'inferred', 'manual'].includes(settings.status) ||
      typeof settings.category !== 'string' || typeof settings.labels !== 'boolean' || typeof settings.follow !== 'boolean' ||
      (p.singleKeys !== undefined && typeof p.singleKeys !== 'boolean')) throw Error('Invalid page flow or shortcut settings.')
  const validRect = (r: Rect) => r && number(r.x, 0, 1) && number(r.y, 0, 1) && number(r.w, .002, 1) && number(r.h, .002, 1) &&
    r.x + r.w <= 1.000001 && r.y + r.h <= 1.000001
  for (const f of p.frames) {
    if (!f || ![f.id, f.name, f.category, f.source].every(text) || ids.has(f.id) ||
        !Object.hasOwn(statusLabel, f.status) || !number(f.x, -1e8, 1e8) || !number(f.y, -1e8, 1e8) ||
        !number(f.w, 40, 16384) || !number(f.h, 40, 16384) || typeof f.image !== 'string' ||
        !(imagePattern.test(f.image) || (f.image.startsWith('sntch:') && assetUrl(f.image))) ||
        typeof f.hidden !== 'boolean' || typeof f.lockedRatio !== 'boolean' ||
        (f.group !== undefined && !text(f.group)) || (f.route !== undefined && !text(f.route)) ||
        !Array.isArray(f.connections) || f.connections.some(c => !c || !text(c.label) ||
          (c.hotspot !== undefined && !validRect(c.hotspot))))
      throw Error('A screen in this workspace has invalid data.')
    ids.add(f.id)
  }
  const frames = p.frames.map(f => ({ ...f, connections: f.connections.map((c, i) => {
    const legacy = oldLinks && c.id === undefined
    const next = legacy ? makeConnection(c.label, c.to, {
      id: `legacy:${JSON.stringify([f.id, i])}`, hotspot: c.hotspot,
      status: f.route && f.image.startsWith('sntch:') && !c.hotspot ? 'inferred' : 'manual',
      ...(c.hotspot ? { sourceElement: c.label, sourceElementId: `legacy-element:${JSON.stringify([f.id, i])}` } : {}),
    }) : c
    if (!text(next.id) || edgeIds.has(next.id) || !Object.hasOwn(flowActions, next.action) || !text(next.category) ||
        !['click', 'double-click', 'hover'].includes(next.trigger) || !['verified', 'inferred', 'manual'].includes(next.status) ||
        !['curved', 'orthogonal'].includes(next.style) || (targeted(next.action) && !next.to &&
          !(next.action === 'open-modal' && next.status === 'verified' && next.evidence)) ||
        (next.to !== undefined && !ids.has(next.to)) ||
        (next.action === 'open-url' && (typeof next.url !== 'string' || !safeUrl(next.url) || next.trigger !== 'click')) ||
        [next.sourceElement, next.sourceElementId, next.evidence].some(v => v !== undefined && !text(v)) ||
        (next.imageAspect !== undefined && !number(next.imageAspect, .00001, 100000)) ||
        (next.approved !== undefined && typeof next.approved !== 'boolean'))
      throw Error('A page flow connection is invalid or points to a missing screen.')
    edgeIds.add(next.id)
    return next
  }) }))
  if (p.showAnnotations !== undefined && typeof p.showAnnotations !== 'boolean') throw Error('Invalid annotation visibility.')
  return { ...p, flow: settings, singleKeys: p.singleKeys ?? true, frames,
    annotations: parseNotes(p.annotations, ids), promptVersions: parseVersions(p.promptVersions), showAnnotations: p.showAnnotations ?? true,
    capture: parseCaptureSettings(p.capture), elements: readManualElements(p.elements, frames), projectId: text(p.projectId) ? p.projectId : id(),
    audit: readAudit(p.audit) }
}
export function makeFrame(name: string, image: string, source: string, size: { w: number; h: number }, extras: Partial<Frame> = {}): Frame {
  return { id: id(), name, category: 'Imported screens', status: 'reference', source, image, x: 0, y: 0,
    ...size, hidden: false, lockedRatio: true, connections: [], ...extras }
}
