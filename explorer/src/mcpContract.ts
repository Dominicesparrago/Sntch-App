import { z } from 'zod'

const key = z.string().min(1).max(2000)
export const openCodeSession = z.string().regex(/^ses[A-Za-z0-9_-]{1,127}$/)
export const inspectionDispatch = z.strictObject({
  type: z.literal('dispatch-inspection'), requestId: z.uuid(), target: openCodeSession,
  revision: z.number().int().min(1), projectId: key,
})
const name = z.string().trim().min(1).max(160)
const text = z.string().trim().min(1).max(20000)
export const permission = z.enum(['read-only', 'suggest', 'approved'])
export const rect = z.strictObject({ x: z.number().min(-1e9).max(1e9), y: z.number().min(-1e9).max(1e9),
  w: z.number().positive().max(1e9), h: z.number().positive().max(1e9) })
const region = rect.refine(r => r.x >= 0 && r.y >= 0 && r.x + r.w <= 1.000001 && r.y + r.h <= 1.000001, 'Use normalized screen-relative bounds.')
const priority = z.enum(['low', 'medium', 'high', 'critical'])
const category = z.enum(['general', 'ui-change', 'feature', 'bug', 'design', 'developer-note', 'visual-bug', 'functional-bug',
  'alignment', 'typography', 'accessibility', 'navigation', 'missing-functionality', 'animation', 'improvement'])
const newNote = { screenId: key, elementId: key.optional(), content: text, category: category.optional(), priority: priority.optional() }
const noteUpdate = { noteId: key, content: text.optional(), include: z.boolean().optional(), priority: priority.optional(), category: category.optional() }
export const operation = z.discriminatedUnion('op', [
  z.strictObject({ op: z.literal('create_comment'), ...newNote }),
  z.strictObject({ op: z.literal('create_annotation'), ...newNote, bounds: region }),
  z.strictObject({ op: z.literal('update_comment'), ...noteUpdate }),
  z.strictObject({ op: z.literal('resolve_comment'), noteId: key, verification: text.optional() }),
  z.strictObject({ op: z.literal('frame_transform'), screenId: key, x: z.number().min(-1e8).max(1e8).optional(),
    y: z.number().min(-1e8).max(1e8).optional(), w: z.number().min(40).max(16384).optional(), h: z.number().min(40).max(16384).optional() }),
  z.strictObject({ op: z.literal('manual_region'), elementId: key, bounds: region.optional(), name: name.optional() }),
  z.strictObject({ op: z.literal('flow_target'), screenId: key, connectionId: key, targetScreenId: key }),
])
export type Operation = z.infer<typeof operation>
const where = { sessionId: key.optional(), atRevision: z.number().int().min(1).optional().describe('Reject the request if the live revision differs from this snapshot.') }
const page = { offset: z.number().int().min(0).max(100000).default(0), limit: z.number().int().min(1).max(100).default(40) }
const requiredRevision = { expectedRevision: z.number().int().min(1) }
const shot = { ...where, scale: z.number().min(.05).max(4).optional(), grid: z.boolean().default(false),
  selection: z.boolean().default(false), annotations: z.boolean().default(false) }
const schema = <T extends z.ZodRawShape>(shape: T) => z.strictObject({ ...where, ...shape })
const outputScreen = z.object({ id: key, name: z.string(), x: z.number(), y: z.number(), width: z.number(), height: z.number(),
  visible: z.boolean(), sourceType: z.string(), screenType: z.string(), comments: z.number(), flows: z.number() }).passthrough()
const outputElement = z.object({ id: key, screenId: key, sourceType: z.enum(['dom', 'manual-region']), name: z.string(), type: z.string(),
  bounds: rect, parentId: key.optional(), selectable: z.boolean() }).passthrough()
const resultPage = (item: z.ZodType) => z.object({ items: z.array(item), total: z.number(), offset: z.number(), nextOffset: z.number().nullable() })
const out = z.record(z.string(), z.unknown())
const wsOutput = z.object({ projectName: z.string(), totalScreens: z.number(), selectedScreenIds: z.array(key), selectedElementIds: z.array(key),
  viewport: rect.nullable(), zoom: z.number(), canvasBounds: rect.nullable(), surface: z.enum(['canvas', 'prototype']) }).passthrough()
const picture = z.object({ width: z.number().positive(), height: z.number().positive(), scale: z.number(), surface: z.string(),
  screenIds: z.array(key), bounds: rect.optional(), mimeType: z.literal('image/png') }).passthrough()
