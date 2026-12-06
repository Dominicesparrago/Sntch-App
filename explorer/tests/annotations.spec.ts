import { readFile } from 'node:fs/promises'
import { expect, test, type Locator, type Page } from '@playwright/test'
import { unzipSync } from 'fflate'

const root = (p: Page) => p.getByLabel('Infinite canvas')
const board = (p: Page, id: string) => p.locator(`[data-frame="${id}"]`)
const overlay = (p: Page, kind: string) => p.locator(`[data-note][data-kind="${kind}"]`)
const fixtureTime = '2026-01-01T00:00:00.000Z'
const fixtureStyle = { size: 18, color: '#e8edff', background: '', bold: false, italic: false, underline: false, align: 'left', w: 270, h: 112 }
const picture = (title: string) => `data:image/svg+xml;charset=utf-8,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" width="200" height="340">
 <rect width="200" height="340" fill="#eeecff"/><text x="14" y="37" font-size="19">${title}</text>
 <rect x="35" y="155" width="130" height="31" rx="8" fill="#334a81"/><text x="100" y="175" text-anchor="middle" fill="#fff">Sign in</text></svg>`)}`
const screenNames = ['Login', 'Home', 'Profile']
const screen = (name: string, i: number) => ({
  id: name.toLowerCase(), name, x: i * 365, y: 0, w: 200, h: 340, category: 'Screens', source: 'Test SVG',
  image: picture(name), status: 'reference', hidden: false, lockedRatio: true,
  connections: i === 0 ? [{ id: 'sign-in-flow', to: 'home', label: 'Sign in', sourceElement: 'Login Button',
    sourceElementId: 'login-button', hotspot: { x: .18, y: .45, w: .64, h: .13 },
    action: 'navigate', trigger: 'click', status: 'manual', style: 'curved', category: 'Authentication' }] : [],
})
function note(number: number, content: string, screen?: string, extra: Record<string, unknown> = {}) {
  return { id: `note-${number}`, number, content, kind: 'comment', category: 'ui-change', priority: 'medium', include: true,
    resolved: false, style: fixtureStyle, createdAt: fixtureTime, updatedAt: fixtureTime, replies: [],
    anchor: { scope: screen ? 'screen' : 'global', screenId: screen, position: { x: .5, y: .18 } }, ...extra }
}
async function setup(page: Page, annotations: unknown[] = []) {
  await page.goto('/')
  await expect(page.getByText('Saved locally')).toBeVisible()
  const project = { version: 1, app: 'Notes testing', grid: true, snap: false, guides: false, spacing: 24, columns: 3,
    view: { x: 55, y: 145, z: .8 }, flow: {}, frames: screenNames.map(screen), annotations }
  await page.getByLabel('Import project file').setInputFiles({
    name: 'annotate.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(project)),
  })
  await expect(page.getByRole('heading', { name: 'Notes testing' })).toBeVisible()
  await expect.poll(() => board(page, 'login').locator('img').evaluate(el => (el as HTMLImageElement).naturalWidth)).toBeGreaterThan(0)
}
const box = async (l: Locator) => (await l.boundingBox())!
const center = async (l: Locator) => { const b = await box(l); return { x: b.x + b.width / 2, y: b.y + b.height / 2 } }
const drag = async (p: Page, x: number, y: number, dx: number, dy: number) => {
  await p.mouse.move(x, y); await p.mouse.down()
  await p.mouse.move(x + dx, y + dy, { steps: 8 }); await p.mouse.up()
}
async function comment(page: Page, target: Locator, content: string, position?: { x: number; y: number }) {
  await root(page).press('c')
  await target.click(position ? { position } : {})
  const modal = page.getByRole('dialog', { name: 'Add comment' })
  await modal.getByRole('textbox', { name: 'Comment', exact: true }).fill(content)
  return modal
}
async function prompt(page: Page) {
  await page.getByRole('button', { name: 'Finalize to Prompt' }).click()
  const modal = page.getByRole('dialog', { name: 'Prompt Generator' })
  await expect(modal).toBeVisible()
  return modal
}
async function exportProject(page: Page) {
  await page.getByRole('button', { name: 'Export', exact: true }).click()
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Export project JSON' }).click()])
  return JSON.parse(await readFile((await dl.path())!, 'utf8'))
}

test('places, edits, moves, resizes and duplicates multiline canvas text without hotkey conflicts', async ({ page }) => {
  await setup(page)
  const canvas = await box(root(page))
  const point = { x: canvas.x + 63, y: canvas.y + 509 }
  await root(page).press('t')
  await page.mouse.click(point.x, point.y)
  const editor = page.getByRole('textbox', { name: 'Canvas text' })
  await expect(page.getByRole('complementary', { name: 'Live interaction' }).getByText('Edit text · Editing')).toBeVisible()
  await editor.fill('T C R G V\nPlease use clearer onboarding copy.')
  await expect(root(page)).toHaveAttribute('data-grid', 'true')
  await page.mouse.click(point.x + 300, point.y - 30)
  const text = overlay(page, 'text')
  await expect(text.locator('.canvas-text')).toHaveText(/Please use clearer onboarding/)
  const first = await box(text)
  await drag(page, first.x + 25, first.y + 13, 54, -36)
  const moved = await box(text)
  expect(moved.x - first.x).toBeCloseTo(54, 0)
  expect(moved.y - first.y).toBeCloseTo(-36, 0)
  const handle = await center(page.getByRole('button', { name: 'Resize text note 1' }))
  await drag(page, handle.x, handle.y, 35, 17)
  expect((await box(text)).width).toBeGreaterThan(moved.width)
  await text.locator('.canvas-text').dblclick()
  await editor.fill('Updated project note\nSecond line.')
  await editor.press('Control+Enter')
  await expect(text).toContainText('Updated project note')
  const layout = await text.evaluate(el => ({ x: (el as HTMLElement).style.left, y: (el as HTMLElement).style.top }))
  await root(page).press('+')
  expect(await text.evaluate(el => ({ x: (el as HTMLElement).style.left, y: (el as HTMLElement).style.top }))).toEqual(layout)
  await root(page).press('Control+c')
  await root(page).press('Control+v')
  await expect(text).toHaveCount(2)
  await root(page).press('Delete')
  await expect(text).toHaveCount(1)
  await root(page).press('Control+z')
  await expect(text).toHaveCount(2)
})

test('anchors screen and identified button comments, replies, and regions through drag and resize', async ({ page }) => {
  await setup(page)
  const login = board(page, 'login'), image = login.locator('.board-image')
  const whole = await comment(page, image, 'Rework the screen heading.', { x: 40, y: 34 })
  await whole.getByRole('textbox', { name: 'Comment', exact: true }).press('Control+Enter')
  const exact = await comment(page, image, 'Make the login button blue.')
  await expect(exact.getByRole('textbox', { name: 'Element name (optional)' })).toHaveValue('Login Button')
  await exact.getByLabel('Note priority').selectOption('high')
  await exact.getByRole('button', { name: 'Save comment' }).click()
  const reply = page.getByText('Reply', { exact: true }).locator('textarea')
  await reply.fill('Keep the existing navigation after login.')
  await page.getByRole('button', { name: 'Save comment' }).click()
  const firstMarker = page.getByRole('button', { name: 'Select comment 1', exact: true })
  const markerBefore = await center(firstMarker)
  await root(page).press('v')
  const start = await box(login)
  await drag(page, start.x + 125, start.y + 74, 36, 32)
  const markerAfter = await center(firstMarker)
  expect(markerAfter.x - markerBefore.x).toBeCloseTo(36, 0)
  expect(markerAfter.y - markerBefore.y).toBeCloseTo(32, 0)
  const b = await box(login)
  await root(page).press('r')
  await drag(page, b.x + 17, b.y + 11, 100, 43)
  const r = page.getByRole('dialog', { name: 'Add region annotation' })
  await r.getByRole('textbox', { name: 'Region instructions' }).fill('Center the header and shrink it.')
  await r.getByRole('button', { name: 'Save annotation' }).click()
  const region = overlay(page, 'region')
  const ratios = async () => {
    const f = await box(login), r = await box(region)
    return [(r.x - f.x) / f.width, (r.y - f.y) / f.height, r.width / f.width, r.height / f.height]
  }
  const before = await ratios()
  await login.locator('.board-image').click({ position: { x: 80, y: 196 } })
  const corner = await center(login.locator('.handle.se'))
  await drag(page, corner.x, corner.y, 37, 59)
  for (const [i, value] of (await ratios()).entries()) expect(value).toBeCloseTo(before[i], 2)
  const data = await exportProject(page)
  expect(data.annotations[0].anchor).toMatchObject({ scope: 'screen', screenId: 'login' })
  expect(data.annotations[1].anchor).toMatchObject({ scope: 'element', screenId: 'login', element: 'Login Button', elementId: 'login-button' })
  expect(data.annotations[1].replies[0].content).toBe('Keep the existing navigation after login.')
  expect(data.annotations[2].anchor.region.w).toBeLessThan(1)
  await page.getByRole('button', { name: 'Save project' }).click()
  await expect(page.getByText('Workspace saved on this device.')).toBeVisible()
  await page.reload()
  await expect(firstMarker).toBeVisible()
  await expect(region).toHaveCount(1)
})

test('builds scoped prompts without excluded notes and warns about conflicting requests', async ({ page }) => {
  const loginAnchor = { scope: 'element', screenId: 'login', position: { x: .5, y: .51 }, element: 'Login Button' }
  await setup(page, [
    note(1, 'Make this button blue.', 'login', { anchor: loginAnchor, priority: 'high' }),
    note(2, 'Make this button red.', 'login', { anchor: loginAnchor }),
    note(3, 'Make this button blue.', 'login', { anchor: loginAnchor }),
    note(4, 'Tighten the home header.', 'home', { priority: 'critical' }),
    note(5, 'Keep profile avatar alignment.', 'profile', { resolved: true }),
    note(6, 'Do not export this note.', 'home', { include: false }),
    note(7, 'Keep global navigation accessible.', undefined),
    note(8, 'Add a compact notification row.', 'home', { kind: 'region', category: 'feature',
      anchor: { scope: 'area', screenId: 'home', position: { x: .25, y: .5 }, region: { x: .25, y: .5, w: .5, h: .3 } } }),
  ])
  const dialog = await prompt(page)
  const editor = dialog.getByLabel('Prompt Preview')
  await expect(editor).toHaveValue(/Screen 1: Login[\s\S]*Screen 2: Home[\s\S]*Screen 3: Profile/)
  await expect(editor).not.toHaveValue(/Do not export this note/)
  await expect(editor).toHaveValue(/Login \/ Login Button → Home \(manual/)
  await expect(editor).toHaveValue(/Conflicts to review/)
  await expect(dialog.getByText('1 exact duplicate consolidated.')).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Finalize version' })).toBeDisabled()
  await dialog.getByLabel('Reviewed — keep both').check()
  await expect(dialog.getByRole('button', { name: 'Finalize version' })).toBeEnabled()
  await expect(editor).toHaveValue(/Make this button blue[\s\S]*Make this button red/)
  await dialog.getByLabel('Prompt scope').selectOption('selected')
  const selected = dialog.getByRole('group', { name: 'Selected screens' })
  await selected.getByLabel('Login', { exact: true }).uncheck()
  await selected.getByLabel('Home', { exact: true }).check()
  await selected.getByLabel('Profile', { exact: true }).check()
  await expect(editor).toHaveValue(/Screen 1: Home[\s\S]*Screen 2: Profile/)
  await expect(editor).not.toHaveValue(/Make this button/)
  await dialog.getByLabel('Prompt scope').selectOption('current')
  await dialog.getByLabel('Prompt screen').selectOption('home')
  await expect(editor).toHaveValue(/Tighten the home header/)
  await expect(editor).not.toHaveValue(/Make this button|profile avatar/)
  await expect(editor).toHaveValue(/Keep global navigation accessible/)
  await dialog.getByLabel('Include global instructions').uncheck()
  await expect(editor).not.toHaveValue(/Keep global navigation accessible/)
  await dialog.getByLabel('Prompt scope').selectOption('area')
  await dialog.getByLabel('Prompt area').selectOption('note-8')
  await expect(editor).toHaveValue(/Region \(artboard\): x 25%, y 50%/)
  await expect(editor).not.toHaveValue(/Tighten the home header/)
  await dialog.getByLabel('Prompt scope').selectOption('priority')
  await expect(editor).toHaveValue(/Make this button blue/)
  await expect(editor).not.toHaveValue(/Make this button red/)
  await dialog.getByLabel('Prompt scope').selectOption('unresolved')
  await expect(editor).not.toHaveValue(/Keep profile avatar/)
})

test('preserves edited draft and final text through clipboard, downloads, reference ZIP and reload', async ({ page, context }) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write'])
  await setup(page, [note(1, 'Keep the résumé link accessible.\nTest keyboard navigation.', 'home')])
  await root(page).press('Control+Shift+p')
  const dialog = page.getByRole('dialog', { name: 'Prompt Generator' })
  const preview = dialog.getByLabel('Prompt Preview')
  await expect(preview).toHaveValue(/Keep the résumé link accessible/)
  await dialog.getByText('Reorder sections', { exact: true }).click()
  await dialog.getByRole('button', { name: 'Move Screen 1: Home up' }).click()
  expect((await preview.inputValue()).indexOf('## Screen 1: Home')).toBeLessThan((await preview.inputValue()).indexOf('## Project objective'))
  const text = `${await preview.inputValue()}\n## Manual test\n- Confirm Unicode: café — ✓\n`
  await preview.fill(text)
  await dialog.getByRole('button', { name: 'Copy Prompt' }).click()
  await expect(dialog.getByText('Prompt copied.')).toBeVisible()
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(text)
  const file = async (name: string) => {
    const [dl] = await Promise.all([page.waitForEvent('download'), dialog.getByRole('button', { name, exact: true }).click()])
    return readFile((await dl.path())!)
  }
  expect((await file('Markdown')).toString()).toBe(text)
  expect((await file('Plain text')).toString()).toBe(text)
  const zip = unzipSync(await file('Reference ZIP'))
  expect(Buffer.from(zip['prompt.md']).toString()).toBe(text)
  expect(Buffer.from(zip['references/02-home.png']).subarray(1, 4).toString()).toBe('PNG')
  await dialog.getByRole('button', { name: 'Save draft' }).click()
  await expect(dialog.getByText('Draft saved locally.')).toBeVisible()
  await dialog.getByRole('button', { name: 'Finalize version' }).click()
  await expect(dialog.getByText('Finalized version saved locally. No code was changed.')).toBeVisible()
  await page.reload()
  const restored = await prompt(page)
  const versions = restored.getByLabel('Saved prompt versions')
  expect(await versions.locator('option').count()).toBe(3)
  await versions.selectOption({ index: 2 })
  await expect(restored.getByLabel('Prompt Preview')).toHaveValue(text)
})

