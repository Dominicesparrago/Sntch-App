import { z } from 'zod'
import { newAnnotation, type Anchor, type Annotation } from './annotations'
import { anchorFor, manualElement, type AtlasElement, type ManualElement } from './elements'
import type { Audit, Change } from './changeLog'
import type { Operation } from './mcpContract'
import { id, parseProject, type Connection, type Project } from './model'

const geometry = z.strictObject({ x: z.number().min(-1e8).max(1e8), y: z.number().min(-1e8).max(1e8),
  w: z.number().min(40).max(16384), h: z.number().min(40).max(16384) })
export type Proposal = {
  id: string; title: string; projectId: string; sessionId: string; expectedRevision: number; changes: Change[];
  status: 'pending' | 'approved' | 'rejected' | 'applied'; revertedChange?: string; validated: true
}
const shape = ({ x, y, w, h }: { x: number; y: number; w: number; h: number }) => ({ x, y, w, h })
function current(project: Project, c: Pick<Change, 'kind' | 'id' | 'screenId'>) {
  if (c.kind === 'frame') {
    const f = project.frames.find(f => f.id === c.id)
    return f ? shape(f) : null
  }
  if (c.kind === 'element') return project.elements.find(e => e.id === c.id) ?? null
  if (c.kind === 'note') return project.annotations.find(n => n.id === c.id) ?? null
  return project.frames.find(f => f.id === c.screenId)?.connections.find(n => n.id === c.id) ?? null
}
const canonical = (o: unknown): string => {
  if (o === null || typeof o !== 'object') return JSON.stringify(o) ?? 'undefined'
  if (Array.isArray(o)) return `[${o.map(canonical).join(',')}]`
  return `{${Object.entries(o).filter(([, v]) => v !== undefined).sort(([a], [b]) => a.localeCompare(b))
    .map(([k, v]) => `${JSON.stringify(k)}:${canonical(v)}`).join(',')}}`
}
function put<T extends { id: string }>(list: T[], id: string, value: T | null): T[] {
  if (!value) return list.filter(x => x.id !== id)
  if (value.id !== id) throw Error('An edit cannot replace a record ID.')
  return list.some(x => x.id === id) ? list.map(x => x.id === id ? value : x) : [...list, value]
}
function apply(project: Project, c: Change) {
  if (canonical(current(project, c)) !== canonical(c.before)) throw Error('A target changed since this preview. Create a fresh proposal.')
  if (c.kind === 'frame') {
    const target = geometry.parse(c.after)
    return { ...project, frames: project.frames.map(f => f.id === c.id ? { ...f, ...target } : f) }
  }
  if (c.kind === 'element') return { ...project, elements: put(project.elements, c.id, c.after === null ? null : manualElement.parse(c.after)) }
  if (c.kind === 'note') return { ...project, annotations: put(project.annotations, c.id, c.after as Annotation | null) }
  return { ...project, frames: project.frames.map(f => f.id === c.screenId ? { ...f, connections: put(f.connections, c.id, c.after as Connection | null) } : f) }
}
export function planEdits(project: Project, operations: Operation[], elements: AtlasElement[]) {
  let next = project
  const changes: Change[] = []
  const now = new Date().toISOString()
  for (const o of operations) {
    let c: Change
    if (o.op === 'create_comment' || o.op === 'create_annotation') {
      const f = next.frames.find(f => f.id === o.screenId)
      const e = o.elementId ? [...next.elements, ...elements.filter(e => e.sourceType === 'dom')].find(e => e.id === o.elementId) : undefined
      if (!f || (o.elementId && (!e || e.screenId !== f.id))) throw Error('The note target does not exist on that screen.')
      if (next.annotations.length >= 10000) throw Error('Annotation limit reached.')
      let anchor: Anchor = e ? anchorFor(e) : { scope: 'screen', screenId: f.id, position: { x: .5, y: .5 } }
      if (o.op === 'create_annotation') anchor = { ...anchor, scope: 'area', position: { x: o.bounds.x, y: o.bounds.y }, region: o.bounds }
      const n = newAnnotation(id(), Math.max(0, ...next.annotations.map(n => n.number)) + 1, o.op === 'create_comment' ? 'comment' : 'region', anchor)
      c = { kind: 'note', id: n.id, before: null, after: { ...n, content: o.content, category: o.category ?? n.category, priority: o.priority ?? n.priority } }
    } else if (o.op === 'update_comment' || o.op === 'resolve_comment') {
      const n = next.annotations.find(n => n.id === o.noteId)
      if (!n || n.kind === 'text') throw Error('The requested comment or region annotation was not found.')
      const after = o.op === 'resolve_comment' ? { ...n, resolved: true,
        replies: o.verification ? [...n.replies, { id: id(), createdAt: now, content: `Verification: ${o.verification}`.slice(0, 20000) }] : n.replies } :
        { ...n, content: o.content ?? n.content, include: o.include ?? n.include, priority: o.priority ?? n.priority, category: o.category ?? n.category }
      c = { kind: 'note', id: n.id, before: n, after: { ...after, updatedAt: now } }
    } else if (o.op === 'frame_transform') {
      const f = next.frames.find(f => f.id === o.screenId)
      if (!f) throw Error('Screen not found.')
      c = { kind: 'frame', id: f.id, before: shape(f), after: { x: o.x ?? f.x, y: o.y ?? f.y, w: o.w ?? f.w, h: o.h ?? f.h } }
    } else if (o.op === 'manual_region') {
      const e = next.elements.find(e => e.id === o.elementId)
      if (!e) throw Error('Only manual regions can be changed with this tool. Use the mapped source for a live DOM element.')
      c = { kind: 'element', id: e.id, before: e, after: { ...e, bounds: o.bounds ?? e.bounds, name: o.name ?? e.name } satisfies ManualElement }
    } else {
      const f = next.frames.find(f => f.id === o.screenId)
      const flow = f?.connections.find(c => c.id === o.connectionId)
      if (!f || !flow || !next.frames.some(f => f.id === o.targetScreenId) || !['navigate', 'switch-tab', 'open-modal'].includes(flow.action))
        throw Error('Only a target-bearing navigation connection can be redirected.')
      if (flow.status === 'verified') throw Error('Verified live-prototype routing is source-defined. Update the actual code using its normal workflow.')
      c = { kind: 'flow', id: flow.id, screenId: f.id, before: flow, after: { ...flow, to: o.targetScreenId, status: 'manual' } }
    }
    if (canonical(c.before) !== canonical(c.after)) { next = apply(next, c); changes.push(c) }
  }
  if (!changes.length) throw Error('The proposal would not change anything.')
  parseProject(next)
  return changes
}
export function revertPlan(project: Project, audit: Audit) {
  const changes = [...audit.changes].reverse().map(c => ({ ...c, before: c.after, after: c.before }))
  parseProject(changes.reduce(apply, project))
  return changes
}
export function commitProposal(project: Project, p: Proposal) {
  const audit: Audit = { id: p.id, title: p.title, at: new Date().toISOString(), changes: p.changes, revertedChange: p.revertedChange }
  const edit = p.changes.reduce(apply, project)
  return parseProject({ ...edit, audit: [...project.audit.slice(-99), audit] })
}
