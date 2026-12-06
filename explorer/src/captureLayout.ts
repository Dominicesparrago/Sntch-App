import type { Frame, Rect } from './model'

export type Axis = 'rows' | 'columns'
export type NamedGroup = { id: string; name: string; frameIds: string[] }
export type CaptureSettings = { tolerance: number; rows: NamedGroup[]; columns: NamedGroup[] }
export const captureDefaults: CaptureSettings = { tolerance: 28, rows: [], columns: [] }
export type CaptureGroup = { id: string; name: string; frames: Frame[]; index: number; manual: boolean }
export type Layout = Record<Axis, CaptureGroup[]> & { frames: Frame[] }
export function parseCaptureSettings(value: unknown): CaptureSettings {
  if (value === undefined) return captureDefaults
  const s = value as CaptureSettings
  if (!s || typeof s.tolerance !== 'number' || !Number.isFinite(s.tolerance) || s.tolerance < 0 || s.tolerance > 240)
    throw Error('Invalid screenshot layout tolerance.')
  const str = (v: unknown) => typeof v === 'string' && v.trim().length > 0 && v.length < 2048
  for (const axis of ['rows', 'columns'] as const) {
    const groups = s[axis], ids = new Set<string>(), members = new Set<string>()
    if (!Array.isArray(groups) || groups.length > 3000) throw Error('Invalid screenshot groups.')
    for (const g of groups) {
      if (!g || !str(g.id) || ids.has(g.id) || !str(g.name) || !Array.isArray(g.frameIds) || g.frameIds.some(id => !str(id) || members.has(id)))
        throw Error('A manual screenshot group is invalid.')
      ids.add(g.id)
      for (const id of g.frameIds) members.add(id)
      if (new Set(g.frameIds).size !== g.frameIds.length) throw Error('A manual screenshot group repeats a frame.')
    }
  }
  return s
}

type Interval = { min: number; max: number }
type Band = { frames: Frame[]; rails: (Interval | null)[]; start: number; end: number }
const compareId = (a: Frame, b: Frame) => a.id < b.id ? -1 : a.id === b.id ? 0 : 1
function groupsOn(frames: Frame[], axis: Axis, tolerance: number, manual: NamedGroup[]) {
  const pos = axis === 'rows' ? 'y' : 'x', length = axis === 'rows' ? 'h' : 'w'
  const cross = pos === 'x' ? 'y' : 'x'
  const byId = new Map(frames.map(f => [f.id, f]))
  const taken = new Set<string>()
  const result: Omit<CaptureGroup, 'index'>[] = manual.flatMap(g => {
    const members = g.frameIds.flatMap(id => byId.has(id) && !taken.has(id) ? (taken.add(id), [byId.get(id)!]) : [])
    return members.length ? [{ id: g.id, name: g.name, frames: members, manual: true }] : []
  })
  const bands: Band[] = []
  for (const f of frames.filter(f => !taken.has(f.id)).sort((a, b) => a[pos] - b[pos] || a[cross] - b[cross] || compareId(a, b))) {
    const start = f[pos], end = start + f[length], anchors = [start, (start + end) / 2, end]
    let best: { band: Band; rails: Band['rails']; score: number } | undefined
    for (const band of bands) {
      // Adjacent lanes with no meaningful overlap cannot be merged by a large tolerance.
      if (Math.min(band.end, end) - Math.max(band.start, start) < Math.min(band.end - band.start, f[length]) * .2) continue
      let score = Infinity
      const rails = band.rails.map((rail, i) => {
        const at = anchors[i]
        if (!rail) return null
        const min = Math.min(rail.min, at), max = Math.max(rail.max, at)
        if (max - min > tolerance) return null
        // Every member must agree on a shared alignment, not just its nearest neighbor.
        score = Math.min(score, max - min + Math.abs(at - (rail.min + rail.max) / 2) * .1 + i * .001)
        return { min, max }
      })
      if (score < (best?.score ?? Infinity)) best = { band, rails, score }
    }
    if (best) {
      best.band.frames.push(f); best.band.rails = best.rails
      best.band.start = Math.max(start, best.band.start); best.band.end = Math.min(end, best.band.end)
    } else bands.push({ frames: [f], rails: anchors.map(at => ({ min: at, max: at })), start, end })
  }
  for (const band of bands) {
    const stable = [...band.frames].sort(compareId)[0].id
    result.push({ id: `auto:${stable}`, name: '', frames: band.frames, manual: false })
  }
  for (const group of result) group.frames.sort((a, b) => a[cross] - b[cross] || a[pos] - b[pos] || compareId(a, b))
  return result.map(g => ({ g, floor: g.frames.reduce((min, f) => Math.min(min, f[pos]), Infinity) }))
    .sort((a, b) => a.floor - b.floor || compareId(a.g.frames[0], b.g.frames[0]))
    .map(({ g }, i) => ({ ...g, index: i + 1, name: g.name || `${axis === 'rows' ? 'Row' : 'Column'} ${i + 1}` }))
}