test('comments on text, moves an anchored region, and keeps feedback after its target is deleted', async ({ page }) => {
  const region = note(2, 'Reduce header height.', 'login', { kind: 'region',
    anchor: { scope: 'area', screenId: 'login', position: { x: .15, y: .14 }, region: { x: .15, y: .14, w: .4, h: .12 } } })
  await setup(page, [note(1, 'Canvas task description', undefined, {
    kind: 'text', anchor: { scope: 'area', position: { x: 50, y: 440 } },
  }), region])
  const text = overlay(page, 'text').locator('.canvas-text')
  const modal = await comment(page, text, 'Clarify the scope of this task.')
  await modal.getByRole('button', { name: 'Save comment' }).click()
  const marker = page.getByRole('button', { name: 'Select region 2' })
  const point = await center(marker)
  await drag(page, point.x, point.y, 21, 18)
  const p = await center(marker)
  expect(p.x - point.x).toBeCloseTo(21, 0)
  const before = (await box(overlay(page, 'region'))).width
  const size = await center(page.getByRole('button', { name: 'Resize region 2' }))
  await drag(page, size.x, size.y, 25, 10)
  expect((await box(overlay(page, 'region'))).width).toBeGreaterThan(before)
  await text.click({ position: { x: 20, y: 18 } })
  await root(page).press('Delete')
  const data = await exportProject(page)
  expect(data.annotations.find((n: { number: number }) => n.number === 3).anchor).toMatchObject({ formerTarget: 'Text #1', scope: 'area' })
  await board(page, 'login').locator('.board-image').click()
  await root(page).press('Delete')
  const after = await exportProject(page)
  expect(after.annotations.find((n: { number: number }) => n.number === 2).anchor).toMatchObject({ formerTarget: 'Login', scope: 'area' })
  await root(page).press('Control+z')
  await expect(board(page, 'login')).toBeVisible()
})