const read = (description: string, input: z.ZodType, output: z.ZodType = out) => ({ description, input, output, kind: 'read' as const })
const capture = (description: string, input: z.ZodType) => ({ description, input, output: picture, kind: 'image' as const })
const write = (description: string, input: z.ZodType) => ({ description, input, output: out, kind: 'write' as const })
export const tools = {
  atlas_get_workspace: read('Get the live workspace identity, selection, viewport and logical bounds. Does not capture an image.', schema({}), wsOutput),
  atlas_list_screens: read('List screens including offscreen frames, with source, bounds and issue counts.', schema(page), resultPage(outputScreen)),
  atlas_get_screen: read('Get one screen, available representation, element and navigation summaries.', schema({ screenId: key }), outputScreen),
  atlas_get_current_frame: read('Get the active prototype page or primary selected canvas page; null when no page is active.', schema({}),
    z.object({ frame: outputScreen.nullable(), selectedScreenIds: z.array(key), surface: z.enum(['canvas', 'prototype']) })),
  atlas_list_pages: read('List workspace pages, including offscreen pages.', schema(page), resultPage(outputScreen)),
  atlas_get_page: read('Get one page and its current element and navigation counts.', schema({ pageId: key }), outputScreen),
  atlas_get_viewport: read('Get zoom, pan and viewport bounds with paginated visible pages.', schema(page)),
  atlas_get_selected_element: read('Get selected elements and measured properties if available. DOM samples may be inactive.', schema({}), z.object({ items: z.array(outputElement) }).passthrough()),
  atlas_list_elements: read('List nested element samples or manual regions by pageId (or screenId). Parent IDs encode hierarchy.', schema({
    ...page, screenId: key.optional(), pageId: key.optional(),
  }), resultPage(outputElement)),
  atlas_get_element: read('Get an element and its parent, siblings, related comments and navigation links.', schema({ elementId: key }), z.object({ element: outputElement }).passthrough()),
  atlas_get_comments: read('List comments and annotations; filter by screen, element, priority, category or resolution.', schema({
    ...page, screenId: key.optional(), elementId: key.optional(), priority: priority.optional(), category: category.optional(), resolved: z.boolean().optional(),
  }), resultPage(out)),
  atlas_get_page_flows: read('List existing page flows with endpoint IDs and verification status.', schema({ ...page, screenId: key.optional(), elementId: key.optional() }), resultPage(out)),
  atlas_get_element_bounds: read('Get an element’s normalized bounds and the corresponding canvas-world or sampled CSS rectangle.', schema({ elementId: key })),
  atlas_get_element_relationships: read('Get parent, paginated children and associated navigation, with evidence labels.', schema({ ...page, elementId: key })),
  atlas_list_comments: read('List comments, optionally filtered by page, element or resolution.', schema({
    ...page, pageId: key.optional(), elementId: key.optional(), resolved: z.boolean().optional(),
  }), resultPage(out)),
  atlas_get_comment: read('Get a comment or annotation, its target page/element, and capture references.', schema({ commentId: key })),
  atlas_get_comments_by_page: read('List comments on one page, including element comments.', schema({ ...page, pageId: key }), resultPage(out)),
  atlas_get_comments_by_element: read('List comments tied to an element ID, even if the element is currently unavailable.', schema({ ...page, elementId: key }), resultPage(out)),
  atlas_get_workspace_annotations: read('List region annotations and canvas text, optionally scoped to a page.', schema({ ...page, pageId: key.optional() }), resultPage(out)),
  atlas_get_page_connections: read('List inbound and outbound connections for one page.', schema({ ...page, pageId: key }), resultPage(out)),
  atlas_get_navigation_graph: read('List graph edges with stable endpoints and evidence; use atlas_list_pages for nodes.', schema(page), resultPage(out)),
  atlas_get_interaction_targets: read('List declared flows and separately sampled DOM actions on a page; these do not prove runtime behavior.', schema({ ...page, pageId: key }), resultPage(out)),
  atlas_get_page_context: read('Batch up to six pages at one revision. Returns compact element, comment and flow previews with totals. No images.',
    schema({ pageIds: z.array(key).min(1).max(6), itemsPerPage: z.number().int().min(1).max(12).default(6) })),
  atlas_get_current_view: read('Return current canvas viewport and visible frames, or the active prototype.', schema({ ...page })),
  atlas_get_workspace_overview: read('Return whole-workspace bounds, detected rows/columns and paginated frames.', schema(page)),
  atlas_capture_screen: capture('Render an artboard, including if offscreen. Choose live only for an active inspected DOM route.', schema({ ...shot, screenId: key, surface: z.enum(['artboard', 'live']).default('artboard') })),
  atlas_capture_element: capture('Capture a manual region or the matching actual live DOM element, not a guessed crop.', schema({ ...shot, elementId: key })),
  atlas_capture_viewport: capture('Capture the current canvas viewport or active inspected prototype surface (not application chrome).', schema(shot)),
  atlas_capture_selection: capture('Capture selected artboards or one selected element. Multiple DOM element crops require separate calls.', schema(shot)),
  atlas_capture_row: capture('Capture all visible-member artboards in a detected 1-based row.', schema({ ...shot, index: z.number().int().min(1).max(3000) })),
  atlas_capture_column: capture('Capture all visible-member artboards in a detected 1-based column.', schema({ ...shot, index: z.number().int().min(1).max(3000) })),
  atlas_capture_workspace: capture('Capture the entire visible layout, including offscreen artboards. Default scale fits the bounded payload.', schema(shot)),
  atlas_capture_frame: capture('Capture the current canvas viewport or active inspected live prototype.', schema(shot)),
  atlas_capture_page: capture('Capture a page artboard, or its DOM when actively inspected.', schema({ ...shot, pageId: key, surface: z.enum(['artboard', 'live']).default('artboard') })),
  atlas_capture_region: capture('Capture an explicit canvas-world rectangle, including intersecting offscreen artboards.', schema({ ...shot, bounds: rect })),
  atlas_capture_grid: capture('Capture the union of up to twelve selected 1-based rows or columns as one PNG.', schema({
    ...shot, axis: z.enum(['rows', 'columns']), indices: z.array(z.number().int().min(1).max(3000)).min(1).max(12),
  })),
  atlas_analyze: read('Run deterministic UI measurements. Returns evidence and limitations, not AI reasoning.', schema({
    scope: z.enum(['view', 'screen', 'element', 'flows', 'workspace', 'comments']).default('view'), screenId: key.optional(), elementId: key.optional(),
  })),
  atlas_create_comment: write('Queue creation of a comment for preview and explicit browser approval.', schema({ ...requiredRevision, ...newNote })),
  atlas_update_comment: write('Queue a change to an existing comment; does not apply it.', schema({ ...requiredRevision, ...noteUpdate })),
  atlas_resolve_comment: write('Queue resolution, optionally recording verification. Browser approval is required.', schema({ ...requiredRevision, noteId: key, verification: text.optional() })),
  atlas_create_annotation: write('Queue a screen-relative region annotation for approval.', schema({ ...requiredRevision, ...newNote, bounds: region })),
  atlas_select_element: write('Select an inspectable element in the browser (view-only, not a source edit).', schema({ elementId: key })),
  atlas_focus_screen: write('Focus a visible artboard in the browser without moving it.', schema({ screenId: key })),
  atlas_propose_changes: write('Validate and queue an atomic structured proposal. Cannot execute source, shell, or arbitrary scripts.', schema({
    ...requiredRevision, title: name, operations: z.array(operation).min(1).max(15),
  })),
  atlas_preview_changes: read('Read a proposal, before/after fields, and approval or staleness status.', schema({ proposalId: key })),
  atlas_apply_approved_changes: write('Apply a previously approved proposal only in Approved Editing mode and at the same revision.', schema({ ...requiredRevision, proposalId: key })),
  atlas_get_change_history: read('List applied and reverted changes recorded in this project.', schema(page), resultPage(out)),
  atlas_revert_change: write('Queue a revert only if affected records still match; applying the revert requires approval.', schema({ ...requiredRevision, changeId: key })),
  atlas_publish_findings: write('Send evidence-backed findings for a pending browser inspection request. Does not mutate application code.', schema({
    requestId: key, ...requiredRevision, findings: z.array(z.strictObject({ title: name, description: z.string().min(1).max(3500),
      screenId: key.optional(), elementId: key.optional(), evidence: z.array(z.string().min(1).max(2000)).min(1).max(10),
      suggestedFix: z.string().max(2500).optional(), severity: z.enum(['low', 'medium', 'high', 'critical']),
      confidence: z.number().min(0).max(1), status: z.enum(['confirmed', 'likely', 'possible', 'insufficient-evidence']) })).max(30),
  })),
  atlas_get_inspection_request: read('Read a pending explicit inspection request from Frame Atlas, if one exists.', schema({})),
}
export type ToolName = keyof typeof tools
export const isTool = (name: string): name is ToolName => Object.hasOwn(tools, name)
export const summary = z.strictObject({ sessionId: key, projectId: key, name: z.string().max(2048), revision: z.number().int().min(1), permission })
export type Summary = z.infer<typeof summary>
export const resultEnvelope = (data: z.ZodType) => z.object({ sessionId: key, projectId: key, revision: z.number().int().min(1), data })
export const imageData = z.string().min(20).max(3_000_000).regex(/^[\w+/]+={0,2}$/)
export const bridgeCall = z.strictObject({ method: z.string().max(100), input: z.record(z.string(), z.unknown()) })
