import { readFile } from 'node:fs/promises'
import { expect, test, type Locator, type Page } from '@playwright/test'
import { unzipSync } from 'fflate'

const board = (p: Page, id: string) => p.locator(`[data-frame="${id}"]`)
const position = (f: Locator) => f.evaluate(el => {
  const m = new DOMMatrix(getComputedStyle(el).transform)
  return { x: m.e, y: m.f, w: (el as HTMLElement).offsetWidth, h: (el as HTMLElement).offsetHeight }
})
const drag = async (page: Page, x: number, y: number, dx: number, dy: number, button: 'left' | 'middle' = 'left') => {
  await page.mouse.move(x, y)
  await page.mouse.down({ button })
  await page.mouse.move(x + dx, y + dy, { steps: 5 })
  await page.mouse.up({ button })
}
const explore = async (page: Page, name: string) => {
  await page.getByRole('textbox', { name: 'Application name' }).fill(name)
  await page.getByRole('button', { name: 'Explore', exact: true }).click()
}
test.beforeEach(async ({ page }) => {
  await page.goto('/')
  await expect(page.getByText('Saved locally')).toHaveCount(1)
})

test('shows source-backed previews, focuses a search result and toggles visibility', async ({ page }) => {
  await expect(page.getByText('53 screens', { exact: true })).toBeVisible()
  await expect(page.getByText('Verified render', { exact: true })).toBeVisible()
  await expect.poll(() => board(page, '01-splash').locator('img').evaluate(img => (img as HTMLImageElement).naturalWidth)).toBeGreaterThan(100)
  await page.getByRole('textbox', { name: 'Search screens' }).fill('Teacher home')
  await page.getByRole('button', { name: 'Teacher home', exact: true }).click()
  await expect(board(page, '11-teacher-home')).toHaveClass(/selected/)
  await page.getByRole('button', { name: 'Hide Teacher home' }).click()
  await expect(board(page, '11-teacher-home')).toHaveCount(0)
  await page.getByRole('button', { name: 'Show Teacher home' }).click()
  await expect(board(page, '11-teacher-home')).toBeVisible()
})

test('keeps cursor-centric zoom precise and handles middle-button and Space panning', async ({ page }) => {
  const canvas = page.getByLabel('Infinite canvas')
  const first = await board(page, '01-splash').boundingBox()
  const last = await board(page, '04-teacher-login').boundingBox()
  const x = first!.x + first!.width / 2, y = first!.y + first!.height / 2
  await page.mouse.move(x, y)
  await page.mouse.wheel(0, -135)
  await expect.poll(async () => (await board(page, '01-splash').boundingBox())!.width).toBeGreaterThan(first!.width)
  const magnified = (await board(page, '01-splash').boundingBox())!
  expect(Math.abs(magnified.x + magnified.width / 2 - x)).toBeLessThan(.6)
  expect(Math.abs(magnified.y + magnified.height / 2 - y)).toBeLessThan(.6)
  expect((await board(page, '04-teacher-login').boundingBox())!.x).toBeGreaterThan(last!.x)
  await drag(page, x, y, 37, -31, 'middle')
  const panned = (await board(page, '01-splash').boundingBox())!
  expect(panned.x - magnified.x).toBeCloseTo(37, 1)
  expect(panned.y - magnified.y).toBeCloseTo(-31, 1)
  await canvas.focus()
  await page.keyboard.down('Space')
  await drag(page, x + 37, y - 31, -72, 66)
  await page.keyboard.up('Space')
  const again = (await board(page, '01-splash').boundingBox())!
  expect(again.x - panned.x).toBeCloseTo(-72, 1)
  expect(again.y - panned.y).toBeCloseTo(66, 1)
  await canvas.press('g')
  await expect(canvas).toHaveAttribute('data-grid', 'false')
  await expect(page.getByRole('button', { name: 'Grid OFF' })).toBeVisible()
  await page.getByTitle('Reset zoom to 100%').click()
  await expect(canvas).toHaveAttribute('data-zoom', '1')
})

