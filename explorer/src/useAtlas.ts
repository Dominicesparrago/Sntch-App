import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { z } from 'zod'
import type { Diagnostic } from './atlasDiagnostics'
import { commitProposal, planEdits, revertPlan, type Proposal } from './atlasEdits'
import { liveRead, liveShot, type Live } from './atlasLive'
import { isTool, openCodeSession, tools, type Operation, type Summary } from './mcpContract'
import { id, type Project } from './model'
import type { DomCapture } from './Prototype'
import type { Action, InteractionStore, Target } from './interaction'

type Status = 'Disconnected' | 'Connecting' | 'Connected' | 'Error'
type Mode = Summary['permission']
type Request = { id: string; scope: string; goal: 'analyze' | 'propose'; screenId?: string; elementId?: string; at: string; revision: number }
type Report = { source: 'deterministic' | 'OpenCode client'; findings: Diagnostic[]; limitations?: string[]; unresolved?: string[]; evidenceRevision?: number }
const linkKey = 'frame-atlas:opencode-chat'
const incoming = z.object({ type: z.literal('request'), request: z.string().max(100), method: z.string().max(100),
  input: z.record(z.string(), z.unknown()) })
const shortcutOps: Record<string, Operation['op']> = {
  atlas_create_comment: 'create_comment', atlas_update_comment: 'update_comment',
  atlas_resolve_comment: 'resolve_comment', atlas_create_annotation: 'create_annotation',
}