export function detectLayout(all: Frame[], settings: CaptureSettings): Layout {
  const frames = all.filter(f => !f.hidden)
  return { frames, rows: groupsOn(frames, 'rows', settings.tolerance, settings.rows),
    columns: groupsOn(frames, 'columns', settings.tolerance, settings.columns) }
}

export const captureModes = {
  individual: 'Individual Screen', selected: 'Selected Screens', row: 'Capture by Row', column: 'Capture by Column',
  rows: 'All Rows', columns: 'All Columns', layout: 'Entire Layout', area: 'Custom Area',
} as const
export type CaptureMode = keyof typeof captureModes
export type CaptureJob = { file: string; label: string; frames: Frame[]; area?: Rect; row?: number; column?: number; freeNotes?: boolean }
export const sequence = (i: number) => String(i).padStart(2, '0')
const safeName = (name: string) => name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 85) || 'screen'
export function groupJob(group: CaptureGroup, axis: Axis, frames = group.frames): CaptureJob {
  const row = axis === 'rows'
  return { file: `${row ? 'Row' : 'Column'}_${sequence(group.index)}`, label: group.name, frames,
    ...(row ? { row: group.index } : { column: group.index }) }
}
export function planCapture(layout: Layout, mode: CaptureMode, chosen: string[], pick: string, combine: boolean, area?: Rect): CaptureJob[] {
  const frames = layout.frames
  if (mode === 'row' || mode === 'column' || mode === 'rows' || mode === 'columns') {
    const axis = mode === 'row' || mode === 'rows' ? 'rows' : 'columns'
    const list = layout[axis]
    return (mode === 'row' || mode === 'column' ? [list.find(g => g.id === pick) ?? list[0]].filter(Boolean) : list).map(g => groupJob(g, axis))
  }
  if (mode === 'area') return area ? [{ file: 'Custom_Area', label: 'Custom area', area, freeNotes: true, frames: frames.filter(f =>
    f.x < area.x + area.w && f.x + f.w > area.x && f.y < area.y + area.h && f.y + f.h > area.y) }] : []
  if (mode === 'layout') return frames.length ? [{ file: 'Entire_Layout', label: 'Entire layout', frames, freeNotes: true }] : []
  if (mode === 'individual') {
    const f = frames.find(f => f.id === pick) ?? frames.find(f => chosen.includes(f.id)) ?? frames[0]
    return f ? [{ file: safeName(f.name), label: f.name, frames: [f] }] : []
  }
  const ids = new Set(chosen)
  const selection = frames.filter(f => ids.has(f.id)).sort((a, b) => a.y - b.y || a.x - b.x || compareId(a, b))
  return combine && selection.length ? [{ file: 'Selected_Screens', label: 'Selected screens', frames: selection }] :
    selection.map((f, i) => ({ file: `${sequence(i + 1)}-${safeName(f.name)}`, label: f.name, frames: [f] }))
}