test('drags, snaps, resizes, selects by marquee and Shift, arranges and restores edits', async ({ page }) => {
  const a = board(page, '01-splash'), b = board(page, '02-intro')
  const canvas = page.getByLabel('Infinite canvas')
  const original = await position(a), other = await position(b)
  const initial = (await a.boundingBox())!
  await page.getByRole('button', { name: 'Layout' }).click()
  await page.getByLabel('Snap to grid').check()
  await page.getByRole('button', { name: 'Layout' }).click()
  await drag(page, initial.x + 45, initial.y + 40, 52, 41)
  const moved = await position(a)
  expect(moved.x).not.toBe(original.x)
  expect(moved.x % 24).toBe(0)
  expect(moved.y % 24).toBe(0)
  expect(await position(b)).toEqual(other)
  const handle = (await a.locator('.handle.se').boundingBox())!
  await drag(page, handle.x + handle.width / 2, handle.y + handle.height / 2, 26, 40)
  const resized = await position(a)
  expect(resized.w).toBeGreaterThan(moved.w)
  expect(resized.h / resized.w).toBeCloseTo(moved.h / moved.w, 1)
  await page.keyboard.press('Control+z')
  expect(await position(a)).toEqual(moved)
  await page.keyboard.press('Control+Shift+z')
  expect(await position(a)).toEqual(resized)
  await page.keyboard.press('Escape')
  const ca = (await canvas.boundingBox())!, bb = (await b.boundingBox())!
  await drag(page, ca.x + 22, bb.y - 12, bb.x - ca.x + 8, 108)
  await expect(a).toHaveClass(/selected/)
  await expect(b).toHaveClass(/selected/)
  await b.click({ modifiers: ['Shift'], position: { x: 115, y: 70 } })
  await expect(b).not.toHaveClass(/selected/)
  await b.click({ modifiers: ['Shift'], position: { x: 115, y: 70 } })
  const am = (await a.boundingBox())!, beforeA = await position(a), beforeB = await position(b)
  await drag(page, am.x + 30, am.y + 65, 30, 28)
  const afterA = await position(a), afterB = await position(b)
  expect(afterA.x - beforeA.x).toBe(afterB.x - beforeB.x)
  expect(afterA.y - beforeA.y).toBe(afterB.y - beforeB.y)
  await page.getByRole('button', { name: 'Layout' }).click()
  await page.getByRole('button', { name: 'Auto arrange screens' }).click()
  expect((await position(a)).x).toBe(0)
  expect((await position(b)).x).toBe(resized.w + 66)
  await page.getByRole('button', { name: 'Save project' }).click()
  await expect(page.getByText('Workspace saved on this device.')).toBeVisible()
  await page.reload()
  await expect.poll(async () => (await position(b)).x).toBeCloseTo(resized.w + 66, 0)
  expect(await page.getByLabel('Infinite canvas').getAttribute('data-zoom')).not.toBe('1')
})

test('runs the real sandboxed demo with form validation, tabs, modal and back', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', e => errors.push(e.message))
  await page.getByRole('textbox', { name: 'Search screens' }).fill('Student sign in')
  await page.getByRole('button', { name: 'Student sign in', exact: true }).click()
  await page.getByRole('button', { name: 'Prototype', exact: true }).click()
  const demo = page.frameLocator('iframe[title="Interactive SNTCH screen"]')
  await demo.locator('#sn').fill('not enrolled')
  await demo.getByRole('button', { name: 'Sign in' }).click()
  await expect(demo.getByText('This student number is not registered.')).toBeVisible()
  await demo.locator('#sn').fill('2024-0101')
  await demo.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.locator('.prototype-top')).toContainText('Student home')
  await demo.getByRole('button', { name: 'Profile' }).click()
  await demo.getByRole('button', { name: 'Sign out' }).click()
  await expect(demo.locator('.sheet')).toContainText('Answers you have not submitted')
  await page.locator('.prototype-bottom').getByRole('button', { name: 'Back' }).click()
  await expect(demo.locator('.sheet')).not.toBeVisible()
  await demo.getByRole('button', { name: 'My Work' }).click()
  await expect(page.locator('.prototype-top')).toContainText('My work')
  await expect(errors).toEqual([])
  await page.getByRole('button', { name: 'Overview' }).click()
  await expect(page.getByLabel('Infinite canvas')).toBeVisible()
})

