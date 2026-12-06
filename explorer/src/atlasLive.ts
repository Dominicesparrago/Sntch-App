import { noteRect, screenOf } from './annotations'
import { analyze } from './atlasDiagnostics'
import { detectLayout, groupJob, type CaptureJob } from './captureLayout'
import { captureBounds, captureOptions, renderCapture } from './captureRender'
import { elementRect, type AtlasElement } from './elements'
import { graph } from './flow'
import { bounds, overlaps, type Frame, type Project, type Rect } from './model'
import type { DomCapture } from './Prototype'

export type Live = {
  project: Project; selected: string[]; elementIds: string[]; elements: AtlasElement[];
  prototype: boolean; viewport: { w: number; h: number }; liveCapture: DomCapture | null
}
const cleanSource = (value: string) => {
  if (!/^https?:\/\//i.test(value)) return value
  try { const u = new URL(value); return `${u.origin}${u.pathname}` } catch { return 'External reference' }
}
const string = (input: Record<string, unknown>, key: string) => typeof input[key] === 'string' ? input[key] as string : undefined
export const pageOf = <T>(items: T[], input: Record<string, unknown>) => {
  const offset = Number(input.offset ?? 0), limit = Number(input.limit ?? 40)
  return { items: items.slice(offset, offset + limit), total: items.length, offset, nextOffset: offset + limit < items.length ? offset + limit : null }
}
export function canvasArea(live: Live): Rect | null {
  const { w, h } = live.viewport, { x, y, z } = live.project.view
  return w > 0 && h > 0 ? { x: -x / z, y: -y / z, w: w / z, h: h / z } : null
}
const visible = (live: Live) => {
  if (live.prototype) return live.project.frames.filter(f => live.selected.includes(f.id))
  const a = canvasArea(live)
  return a ? live.project.frames.filter(f => !f.hidden && overlaps(a, f)) : []
}
const element = (live: Live, id?: string) => {
  const e = live.elements.find(e => e.id === id)
  if (!e) throw Error('Element not found. Use atlas_list_elements to obtain a current ID.')
  return e
}
const frame = (live: Live, id?: string) => {
  const f = live.project.frames.find(f => f.id === id)
  if (!f) throw Error('Screen not found. Use atlas_list_screens to obtain a current ID.')
  return f
}
const flowsFor = (live: Live, id?: string, e?: AtlasElement, edges = graph(live.project.frames)) => edges
  .filter(c => (!id || c.from === id || c.to === id) &&
    (!e || c.from === e.screenId && (c.sourceElementId === e.id ||
      (e.sourceType === 'dom' && c.sourceElement === e.name && c.trigger === 'click'))))
  .map(c => ({ ...c, url: c.url ? cleanSource(c.url) : undefined,
    sourceScreenId: c.from, targetScreenId: c.to, verificationStatus: c.status,
    elementAssociation: e ? c.sourceElementId === e.id ? 'explicit-id' : 'label-match-only' : undefined }))
const elementOutput = (live: Live, e: AtlasElement) => ({
  ...e, DOMActive: e.sourceType === 'dom' ? live.prototype && !!live.liveCapture && live.selected.includes(e.screenId) : undefined,
  boundsUnits: e.sourceType === 'dom' ? 'normalized live prototype surface' : 'normalized artboard reference image',
})

export function liveRead(method: string, live: Live, input: Record<string, unknown>) {
  const { project, selected, elementIds, elements } = live
  const pageId = string(input, 'pageId'), screenId = string(input, 'screenId')
  if (pageId && screenId && pageId !== screenId) throw Error('pageId and screenId must refer to the same page.')
  const frameId = pageId ?? screenId, elementId = string(input, 'elementId')
  const notes = new Map(project.annotations.map(n => [n.id, n]))
  const counts = new Map<string, number>()
  for (const n of project.annotations) {
    const key = screenOf(n, notes)
    if (key) counts.set(key, (counts.get(key) ?? 0) + 1)
  }
  const screen = (f: Frame) => ({
    id: f.id, name: f.name, x: f.x, y: f.y, width: f.w, height: f.h, visible: !f.hidden,
    screenType: f.category, sourceType: f.status, sourceReference: cleanSource(f.source),
    comments: counts.get(f.id) ?? 0, flows: f.connections.length, snapshot: true,
    bundledDemoRoute: f.image.startsWith('sntch:') ? f.route : undefined,
  })
  const workspace = () => ({
    projectName: project.app, totalScreens: project.frames.length, selectedScreenIds: selected, selectedElementIds: elementIds,
    viewport: live.prototype ? null : canvasArea(live), viewportCssPixels: live.viewport, zoom: project.view.z, pan: { x: project.view.x, y: project.view.y },
    canvasBounds: bounds(project.frames), surface: live.prototype ? 'prototype' : 'canvas',
  })
  const briefElement = (e: AtlasElement) => ({
    id: e.id, name: e.name, type: e.type, sourceType: e.sourceType, parentId: e.parentId, bounds: e.bounds,
    ...(e.sourceType === 'dom' ? { DOMActive: elementOutput(live, e).DOMActive, sampledAt: e.sampledAt } : {}),
  })
  const commentScreen = (n: (typeof project.annotations)[number]) => screenOf(n, notes)
  const eligible = (n: (typeof project.annotations)[number]) => (!frameId || commentScreen(n) === frameId) &&
    (!elementId || n.anchor.elementId === elementId) &&
    (!input.priority || n.priority === input.priority) && (!input.category || n.category === input.category) &&
    (typeof input.resolved !== 'boolean' || (n.kind !== 'text' && n.resolved === input.resolved))
  const compactNote = (n: (typeof project.annotations)[number]) => {
    const { replies, ...item } = n
    return { ...item, content: n.content.slice(0, 1000), truncated: n.content.length > 1000 || replies.length > 0, replyCount: replies.length }
  }
  const knownPages = new Set(project.frames.map(f => f.id))
  const connections = (id?: string, e?: AtlasElement) => flowsFor(live, id, e).map(c => ({
    ...c, destinationStatus: c.to && knownPages.has(c.to) ? 'mapped-page' :
      c.to ? 'missing-page' : c.url ? 'external-url-unchecked' :
        ['navigate', 'switch-tab', 'open-modal', 'external'].includes(c.action) ? 'unresolved' : 'not-required',
  }))
  switch (method) {
    case 'atlas_get_workspace': return workspace()
    case 'atlas_get_current_frame': {
      const f = project.frames.find(candidate => candidate.id === selected.at(-1))
      return { frame: f ? screen(f) : null, selectedScreenIds: selected, surface: workspace().surface }
    }
    case 'atlas_list_pages':
    case 'atlas_list_screens': return pageOf(project.frames.map(screen), input)
    case 'atlas_get_page':
    case 'atlas_get_screen': {
      const f = frame(live, frameId)
      return { ...screen(f), elementCount: elements.filter(e => e.screenId === f.id).length,
        selected: selected.includes(f.id), screenshotTool: 'atlas_capture_screen' }
    }
    case 'atlas_get_selected_element': return { items: elementIds.flatMap(id => {
      const e = elements.find(el => el.id === id)
      return e ? [elementOutput(live, e)] : []
    }), missingIds: elementIds.filter(id => !elements.some(e => e.id === id)) }
    case 'atlas_list_elements': {
      const f = frame(live, frameId)
      return pageOf(elements.filter(e => e.screenId === f.id).map(e => elementOutput(live, e)), input)
    }
    case 'atlas_get_element': {
      const e = element(live, elementId), p = elements.find(el => el.id === e.parentId)
      return { element: elementOutput(live, e), parent: p ? elementOutput(live, p) : null,
        siblings: elements.filter(el => el.screenId === e.screenId && el.id !== e.id && el.parentId === e.parentId)
          .slice(0, 30).map(el => ({ id: el.id, name: el.name, bounds: el.bounds })),
        commentIds: project.annotations.filter(n => n.anchor.elementId === e.id).map(n => n.id),
        connections: flowsFor(live, e.screenId, e).slice(0, 40) }
    }
    case 'atlas_get_element_bounds': {
      const e = element(live, elementId), f = frame(live, e.screenId)
      const { x, y, w, h } = e.bounds
      return { ...briefElement(e), pageId: f.id,
        rectangle: e.sourceType === 'dom' ? { x: x * e.surface.w, y: y * e.surface.h, w: w * e.surface.w, h: h * e.surface.h } : elementRect(e, f),
        units: e.sourceType === 'dom' ? 'prototype CSS pixels' : 'canvas world units' }
    }
    case 'atlas_get_element_relationships': {
      const e = element(live, elementId), p = elements.find(el => el.id === e.parentId)
      return { element: briefElement(e), parent: p ? briefElement(p) : null,
        children: pageOf(elements.filter(el => el.parentId === e.id && el.screenId === e.screenId).map(briefElement), input),
        connections: pageOf(connections(e.screenId, e), input) }
    }
    case 'atlas_get_comment': {
      const n = notes.get(String(input.commentId))
      if (!n) throw Error('Comment or annotation not found.')
      const f = project.frames.find(f => f.id === commentScreen(n)), e = elements.find(e => e.id === n.anchor.elementId)
      return { comment: n, page: f ? screen(f) : null, element: e ? elementOutput(live, e) : null,
        connections: e ? connections(e.screenId, e).slice(0, 12) : [],
        capture: e ? { tool: 'atlas_capture_element', elementId: e.id, available: e.sourceType === 'manual-region' || elementOutput(live, e).DOMActive } :
          n.anchor.region && n.anchor.elementSurface !== 'prototype' ? { tool: 'atlas_capture_region', bounds: noteRect(n, id => project.frames.find(f => f.id === id), notes), available: true } :
          f ? { tool: 'atlas_capture_page', pageId: f.id, surface: 'artboard', available: true } :
          null }
    }
    case 'atlas_list_comments':
    case 'atlas_get_comments_by_page':
    case 'atlas_get_comments_by_element':
    case 'atlas_get_workspace_annotations': {
      if (frameId) frame(live, frameId)
      return pageOf(project.annotations.filter(n => eligible(n) &&
        (method === 'atlas_get_workspace_annotations' ? n.kind !== 'comment' : n.kind === 'comment')).map(compactNote), input)
    }
    case 'atlas_get_comments': return pageOf(project.annotations.filter(eligible), input)
    case 'atlas_get_page_connections': return pageOf(connections(frame(live, frameId).id), input)
    case 'atlas_get_navigation_graph': return pageOf(connections(), input)
    case 'atlas_get_interaction_targets': {
      const f = frame(live, frameId)
      const declared = connections(f.id).filter(c => c.from === f.id).map(c => ({ ...c, evidence: 'declared-page-flow' }))
      const observed = elements.flatMap(e => e.screenId === f.id && e.sourceType === 'dom' && (e.action || e.toRoute) ?
        [{ elementId: e.id, name: e.name, action: e.action, declaredRoute: e.toRoute, url: e.url,
          disabled: e.disabled, sampledAt: e.sampledAt, active: elementOutput(live, e).DOMActive,
          matchingPageIds: e.toRoute ? project.frames.filter(p => p.route === e.toRoute && p.image.startsWith('sntch:')).map(p => p.id).slice(0, 12) : [],
          evidence: 'sampled-dom-metadata', runtimeVerified: false }] : [])
      return pageOf<Record<string, unknown>>([...declared, ...observed], input)
    }
    case 'atlas_get_page_context': {
      const ids = [...new Set(input.pageIds as string[])], limit = Number(input.itemsPerPage)
      const edges = graph(project.frames)
      return { pages: ids.map(id => {
        const f = frame(live, id)
        const related = project.annotations.filter(n => commentScreen(n) === id)
        return { page: screen(f),
          elements: pageOf(elements.filter(e => e.screenId === id).map(briefElement), { limit }),
          comments: pageOf(related.filter(n => n.kind === 'comment').map(compactNote), { limit }),
          annotations: pageOf(related.filter(n => n.kind !== 'comment').map(compactNote), { limit }),
          connections: pageOf(flowsFor(live, id, undefined, edges).map(c => ({
            id: c.id, from: c.from, to: c.to, label: c.label, status: c.status, action: c.action, sourceElementId: c.sourceElementId,
          })), { limit }) }
      }) }
    }
    case 'atlas_get_page_flows': return pageOf(flowsFor(live, frameId, elementId ? element(live, elementId) : undefined), input)
    case 'atlas_get_viewport':
    case 'atlas_get_current_view': return { ...workspace(), visibleScreens: pageOf(visible(live).map(screen), input) }
    case 'atlas_get_workspace_overview': {
      const grid = detectLayout(project.frames, project.capture)
      const group = (list: typeof grid.rows) => list.map(g => ({ index: g.index, name: g.name, frameIds: g.frames.map(f => f.id) }))
      return { ...workspace(), frames: pageOf(project.frames.map(screen), input), rows: group(grid.rows), columns: group(grid.columns) }
    }
    case 'atlas_get_change_history': return pageOf([...project.audit].reverse(), input)
    case 'atlas_analyze': {
      const scope = string(input, 'scope') ?? 'view'
      const e = scope === 'element' ? element(live, elementId ?? elementIds.at(-1)) : undefined
      const ids = e ? [e.screenId] : scope === 'screen' ? [frame(live, frameId ?? selected[0]).id] :
        scope === 'view' ? visible(live).map(f => f.id) : project.frames.map(f => f.id)
      // Do not diagnose stale DOM samples as the current view.
      const active = elements.filter(e => e.sourceType !== 'dom' || live.prototype && live.liveCapture && selected.includes(e.screenId))
      return analyze(project, active, ids, e?.id, scope)
    }
  }
  throw Error('Unsupported read operation.')
}

const pngBase64 = (blob: Blob) => new Promise<string>((resolve, reject) => {
  const reader = new FileReader()
  reader.onload = () => resolve(String(reader.result).split(',')[1])
  reader.onerror = () => reject(Error('Could not encode capture.'))
  reader.readAsDataURL(blob)
})
export async function liveShot(method: string, live: Live, input: Record<string, unknown>, signal: AbortSignal) {
  const { project } = live, scale = typeof input.scale === 'number' ? input.scale : undefined
  const base = { mimeType: 'image/png' as const }
  const captureDom = async (screenId: string, elementId?: string) => {
    if (!live.liveCapture) throw Error('The live DOM capture is unavailable. Use Element Selector in the active live prototype.')
    const image = await live.liveCapture(screenId, elementId, scale ?? 1, signal)
    return { image: image.data, data: { ...base, width: image.width, height: image.height, scale: scale ?? 1,
      screenIds: [screenId], elementId, surface: 'live-prototype', redacted: 'Editable field values are removed.' } }
  }
  const artboard = (f: Frame, area?: Rect): CaptureJob => ({ label: f.name, file: '', frames: [f], area: area ?? f })
  // Pass only rectangle fields to MCP metadata. Frame records also contain the image URI.
  const regionJob = (f: Frame, r: Rect) => artboard(f, { x: r.x, y: r.y, w: r.w, h: r.h })
  const elementJob = (e: AtlasElement) => {
    const f = frame(live, e.screenId)
    return regionJob(f, elementRect(e, f))
  }
  let job: CaptureJob
  if (method === 'atlas_capture_screen' || method === 'atlas_capture_page') {
    const f = frame(live, string(input, 'screenId') ?? string(input, 'pageId'))
    if (input.surface === 'live') return captureDom(f.id)
    job = regionJob(f, f)
  } else if (method === 'atlas_capture_element' || (method === 'atlas_capture_selection' && live.elementIds.length)) {
    const e = element(live, string(input, 'elementId') ?? live.elementIds.at(-1))
    if (method === 'atlas_capture_selection' && live.elementIds.length > 1) {
      const picked = live.elementIds.map(id => element(live, id))
      if (picked.some(el => el.sourceType === 'dom')) throw Error('Capture live DOM elements one by one with atlas_capture_element.')
      const subjects = new Set(picked.map(el => el.screenId))
      job = { label: 'Selected element regions', file: '', frames: project.frames.filter(f => subjects.has(f.id)),
        area: bounds(picked.map(el => elementRect(el, frame(live, el.screenId))))! }
    } else {
      if (e.sourceType === 'dom') return captureDom(e.screenId, e.id)
      job = elementJob(e)
    }
  } else if (method === 'atlas_capture_viewport' || method === 'atlas_capture_frame') {
    if (live.prototype) return captureDom(frame(live, live.selected[0]).id)
    const area = canvasArea(live)
    if (!area) throw Error('No active canvas viewport.')
    job = { label: 'Canvas viewport', file: '', frames: visible(live), area, freeNotes: true }
  } else if (method === 'atlas_capture_region') {
    const area = input.bounds as Rect
    job = { label: 'Canvas region', file: '', frames: project.frames.filter(f => !f.hidden && overlaps(area, f)), area, freeNotes: true }
  } else if (method === 'atlas_capture_grid') {
    const axis = input.axis === 'rows' ? 'rows' : 'columns'
    const layout = detectLayout(project.frames, project.capture)[axis]
    const ids = new Set<string>()
    const indices = [...new Set(input.indices as number[])].sort((a, b) => a - b)
    for (const index of indices) {
      const group = layout[index - 1]
      if (!group) throw Error(`Layout has no ${axis === 'rows' ? 'row' : 'column'} ${index}.`)
      for (const f of group.frames) ids.add(f.id)
    }
    const frames = project.frames.filter(f => ids.has(f.id))
    job = { label: `${axis} ${indices.join(', ')}`, file: '', frames }
  } else if (method === 'atlas_capture_row' || method === 'atlas_capture_column') {
    const axis = method === 'atlas_capture_row' ? 'rows' : 'columns'
    const group = detectLayout(project.frames, project.capture)[axis][Number(input.index) - 1]
    if (!group) throw Error('That row or column is not in the detected layout.')
    job = groupJob(group, axis)
  } else if (method === 'atlas_capture_selection') {
    const ids = new Set(live.selected)
    job = { label: 'Selected artboards', file: '', frames: project.frames.filter(f => ids.has(f.id)) }
  } else if (method === 'atlas_capture_workspace') {
    job = { label: 'Whole layout', file: '', frames: project.frames.filter(f => !f.hidden), freeNotes: true }
  } else throw Error('Unsupported capture mode.')
  const cropped = !!job.area
  const opts = { ...captureOptions, labels: !cropped, borders: !cropped, background: cropped ? '' : captureOptions.background,
    grid: !!input.grid, selection: !!input.selection, markers: !!input.annotations, text: !!input.annotations, regions: !!input.annotations }
  const area = captureBounds(job, opts)
  const limit = Math.min(2000 / Math.max(area.w, area.h), Math.sqrt(3_000_000 / (area.w * area.h)))
  let actual = scale ?? Math.min(1, limit)
  if (actual > limit + 1e-6) throw Error('The requested resolution exceeds the MCP image budget. Use a lower scale or a smaller capture.')
  const selected = new Set(live.selected)
  for (let attempt = 0; attempt < 3; attempt++) {
    signal.throwIfAborted()
    const blob = await renderCapture(project, job, { ...opts, scale: actual }, { selected, signal })
    if (blob.size <= 2_200_000) return {
      image: await pngBase64(blob),
      data: { ...base, width: Math.ceil(area.w * actual), height: Math.ceil(area.h * actual), scale: actual,
        screenIds: job.frames.map(f => f.id), surface: 'artboard', bounds: area, label: job.label },
    }
    if (scale !== undefined) break
    actual *= .66
  }
  throw Error('The PNG exceeds the MCP payload budget. Reduce scale or capture smaller groups.')
}
