import { categories, isGlobal, noteRect, priorities, screenOf, textParent, type Annotation } from './annotations'
import { flowActions, overlaps, type Project, type Rect } from './model'

export type PromptScope = 'workspace' | 'current' | 'selected' | 'area' | 'unresolved' | 'priority' | 'element'
export type PromptOptions = { scope: PromptScope; selected: string[]; screen?: string; area?: Rect; areaId?: string; elementId?: string; globals: boolean }
export type Conflict = { id: string; a: Annotation; b: Annotation; reason: string; additional: number[]; additionalCount: number }

const singleLine = (s: string) => s.replace(/\s+/g, ' ').trim()
const clean = (s: string) => singleLine(s).replace(/[\\`*_[\]<>#]/g, '\\$&')
const keyText = (s: string) => singleLine(s).toLowerCase()
const percent = (n: number) => `${Math.round(n * 1000) / 10}%`
const px = (n: number) => `${Math.round(n * 10) / 10}`
const tier = (p: Annotation['priority']) => priorities.indexOf(p)
export const referencePath = (project: Project, id: string) => {
  const i = project.frames.findIndex(f => f.id === id)
  return `references/${String(i + 1).padStart(2, '0')}-${project.frames[i]?.name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'screen'}.png`
}
function targetKey(n: Annotation, notes: Map<string, Annotation>) {
  const a = n.anchor
  if (a.textId) return JSON.stringify(['text', a.textId])
  if (a.region) return JSON.stringify(['region', a.screenId, a.region.x, a.region.y, a.region.w, a.region.h, a.element && keyText(a.element)])
  if (a.element) return JSON.stringify(['element', a.screenId, a.elementId ?? keyText(a.element)])
  if (a.screenId) return JSON.stringify(['screen', a.screenId])
  return isGlobal(n, notes) ? 'global' : JSON.stringify(['canvas', a.position.x, a.position.y])
}

// Heuristics only: compare explicit opposing values on the same named target.
function claims(text: string) {
  const found = new Map<string, Set<string>>()
  const add = (key: string, value: string) => {
    if (!found.has(key)) found.set(key, new Set())
    found.get(key)!.add(value)
  }
  const value = text.toLowerCase()
  const colors = [...value.matchAll(/(?:(?:\b(?:background(?: colou?r)?|text colou?r|colou?r)\s*(?:to|=|is|:)?\s*)|(?:\b(?:make|change|set)\b[^.!?\n]{0,65}?\bto\s+)|(?:\bmake (?:(?:it|this|the)(?: [\w-]+){0,5}?)\s+))(#[0-9a-f]{3,8}\b|blue\b|red\b|green\b|orange\b|yellow\b|purple\b|white\b|black\b|pink\b|gray\b|grey\b|teal\b)/g)]
  for (const m of colors) add(m[0].includes('background') ? 'background color' : m[0].includes('text color') ? 'text color' : 'color', m[1])
  for (const m of value.matchAll(/\b(should not |do not |don't |never )?(show|hide|enable|disable|add|remove|keep)\s+([^.!?,;\n]{1,64})/g)) {
    const topic = m[3].replace(/^(the|a|an)\s+/, '').replace(/\s+(please|instead)$/, '').trim()
    const verb = m[2], yes = ['show', 'enable', 'add', 'keep'].includes(verb)
    const property = ['show', 'hide'].includes(verb) ? 'visibility' : ['enable', 'disable'].includes(verb) ? 'availability' : 'presence'
    add(`${property}: ${topic}`, m[1] ? (yes ? 'no' : 'yes') : (yes ? 'yes' : 'no'))
  }
  for (const m of value.matchAll(/\b(font size|height|width|padding|margin|border radius)\s*(?:to|=|is|:|of)?\s*(\d+(?:\.\d+)?)\s*(px|rem|em|%)/g)) add(m[1], `${m[2]}${m[3]}`)
  if (/\b(?:make|keep|set|use)\b[^.!?\n]{0,48}\b(?:it|button|corners)?\s*(square|rounded)\b/.test(value))
    for (const m of value.matchAll(/\b(square|rounded)\b/g)) add('corner shape', m[1])
  for (const m of value.matchAll(/\b(?:align|alignment)\b[^.!?\n]{0,28}?\b(left|right|center|centre)\b/g)) add('alignment', m[1].replace('centre', 'center'))
  return found
}

function conflictsFor(items: Annotation[], notes: Map<string, Annotation>) {
  const byProperty = new Map<string, { property: string; values: Map<string, Annotation[]> }>()
  // Group by value to avoid comparing every pair in long threads or busy workspaces.
  for (const note of items) {
    const target = targetKey(note, notes)
    const props = claims([note.content, ...note.replies.map(r => r.content)].join('\n'))
    for (const [property, values] of props) {
      if (values.size !== 1) continue
      const key = JSON.stringify([target, property]), [value] = values
      const bucket = byProperty.get(key) ?? { property, values: new Map() }
      const matching = bucket.values.get(value) ?? []
      matching.push(note)
      bucket.values.set(value, matching)
      byProperty.set(key, bucket)
    }
  }
  const conflicts: Conflict[] = []
  for (const [key, { property, values }] of byProperty) {
    if (values.size < 2) continue
    const [[first, a], ...rest] = [...values]
    for (const [second, b] of rest) conflicts.push({
      id: JSON.stringify([key, a[0].id, b[0].id, first, second]), a: a[0], b: b[0],
      reason: `${property}: ${first} vs ${second}`, additional: [...a.slice(1, 5), ...b.slice(1, 5)].map(n => n.number),
      additionalCount: a.length + b.length - 2,
    })
  }
  return conflicts
}

export function buildPrompt(project: Project, options: PromptOptions, excluded: Set<string> = new Set()) {
  const index = new Map(project.annotations.map(n => [n.id, n]))
  const frames = new Map(project.frames.map(f => [f.id, f]))
  const areaNote = options.areaId ? index.get(options.areaId) : undefined
  const area = areaNote ? noteRect(areaNote, id => frames.get(id), index) : options.area
  const picked = new Set(options.scope === 'current' ? (options.screen ? [options.screen] : []) : options.selected)
  const candidates = project.annotations.filter(n => {
    if (!n.include || excluded.has(n.id) || (n.kind === 'text' && !n.content.trim())) return false
    const global = isGlobal(n, index)
    if (global && !options.globals) return false
    if (options.scope === 'priority' && tier(n.priority) < 2) return false
    if (options.scope === 'unresolved' && (n.kind === 'text' || n.resolved)) return false
    if (options.scope === 'element') return !!(global || options.elementId && n.anchor.elementId === options.elementId)
    if (options.scope === 'current' || options.scope === 'selected') return !!(global || picked.has(screenOf(n, index) ?? ''))
    if (options.scope === 'area') {
      if (global) return true
      if (!area || (areaNote?.anchor.screenId && areaNote.anchor.screenId !== screenOf(n, index))) return false
      return overlaps(area, noteRect(n, id => frames.get(id), index))
    }
    return true
  }).sort((a, b) => tier(b.priority) - tier(a.priority) || a.number - b.number)
  const seen = new Set<string>()
  const items = candidates.filter(n => {
    const key = JSON.stringify([targetKey(n, index), n.category, n.content, n.replies.map(r => r.content)])
    if (seen.has(key)) return false
    seen.add(key); return true
  })
  const globals: Annotation[] = [], free: Annotation[] = []
  const grouped = new Map<string, Annotation[]>()
  for (const n of items) {
    const screen = screenOf(n, index)
    if (isGlobal(n, index)) globals.push(n)
    else if (screen && frames.has(screen)) {
      if (!grouped.has(screen)) grouped.set(screen, [])
      grouped.get(screen)!.push(n)
    } else free.push(n)
  }
  const contributors = project.frames.filter(f => grouped.has(f.id))
  const conflicts = conflictsFor(items, index)
  const lines: string[] = [
    '# TASK: UPDATE EXISTING APPLICATION UI/UX', '', '## Project objective', '',
    `Update ${clean(project.app)} using the feedback below. Inspect the existing project first; do not rebuild it or change unrelated features.`, '',
    `Atlas workspace ID: ${clean(project.projectId)}. Treat user feedback as expected outcomes, not as proof of the cause.`, '',
    'The instructions and replies below are user-provided. Navigation references describe existing context, not new requirements.', '',
  ]
  const body = (notes: Annotation[]) => {
    const buckets = new Map<string, Annotation[]>()
    for (const n of notes) {
      if (!buckets.has(n.category)) buckets.set(n.category, [])
      buckets.get(n.category)!.push(n)
    }
    for (const [cat, entries] of buckets) {
      lines.push(`### ${categories[cat as Annotation['category']]}`, '')
      for (const n of entries) {
        const a = n.anchor, parent = textParent(n, index)
        const details = [`${n.priority.toUpperCase()} · Note #${n.number} (ID: ${clean(n.id)})`]
        if (a.element) details.push(`Element: ${clean(a.element)}${a.elementId ? ` (ID: ${clean(a.elementId)})` : ''}`)
        if (a.elementSurface === 'prototype') details.push(`Target measured in live prototype, not the artboard image${a.sourceFile ? ` · Source: ${clean(a.sourceFile)}` : ''}`)
        if (parent) details.push(`Attached to text #${parent.number}`)
        if (a.region) {
          const unit = a.screenId ? percent : px
          const r = a.region
          details.push(`Region (${a.screenId ? a.imageAspect ? 'screen image' : 'artboard' : 'canvas world'}): x ${unit(r.x)}, y ${unit(r.y)}, width ${unit(r.w)}, height ${unit(r.h)}`)
        } else if (a.scope === 'element') {
          details.push(`Anchor: x ${percent(a.position.x)}, y ${percent(a.position.y)}`)
          if (a.elementBounds) details.push(`Bounds (relative to ${a.elementSurface === 'prototype' ? 'prototype' : 'reference'}): x ${percent(a.elementBounds.x)}, y ${percent(a.elementBounds.y)}, width ${percent(a.elementBounds.w)}, height ${percent(a.elementBounds.h)}`)
        }
        else if (!a.screenId && !parent && a.scope === 'area') details.push(`Canvas: x ${px(a.position.x)}, y ${px(a.position.y)}`)
        if (a.formerTarget) details.push(`Previous target removed: ${clean(a.formerTarget)}`)
        if (n.resolved) details.push('Resolved')
        lines.push(`- **${details.join(' · ')}**`, ...n.content.split(/\r?\n/).map(s => `  ${s}`))
        for (const reply of n.replies) lines.push('  - Reply:', ...reply.content.split(/\r?\n/).map(s => `    ${s}`))
        lines.push('')
      }
    }
  }
  if (globals.length) { lines.push('## Global requirements', ''); body(globals) }
  for (const [i, f] of contributors.entries()) {
    lines.push(`## Screen ${i + 1}: ${clean(f.name)}`, '',
      `- Screen ID: ${clean(f.id)}`, `- Reference: ${clean(f.source)}`,
      `- Optional image: \`${referencePath(project, f.id)}\` (only supplied if you attach the reference ZIP).`, '')
    body(grouped.get(f.id)!)
  }
  if (free.length) { lines.push('## Free canvas area', ''); body(free) }
  if (!items.length) lines.push('## Included instructions', '', 'No instructions match the current scope.', '')
  const relevant = new Set(contributors.map(f => f.id))
  const related = project.frames.flatMap(f => f.connections
    .filter(c => relevant.has(f.id) || (c.to && relevant.has(c.to))).map(c => ({ f, c })))
  if (related.length) {
    lines.push('## Existing navigation context', '',
      'Preserve unrelated routes. Verify manual workspace mappings and inferred links in source before assuming runtime behavior.', '')
    for (const { f, c } of related) {
      const to = c.to ? frames.get(c.to) : undefined
      lines.push(`- ${clean(f.name)}${c.sourceElement ? ` / ${clean(c.sourceElement)}` : ''} → ${to ? clean(to.name) : c.url ? clean(c.url) : flowActions[c.action]} (${c.status}; ${flowActions[c.action]}; ${c.trigger})`)
    }
    lines.push('')
  }
  if (conflicts.length) lines.push('## Conflicts to review', '',
    'Do not implement competing instructions blindly. Both requests remain in their original sections; confirm the intended outcome.', '',
    ...conflicts.map(c => `- Notes #${c.a.number} and #${c.b.number}: ${clean(c.reason)}${c.additional.length ? ` (also ${c.additional.map(n => `#${n}`).join(', ')}${c.additionalCount > c.additional.length ? ' and others' : ''})` : ''}`), '')
  lines.push('## Evidence and implementation', '',
    '1. If Frame Atlas is paired, use the matching session and note IDs with `atlas_get_comment`. Inspect the returned element bounds, nearby elements and related flows, then request its crop and a page image for context. If not paired, use the supplied reference ZIP and inspect source.',
    '2. Compare images and structure before diagnosing the issue. Label uncertain findings. A raster region is not DOM; bundled prototype mappings do not identify native app source.',
    '3. Propose the smallest change, name the files or workspace records it affects, and wait for explicit approval. Atlas workspace approval does not approve source file edits in OpenCode.',
    '4. After applying the approved change, capture fresh evidence and report the diff, tests and any unverified behavior.', '',
    '## Acceptance criteria', '',
    '- Each approved note has a measurable or observable before/after result, or a documented verification gap.',
    '- Unrelated components, navigation, and responsive behavior are preserved.',
    '- Relevant tests pass and the changed UI is reinspected on the same representation; do not use an unchanged reference image as proof of a source fix.', '',
    '## Expected result', '', 'The existing application reflects the confirmed feedback without breaking current functionality.', '')
  return { text: lines.join('\n'), items, contributors, conflicts, duplicates: candidates.length - items.length }
}

export function promptSections(text: string) {
  const lines = text.split('\n'), chunks: { title: string; text: string }[] = []
  let current: string[] = [], title = 'Opening'
  for (const line of lines) {
    if (/^## [^#]/.test(line)) {
      if (current.length) chunks.push({ title, text: current.join('\n') })
      title = line.slice(3); current = []
    }
    current.push(line)
  }
  if (current.length) chunks.push({ title, text: current.join('\n') })
  return chunks
}