test('requires evidence for an unknown app, imports screenshots and exports PNG, ZIP and project JSON', async ({ page }) => {
  await explore(page, 'Orbit Notes')
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText(/No matching app/)).toBeVisible()
  const svg = (fill: string) => Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="200" height="400"><rect width="200" height="400" fill="${fill}"/><text x="25" y="50">Orbit Notes</text></svg>`)
  await dialog.getByLabel('Screen images').setInputFiles([
    { name: '01-notes.svg', mimeType: 'image/svg+xml', buffer: svg('#cee4ed') },
    { name: '02-detail.svg', mimeType: 'image/svg+xml', buffer: svg('#dbb1ff') },
  ])
  await dialog.getByRole('button', { name: 'Add to workspace' }).click()
  await expect(page.getByText('2 screens', { exact: true })).toBeVisible()
  await expect(page.locator('.inspector-hero').getByText('Supplied reference', { exact: true })).toBeVisible()
  const dl = async (label: string) => {
    await page.getByRole('button', { name: 'Export', exact: true }).click()
    const [file] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: label, exact: true }).click()])
    return readFile((await file.path())!)
  }
  const png = await dl('Selected screen (PNG)')
  expect(png.subarray(1, 4).toString()).toBe('PNG')
  expect(png.readUInt32BE(16)).toBe(400)
  expect(png.readUInt32BE(20)).toBe(800)
  await page.getByLabel('Add navigation link').selectOption({ label: 'Detail' })
  await page.getByRole('button', { name: 'Prototype', exact: true }).click()
  await page.getByRole('button', { name: 'Place hotspot for Detail' }).click()
  await page.locator('.hotspot-layer').click()
  await page.getByRole('button', { name: 'Navigate to Detail' }).click()
  await expect(page.locator('.device img')).toHaveAttribute('alt', 'Detail')
  await page.getByRole('button', { name: 'Overview' }).click()
  await page.getByLabel('Infinite canvas').press('Control+a')
  expect(Object.keys(unzipSync(await dl('Selected screens (ZIP)')))).toHaveLength(2)
  expect((await dl('Canvas overview (PNG)')).subarray(1, 4).toString()).toBe('PNG')
  const json = await dl('Export project JSON')
  expect(JSON.parse(json.toString()).frames[0].connections[0].hotspot.w).toBeGreaterThan(0)
  await explore(page, 'Sntch')
  await expect(page.getByText('53 screens', { exact: true })).toBeVisible()
  await page.getByLabel('Import project file').setInputFiles({ name: 'workspace.json', mimeType: 'application/json', buffer: json })
  await expect(page.getByText('2 screens', { exact: true })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Orbit Notes' })).toBeVisible()
})

test('reconstructs a labeled design offline and reports unsupported source URLs', async ({ page }) => {
  await explore(page, 'New application')
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('button', { name: 'Image URL', exact: true }).click()
  await dialog.getByLabel('Direct image URL').fill(page.url())
  await dialog.getByRole('button', { name: 'Add to workspace' }).click()
  await expect(dialog.getByRole('alert')).toContainText('Use a PNG')
  await dialog.getByRole('button', { name: 'Description', exact: true }).click()
  await dialog.getByLabel('Screen name').fill('Dashboard')
  await dialog.getByLabel('Design description').fill('See recent tasks.\nToday: Review lesson plans.\nTomorrow: Collect assignments.')
  await dialog.getByRole('button', { name: 'Add to workspace' }).click()
  await expect(page.locator('.board-status').getByText('Reconstruction', { exact: true })).toBeVisible()
  await expect(page.locator('.board-image img')).toHaveAttribute('src', /^data:image\/svg\+xml/)
})

test('requests optional AI only when selected and labels its result', async ({ page }) => {
  let submitted: unknown
  await page.route('https://api.openai.com/v1/responses', async route => {
    submitted = route.request().postDataJSON()
    await route.fulfill({ json: { output: [{ content: [{ type: 'output_text', text: JSON.stringify({
      title: 'AI design', subtitle: 'Demo response', sections: [{ title: 'Notes', text: 'Your latest notes' }], action: 'Continue',
    }) }] }] } })
  })
  await explore(page, 'Unlisted notes')
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('button', { name: 'AI', exact: true }).click()
  await dialog.getByLabel('Screen name').fill('Notes')
  await dialog.getByLabel('Design description').fill('List recent notes')
  await dialog.getByRole('button', { name: 'Generate approximation' }).click()
  await expect(dialog.getByRole('alert')).toContainText('API key is required')
  expect(submitted).toBeUndefined()
  await dialog.getByLabel('OpenAI API key', { exact: true }).fill('mock-key')
  await dialog.getByRole('button', { name: 'Generate approximation' }).click()
  await expect(page.locator('.board-status')).toHaveText('AI approximation')
  expect(submitted).toMatchObject({ store: false, model: 'gpt-4.1-mini' })
})

test('culls distant artboards in a 1000-screen workspace and opens at mobile widths', async ({ page }) => {
  const frames = Array.from({ length: 1000 }, (_, i) => ({
    id: `frame-${i}`, name: `Screen ${i + 1}`, category: 'Screens', source: 'Test fixture', status: 'reference',
    x: i % 10 * 350, y: Math.floor(i / 10) * 625, w: 250, h: 540, image: 'sntch:01-splash',
    lockedRatio: true, hidden: false, connections: [],
  }))
  const project = { version: 1, app: 'Large workspace', frames, view: { x: 30, y: 100, z: .5 }, grid: true,
    snap: false, spacing: 24, guides: true, columns: 10 }
  await page.getByLabel('Import project file').setInputFiles({
    name: 'large.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(project)),
  })
  await expect(page.getByText('1000 screens', { exact: true })).toBeVisible()
  await expect.poll(() => page.locator('.artboard').count()).toBeLessThan(70)
  await page.getByRole('textbox', { name: 'Search screens' }).fill('Screen 1000')
  await page.getByRole('button', { name: 'Screen 1000', exact: true }).click()
  await expect(board(page, 'frame-999')).toBeVisible()
  await expect(board(page, 'frame-0')).toHaveCount(0)
  await page.setViewportSize({ width: 390, height: 844 })
  await page.reload()
  await expect(page.getByLabel('Infinite canvas')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Show screen explorer' })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(390)
})
