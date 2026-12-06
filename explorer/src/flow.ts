import { clamp, type Edge, type FlowSettings, type Frame, type Rect } from './model'
export type Point = { x: number; y: number }
export type FlowSource = { frame: string; hotspot?: Rect; element?: string; elementId?: string; imageAspect?: number }
export const graph = (frames: Frame[]) => frames.flatMap(f => f.connections.map(c => ({ ...c, from: f.id })))

export function filterGraph(edges: Edge[], settings: FlowSettings, selected: Set<string>, edge?: Edge) {
  const { mode, status, direction, category } = settings
  if (mode === 'hidden') return []
  const focal = selected.size > 0 ? selected : edge ? new Set([edge.from]) : selected
  return edges.filter(c => {
    if (status !== 'any' && c.status !== status || category && c.category !== category) return false
    const outgoing = focal.has(c.from), incoming = !!c.to && focal.has(c.to)
    if (mode === 'element') {
      if (!edge || !(c.id === edge.id || (edge.sourceElementId && c.from === edge.from && c.sourceElementId === edge.sourceElementId))) return false
    } else if (mode === 'screen' && !incoming && !outgoing) return false
    return !focal.size || direction === 'both' || (direction === 'outgoing' ? outgoing : incoming)
  })
}

export function lanes(edges: Edge[]) {
  const groups = new Map<string, Edge[]>()
  const byId = new Map<string, number>()
  for (const e of edges) {
    const key = JSON.stringify([e.from, e.to ?? ''].sort())
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(e)
  }
  for (const group of groups.values()) group.forEach((e, i) => byId.set(e.id, i - (group.length - 1) / 2))
  return byId
}
const fmt = (p: Point) => `${p.x} ${p.y}`
const lerp = (a: Point, b: Point, t: number): Point => ({ x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t })
const away = (p: Point, axis: 'x' | 'y', amount: number): Point => ({ ...p, [axis]: p[axis] + amount })

function rounded(points: Point[], radius: number) {
  let path = `M ${fmt(points[0])}`
  for (let i = 1; i < points.length - 1; i++) {
    const p = points[i], a = points[i - 1], b = points[i + 1]
    const d1 = Math.hypot(a.x - p.x, a.y - p.y), d2 = Math.hypot(b.x - p.x, b.y - p.y)
    if (!d1 || !d2) { path += ` L ${fmt(p)}`; continue }
    const r = Math.min(radius, d1 / 2, d2 / 2)
    path += ` L ${fmt(lerp(p, a, r / d1))} Q ${fmt(p)} ${fmt(lerp(p, b, r / d2))}`
  }
  return `${path} L ${fmt(points.at(-1)!)}`
}

export function hotspotCenter(frame: Rect, hotspot: Rect, ratio = frame.w / frame.h): Point {
  const iw = Math.min(frame.w, frame.h * ratio), ih = iw / ratio
  return { x: frame.x + (frame.w - iw) / 2 + (hotspot.x + hotspot.w / 2) * iw,
    y: frame.y + (frame.h - ih) / 2 + (hotspot.y + hotspot.h / 2) * ih }
}

