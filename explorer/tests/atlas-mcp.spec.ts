import { spawn, type ChildProcess } from 'node:child_process'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import { existsSync } from 'node:fs'
import { createServer } from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'
import { expect, test, type Page } from '@playwright/test'

const root = (p: Page) => p.getByLabel('Infinite canvas')
const canvasFrame = (p: Page, key: string) => p.locator(`[data-frame="${key}"]`)
const agent = (p: Page) => p.getByLabel('AI Inspector', { exact: true })
const demo = (p: Page) => p.frameLocator('iframe[title="Interactive SNTCH screen"]')
const token = 'ca'.repeat(32)
async function selectScreen(p: Page, title: string) {
  await p.getByRole('textbox', { name: 'Search screens' }).fill(title)
  await p.getByRole('button', { name: title, exact: true }).click()
}
async function drawRegion(p: Page, screen: string, rect: { x: number; y: number; w: number; h: number }, name: string) {
  const f = (await canvasFrame(p, screen).boundingBox())!
  const x = f.x + f.width * rect.x, y = f.y + f.height * rect.y
  await p.mouse.move(x, y); await p.mouse.down()
  await p.mouse.move(x + f.width * rect.w, y + f.height * rect.h, { steps: 6 }); await p.mouse.up()
  const modal = p.getByRole('dialog', { name: 'Identify manual element' })
  await modal.getByLabel('Manual element name').fill(name)
  await modal.getByRole('button', { name: 'Save manual element' }).click()
  return (await p.getByTestId('element-id').textContent())!
}

test('defines and selects nested screenshot regions without moving the artboard, and attaches exact comments', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByText('Saved locally')).toBeVisible()
  await selectScreen(page, 'Teacher sign in')
  await root(page).press('e')
  const f = '04-teacher-login', before = await canvasFrame(page, f).getAttribute('style')
  const parent = await drawRegion(page, f, { x: .1, y: .13, w: .8, h: .45 }, 'Form region')
  await page.getByRole('button', { name: 'Draw manual element' }).click()
  const child = await drawRegion(page, f, { x: .23, y: .32, w: .45, h: .08 }, 'Login button')
  await expect(page.getByText('Button · Manual Region')).toBeVisible()
  await expect(page.getByText('No computed styles or event data for an image.')).toBeVisible()
  expect(await canvasFrame(page, f).getAttribute('style')).toBe(before)
  const box = (await canvasFrame(page, f).boundingBox())!
  await page.mouse.move(box.x + box.width * .4, box.y + box.height * .35)
  await expect(page.locator(`[data-element-overlay="${child}"]`)).toHaveClass(/current/)
  const status = page.getByRole('complementary', { name: 'Live interaction' })
  await expect(status.getByText(/Login button.*manual region/)).toBeVisible()
  await page.keyboard.down('Alt'); await page.mouse.click(box.x + box.width * .4, box.y + box.height * .35); await page.keyboard.up('Alt')
  await expect(page.getByTestId('element-id')).toHaveText(parent)
  await page.mouse.click(box.x + box.width * .4, box.y + box.height * .35)
  await expect(page.getByTestId('element-id')).toHaveText(child)
  await expect(status.getByText('Select · Completed')).toBeVisible()
  expect(await page.locator('.live-pulse').evaluate(el => el.getAnimations({ subtree: true }).length)).toBeGreaterThan(0)
  await root(page).press('c')
  const d = page.getByRole('dialog', { name: 'Add comment' })
  await expect(d.getByLabel('Element name (optional)')).toHaveValue('Login button')
  await d.getByRole('textbox', { name: 'Comment', exact: true }).fill('Keep the identified login button centered.')
  await d.getByRole('button', { name: 'Save comment' }).click()
  await expect(page.locator(`[data-element-overlay="${child}"]`)).toHaveClass(/current/)
  const marker = page.getByRole('button', { name: 'Select comment 1' }), a = (await marker.boundingBox())!
  await root(page).press('v')
  await page.mouse.move(box.x + 10, box.y + 32); await page.mouse.down()
  await page.mouse.move(box.x + 48, box.y + 64, { steps: 5 }); await page.mouse.up()
  const b = (await marker.boundingBox())!
  expect(b.x - a.x).toBeCloseTo(38, 0)
  expect(b.y - a.y).toBeCloseTo(32, 0)
  await root(page).press('e')
  const region = page.locator(`[data-element-overlay="${child}"]`)
  for (const zoom of ['+', '-']) {
    await root(page).press(zoom)
    const start = (await region.boundingBox())!
    const x = start.x + start.width / 2, y = start.y + start.height / 2
    await page.keyboard.down('Control')
    await page.mouse.move(x, y); await page.mouse.down()
    await page.mouse.move(x + 12, y + 10, { steps: 4 })
    await expect(status.getByText('Drag · Dragging')).toBeVisible()
    const preview = (await region.boundingBox())!
    expect(preview.x - start.x).toBeCloseTo(12, 0)
    expect(preview.y - start.y).toBeCloseTo(10, 0)
    await page.mouse.up(); await page.keyboard.up('Control')
    await expect(status.getByText('Drag · Completed')).toBeVisible()
  }
})

