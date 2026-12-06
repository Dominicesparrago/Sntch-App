import type { Frame, Rect } from './model'

export const categories = {
  general: 'General Instruction', 'ui-change': 'UI Change Request', feature: 'Feature Request',
  bug: 'Bug Report', design: 'Design Feedback', 'developer-note': 'Developer Note',
  'visual-bug': 'Visual Bug', 'functional-bug': 'Functional Bug', alignment: 'Alignment Issue', typography: 'Typography Issue',
  accessibility: 'Accessibility Issue', navigation: 'Navigation Issue', 'missing-functionality': 'Missing Functionality',
  animation: 'Animation Issue', improvement: 'General Improvement',
} as const
export type NoteCategory = keyof typeof categories
export const priorities = ['low', 'medium', 'high', 'critical'] as const
export type Priority = typeof priorities[number]
export type NoteKind = 'text' | 'comment' | 'region'
export type Point = { x: number; y: number }
export type Anchor = {
  scope: 'global' | 'screen' | 'element' | 'area' | 'text'
  position: Point
  screenId?: string; element?: string; elementId?: string; textId?: string; imageAspect?: number
  region?: Rect; formerTarget?: string
  elementBounds?: Rect; elementSurface?: 'prototype'; sourceFile?: string
}
export type TextStyle = {
  size: number; color: string; background: string; bold: boolean; italic: boolean; underline: boolean
  align: 'left' | 'center' | 'right'; w: number; h: number
}
export type Reply = { id: string; content: string; createdAt: string }
export type Annotation = {
  id: string; number: number; kind: NoteKind; anchor: Anchor; content: string
  category: NoteCategory; priority: Priority; include: boolean; resolved: boolean; style: TextStyle
  replies: Reply[]; createdAt: string; updatedAt: string
}
export type PromptVersion = {
  id: string; title: string; text: string; final: boolean; createdAt: string;
  instructionCount: number; screenIds: string[]; needsReview?: boolean; references?: Record<string, string>
}
export const defaultStyle: TextStyle = {
  size: 18, color: '#e8edff', background: '', bold: false, italic: false, underline: false, align: 'left', w: 270, h: 112,
}
export function newAnnotation(id: string, number: number, kind: NoteKind, anchor: Anchor): Annotation {
  const date = new Date().toISOString()
  return { id, number, kind, anchor, content: '', category: 'general', priority: 'medium', include: true,
    resolved: false, style: defaultStyle, replies: [], createdAt: date, updatedAt: date }
}
export const clampUnit = (n: number) => Math.max(0, Math.min(1, n))
export function imageBox(frame: Rect, ratio?: number): Rect {
  if (!ratio) return frame
  const w = Math.min(frame.w, frame.h * ratio), h = w / ratio
  return { x: frame.x + (frame.w - w) / 2, y: frame.y + (frame.h - h) / 2, w, h }
}
export const relative = (p: Point, b: Rect): Point => ({ x: clampUnit((p.x - b.x) / b.w), y: clampUnit((p.y - b.y) / b.h) })
export const absolute = (p: Point, b: Rect): Point => ({ x: b.x + p.x * b.w, y: b.y + p.y * b.h })
export const rectBetween = (a: Point, b: Point): Rect => ({ x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.abs(a.x - b.x), h: Math.abs(a.y - b.y) })
export const textParent = (note: Annotation, notes: Map<string, Annotation>) => note.anchor.textId ? notes.get(note.anchor.textId) : undefined
export const screenOf = (note: Annotation, notes: Map<string, Annotation>) => note.anchor.screenId ?? textParent(note, notes)?.anchor.screenId
export const isGlobal = (note: Annotation, notes: Map<string, Annotation>) => note.anchor.scope === 'global' || textParent(note, notes)?.anchor.scope === 'global'
export function noteRect(note: Annotation, frame: (id: string) => Rect | undefined, notes: Map<string, Annotation>): Rect {
  const a = note.anchor
  const parent = textParent(note, notes)
  const attached = a.screenId ? frame(a.screenId) : undefined
  const base = attached ? imageBox(attached, a.imageAspect) : parent ? noteRect(parent, frame, new Map()) : undefined
  if (a.region) {
    if (!base) return a.region
    return { ...absolute(a.region, base), w: a.region.w * base.w, h: a.region.h * base.h }
  }
  const pos = base ? absolute(a.position, base) : a.position
  return { ...pos, w: note.kind === 'text' ? note.style.w : 1, h: note.kind === 'text' ? note.style.h : 1 }
}
export function detachNotes(notes: Annotation[], frames: Frame[], removedFrames: Set<string>, removedText = '') {
  const byId = new Map(notes.map(n => [n.id, n])), byFrame = new Map(frames.map(f => [f.id, f]))
  return notes.map(n => {
    if ((!n.anchor.screenId || !removedFrames.has(n.anchor.screenId)) && !(removedText && n.anchor.textId === removedText)) return n
    const rect = noteRect(n, id => byFrame.get(id), byId)
    const formerTarget = n.anchor.screenId ? byFrame.get(n.anchor.screenId)?.name ?? n.anchor.screenId : `Text #${byId.get(removedText)?.number ?? '?'}`
    return { ...n, anchor: { scope: 'area' as const, position: { x: rect.x, y: rect.y }, formerTarget,
      ...(n.kind === 'region' ? { region: rect } : {}) } }
  })
}