export function useAtlas(data: Omit<Live, 'liveCapture' | 'viewport'>, refs: {
  viewport: React.RefObject<HTMLDivElement | null>; dom: React.RefObject<DomCapture | null>
}, actions: { commit: (project: Project) => void; focus: (id: string) => void; select: (id: string) => void; reveal: (target: Target) => void }, activity: InteractionStore) {
  const [sessionId] = useState(id)
  const [mode, setModeState] = useState<Mode>('suggest')
  const modeRef = useRef<Mode>('suggest')
  const [status, setStatus] = useState<Status>('Disconnected')
  const [detail, setDetail] = useState('')
  const [proposals, setProposals] = useState<Proposal[]>([])
  const [request, setRequest] = useState<Request>()
  const [delivery, setDelivery] = useState<'manual' | 'sending' | 'sent'>('manual')
  const [chat, setChat] = useState(() => {
    try { return openCodeSession.safeParse(sessionStorage.getItem(linkKey)).data ?? '' }
    catch { return '' }
  })
  const [report, setReport] = useState<Report>()
  const latest = useRef(data)
  const revision = useRef(1)
  const [liveRevision, setLiveRevision] = useState(1)
  const socket = useRef<WebSocket | null>(null)
  const paired = useRef(false)
  const connection = useRef(0)
  const summaryTimer = useRef(0)
  const retryTimer = useRef(0)
  const tasks = useRef(new Map<string, AbortController>())
  const shots = useRef(new Map<string, Awaited<ReturnType<typeof liveShot>>>())
  const rendering = useRef(0)
  const proposalRef = useRef<Proposal[]>([])
  const requestRef = useRef<Request | undefined>(undefined)
  const actionsRef = useRef(actions); actionsRef.current = actions
  const dispatch = useRef<(method: string, input: Record<string, unknown>, signal: AbortSignal) => Promise<unknown>>(async () => { throw Error('Not initialized.') })
  const dimensions = () => ({ w: refs.viewport.current?.clientWidth ?? 0, h: refs.viewport.current?.clientHeight ?? 0 })
  const read = (): Live => ({ ...latest.current, viewport: dimensions(), liveCapture: refs.dom.current })
  const summary = (): Summary => ({ sessionId, projectId: latest.current.project.projectId, name: latest.current.project.app,
    revision: revision.current, permission: modeRef.current })
  const sendSummary = () => {
    window.clearTimeout(summaryTimer.current)
    summaryTimer.current = window.setTimeout(() => {
      if (paired.current && socket.current?.readyState === WebSocket.OPEN)
        socket.current.send(JSON.stringify({ type: 'summary', summary: summary() }))
    }, 70)
  }
  const publishProposals = (list: Proposal[]) => { proposalRef.current = list; setProposals(list) }
  const advance = () => { setLiveRevision(++revision.current); shots.current.clear(); sendSummary() }
  useLayoutEffect(() => {
    const old = latest.current
    const same = <T,>(a: T[], b: T[]) => a === b || a.length === b.length && a.every((value, i) => value === b[i])
    const changed = old.project !== data.project || !same(old.selected, data.selected) || !same(old.elementIds, data.elementIds) ||
      !same(old.elements, data.elements) || old.prototype !== data.prototype
    if (old.project.projectId !== data.project.projectId) {
      publishProposals([]); requestRef.current = undefined; setRequest(undefined); setReport(undefined); setDelivery('manual')
    }
    latest.current = data
    if (changed) advance()
  }, [data.project, data.selected, data.elementIds, data.elements, data.prototype])
  useEffect(() => {
    const node = refs.viewport.current
    if (!node) return
    let size = dimensions()
    const ro = new ResizeObserver(() => {
      const next = dimensions()
      if (next.w !== size.w || next.h !== size.h) { size = next; advance() }
    })
    ro.observe(node)
    return () => ro.disconnect()
  }, [refs.viewport, data.prototype])
  const getProposal = (key: unknown) => {
    const p = proposalRef.current.find(p => p.id === key && p.projectId === latest.current.project.projectId)
    if (!p) throw Error('Proposal not found in this live browser project.')
    return p
  }
  const targetFor = (input: Record<string, unknown>, method: string): Target => {
    const live = latest.current
    const proposal = proposalRef.current.find(p => p.id === input.proposalId)
    const change = proposal?.changes[0]
    const op = Array.isArray(input.operations) ? input.operations[0] : undefined
    const note = live.project.annotations.find(n => n.id === (input.commentId ?? input.noteId ?? op?.noteId ??
      (change?.kind === 'note' ? change.id : undefined)))
    const explicitElement = input.elementId ?? op?.elementId ?? note?.anchor.elementId ?? (change?.kind === 'element' ? change.id :
      method === 'atlas_get_selected_element' || method === 'atlas_capture_selection' ? live.elementIds.at(-1) : undefined)
    const element = live.elements.find(e => e.id === explicitElement)
    const screen = live.project.frames.find(f => f.id === (element?.screenId ?? input.screenId ?? input.pageId ?? op?.screenId ??
      note?.anchor.screenId ?? change?.screenId ?? (change?.kind === 'frame' ? change.id : undefined) ??
      (['atlas_get_current_frame', 'atlas_capture_selection', 'atlas_capture_frame'].includes(method) ? live.selected.at(-1) : undefined)))
    return { screenId: screen?.id, elementId: element?.id }
  }
  const requireRevision = (given: unknown) => {
    if (given !== revision.current) throw Error(`Workspace revision changed (current ${revision.current}). Re-read live context and prepare a fresh proposal.`)
  }
  const preview = (p: Proposal) => ({ ...p, stale: p.expectedRevision !== revision.current, currentRevision: revision.current })
  const offer = (title: string, changes: Proposal['changes'], revertedChange?: string) => {
    const active = proposalRef.current.filter(p => p.status === 'pending' || p.status === 'approved')
    if (active.length >= 40) throw Error('Too many proposals. Review or reject pending proposals first.')
    const p: Proposal = { id: id(), title, changes, sessionId, projectId: latest.current.project.projectId,
      expectedRevision: revision.current, status: 'pending', revertedChange, validated: true }
    publishProposals([...proposalRef.current.slice(-59), p])
    return preview(p)
  }
  const apply = (p: Proposal, expectedRevision: unknown) => {
    if (modeRef.current !== 'approved') throw Error('Switch the browser to Approved Editing to apply changes.')
    requireRevision(expectedRevision)
    requireRevision(p.expectedRevision)
    if (p.status !== 'approved') throw Error('You must approve this proposal in Frame Atlas before it can be applied.')
    const next = commitProposal(latest.current.project, p)
    // Lock the revision synchronously so two requests at the same revision cannot both commit.
    latest.current = { ...latest.current, project: next,
      elements: [...next.elements, ...latest.current.elements.filter(e => e.sourceType === 'dom')] }
    advance()
    publishProposals(proposalRef.current.map(x => x.id === p.id ? { ...x, status: 'applied' } : x))
    actionsRef.current.commit(next)
    sendSummary()
    return { applied: true, proposalId: p.id, resultingRevision: revision.current,
      targets: p.changes.map(c => ({ kind: c.kind, id: c.id })), verified: false }
  }
  const decision = (key: string, decision: 'approved' | 'rejected' | 'apply') => {
    const action = decision === 'apply' ? 'apply-change' : 'approve'
    const target = targetFor({ proposalId: key }, '')
    const operationId = id()
    activity.emit({ source: 'user', action, status: 'started', operationId, ...target, revision: revision.current })
    try {
      const p = getProposal(key)
      if (decision === 'apply') { apply(p, revision.current); activity.finish(operationId, 'completed', target, revision.current); return }
      if (p.status === 'applied' || p.status === 'rejected') throw Error('This proposal is no longer pending.')
      if (decision === 'approved') {
        if (modeRef.current !== 'approved') throw Error('Switch to Approved Editing to approve workspace edits.')
        requireRevision(p.expectedRevision)
      }
      publishProposals(proposalRef.current.map(x => x.id === key ? { ...x, status: decision } : x))
      activity.clearAgentApproval()
      activity.finish(operationId, 'completed', target, revision.current)
      setDetail(decision === 'approved' ? 'Proposal approved. Apply it locally or call atlas_apply_approved_changes.' : 'Proposal rejected.')
    } catch (error) { activity.finish(operationId, 'failed'); setDetail(error instanceof Error ? error.message : 'Could not update proposal.') }
  }
  const setMode = (next: Mode) => {
    modeRef.current = next; setModeState(next)
    if (next !== 'approved') publishProposals(proposalRef.current.map(p => p.status === 'approved' ? { ...p, status: 'pending' } : p))
    sendSummary()
  }
  const linkChat = (value: string) => {
    const next = value.trim()
    if (next && !openCodeSession.safeParse(next).success) { setDetail('Enter a valid OpenCode session ID beginning with ses.'); return }
    setChat(next)
    try { if (next) sessionStorage.setItem(linkKey, next); else sessionStorage.removeItem(linkKey) } catch { /* optional storage */ }
    setDetail(next ? 'OpenCode chat linked for this tab. Click Inspect to send a review request.' : 'OpenCode chat unlinked. Manual handoff is available.')
  }
  useEffect(() => {
    if (delivery !== 'sending') return
    const timer = window.setTimeout(() => {
      setDelivery('manual')
      setDetail('Delivery was not confirmed. Check OpenCode before retrying or use manual handoff.')
    }, 16000)
    return () => window.clearTimeout(timer)
  }, [delivery, request?.id])
  const startInspection = (scope: string, goal: Request['goal'] = 'analyze') => {
    if (delivery === 'sending') return
    try {
      const live = read()
      const r: Request = { id: id(), scope, goal, screenId: live.selected[0], elementId: live.elementIds.at(-1),
        at: new Date().toISOString(), revision: revision.current }
      const measured = liveRead('atlas_analyze', live, r) as Report
      setReport(measured)
      activity.emit({ source: 'user', action: 'inspect', status: 'completed', screenId: r.screenId, elementId: r.elementId, revision: r.revision })
      setDelivery('manual')
      if (paired.current && modeRef.current !== 'read-only') {
        requestRef.current = r; setRequest(r)
        const ws = socket.current
        if (chat && goal === 'analyze' && ws?.readyState === WebSocket.OPEN) {
          // Order matters: update the companion before dispatch, without the normal debounce.
          ws.send(JSON.stringify({ type: 'summary', summary: summary() }))
          ws.send(JSON.stringify({ type: 'dispatch-inspection', requestId: r.id, target: chat, revision: r.revision, projectId: live.project.projectId }))
          setDelivery('sending'); setDetail('Sending inspection to the linked OpenCode chat…')
        } else setDetail(`Inspection request queued (${r.id.slice(0, 8)}). Ask OpenCode to check the pending request.`)
      } else setDetail('Local deterministic checks only. AI reasoning requires a connected client; no results were fabricated.')
    } catch (e) { setDetail(e instanceof Error ? e.message : 'Analysis unavailable.') }
  }

  dispatch.current = async (method, args, signal) => {
    if (!paired.current || !isTool(method)) throw Error('This browser session is not paired or the operation is unsupported.')
    const def = tools[method]
    const input = def.input.parse(args) as Record<string, unknown>
    if (input.sessionId && input.sessionId !== sessionId) throw Error('Wrong browser session.')
    if (def.kind === 'write' && modeRef.current === 'read-only') throw Error('This browser is in Read Only mode.')
    if (input.atRevision !== undefined) requireRevision(input.atRevision)
    const live = read()
    const at = revision.current
    const identity = () => ({ sessionId, projectId: live.project.projectId, revision: at })
    if (def.kind === 'image') {
      const { sessionId: _, atRevision: __, ...options } = input
      const cacheKey = JSON.stringify([at, method, options])
      const cached = shots.current.get(cacheKey)
      const render = async () => {
        if (rendering.current >= 2) throw Error('This tab is already rendering two captures. Await them before requesting more.')
        rendering.current++
        try { return await liveShot(method, live, input, signal) }
        finally { rendering.current-- }
      }
      const shot = cached ?? await render()
      const { data, image } = shot
      signal.throwIfAborted()
      if (latest.current.project.projectId !== live.project.projectId) throw Error('The project changed during capture.')
      if (revision.current !== at && (input.atRevision !== undefined || data.surface === 'live-prototype'))
        throw Error('The workspace changed during capture. Refresh the live revision and retry.')
      if (!cached && at === revision.current && data.surface === 'artboard' && image.length <= 1_000_000) {
        if (shots.current.size >= 4) shots.current.delete(shots.current.keys().next().value!)
        shots.current.set(cacheKey, shot)
      }
      return { ...identity(), data, image }
    }
    let result: unknown
    if (method === 'atlas_get_inspection_request') result = { request: requestRef.current ?? null }
    else if (method === 'atlas_publish_findings') {
      const r = requestRef.current
      if (!r || r.id !== input.requestId) throw Error('No matching inspection request is awaiting results.')
      if (input.expectedRevision !== r.revision) throw Error('Findings must refer to the evidence revision of this inspection request.')
      const findings = input.findings as Diagnostic[]
      if (findings.some(f => f.screenId && !live.project.frames.some(s => s.id === f.screenId) ||
          f.elementId && !live.elements.some(e => e.id === f.elementId && (!f.screenId || f.screenId === e.screenId))))
        throw Error('A finding refers to an unknown screen or element.')
      setReport({ source: 'OpenCode client', findings, evidenceRevision: r.revision,
        limitations: ['Client-provided interpretation. Verify its evidence before making changes.'] })
      const stale = r.revision !== at
      requestRef.current = undefined; setRequest(undefined); setDelivery('manual')
      setDetail(stale ? 'Findings received for an earlier view.' : 'Findings received from the paired MCP client.')
      result = { received: findings.length, evidenceRevision: r.revision, stale }
    } else if (method === 'atlas_select_element') {
      const key = String(input.elementId)
      if (!live.elements.some(e => e.id === key)) throw Error('Element not found.')
      actionsRef.current.select(key); result = { requested: true, elementId: key }
    } else if (method === 'atlas_focus_screen') {
      const key = String(input.screenId)
      if (!live.project.frames.some(f => f.id === key && !f.hidden)) throw Error('Visible screen not found.')
      actionsRef.current.focus(key); result = { requested: true, screenId: key }
    } else if (method === 'atlas_preview_changes') result = preview(getProposal(input.proposalId))
    else if (method === 'atlas_apply_approved_changes') {
      result = apply(getProposal(input.proposalId), input.expectedRevision)
      return { ...identity(), revision: revision.current, data: result }
    } else if (method === 'atlas_revert_change') {
      requireRevision(input.expectedRevision)
      const audit = live.project.audit.find(a => a.id === input.changeId)
      if (!audit) throw Error('Applied change not found.')
      result = offer(`Revert ${audit.title}`.slice(0, 160), revertPlan(live.project, audit), audit.id)
    } else if (method === 'atlas_propose_changes' || Object.hasOwn(shortcutOps, method)) {
      requireRevision(input.expectedRevision)
      const { expectedRevision: _, sessionId: __, atRevision: ___, ...specific } = input
      const ops = method === 'atlas_propose_changes' ? input.operations as Operation[] :
        [{ ...specific, op: shortcutOps[method] } as Operation]
      result = offer(method === 'atlas_propose_changes' ? String(input.title) : method.slice(6).replace(/_/g, ' '), planEdits(live.project, ops, live.elements))
    } else result = liveRead(method, live, input)
    return { ...identity(), data: result }
  }

  const disconnect = () => {
    connection.current++
    window.clearTimeout(retryTimer.current); window.clearTimeout(summaryTimer.current)
    paired.current = false
    shots.current.clear()
    socket.current?.close(1000, 'User disconnected'); socket.current = null
    for (const [key, task] of tasks.current) { task.abort(); activity.finish(key, 'failed') }
    activity.clearAgentApproval()
    tasks.current.clear(); setStatus('Disconnected'); setDetail('Browser session disconnected.')
    requestRef.current = undefined; setRequest(undefined); setDelivery('manual'); publishProposals([])
  }
  const connect = (token: string, port: number) => {
    if (!/^[a-f0-9]{64}$/.test(token) || !Number.isInteger(port) || port < 1024 || port > 65535) {
      setStatus('Error'); setDetail('Enter the 64-character pairing code and a valid loopback port.'); return
    }
    disconnect()
    const attempt = ++connection.current
    let retries = 0
    const start = () => {
      if (attempt !== connection.current) return
      setStatus('Connecting')
      let ws: WebSocket
      try { ws = new WebSocket(`ws://127.0.0.1:${port}/browser`) }
      catch { setStatus('Error'); setDetail('The local WebSocket is unavailable.'); return }
      socket.current = ws
      const current = () => attempt === connection.current && socket.current === ws
      ws.addEventListener('open', () => { if (current()) ws.send(JSON.stringify({ type: 'pair', token, summary: summary() })) })
      ws.addEventListener('message', async event => {
        if (!current() || typeof event.data !== 'string' || event.data.length > 1_000_000) return
        let m: unknown
        try { m = JSON.parse(event.data) } catch { return }
        if (z.object({ type: z.literal('paired') }).safeParse(m).success) {
          paired.current = true; retries = 0; setStatus('Connected'); setDetail('Paired with the local companion. OpenCode can now target this session.')
          sendSummary(); return
        }
        if (!paired.current) return
        const delivered = z.object({ type: z.literal('inspection-delivery'), requestId: z.uuid(), error: z.string().max(1000).optional() }).safeParse(m)
        if (delivered.success) {
          if (requestRef.current?.id === delivered.data.requestId) {
            setDelivery(delivered.data.error ? 'manual' : 'sent')
            setDetail(delivered.data.error ?? 'Sent to OpenCode. Waiting for findings in this tab and the linked chat.')
          }
          return
        }
        const cancel = z.object({ type: z.literal('cancel'), request: z.string() }).safeParse(m)
        if (cancel.success) { tasks.current.get(cancel.data.request)?.abort(); activity.finish(cancel.data.request, 'failed'); return }
        const parsed = incoming.safeParse(m)
        if (!parsed.success || tasks.current.has(parsed.data.request) || tasks.current.size >= 8) return
        const { request, method, input } = parsed.data
        const controller = new AbortController()
        tasks.current.set(request, controller)
        const def = isTool(method) ? tools[method] : undefined
        const action: Action = def?.kind === 'image' ? 'capture' : method === 'atlas_apply_approved_changes' ? 'apply-change' :
          method === 'atlas_propose_changes' || method === 'atlas_revert_change' || Object.hasOwn(shortcutOps, method) ? 'propose-change' :
          method === 'atlas_select_element' || method === 'atlas_focus_screen' ? 'select' : 'inspect'
        const target = def ? targetFor(input, method) : {}
        const proposal = proposalRef.current.find(p => p.id === input.proposalId)
        const related = action === 'propose-change' || action === 'apply-change' ?
          (Array.isArray(input.operations) ? input.operations.slice(1, 6).map(op => targetFor({ operations: [op] }, method)) :
            proposal?.changes.slice(1, 6).map(c => targetFor({ screenId: c.screenId ?? (c.kind === 'frame' ? c.id : undefined),
              elementId: c.kind === 'element' ? c.id : undefined, noteId: c.kind === 'note' ? c.id : undefined }, method))) : undefined
        if (def) activity.emit({ source: 'mcp-agent', action, status: def.kind === 'image' ? 'processing' : 'started', operationId: request,
          tool: method, revision: revision.current, related: related?.filter(t => t.screenId), ...target })
        try {
          const value = await dispatch.current(method, input, controller.signal)
          if (current() && !controller.signal.aborted && ws.readyState === WebSocket.OPEN) {
            const body = JSON.stringify({ type: 'result', request, value })
            if (body.length > 4_000_000) throw Error('Result too large. Request fewer records or a smaller image.')
            ws.send(body)
            const resultRevision = (value as { revision?: number })?.revision
            activity.finish(request, action === 'propose-change' ? 'awaiting-approval' : 'completed', target, resultRevision)
            const settings = activity.get().settings
            if (def?.kind === 'read' && target.screenId && input.atRevision === undefined &&
                settings.enabled && settings.mcp && settings.autoFocus) actionsRef.current.reveal(target)
          }
        } catch (error) {
          activity.finish(request, 'failed')
          if (current() && ws.readyState === WebSocket.OPEN && !controller.signal.aborted)
            ws.send(JSON.stringify({ type: 'result', request, error: (error instanceof Error ? error.message : 'Request failed.').slice(0, 1000) }))
        } finally { tasks.current.delete(request) }
      })
      ws.addEventListener('error', () => { if (current()) setDetail('Could not reach the loopback companion. Check the port and allowed browser origin.') })
      ws.addEventListener('close', e => {
        if (!current()) return
        paired.current = false; socket.current = null
        setDelivery('manual')
        for (const [key, task] of tasks.current) { task.abort(); activity.finish(key, 'failed') }
        activity.clearAgentApproval()
        tasks.current.clear()
        // Invalidate approvals on any connection loss. A reconnect must not replay them.
        publishProposals(proposalRef.current.map(p => p.status === 'approved' ? { ...p, status: 'pending' } : p))
        setStatus('Error')
        if (e.code === 1008) setDetail('Pairing rejected. Check the code from the currently running companion.')
        else if (retries++ < 3) {
          setDetail('Companion connection lost; reconnecting…')
          retryTimer.current = window.setTimeout(start, 800 * retries)
        } else setDetail('Companion disconnected. Connect again when it is running.')
      })
    }
    start()
  }
  useEffect(() => () => {
    connection.current++; clearTimeout(retryTimer.current); clearTimeout(summaryTimer.current)
    socket.current?.close(); for (const task of tasks.current.values()) task.abort()
  }, [])
  return { sessionId, mode, setMode, status, detail, connect, disconnect, proposals, decision, request, report,
    startInspection, revision: liveRevision, chat, linkChat, delivery }
}