export function connector(e: Edge, a: Rect, b: Rect | undefined, lane: number, z: number, obstacles?: Rect[]) {
  const gutter = Math.min(34, 12 / z)
  const s = { x: a.x + a.w / 2, y: a.y + a.h / 2 }
  const t = b ? { x: b.x + b.w / 2, y: b.y + b.h / 2 } : { x: a.x + a.w + 72 / Math.sqrt(z), y: s.y }
  const xgap = b ? Math.max(b.x - a.x - a.w, a.x - b.x - b.w) : 1
  const ygap = b ? Math.max(b.y - a.y - a.h, a.y - b.y - b.h) : -1
  const axis = xgap >= ygap ? 'x' : 'y', across = axis === 'x' ? 'y' : 'x'
  const along = axis === 'x' ? 'w' : 'h', span = axis === 'x' ? 'h' : 'w'
  const sign = t[axis] >= s[axis] ? 1 : -1
  const start = away(s, axis, sign * a[along] / 2)
  const end = b ? away(t, axis, -sign * b[along] / 2) : t
  // Spread parallel and reverse edges on the same physical sides, even when directions differ.
  const shift = lane * Math.min(26, 13 / Math.sqrt(z))
  const source = e.hotspot ? hotspotCenter(a, e.hotspot, e.imageAspect) : null
  start[across] = clamp(source ? source[across] : s[across] + shift, a[across] + a[span] * .025, a[across] + a[span] * .975)
  end[across] = b ? clamp(t[across] + shift, b[across] + b[span] * .06, b[across] + b[span] * .94) : t[across] + shift
  const distance = (end[axis] - start[axis]) * sign
  const mid = lerp(start, end, .5)
  let path: string, label: Point
  const same = e.from === e.to
  let endAngle = axis === 'x' ? sign === 1 ? 0 : 180 : sign === 1 ? 90 : -90
  if (same || distance < 1) {
    // Both ports exit the same side when frames overlap, with an outside detour.
    const boundary = Math.max(a.x + a.w, b ? b.x + b.w : a.x + a.w)
    start.x = a.x + a.w; start.y = source?.y ?? s.y - gutter / 2 + shift
    end.x = b ? b.x + b.w : t.x; end.y = t.y + gutter / 2 + shift
    const outer = boundary + gutter * (2 + Math.abs(lane) * .45)
    const controls = [start, { x: outer, y: start.y }, { x: outer, y: end.y }, end]
    path = e.style === 'orthogonal' ? rounded(controls, gutter / 2) :
      `M ${fmt(start)} C ${fmt(controls[1])} ${fmt(controls[2])} ${fmt(end)}`
    label = { x: e.style === 'orthogonal' ? outer : lerp(start, controls[1], .75).x, y: (start.y + end.y) / 2 }
    endAngle = 180
  } else {
    const offset = Math.min(Math.max(distance * .48, gutter), distance * .83)
    const ctrl = [start, away(start, axis, sign * offset), away(end, axis, -sign * offset), end]
    const min = Math.min(start[axis], end[axis]), max = Math.max(start[axis], end[axis])
    const lo = Math.min(start[across], end[across]), hi = Math.max(start[across], end[across])
    const blocked = obstacles?.filter(r => r !== a && r !== b &&
      r[axis] > min && r[axis] + r[along] < max && r[across] < hi + gutter && r[across] + r[span] > lo - gutter)
    if (blocked?.length) {
      const clearance = gutter + Math.abs(lane) * gutter * .45
      const lowLane = Math.min(lo, ...blocked.map(r => r[across])) - clearance
      const highLane = Math.max(hi, ...blocked.map(r => r[across] + r[span])) + clearance
      const middle = mid[across]
      const cross = middle - lowLane < highLane - middle ? lowLane : highLane
      const blockedLow = Math.min(...blocked.map(r => r[axis])), blockedHigh = Math.max(...blocked.map(r => r[axis] + r[along]))
      const beginAt = sign > 0 ? (start[axis] + blockedLow) / 2 : (start[axis] + blockedHigh) / 2
      const endAt = sign > 0 ? (end[axis] + blockedHigh) / 2 : (end[axis] + blockedLow) / 2
      path = rounded([start, { ...start, [axis]: beginAt }, { ...start, [axis]: beginAt, [across]: cross },
        { ...end, [axis]: endAt, [across]: cross }, { ...end, [axis]: endAt }, end],
      e.style === 'curved' ? gutter * 2.1 : gutter / 2)
      label = { ...mid, [across]: cross }
    } else if (e.style === 'orthogonal') {
      const bend = mid[axis] + clamp(shift * .45, -distance * .25, distance * .25)
      path = rounded([start, { ...start, [axis]: bend }, { ...end, [axis]: bend }, end], gutter / 2)
      label = { ...mid, [axis]: bend }
    } else {
      path = `M ${fmt(start)} C ${fmt(ctrl[1])} ${fmt(ctrl[2])} ${fmt(end)}`
      label = lerp(lerp(start, end, .5), lerp(ctrl[1], ctrl[2], .5), .75)
    }
  }
  return { start, end, endAngle, path, label }
}
