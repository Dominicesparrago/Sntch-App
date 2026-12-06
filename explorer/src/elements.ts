import { z } from 'zod'
import { absolute, imageBox, type Anchor } from './annotations'
import type { Frame, Rect } from './model'

export const keySchema = z.string().min(1).max(2000)
export const elementTypes = ['Button', 'Text', 'Input', 'Navigation', 'Link', 'Icon', 'Image', 'Card', 'Container', 'Header', 'Footer', 'Tab', 'Dropdown', 'Checkbox', 'Modal', 'Menu', 'Form', 'Custom'] as const
const n = z.number().min(-100).max(100)
export const elementBox = z.strictObject({ x: n, y: n, w: z.number().positive().max(100), h: z.number().positive().max(100) })
export const regionBox = elementBox.refine(r => r.x >= 0 && r.y >= 0 && r.x + r.w <= 1.000001 && r.y + r.h <= 1.000001, 'Region must fit in the reference image.')
export const manualElement = z.strictObject({
  id: keySchema, screenId: keySchema, parentId: keySchema.optional(), name: z.string().trim().min(1).max(160),
  type: z.enum(elementTypes), sourceType: z.literal('manual-region'), bounds: regionBox,
  imageAspect: z.number().positive().max(100000).optional(), selectable: z.literal(true),
})
export type ManualElement = z.infer<typeof manualElement>
export const domSample = z.strictObject({
  id: keySchema, parentId: keySchema.optional(), name: z.string().max(160), type: z.enum(elementTypes), bounds: elementBox,
  properties: z.record(z.string(), z.union([z.string().max(500), z.number(), z.boolean()])),
  action: z.enum(['click', 'link', 'input']).optional(), disabled: z.boolean().optional(), toRoute: z.string().max(100).optional(),
  visible: z.boolean(), url: z.string().max(1024).optional(),
})
export type DomSample = z.infer<typeof domSample>
export type AtlasElement = ManualElement | (DomSample & {
  screenId: string; sourceType: 'dom'; selectable: true; sampledAt: string;
  sourceReference: { filePath: string; componentName: string; route: string; framework: string };
  surface: { w: number; h: number }
})
export function readManualElements(value: unknown, frames: Frame[]) {
  const list = value === undefined ? [] : z.array(manualElement).max(12000).parse(value)
  const valid = new Set(frames.map(f => f.id))
  const index = new Map(list.map(e => [e.id, e]))
  if (index.size !== list.length) throw Error('Duplicate element IDs.')
  return list.filter(e => valid.has(e.screenId)).map(e => {
    const p = e.parentId ? index.get(e.parentId) : undefined
    if (!p || p.screenId !== e.screenId || p.id === e.id) return { ...e, parentId: undefined }
    const seen = new Set([e.id])
    let current: ManualElement | undefined = p
    while (current) {
      if (seen.has(current.id)) throw Error('Element hierarchy contains a cycle.')
      seen.add(current.id); current = current.parentId ? index.get(current.parentId) : undefined
    }
    return e
  })
}
export function elementRect(e: AtlasElement, frame: Rect): Rect {
  const base = imageBox(frame, e.sourceType === 'manual-region' ? e.imageAspect : undefined)
  return { ...absolute(e.bounds, base), w: e.bounds.w * base.w, h: e.bounds.h * base.h }
}
export function anchorFor(e: AtlasElement): Anchor {
  return { scope: 'element', screenId: e.screenId, elementId: e.id, element: e.name,
    position: { x: Math.max(0, Math.min(1, e.bounds.x + e.bounds.w / 2)), y: Math.max(0, Math.min(1, e.bounds.y + e.bounds.h / 2)) },
    imageAspect: e.sourceType === 'manual-region' ? e.imageAspect : undefined,
    ...(e.sourceType === 'manual-region' ? { elementBounds: e.bounds } : { elementSurface: 'prototype' as const,
      elementBounds: e.bounds, sourceFile: e.sourceReference.filePath }) }
}