const enumValue = (v: unknown, options: readonly string[]) => typeof v === 'string' && options.includes(v)
const bounded = (v: unknown, min: number, max: number) => typeof v === 'number' && Number.isFinite(v) && v >= min && v <= max
const str = (v: unknown, max: number, empty = false): v is string => typeof v === 'string' && v.length <= max && (empty || !!v.trim())
const color = (v: unknown) => typeof v === 'string' && /^#[0-9a-f]{6}$/i.test(v)
const timestamp = (v: unknown) => str(v, 40) && Number.isFinite(Date.parse(v))
export function parseNotes(raw: unknown, frames: Set<string>): Annotation[] {
  if (raw === undefined) return []
  if (!Array.isArray(raw) || raw.length > 10000) throw Error('Invalid annotations.')
  const ids = new Set<string>(), numbers = new Set<number>()
  for (const n of raw as Annotation[]) {
    const a = n?.anchor, s = n?.style, relativeAnchor = !!(a?.screenId || a?.textId)
    const point = (p: Point) => p && bounded(p.x, relativeAnchor ? 0 : -1e8, relativeAnchor ? 1 : 1e8) &&
      bounded(p.y, relativeAnchor ? 0 : -1e8, relativeAnchor ? 1 : 1e8)
    if (!n || !str(n.id, 2000) || ids.has(n.id) || !Number.isInteger(n.number) || !bounded(n.number, 1, 1e9) ||
        numbers.has(n.number) || !enumValue(n.kind, ['text', 'comment', 'region']) || !str(n.content, 20000) ||
        !enumValue(n.category, Object.keys(categories)) || !enumValue(n.priority, priorities) ||
        typeof n.include !== 'boolean' || typeof n.resolved !== 'boolean' || !timestamp(n.createdAt) || !timestamp(n.updatedAt) ||
        !a || !enumValue(a.scope, ['global', 'screen', 'element', 'area', 'text']) || !point(a.position) ||
        [a.screenId, a.textId, a.elementId, a.element, a.formerTarget, a.sourceFile].some(item => item !== undefined && !str(item, 2000)) ||
        (a.elementSurface !== undefined && a.elementSurface !== 'prototype') ||
        (a.elementBounds !== undefined && (!a.elementBounds || !bounded(a.elementBounds.x, -100, 100) ||
          !bounded(a.elementBounds.y, -100, 100) || !bounded(a.elementBounds.w, 0, 100) || !bounded(a.elementBounds.h, 0, 100))) ||
        (a.scope === 'element' && (!a.screenId || !a.element)) || (a.scope === 'screen' && !a.screenId) ||
        (a.scope === 'text' && !a.textId) || (a.textId && n.kind !== 'comment') ||
        (a.imageAspect !== undefined && !bounded(a.imageAspect, .00001, 100000)) ||
        (n.kind === 'region' && (!a.region || !point(a.region) ||
          !bounded(a.region.w, .000001, relativeAnchor ? 1 : 1e8) || !bounded(a.region.h, .000001, relativeAnchor ? 1 : 1e8) ||
          (relativeAnchor && (a.region.x + a.region.w > 1.000001 || a.region.y + a.region.h > 1.000001)))) ||
        (n.kind !== 'region' && a.region !== undefined) ||
        !s || !bounded(s.w, 70, 6000) || !bounded(s.h, 42, 6000) || !bounded(s.size, 8, 240) || !color(s.color) ||
        !(s.background === '' || color(s.background)) || !enumValue(s.align, ['left', 'right', 'center']) ||
        ![s.bold, s.italic, s.underline].every(x => typeof x === 'boolean') ||
        !Array.isArray(n.replies) || n.replies.length > 1000 || n.replies.some(r =>
          !r || !str(r.id, 2000) || !str(r.content, 20000) || !timestamp(r.createdAt))) throw Error('A note or annotation has invalid data.')
    ids.add(n.id); numbers.add(n.number)
  }
  const texts = new Set((raw as Annotation[]).filter(n => n.kind === 'text').map(n => n.id))
  return (raw as Annotation[]).map(n => n.anchor.screenId && !frames.has(n.anchor.screenId) || n.anchor.textId && !texts.has(n.anchor.textId) ?
    { ...n, anchor: { scope: 'area', position: n.anchor.position, region: n.anchor.region,
      formerTarget: n.anchor.formerTarget ?? n.anchor.screenId ?? n.anchor.textId } } : n)
}
export function parseVersions(raw: unknown): PromptVersion[] {
  if (raw === undefined) return []
  if (!Array.isArray(raw) || raw.length > 500 || raw.some(v => !v || !str(v.id, 2000) || !str(v.title, 150) || !str(v.text, 5_000_000) ||
      typeof v.final !== 'boolean' || !timestamp(v.createdAt) || !Number.isInteger(v.instructionCount) || !bounded(v.instructionCount, 0, 10000) ||
      !Array.isArray(v.screenIds) || v.screenIds.some((id: unknown) => !str(id, 2000)) ||
      (v.needsReview !== undefined && typeof v.needsReview !== 'boolean') ||
      (v.references !== undefined && (!v.references || typeof v.references !== 'object' || Array.isArray(v.references) ||
        Object.values(v.references).some(value => typeof value !== 'string' || !/^references\/\d+-[a-z0-9-]+\.png$/.test(value)))))) throw Error('Invalid prompt versions.')
  if (new Set(raw.map(v => v.id)).size !== raw.length) throw Error('Duplicate prompt version IDs.')
  return raw as PromptVersion[]
}