test.describe('native MCP with a paired browser', () => {
  let child: ChildProcess, scratch: string, credentials: string, port: number, client: Client
  test.beforeAll(async () => {
    const socket = createServer()
    await new Promise<void>(res => socket.listen(0, '127.0.0.1', res))
    const address = socket.address()
    if (!address || typeof address === 'string') throw Error('Missing test port.')
    port = address.port
    await new Promise<void>(res => socket.close(() => res()))
    scratch = await mkdtemp(join(existsSync('/tmp/opencode') ? '/tmp/opencode' : tmpdir(), 'atlas-mcp-test-'))
    credentials = join(scratch, 'bridge.json')
    // Replace only the companion's OpenCode CLI for deterministic, no-provider dispatch tests.
    await writeFile(join(scratch, 'opencode'), `#!${process.execPath}
const fs = require('node:fs');
const [api, method, path, flag, body] = process.argv.slice(2);
if (api !== 'api') process.exit(2);
if (method === 'get' && path === '/api/session/ses_test_chat')
  console.log(JSON.stringify({ data: { id: 'ses_test_chat', location: { directory: process.cwd() } } }));
else if (method === 'post' && path === '/api/session/ses_test_chat/prompt' && flag === '--data') {
  fs.writeFileSync(${JSON.stringify(join(scratch, 'dispatch.json'))}, body);
  console.log(JSON.stringify({ data: {} }));
} else process.exit(2);
`, { mode: 0o700 })
    child = spawn(process.execPath, ['dist-mcp/mcp/bridge.js'], {
      env: { ...process.env, FRAME_ATLAS_BRIDGE_PORT: String(port), FRAME_ATLAS_BRIDGE_FILE: credentials, FRAME_ATLAS_PAIRING_TOKEN: token,
        FRAME_ATLAS_ORIGINS: 'http://127.0.0.1:4173', PATH: `${scratch}:${process.env.PATH}` }, stdio: ['ignore', 'pipe', 'pipe'],
    })
    await new Promise<void>((res, rej) => {
      const timer = setTimeout(() => rej(Error('Companion did not start.')), 8000)
      child.stdout?.on('data', buf => { if (String(buf).includes('bridge ready')) { clearTimeout(timer); res() } })
      child.once('exit', code => { clearTimeout(timer); rej(Error(`Companion exited: ${code}`)) })
    })
    client = new Client({ name: 'atlas-playwright', version: '1.0.0' })
    await client.connect(new StdioClientTransport({ command: process.execPath, args: ['dist-mcp/mcp/server.js'], env: { FRAME_ATLAS_BRIDGE_FILE: credentials } }))
  })
  test.afterAll(async () => {
    await client?.close()
    if (child && child.exitCode === null) {
      const exited = new Promise<void>(resolve => child.once('exit', () => resolve()))
      child.kill('SIGTERM')
      await exited
    }
    if (scratch) await rm(scratch, { recursive: true, force: true })
  })
  const call = (name: string, args: Record<string, unknown> = {}) => client.callTool({ name, arguments: args })
  async function value(name: string, args: Record<string, unknown> = {}) {
    const r = await call(name, args)
    expect(r.isError, JSON.stringify(r.content).slice(0, 2000)).not.toBe(true)
    // Protocol schemas and tool content are checked by the SDK client; test assertions inspect the payload.
    return r.structuredContent as Record<string, any>
  }
  async function connect(p: Page) {
    await p.getByRole('button', { name: 'AI Inspector', exact: true }).click()
    await agent(p).getByLabel('Browser pairing code').fill(token)
    await agent(p).getByLabel('Loopback port').fill(String(port))
    await agent(p).getByRole('button', { name: 'Connect MCP' }).click()
    await expect(p.getByTestId('atlas-status')).toHaveText('Connected')
    const printed = (await p.getByTestId('atlas-session').textContent())!
    return printed.replace('Session: ', '')
  }
  test('discovers stdio tools, pairs sessions, reads live selection and returns a real PNG', async ({ page, context }) => {
    const list = await client.listTools()
    expect(list.tools.map(t => t.name)).toContain('atlas_capture_workspace')
    const resources = await client.listResources()
    expect(resources.resources[0].uri).toBe('atlas://sessions')
    expect((await call('atlas_get_workspace')).isError).toBe(true)
    const unauth = await fetch(`http://127.0.0.1:${port}/rpc`, { method: 'POST', headers: { Origin: 'https://untrusted.invalid' },
      body: JSON.stringify({ method: 'atlas_list_sessions', input: {} }) })
    expect(unauth.status).toBe(403)
    await page.goto('/')
    await expect(page.getByText('Saved locally')).toBeVisible()
    const sessionId = await connect(page)
    expect((await value('atlas_list_sessions')).sessions[0].sessionId).toBe(sessionId)
    await selectScreen(page, 'Student sign in')
    const workspace = await value('atlas_get_workspace', { sessionId })
    expect(workspace.data.selectedScreenIds).toEqual(['05-student-login'])
    const shot = await call('atlas_capture_screen', { sessionId, screenId: '05-student-login', scale: 1 })
    expect(shot.isError, JSON.stringify(shot.content).slice(0, 500)).not.toBe(true)
    const png = (shot.content as { type: string; data?: string }[]).find(x => x.type === 'image')!
    expect(Buffer.from(png.data!, 'base64').subarray(1, 4).toString()).toBe('PNG')
    expect(shot.structuredContent).toMatchObject({ data: { width: 300, height: 650, surface: 'artboard' } })
    const activity = page.getByRole('complementary', { name: 'Live interaction' })
    await expect(activity.locator('[data-source="mcp-agent"]')).toContainText('Capture screenshot · Completed')
    const second = await context.newPage()
    await second.goto('/')
    await expect(second.getByText('Saved locally')).toBeVisible()
    await second.getByRole('textbox', { name: 'Application name' }).fill('Second Atlas workspace')
    await second.getByRole('textbox', { name: 'Application name' }).press('Enter')
    await second.getByRole('button', { name: 'Start empty workspace' }).click()
    const secondId = await connect(second)
    expect((await value('atlas_get_workspace', { sessionId: secondId })).data.projectName).toBe('Second Atlas workspace')
    expect((await value('atlas_get_workspace', { sessionId })).data.projectName).toBe('SNTCH')
    expect(JSON.stringify((await call('atlas_get_workspace')).content)).toContain('Multiple Frame Atlas tabs')
    await agent(page).getByRole('button', { name: 'Disconnect browser' }).click()
    expect((await call('atlas_get_workspace', { sessionId })).isError).toBe(true)
    await second.close()
  })

  test('measures actual prototype DOM, selects a nested label and reports screenshots and evidence over MCP', async ({ page }) => {
    await page.goto('/')
    await expect(page.getByText('Saved locally')).toBeVisible()
    const sessionId = await connect(page)
    await selectScreen(page, 'Choose a role')
    await root(page).press('e')
    await page.getByRole('button', { name: 'Inspect live prototype DOM' }).click()
    const live = demo(page)
    await expect(live.getByRole('button', { name: /I'm a Teacher/ })).toBeVisible()
    await expect(page.getByRole('textbox', { name: 'Search elements' })).toBeVisible()
    await expect.poll(async () => (await value('atlas_list_elements', { sessionId, screenId: '03-access' })).data.total).toBeGreaterThan(5)
    await live.locator('.role b').first().click()
    await expect.poll(async () => (await value('atlas_get_selected_element', { sessionId })).data.items[0]?.name).toBe("I'm a Teacher")
    const selected = await value('atlas_get_selected_element', { sessionId })
    expect(selected.data.items[0]).toMatchObject({ name: "I'm a Teacher", type: 'Text', sourceType: 'dom', DOMActive: true })
    await expect(page.getByRole('complementary', { name: 'Live interaction' }).locator('[data-source="mcp-agent"]')).toContainText("I'm a Teacher")
    const parent = selected.data.items[0].parentId
    await live.locator('.role b').first().click({ modifiers: ['Alt'] })
    await expect.poll(async () => (await value('atlas_get_selected_element', { sessionId })).data.items[0]?.id).toBe(parent)
    const button = (await value('atlas_get_element', { sessionId, elementId: parent })).data.element
    expect(button).toMatchObject({ sourceType: 'dom', type: 'Button', sourceReference: { filePath: 'user-resources/prototypes/sntch-prototype.html', componentName: 'V.access' } })
    expect(button.properties.width).toBeGreaterThan(0)
    await live.locator('.role').first().evaluate(el => { (el as HTMLElement).style.width = '140px'; (el as HTMLElement).style.marginLeft = '55px' })
    await expect.poll(async () => (await value('atlas_analyze', { sessionId, scope: 'element', elementId: parent })).data.findings
      .some((f: { title: string }) => f.title.includes('Center differs'))).toBe(true)
    const captured = await call('atlas_capture_element', { sessionId, elementId: parent, scale: 1 })
    expect(captured.isError, JSON.stringify(captured.content).slice(0, 1000)).not.toBe(true)
    expect(captured.structuredContent).toMatchObject({ data: { surface: 'live-prototype', elementId: parent } })
    const png = (captured.content as { type: string; data?: string }[]).find(c => c.type === 'image')
    expect(png).toBeDefined()
    const colors = await page.evaluate(async base64 => {
      const image = new Image()
      image.src = `data:image/png;base64,${base64}`
      await image.decode()
      const canvas = document.createElement('canvas')
      canvas.width = image.width; canvas.height = image.height
      const ctx = canvas.getContext('2d')!
      ctx.drawImage(image, 0, 0)
      const pixels = ctx.getImageData(0, 0, canvas.width, canvas.height).data
      const palette = new Set<number>()
      for (let i = 0; i < pixels.length; i += 4)
        palette.add((pixels[i] << 16) | (pixels[i + 1] << 8) | pixels[i + 2])
      return palette.size
    }, png?.data ?? '')
    expect(colors).toBeGreaterThan(10)
  })

  test('combines revision-pinned page, element, annotation and graph context with bounded captures', async ({ page }) => {
    await page.goto('/')
    await selectScreen(page, 'Teacher sign in')
    await root(page).press('e')
    const elementId = await drawRegion(page, '04-teacher-login', { x: .2, y: .35, w: .5, h: .1 }, 'Submit')
    await root(page).press('c')
    const dialog = page.getByRole('dialog', { name: 'Add comment' })
    await dialog.getByRole('textbox', { name: 'Comment', exact: true }).fill('Check spacing above Submit.')
    await dialog.getByRole('button', { name: 'Save comment' }).click()
    const sessionId = await connect(page)
    const active = await value('atlas_get_current_frame', { sessionId })
    const pageId = active.data.frame.id
    expect(pageId).toBe('04-teacher-login')
    const pin = { sessionId, atRevision: active.revision }
    const [batch, pages, bounds, links, viewport, graph, annotations] = await Promise.all([
      value('atlas_get_page_context', { ...pin, pageIds: [pageId, pageId, '03-access'], itemsPerPage: 1 }),
      value('atlas_list_pages', { ...pin, limit: 2 }), value('atlas_get_element_bounds', { ...pin, elementId }),
      value('atlas_get_element_relationships', { ...pin, elementId }), value('atlas_get_viewport', pin),
      value('atlas_get_navigation_graph', { ...pin, limit: 1 }), value('atlas_get_workspace_annotations', { ...pin, pageId }),
    ])
    expect(batch.data.pages).toHaveLength(2)
    expect(batch.data.pages[0].elements.items[0].id).toBe(elementId)
    const comment = batch.data.pages[0].comments.items[0]
    expect(comment.anchor.elementId).toBe(elementId)
    expect(pages.data.nextOffset).toBe(2)
    expect(bounds.data.rectangle.w).toBeCloseTo(150, -1)
    expect(links.data.parent).toBeNull()
    expect(viewport.data.visibleScreens.total).toBeGreaterThan(0)
    expect(graph.data.items[0]).toHaveProperty('destinationStatus')
    expect(annotations.data.total).toBe(0)
    const detail = await value('atlas_get_comment', { ...pin, commentId: comment.id })
    expect(detail.data.capture).toMatchObject({ tool: 'atlas_capture_element', available: true, elementId })
    expect((await value('atlas_get_comments_by_page', { ...pin, pageId })).data.total).toBe(1)
    expect((await value('atlas_get_comments_by_element', { ...pin, elementId })).data.total).toBe(1)
    expect((await value('atlas_get_page_connections', { ...pin, pageId: '03-access' })).data.total).toBeGreaterThan(0)
    expect((await value('atlas_get_interaction_targets', { ...pin, pageId: '03-access' })).data.items[0].evidence).toBe('declared-page-flow')
    for (const [name, args] of [
      ['atlas_capture_page', { pageId }], ['atlas_capture_grid', { axis: 'rows', indices: [1, 2] }],
      ['atlas_capture_region', { bounds: bounds.data.rectangle }], ['atlas_capture_frame', {}],
    ] as const) {
      const result = await call(name, { ...pin, ...args, scale: .2 })
      expect(result.isError, JSON.stringify(result.content).slice(0, 400)).not.toBe(true)
      expect((result.content as { type: string }[]).some(c => c.type === 'image')).toBe(true)
    }
    await selectScreen(page, 'Choose a role')
    expect((await call('atlas_get_page', { ...pin, pageId })).isError).toBe(true)
    expect((await value('atlas_get_current_frame', { sessionId })).data.frame.id).toBe('03-access')
  })

  test('dispatches one-click review to a linked chat and labels a late report', async ({ page }) => {
    await page.goto('/')
    await expect(page.getByText('Saved locally')).toBeVisible()
    const sessionId = await connect(page)
    const ui = agent(page)
    await ui.getByLabel('OpenCode session ID').fill('ses_missing')
    await ui.getByRole('button', { name: 'Link OpenCode chat' }).click()
    await ui.getByRole('button', { name: 'Inspect current view' }).click()
    await expect(ui.getByText(/Could not open the linked OpenCode chat/)).toBeVisible()
    await expect(ui.getByText(/manual handoff/)).toBeVisible()
    await ui.getByRole('button', { name: 'Unlink OpenCode chat' }).click()
    await ui.getByLabel('OpenCode session ID').fill('ses_test_chat')
    await ui.getByRole('button', { name: 'Link OpenCode chat' }).click()
    await page.reload()
    await expect(page.getByText('Saved locally')).toBeVisible()
    const paired = await connect(page)
    expect(paired).not.toBe(sessionId)
    await expect(ui.getByText('ses_test_chat', { exact: true })).toBeVisible()
    await ui.getByRole('button', { name: 'Inspect current view' }).click()
    await expect(ui.getByText(/Sent to OpenCode/)).toBeVisible()
    const { data } = await value('atlas_get_inspection_request', { sessionId: paired })
    const request = data.request
    const prompt = JSON.parse(await readFile(join(scratch, 'dispatch.json'), 'utf8'))
    expect(prompt.delivery).toBe('queue')
    expect(prompt.text).toContain(request.id)
    expect(prompt.text).toContain(paired)
    expect(prompt.text).toContain('Do not edit files')
    await selectScreen(page, 'Choose a role')
    const fresh = await value('atlas_get_workspace', { sessionId: paired })
    expect(fresh.revision).toBeGreaterThan(request.revision)
    const report = { sessionId: paired, requestId: request.id, findings: [{
      title: 'Snapshot observation', description: 'Observed before the selection moved.', evidence: ['Pinned reference PNG.'],
      severity: 'low', confidence: .8, status: 'likely',
    }] }
    expect((await call('atlas_publish_findings', { ...report, expectedRevision: fresh.revision })).isError).toBe(true)
    expect((await value('atlas_publish_findings', { ...report, expectedRevision: request.revision })).data.stale).toBe(true)
    await expect(ui.getByText(/Earlier view/)).toBeVisible()
    await expect(ui.getByText('Snapshot observation')).toBeVisible()
    expect((await call('atlas_publish_findings', { ...report, expectedRevision: request.revision })).isError).toBe(true)
  })

  test('shows a correlated MCP render in progress and records its real success and failure', async ({ page }) => {
    await page.goto('/')
    await expect(page.getByText('Saved locally')).toBeVisible()
    await selectScreen(page, 'Teacher sign in')
    const sessionId = await connect(page)
    await page.evaluate(() => {
      const original = HTMLCanvasElement.prototype.toBlob
      HTMLCanvasElement.prototype.toBlob = function (callback, type, quality) {
        original.call(this, blob => setTimeout(() => callback(blob), 800), type, quality)
      }
    })
    const panel = page.getByRole('complementary', { name: 'Live interaction' })
    const agentLine = panel.locator('.live-now [data-source="mcp-agent"]')
    const capture = call('atlas_capture_screen', { sessionId, screenId: '04-teacher-login' })
    await expect(agentLine).toContainText('Capture screenshot · Processing')
    await expect(page.locator('.live-outline.live-agent.processing')).toHaveCount(1)
    expect((await capture).isError).not.toBe(true)
    await expect(agentLine).toContainText('Capture screenshot · Completed')
    expect((await call('atlas_capture_screen', { sessionId, screenId: '04-teacher-login', scale: 4 })).isError).toBe(true)
    await expect(agentLine).toContainText('Capture screenshot · Failed')
    await panel.getByRole('button', { name: 'Live Interaction', exact: true }).click()
    await panel.getByText('Interaction history', { exact: true }).click()
    const [file] = await Promise.all([page.waitForEvent('download'), panel.getByRole('button', { name: 'Export activity JSON' }).click()])
    const events = JSON.parse(await readFile((await file.path())!, 'utf8')) as { action: string; status: string; operationId: string }[]
    const captures = events.filter(e => e.action === 'capture')
    expect(captures.map(e => e.status)).toEqual(['completed', 'failed'])
    expect(new Set(captures.map(e => e.operationId)).size).toBe(2)
  })

  test('requires fresh revisions and browser approval, applies and reverts allowlisted edits, and reads linked issues', async ({ page }) => {
    await page.goto('/')
    await expect(page.getByText('Saved locally')).toBeVisible()
    const sessionId = await connect(page)
    const p = { sessionId }
    await agent(page).getByLabel('MCP permission').selectOption('read-only')
    expect((await call('atlas_create_comment', { ...p, expectedRevision: 1, screenId: '01-splash', content: 'Not allowed.' })).isError).toBe(true)
    await agent(page).getByLabel('MCP permission').selectOption('approved')
    await selectScreen(page, 'Teacher sign in')
    await root(page).press('e')
    const elementId = await drawRegion(page, '04-teacher-login', { x: .2, y: .35, w: .5, h: .1 }, 'Login control')
    await page.getByRole('button', { name: 'AI Inspector', exact: true }).click()
    const workspace = await value('atlas_get_workspace', p)
    const proposal = await value('atlas_propose_changes', { ...p, expectedRevision: workspace.revision, title: 'Review login spacing', operations: [
      { op: 'manual_region', elementId, name: 'Centered login reference' },
      { op: 'create_comment', screenId: '04-teacher-login', elementId, content: 'Check alignment after source edits.', priority: 'high' },
    ] })
    const proposalId = proposal.data.id
    const activity = page.getByRole('complementary', { name: 'Live interaction' })
    await expect(activity.locator('.live-now [data-source="mcp-agent"]')).toContainText('Propose change · Awaiting approval')
    expect((await value('atlas_get_element', { ...p, elementId })).data.element.name).toBe('Login control')
    const latest = { ...p, proposalId, expectedRevision: proposal.data.expectedRevision }
    expect((await call('atlas_apply_approved_changes', latest)).isError).toBe(true)
    expect((await call('atlas_apply_approved_changes', { ...latest, expectedRevision: 1 })).isError).toBe(true)
    await expect(agent(page).getByText('Review login spacing', { exact: true })).toBeVisible()
    await agent(page).getByRole('button', { name: 'Approve proposal' }).click()
    expect((await value('atlas_preview_changes', { ...p, proposalId })).data.status).toBe('approved')
    const applied = await value('atlas_apply_approved_changes', latest)
    await expect(activity.locator('.live-now [data-source="mcp-agent"]')).toContainText('Apply change · Completed')
    expect(applied.data.applied).toBe(true)
    const comments = await value('atlas_get_comments', { ...p, elementId, resolved: false })
    expect(comments.data.items[0]).toMatchObject({ content: 'Check alignment after source edits.', anchor: { elementId, screenId: '04-teacher-login' } })
    const history = await value('atlas_get_change_history', p)
    expect(history.data.items[0].id).toBe(proposalId)
    const refreshed = await value('atlas_get_workspace', p)
    const reverted = await value('atlas_revert_change', { ...p, changeId: proposalId, expectedRevision: refreshed.revision })
    await agent(page).getByRole('button', { name: 'Approve proposal' }).click()
    await value('atlas_apply_approved_changes', { ...p, proposalId: reverted.data.id, expectedRevision: reverted.data.expectedRevision })
    expect((await value('atlas_get_element', { ...p, elementId })).data.element.name).toBe('Login control')
    expect((await value('atlas_get_comments', { ...p, elementId })).data.total).toBe(0)
  })
})
