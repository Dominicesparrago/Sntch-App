import { randomBytes, randomUUID, timingSafeEqual } from 'node:crypto'
import { mkdir, rename, writeFile } from 'node:fs/promises'
import { createServer, type IncomingMessage, type ServerResponse } from 'node:http'
import { dirname } from 'node:path'
import { WebSocket, WebSocketServer } from 'ws'
import { z } from 'zod'
import { bridgeCall, inspectionDispatch, isTool, summary, tools, type Summary } from '../src/mcpContract.ts'
import { bridgePort, credentialPath } from './local.ts'
import { sendInspection } from './dispatch.ts'

const port = bridgePort(), host = `127.0.0.1:${port}`
const origins = new Set((process.env.FRAME_ATLAS_ORIGINS ||
  'http://localhost:5173,http://127.0.0.1:5173,http://localhost:4173,http://127.0.0.1:4173').split(',').map(origin => {
  const u = new URL(origin.trim())
  if (!['http:', 'https:'].includes(u.protocol) || !['127.0.0.1', 'localhost', '[::1]'].includes(u.hostname))
    throw Error('Only exact loopback browser origins are supported.')
  return u.origin
}))
const browserSecret = process.env.FRAME_ATLAS_PAIRING_TOKEN || randomBytes(32).toString('hex')
if (!/^[a-f0-9]{64}$/.test(browserSecret)) throw Error('Pairing token must be 64 lowercase hex characters.')
const rpcSecret = randomBytes(32).toString('hex')
const equal = (candidate: string, expected: string) => Buffer.byteLength(candidate) === Buffer.byteLength(expected) &&
  timingSafeEqual(Buffer.from(candidate), Buffer.from(expected))
type Pending = { complete: (m: unknown) => void; fail: (e: Error) => void }
type Peer = { socket: WebSocket; info: Summary; seen: number; waiting: Map<string, Pending>; dispatch?: AbortController; lastDispatch?: number; dispatchedIds: Set<string> }
const peers = new Map<string, Peer>()
const wss = new WebSocketServer({ noServer: true, maxPayload: 4_250_000, perMessageDeflate: false })
const authMessage = z.strictObject({ type: z.literal('pair'), token: z.string().max(100), summary })
const browserResult = z.strictObject({ type: z.literal('result'), request: z.string().max(100), value: z.unknown().optional(), error: z.string().max(1000).optional() })
const active = () => [...peers.values()].filter(p => Date.now() - p.seen < 35000 && p.socket.readyState === WebSocket.OPEN)

