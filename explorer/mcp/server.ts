import { readFile, stat } from 'node:fs/promises'
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js'
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js'
import type { CallToolResult } from '@modelcontextprotocol/sdk/types.js'
import { z } from 'zod'
import { imageData, resultEnvelope, summary, tools, type ToolName } from '../src/mcpContract.ts'
import { credentialPath } from './local.ts'

const server = new McpServer({ name: 'frame-atlas', version: '1.0.0' }, {
  maxToolInputElements: 2500,
  instructions: 'Use atlas_list_sessions when more than one browser is connected; include the chosen sessionId on every call. Artboard images are not DOM. Report evidence and limitations, then propose rather than directly applying. The browser must approve each workspace edit; this server never edits source.',
})
const failure = (error: unknown): CallToolResult => ({
  isError: true, content: [{ type: 'text', text: error instanceof Error ? error.message : 'Frame Atlas request failed.' }],
})
const json = (data: Record<string, unknown>): CallToolResult => ({ structuredContent: data,
  content: [{ type: 'text', text: JSON.stringify(data) }] })
async function rpc(method: string, input: unknown, signal?: AbortSignal) {
  const path = credentialPath()
  let credentials: { port: number; token: string }
  try {
    const info = await stat(path)
    if (!info.isFile() || (process.platform !== 'win32' && (info.mode & 0o077))) throw Error('The bridge credential file must be private.')
    credentials = z.strictObject({ port: z.number().int().min(1024).max(65535), token: z.string().regex(/^[a-f0-9]{64}$/) })
      .parse(JSON.parse(await readFile(path, 'utf8')))
  } catch (e) {
    if ((e as NodeJS.ErrnoException).code === 'ENOENT') throw Error('Start the Frame Atlas companion bridge first (`npm run bridge` in explorer/).')
    throw e
  }
  let response: Response
  try {
    response = await fetch(`http://127.0.0.1:${credentials.port}/rpc`, {
      method: 'POST', redirect: 'error', headers: { Authorization: `Bearer ${credentials.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ method, input }), signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(18000)]) : AbortSignal.timeout(18000),
    })
  } catch { throw Error('Frame Atlas companion is offline or the request was cancelled.') }
  const result = z.object({ value: z.unknown().optional(), error: z.string().optional() }).parse(await response.json())
  if (!response.ok || result.error) throw Error(result.error ?? 'Frame Atlas bridge request failed.')
  return result.value
}
const sessions = z.object({ sessions: z.array(summary) })
server.registerTool('atlas_list_sessions', {
  description: 'List live Frame Atlas browser tabs. If there is more than one, pass the chosen sessionId on each later call.',
  inputSchema: z.strictObject({}), outputSchema: sessions, annotations: { readOnlyHint: true, openWorldHint: false },
}, async (_, context) => {
  try { return json(sessions.parse(await rpc('atlas_list_sessions', {}, context.signal))) }
  catch (e) { return failure(e) }
})
for (const key of Object.keys(tools) as ToolName[]) {
  const def = tools[key], output = resultEnvelope(def.output)
  server.registerTool(key, {
    description: def.description, inputSchema: def.input, outputSchema: output,
    annotations: { readOnlyHint: def.kind !== 'write', destructiveHint: key === 'atlas_apply_approved_changes', openWorldHint: false },
  }, async (input, context) => {
    try {
      const value = await rpc(key, input, context.signal)
      const structured = output.parse(value)
      if (def.kind !== 'image') return json(structured)
      const { image } = z.object({ image: imageData }).parse(value)
      return { structuredContent: structured, content: [{ type: 'text', text: JSON.stringify(structured) },
        { type: 'image', data: image, mimeType: 'image/png' }] }
    } catch (e) { return failure(e) }
  })
}
server.registerResource('atlas-live-sessions', 'atlas://sessions', {
  description: 'List paired and responding Frame Atlas tabs without including credentials.', mimeType: 'application/json',
}, async (uri, ctx) => ({ contents: [{ uri: uri.href, mimeType: 'application/json',
  text: JSON.stringify(sessions.parse(await rpc('atlas_list_sessions', {}, ctx.signal))) }] }))
await server.connect(new StdioServerTransport())
