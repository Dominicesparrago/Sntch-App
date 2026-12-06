import { z } from 'zod'

const change = z.strictObject({
  kind: z.enum(['frame', 'element', 'note', 'flow']), id: z.string().min(1).max(2000),
  screenId: z.string().min(1).max(2000).optional(), before: z.unknown(), after: z.unknown(),
})
const audit = z.strictObject({
  id: z.string().min(1).max(2000), title: z.string().min(1).max(200), at: z.string().max(50),
  revertedChange: z.string().max(2000).optional(), changes: z.array(change).min(1).max(15),
})
export type Change = z.infer<typeof change>
export type Audit = z.infer<typeof audit>
export function readAudit(raw: unknown): Audit[] { return raw === undefined ? [] : z.array(audit).max(100).parse(raw) }
