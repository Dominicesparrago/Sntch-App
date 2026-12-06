import type { AtlasElement } from './elements'
import type { Project } from './model'

export type Diagnostic = {
  title: string; description: string; screenId?: string; elementId?: string;
  status: 'confirmed' | 'likely' | 'possible' | 'insufficient-evidence';
  severity: 'low' | 'medium' | 'high' | 'critical'; confidence: number; evidence: string[]; suggestedFix?: string;
}
type Dom = Extract<AtlasElement, { sourceType: 'dom' }>
const px = (n: number) => `${Number(n.toFixed(1))} CSS px`
const rgb = (s: unknown) => {
  const m = String(s).match(/^rgba?\(\s*(\d+),\s*(\d+),\s*(\d+)(?:,\s*(\d*(?:\.\d+)?))?\)$/)
  return m && (m[4] === undefined || Number(m[4]) === 1) ? [Number(m[1]), Number(m[2]), Number(m[3])] : undefined
}
const luminance = (rgb: number[]) => rgb.reduce((acc, n, i) => {
  const c = n / 255
  return acc + [0.2126, 0.7152, 0.0722][i] * (c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4)
}, 0)
export function analyze(project: Project, all: AtlasElement[], screenIds: string[], elementId?: string, scope = 'view') {
  const result: Diagnostic[] = []
  const limit = 100
  const subjects = new Set(screenIds)
  const frames = project.frames.filter(f => subjects.has(f.id))
  const byId = new Map(all.map(e => [e.id, e]))
  const get = (id?: string) => id ? byId.get(id) : undefined
  const interactive = (e: AtlasElement) => ['Button', 'Input', 'Checkbox', 'Link', 'Tab', 'Dropdown'].includes(e.type)
  const emit = (e: AtlasElement, title: string, status: Diagnostic['status'], evidence: string[], description: string, suggestedFix?: string) => {
    if (result.length >= limit) return
    result.push({ title, description, status, evidence, suggestedFix, screenId: e.screenId, elementId: e.id,
      severity: status === 'confirmed' ? 'medium' : 'low', confidence: status === 'confirmed' ? .98 : status === 'likely' ? .78 : status === 'possible' ? .55 : .25 })
  }
  if (scope !== 'flows' && scope !== 'comments') for (const frame of frames) {
    const nodes = all.filter(e => e.screenId === frame.id)
    const measured = nodes.filter((e): e is Dom => e.sourceType === 'dom' && e.visible)
    if (!measured.length) result.push({ screenId: frame.id, title: 'DOM measurements unavailable', severity: 'low', confidence: .15,
      status: 'insufficient-evidence', evidence: ['This reference is an artboard image; region labels do not establish CSS or behavior.'],
      description: 'Use image evidence for visual review; inspect the live prototype or source for layout and functionality.' })
    for (const e of measured) {
      if (result.length >= limit || (elementId && e.id !== elementId)) continue
      const p = get(e.parentId), q = e.properties, b = e.bounds, a = p?.bounds
      const w = e.surface.w, h = e.surface.h
      const captured = `DOM sample at ${e.sampledAt}`
      if (interactive(e) && (b.w * w < 44 || b.h * h < 44) && !e.disabled)
        emit(e, 'Small interactive target', 'possible', [`Target measures ${px(b.w * w)} × ${px(b.h * h)}.`, captured],
          'At least one dimension is under the 44 CSS px touch-target guideline. Adjacent spacing and platform expectations matter.',
          'Consider increasing the hit area without changing the visible icon.')
      if (interactive(e) && a && a.w > b.w && p?.sourceType === 'dom') {
        const dx = (b.x + b.w / 2 - a.x - a.w / 2) * w
        if (Math.abs(dx) > 5)
          emit(e, 'Center differs from its parent', 'possible', [`The element’s horizontal center is ${px(Math.abs(dx))} ${dx < 0 ? 'left' : 'right'} of ${p.name}’s center.`,
            `Element X: ${px(b.x * w)}; parent X: ${px(a.x * w)}.`, captured],
          'This is a measured offset, not proof that the design should be centered.', 'If centering is intended, use the parent layout’s alignment and confirm against adjacent controls.')
        const overflow = Math.max(a.x - b.x, b.x + b.w - a.x - a.w, 0) * w
        if (overflow > 3) emit(e, 'Control extends beyond parent horizontally', 'likely',
          [`Computed horizontal protrusion: ${px(overflow)}.`, `Parent overflow: ${String(p.properties.overflow)}`, captured],
          'The control crosses its parent bounds. Some designs intentionally overflow.')
      }
      if (Number(q.clientWidth) > 0 && Number(q.scrollWidth) - Number(q.clientWidth) > 2) {
        const delta = Number(q.scrollWidth) - Number(q.clientWidth), hidden = /hidden|clip/.test(String(q.overflow))
        emit(e, hidden ? 'Horizontal content clipping risk' : 'Horizontal overflow measured',
          hidden ? 'likely' : 'confirmed', [`scrollWidth: ${q.scrollWidth}; clientWidth: ${q.clientWidth}; excess: ${px(delta)}.`, captured],
          hidden ? 'Content exceeds the measured width and the container may clip it.' : 'The measured scroll extent exceeds the allocated width; whether it should scroll depends on intent.')
      }
      if (q.imageLoaded === false) emit(e, 'Image did not decode in the prototype sample', 'likely', ['No decoded natural image dimensions.', captured],
        'The image had not loaded when measured. Reinspect after loading to confirm.')
      if (e.type === 'Text' || e.type === 'Button') {
        const foreground = rgb(q.color)
        let owner: AtlasElement | undefined = e, background: number[] | undefined
        for (let depth = 0; depth < 24 && owner?.sourceType === 'dom'; depth++, owner = get(owner.parentId)) {
          if (owner.properties.backgroundImagePresent || Number(owner.properties.opacity) !== 1) break
          const raw = owner.properties.backgroundColor
          background = rgb(raw)
          if (background || raw !== 'rgba(0, 0, 0, 0)') break
        }
        if (foreground && background) {
          const a = luminance(foreground), b = luminance(background), ratio = (Math.max(a, b) + .05) / (Math.min(a, b) + .05)
          const font = parseFloat(String(q.fontSize)), large = font >= 24 || font >= 18.67 && Number(q.fontWeight) >= 700
          if (ratio < (large ? 3 : 4.5)) emit(e, 'Low contrast against the measured solid background', 'likely',
            [`Color contrast is ${ratio.toFixed(2)}:1 from computed solid colors.`, captured], 'Confirm visual contrast in context; images and translucency are not assumed.',
            'Adjust foreground or background colors and re-check the contrast ratio.')
        }
      }
      if (interactive(e) && !e.action && !frame.connections.some(c => c.sourceElementId === e.id || c.sourceElement === e.name))
        emit(e, 'No documented interaction', 'insufficient-evidence', ['No recognized event or flow metadata for this control.', captured],
          'An event listener can exist without metadata; this is not evidence that the control is broken.')
      if (interactive(e) && e.parentId) {
        const sibling = measured.find(other => other.id > e.id && other.parentId === e.parentId && interactive(other) &&
          Math.min(other.bounds.x + other.bounds.w, b.x + b.w) - Math.max(other.bounds.x, b.x) > 3 / w &&
          Math.min(other.bounds.y + other.bounds.h, b.y + b.h) - Math.max(other.bounds.y, b.y) > 3 / h)
        if (sibling) emit(e, 'Interactive siblings overlap', 'likely', [`Measured rectangles overlap with ${sibling.name} (${sibling.id}).`, captured],
          'Inspect the screenshot and pointer hit targets to determine whether the overlap is intentional.')
      }
    }
  }
  if (!elementId && scope !== 'comments') for (const f of frames) {
    if (result.length >= limit) break
    for (const c of f.connections) if (c.to && !project.frames.some(other => other.id === c.to))
      result.push({ screenId: f.id, title: 'Missing navigation target', status: 'confirmed', severity: 'high', confidence: 1,
        evidence: [`Connection ${c.id} references missing screen ${c.to}.`], description: 'The workspace graph cannot resolve this destination.' })
    for (const c of f.connections) if (c.status === 'inferred' && !c.approved)
      result.push({ screenId: f.id, title: 'Unverified navigation mapping', status: 'insufficient-evidence', severity: 'low', confidence: .2,
        evidence: [`${c.label} is marked inferred and not approved.`], description: 'This link is not verified runtime behavior.' })
  }
  const unresolved = project.annotations.filter(n => !n.resolved && n.kind !== 'text' &&
    (n.anchor.screenId ? subjects.has(n.anchor.screenId) : scope === 'workspace' || scope === 'comments') &&
    (!elementId || n.anchor.elementId === elementId)).map(n => n.id)
  return { source: 'deterministic' as const, findings: result.slice(0, limit), unresolved, inspectedScreenIds: frames.map(f => f.id),
    limitations: ['No visual AI reasoning ran. No clicks or external links were tested.',
      'A browser DOM sample is a view of the bundled prototype, not proof of native Android behavior. Snapshot-only layouts cannot supply typography or event handlers.'] }
}