test('requires explicit consent for optional suggestions and leaves user instructions intact', async ({ page }) => {
  const instruction = 'Retain every step in this checklist.'
  await setup(page, [note(1, instruction, 'home')])
  let sent: unknown
  await page.route('https://api.openai.com/v1/responses', async route => {
    sent = route.request().postDataJSON()
    await route.fulfill({ json: { output: [{ content: [{ type: 'output_text', text: '- Check keyboard access as an optional verification.' }] }] } })
  })
  const dialog = await prompt(page)
  const edited = dialog.getByLabel('Prompt Preview')
  const original = await edited.inputValue()
  await dialog.getByText('Optional AI suggestions', { exact: true }).click()
  await expect(dialog.getByRole('button', { name: 'Request optional suggestions' })).toBeDisabled()
  await dialog.getByLabel('Prompt OpenAI API key').fill('mock-key')
  expect(sent).toBeUndefined()
  await dialog.getByRole('button', { name: 'Request optional suggestions' }).click()
  await expect(dialog.getByRole('button', { name: 'Append as suggestions' })).toBeVisible()
  await expect(edited).toHaveValue(original)
  expect(sent).toMatchObject({ input: original, store: false })
  await dialog.getByRole('button', { name: 'Append as suggestions' }).click()
  expect(await edited.inputValue()).toBe(`${original.trimEnd()}\n\n## AI suggestions — not requirements\n\n- Check keyboard access as an optional verification.\n`)
})