function json(res: ServerResponse, status: number, data: unknown) {
  if (res.destroyed || res.writableEnded) return
  res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' })
  res.end(JSON.stringify(data))
}
async function read(req: IncomingMessage) {
  let size = 0
  const parts: Buffer[] = []
  for await (const data of req) {
    const b = Buffer.isBuffer(data) ? data : Buffer.from(data)
    size += b.byteLength
    if (size > 1_000_000) throw Error('Request body is too large.')
    parts.push(b)
  }
  return bridgeCall.parse(JSON.parse(Buffer.concat(parts).toString('utf8')))
}
const server = createServer(async (req, res) => {
  // The browser is never authorized for the RPC endpoint, including trusted origins.
  if (req.headers.host !== host || req.headers.origin || req.method !== 'POST' || req.url !== '/rpc' ||
      typeof req.headers.authorization !== 'string' || !equal(req.headers.authorization, `Bearer ${rpcSecret}`))
    return json(res, 403, { error: 'Local RPC authorization required.' })
  try {
    const { method, input } = await read(req)
    if (method === 'atlas_list_sessions') return json(res, 200, { value: { sessions: active().map(p => p.info) } })
    if (!isTool(method)) throw Error('Unsupported Frame Atlas operation.')
    const valid = tools[method].input.parse(input) as Record<string, unknown>
    const sessions = active()
    if (!valid.sessionId && sessions.length > 1) throw Error('Multiple Frame Atlas tabs are connected. Call atlas_list_sessions and pass an explicit sessionId.')
    const peer = valid.sessionId ? sessions.find(p => p.info.sessionId === valid.sessionId) : sessions[0]
    if (!peer) throw Error('No matching live Frame Atlas session. Open AI Inspector in the browser and connect using the companion pairing code.')
    if (peer.waiting.size >= 8) throw Error('Frame Atlas is busy. Try again after the current requests complete.')
    if (tools[method].kind === 'write' && peer.info.permission === 'read-only') throw Error('This browser session is in Read Only mode.')
    const request = randomUUID()
    const value = await new Promise<unknown>((resolve, reject) => {
      const cancel = () => {
        if (peer.socket.readyState === WebSocket.OPEN) peer.socket.send(JSON.stringify({ type: 'cancel', request }))
      }
      const end = () => { clearTimeout(timer); peer.waiting.delete(request); res.off('close', onClose) }
      const fail = (error: Error) => { end(); reject(error) }
      const onClose = () => { cancel(); fail(Error('Request cancelled.')) }
      const timer = setTimeout(() => { cancel(); fail(Error('The live browser did not respond. Focus its tab and reconnect if needed.')) }, 16000)
      res.once('close', onClose)
      peer.waiting.set(request, { complete: m => { end(); resolve(m) }, fail })
      peer.socket.send(JSON.stringify({ type: 'request', request, method, input: valid }), err => { if (err) fail(err) })
    })
    json(res, 200, { value })
  } catch (error) { json(res, 400, { error: error instanceof Error ? error.message.slice(0, 1000) : 'Bridge request failed.' }) }
})
server.on('upgrade', (req, socket, head) => {
  if (req.url !== '/browser' || req.headers.host !== host || typeof req.headers.origin !== 'string' ||
      !origins.has(req.headers.origin) || wss.clients.size >= 32) {
    socket.end('HTTP/1.1 403 Forbidden\r\nConnection: close\r\n\r\n'); return
  }
  wss.handleUpgrade(req, socket, head, ws => wss.emit('connection', ws))
})
wss.on('connection', socket => {
  let peer: Peer | undefined
  const expiry = setTimeout(() => { if (!peer) socket.close(1008, 'Pairing required') }, 5000)
  socket.on('pong', () => { if (peer) peer.seen = Date.now() })
  socket.on('error', () => {})
  socket.on('close', () => {
    clearTimeout(expiry)
    if (!peer) return
    if (peers.get(peer.info.sessionId) === peer) peers.delete(peer.info.sessionId)
    for (const p of peer.waiting.values()) p.fail(Error('Frame Atlas disconnected during the request.'))
    peer.dispatch?.abort()
  })
  socket.on('message', (bytes, binary) => {
    if (binary) { socket.close(1003, 'Text messages only'); return }
    let m: unknown
    try { m = JSON.parse(bytes.toString()) } catch { socket.close(1008, 'Invalid message'); return }
    if (!peer) {
      const auth = authMessage.safeParse(m)
      if (!auth.success || !equal(auth.data.token, browserSecret)) { socket.close(1008, 'Invalid pairing code'); return }
      const info = auth.data.summary
      peers.get(info.sessionId)?.socket.close(1000, 'Reconnected')
      peer = { socket, info, waiting: new Map(), seen: Date.now(), dispatchedIds: new Set() }
      peers.set(info.sessionId, peer)
      clearTimeout(expiry); socket.send(JSON.stringify({ type: 'paired' })); return
    }
    peer.seen = Date.now()
    const update = z.object({ type: z.literal('summary'), summary }).safeParse(m)
    if (update.success) {
      if (update.data.summary.sessionId === peer.info.sessionId && update.data.summary.revision >= peer.info.revision) peer.info = update.data.summary
      return
    }
    const dispatch = inspectionDispatch.safeParse(m)
    if (dispatch.success) {
      const input = dispatch.data, p = peer
      const reply = (error?: string) => {
        if (socket.readyState === WebSocket.OPEN)
          socket.send(JSON.stringify({ type: 'inspection-delivery', requestId: input.requestId, error }))
      }
      if (p.info.permission === 'read-only') { reply('Automatic reports require Suggest Changes or Approved Editing.'); return }
      if (!z.uuid().safeParse(p.info.sessionId).success) { reply('Invalid Atlas browser session. Reconnect the tab.'); return }
      if (p.info.projectId !== input.projectId || p.info.revision !== input.revision) { reply('The Atlas view changed before dispatch. Click Inspect again.'); return }
      if (p.dispatch || Date.now() - (p.lastDispatch ?? 0) < 2000) { reply('An inspection is being sent. Try again shortly.'); return }
      if (p.dispatchedIds.has(input.requestId)) { reply('This request was already sent.'); return }
      p.lastDispatch = Date.now()
      p.dispatchedIds.add(input.requestId)
      if (p.dispatchedIds.size > 32) p.dispatchedIds.delete(p.dispatchedIds.values().next().value!)
      const controller = p.dispatch = new AbortController()
      void sendInspection(input, p.info, controller.signal)
        .then(() => reply(), e => reply(e instanceof Error ? e.message : 'OpenCode dispatch failed.'))
        .finally(() => { p.dispatch = undefined })
      return
    }
    const result = browserResult.safeParse(m)
    if (result.success) {
      const pending = peer.waiting.get(result.data.request)
      if (result.data.error) pending?.fail(Error(result.data.error))
      else pending?.complete(result.data.value)
    }
  })
})
const ping = setInterval(() => {
  for (const p of peers.values()) {
    if (Date.now() - p.seen > 35000) p.socket.terminate()
    else if (p.socket.readyState === WebSocket.OPEN) p.socket.ping()
  }
}, 10000)
ping.unref()
await new Promise<void>((resolve, reject) => {
  server.once('error', reject); server.listen(port, '127.0.0.1', () => { server.off('error', reject); resolve() })
})
try {
  const file = credentialPath(), temporary = `${file}.${process.pid}.tmp`
  await mkdir(dirname(file), { recursive: true, mode: 0o700 })
  await writeFile(temporary, JSON.stringify({ port, token: rpcSecret }), { mode: 0o600, flag: 'wx' })
  await rename(temporary, file)
} catch (error) { server.close(); throw error }
console.log(`Frame Atlas bridge ready at ${host}\nBrowser pairing code: ${browserSecret}`)
for (const signal of ['SIGINT', 'SIGTERM'] as const) process.once(signal, () => {
  for (const ws of wss.clients) ws.terminate()
  server.close(); clearInterval(ping)
})
