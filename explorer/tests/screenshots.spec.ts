import { readFile } from 'node:fs/promises'
import { expect, test, type Download, type Page } from '@playwright/test'
import { unzipSync } from 'fflate'

test.use({ deviceScaleFactor: 2 })

type Frame = { id: string; name: string; x: number; y: number; w: number; h: number; image: string; status: string;
  source: string; category: string; hidden: boolean; lockedRatio: boolean; connections: unknown[] }
const color = ['#c42430', '#22a25c', '#244fc5', '#e1a121', '#ab3ba7', '#2baab5', '#754920', '#13695a', '#273470', '#e85247', '#5a91c0', '#383f66']
const pngSize = (b: Buffer | Uint8Array) => {
  const bytes = Buffer.from(b)
  expect(bytes.subarray(1, 4).toString()).toBe('PNG')
  return { w: bytes.readUInt32BE(16), h: bytes.readUInt32BE(20) }
}
const create = (rows: number[][], rowGap = 254): Frame[] => {
  let n = 0
  return rows.flatMap((xValues, r) => xValues.map((x, c) => {
    const image = `<svg xmlns="http://www.w3.org/2000/svg" width="104" height="168"><rect width="104" height="168" fill="${color[n++ % color.length]}"/>
      <text x="6" y="18" font-size="12" fill="white">R${r + 1} C${c + 1}</text><rect x="12" y="31" width="80" height="23" fill="white"/></svg>`
    return { id: `${r + 1}-${c + 1}`, name: `R${r + 1} C${c + 1}`, x, y: rowGap * r, w: 104, h: 168, status: 'reference', hidden: false, lockedRatio: true,
      category: 'Fixture', source: 'Test SVG', image: `data:image/svg+xml;charset=utf-8,${encodeURIComponent(image)}`, connections: [] }
  }))
}
const aligned = [0, 150, 300, 450, 600, 750]
const root = (page: Page) => page.getByLabel('Infinite canvas')
const panel = (page: Page) => page.getByRole('region', { name: 'Screenshot Manager' })
const projectFrame = (page: Page, id: string) => page.locator(`[data-frame="${id}"]`)
const date = '2026-01-01T00:00:00.000Z'
function annotation(id: number, kind: 'text' | 'comment' | 'region', screen: string, x: number, y: number) {
  return { id: `note-${id}`, number: id, content: kind === 'text' ? 'New title' : 'Keep each screen accessible.', kind, category: 'ui-change',
    priority: 'high', include: true, resolved: false, createdAt: date, updatedAt: date, replies: [],
    anchor: { scope: kind === 'region' ? 'area' : 'screen', screenId: screen, position: { x, y },
      region: kind === 'region' ? { x, y, w: .4, h: .2 } : undefined },
    style: { size: 13, color: '#ffffff', background: '#ff0066', bold: true, italic: false, underline: false, align: 'left', w: 70, h: 42 } }
}
async function load(page: Page, frames: Frame[], annotations: unknown[] = [], captured?: unknown) {
  await page.goto('/')
  await expect(page.getByText('Saved locally')).toBeVisible()
  const project = { version: 1, app: 'Smart Capture', grid: true, snap: false, guides: false, spacing: 24, columns: 6,
    view: { x: 50, y: 135, z: 1 }, flow: {}, frames, annotations, capture: captured }
  await page.getByLabel('Import project file').setInputFiles({ name: 'capture.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(project)) })
  await expect(page.getByRole('heading', { name: 'Smart Capture' })).toBeVisible()
}
async function open(page: Page) {
  await root(page).press('Control+Shift+s')
  await expect(panel(page)).toBeVisible()
}
async function data(page: Page, button?: string) {
  const download = page.waitForEvent('download')
  if (button) await panel(page).getByRole('button', { name: button, exact: true }).click()
  else await root(page).press('Enter')
  return readDownload(await download)
}
async function readDownload(dl: Download) {
  return { name: dl.suggestedFilename(), bytes: await readFile((await dl.path())!) }
}
async function pixels(page: Page, bytes: Buffer | Uint8Array, points: [number, number][]) {
  return page.evaluate(async ({ base, points }) => {
    const img = new Image(); img.src = `data:image/png;base64,${base}`; await img.decode()
    const c = document.createElement('canvas'); c.width = img.naturalWidth; c.height = img.naturalHeight
    const ctx = c.getContext('2d')!; ctx.drawImage(img, 0, 0)
    return points.map(([x, y]) => Array.from(ctx.getImageData(x, y, 1, 1).data))
  }, { base: Buffer.from(bytes).toString('base64'), points })
}
const rgba = (s: string) => [parseInt(s.slice(1, 3), 16), parseInt(s.slice(3, 5), 16), parseInt(s.slice(5, 7), 16), 255]

test('detects 12 screens in 2 rows and 6 columns, captures true pixels offscreen, and ignores canvas zoom', async ({ page }) => {
  await load(page, create([aligned, aligned], 2300))
  await open(page)
  await expect(panel(page).locator('[data-count="screens"]')).toHaveText('12')
  await expect(panel(page).locator('[data-count="rows"]')).toHaveText('2')
  await expect(panel(page).locator('[data-count="columns"]')).toHaveText('6')
  await panel(page).getByLabel('Capture mode').selectOption('row')
  await panel(page).getByLabel('Resolution').selectOption('2')
  await expect(panel(page).getByRole('img', { name: 'Screenshot preview: Row 1' })).toBeVisible()
  await expect(panel(page).locator('.capture-dimensions')).toContainText('6 screens')
  const row = await data(page)
  expect(row.name).toBe('Row_01.png')
  expect(pngSize(row.bytes)).toEqual({ w: 1808, h: 486 })
  const samples = await pixels(page, row.bytes, aligned.map(x => [(x + 25 + 49) * 2, (100 + 50) * 2]))
  expect(samples).toEqual(color.slice(0, 6).map(rgba))
  const zoomTo = async (target: number) => {
    await root(page).evaluate((el, next) => {
      const box = el.getBoundingClientRect(), current = Number(el.getAttribute('data-zoom'))
      el.dispatchEvent(new WheelEvent('wheel', { bubbles: true, cancelable: true, ctrlKey: true,
        clientX: box.left + 320, clientY: box.top + 370, deltaY: -Math.log(next / current) / .0016 }))
    }, target)
    await expect.poll(async () => Number(await root(page).getAttribute('data-zoom'))).toBeCloseTo(target, 6)
  }
  await zoomTo(.25)
  const zoomedOut = await data(page)
  await zoomTo(2)
  const zoomedIn = await data(page)
  expect(zoomedOut.bytes.equals(row.bytes)).toBe(true)
  expect(zoomedIn.bytes.equals(row.bytes)).toBe(true)
  await expect(projectFrame(page, '2-6')).toHaveCount(0)
  await panel(page).getByLabel('Capture row').selectOption({ index: 1 })
  const hidden = await data(page, 'Export screenshot')
  expect(hidden.name).toBe('Row_02.png')
  expect(await pixels(page, hidden.bytes, aligned.map(x => [(x + 25 + 49) * 2, 300]))).toEqual(color.slice(6, 12).map(rgba))
  await panel(page).getByLabel('Capture mode').selectOption('column')
  await panel(page).getByLabel('Capture column').selectOption({ index: 2 })
  const column = await data(page)
  expect(column.name).toBe('Column_03.png')
  expect(await pixels(page, column.bytes, [[110, 290], [110, 4890]])).toEqual([rgba(color[2]), rgba(color[8])])
})

test('keeps unequal row lengths and real vertical alignments, with manual correction saved locally', async ({ page }) => {
  const frames = create([[0, 150, 300, 520], [6, 300, 442], [0, 150, 300, 450, 600, 750]])
  frames[1].h += 23; frames[6].w += 12
  await load(page, frames)
  await open(page)
  await expect(panel(page).locator('[data-count="rows"]')).toHaveText('3')
  await expect(panel(page).locator('[data-count="columns"]')).toHaveText('7')
  await panel(page).getByLabel('Capture mode').selectOption('row')
  await expect(panel(page).getByLabel('Capture row').locator('option')).toHaveText(['Row 1 · 4 screens', 'Row 2 · 3 screens', 'Row 3 · 6 screens'])
  await panel(page).getByText('Layout detection & manual groups', { exact: true }).click()
  const tolerance = panel(page).getByLabel('Position tolerance')
  await tolerance.fill('0')
  await expect(panel(page).locator('[data-count="columns"]')).toHaveText('9')
  await tolerance.fill('28')
  await panel(page).getByLabel('Manual group axis').selectOption('columns')
  await panel(page).getByLabel('Manual group name').fill('Offset cards')
  await panel(page).getByLabel('R1 C4', { exact: true }).check()
  await panel(page).getByLabel('R3 C5', { exact: true }).check()
  await panel(page).getByRole('button', { name: 'Save group' }).click()
  await expect(panel(page).locator('[data-count="columns"]')).toHaveText('6')
  await panel(page).getByLabel('Capture mode').selectOption('column')
  await panel(page).getByLabel('Capture column').selectOption({ label: 'Offset cards · 2 screens' })
  await expect(panel(page).locator('.capture-members')).toHaveText('R1 C4 · R3 C5')
  await page.getByRole('button', { name: 'Save project' }).click()
  await expect(page.getByText('Workspace saved on this device.')).toBeVisible()
  await page.reload()
  await open(page)
  await expect(panel(page).locator('[data-count="columns"]')).toHaveText('6')
  await panel(page).getByLabel('Capture mode').selectOption('column')
  await expect(panel(page).getByLabel('Capture column').getByText('Offset cards · 2 screens', { exact: true })).toHaveCount(1)
})

test('archives each row and column separately with matching ordered membership and dimensions', async ({ page }) => {
  await load(page, create([aligned, aligned, aligned]))
  await open(page)
  const decode = (bytes: Buffer) => {
    const zip = unzipSync(bytes)
    return { zip, manifest: JSON.parse(Buffer.from(zip['manifest.json']).toString()) }
  }
  await panel(page).getByLabel('Capture mode').selectOption('rows')
  const rows = decode((await data(page, 'Export All Rows')).bytes)
  expect(rows.manifest).toMatchObject({ mode: 'rows', screenCount: 18, layoutScreenCount: 18 })
  expect(rows.manifest.files).toHaveLength(3)
  for (let i = 0; i < 3; i++) {
    const m = rows.manifest.files[i]
    expect(m.file).toBe(`smart-capture/Screenshots/Row_0${i + 1}.png`)
    expect(m.frames.map((f: { id: string }) => f.id)).toEqual(aligned.map((_, c) => `${i + 1}-${c + 1}`))
    expect(pngSize(rows.zip[m.file])).toEqual({ w: m.width, h: m.height })
  }
  await panel(page).getByLabel('Capture mode').selectOption('columns')
  const cols = decode((await data(page, 'Export All Columns')).bytes)
  expect(cols.manifest.files).toHaveLength(6)
  for (let i = 0; i < 6; i++) {
    const m = cols.manifest.files[i]
    expect(m.file).toBe(`smart-capture/Screenshots/Column_0${i + 1}.png`)
    expect(m.frames.map((f: { id: string }) => f.id)).toEqual([1, 2, 3].map(row => `${row}-${i + 1}`))
    expect(pngSize(cols.zip[m.file])).toEqual({ w: m.width, h: m.height })
  }
})

test('exports uncluttered, layered, custom-area and selected captures in supported formats', async ({ page }) => {
  const frames = create([[0, 150, 300], [0, 150]])
  frames[0].connections.push({ id: 'link', to: '1-2', label: 'Continue', action: 'navigate', trigger: 'click',
    status: 'manual', style: 'curved', category: 'Navigation' })
  await load(page, frames, [annotation(1, 'text', '1-1', .1, .31), annotation(2, 'comment', '1-1', .8, .72), annotation(3, 'region', '1-1', .1, .14)])
  await open(page)
  const full = await data(page, 'Export screenshot')
  expect(full.name).toBe('Entire_Layout.png')
  await panel(page).getByLabel('Capture mode').selectOption('row')
  const plain = await data(page, 'Export screenshot')
  await panel(page).getByLabel('Text annotations', { exact: true }).check()
  await panel(page).getByLabel('Annotation regions', { exact: true }).check()
  await panel(page).getByLabel('Comment markers', { exact: true }).check()
  await panel(page).getByLabel('Page Flow lines', { exact: true }).check()
  await panel(page).getByLabel('Background grid', { exact: true }).check()
  const layered = await data(page, 'Export screenshot')
  expect(pngSize(layered.bytes)).toEqual(pngSize(plain.bytes))
  expect(layered.bytes.equals(plain.bytes)).toBe(false)
  expect(await pixels(page, layered.bytes, [[39, 112]])).toEqual([[255, 0, 102, 255]])
  expect(await pixels(page, plain.bytes, [[39, 112]])).not.toEqual([[255, 0, 102, 255]])
  await panel(page).getByLabel('Capture mode').selectOption('area')
  await panel(page).getByRole('button', { name: 'Draw capture area' }).click()
  const box = (await projectFrame(page, '1-2').boundingBox())!
  await page.mouse.move(box.x + 12, box.y + 74); await page.mouse.down()
  await page.mouse.move(box.x + 72, box.y + 114, { steps: 7 }); await page.mouse.up()
  const cropped = await data(page, 'Export screenshot')
  expect(cropped.name).toBe('Custom_Area.png')
  expect(pngSize(cropped.bytes)).toEqual({ w: 60, h: 40 })
  expect(await pixels(page, cropped.bytes, [[30, 20]])).toEqual([rgba(color[1])])
  await panel(page).getByLabel('Capture mode').selectOption('individual')
  await panel(page).getByLabel('Capture screen').selectOption('1-2')
  await panel(page).getByLabel('Screen titles', { exact: true }).uncheck()
  await panel(page).getByLabel('Frame borders', { exact: true }).uncheck()
  await panel(page).getByLabel('Padding', { exact: true }).fill('0')
  await panel(page).getByLabel('Resolution', { exact: true }).selectOption('4')
  const high = await data(page, 'Export screenshot')
  expect(pngSize(high.bytes)).toEqual({ w: 416, h: 672 })
  await panel(page).getByLabel('Image format').selectOption('jpeg')
  await panel(page).getByLabel('Capture background').selectOption('transparent')
  const jpeg = await data(page, 'Export screenshot')
  expect(jpeg.name.endsWith('.jpg')).toBe(true); expect(jpeg.bytes.readUInt16BE(0)).toBe(0xffd8)
  await panel(page).getByLabel('Image format').selectOption('webp')
  const webp = await data(page, 'Export screenshot')
  expect(webp.bytes.subarray(8, 12).toString()).toBe('WEBP')
  await panel(page).getByLabel('Capture mode').selectOption('selected')
  await projectFrame(page, '1-2').click({ position: { x: 72, y: 90 } })
  await projectFrame(page, '1-3').click({ modifiers: ['Shift'], position: { x: 75, y: 90 } })
  await panel(page).getByLabel('Combine selected screens in one image').check()
  const selected = await data(page, 'Export screenshot')
  expect(selected.name).toBe('Selected_Screens.webp')
  await root(page).press('Escape')
  await expect(panel(page)).toHaveCount(0)
  const shortcut = page.waitForEvent('download')
  await root(page).press('Control+Shift+e')
  expect((await readDownload(await shortcut)).name).toBe('smart-capture-selected-screenshots.zip')
})

test('reports oversized exports, supports a lower scale, and cancels a running batch', async ({ page }) => {
  await load(page, create(Array.from({ length: 45 }, () => aligned)))
  await open(page)
  await expect(panel(page).getByRole('alert')).toContainText('exceeds')
  await expect(panel(page).getByRole('button', { name: 'Export screenshot' })).toBeDisabled()
  await panel(page).getByLabel('Resolution').selectOption('custom')
  await panel(page).getByLabel('Custom scale').fill('0.25')
  await expect(panel(page).getByRole('button', { name: 'Export screenshot' })).toBeEnabled()
  let downloaded = false
  page.on('download', () => { downloaded = true })
  await panel(page).getByLabel('Capture mode').selectOption('rows')
  await panel(page).getByLabel('Resolution').selectOption('4')
  await panel(page).getByRole('button', { name: 'Export All Rows' }).click()
  await expect(panel(page).getByRole('progressbar')).toBeVisible()
  await panel(page).getByRole('button', { name: 'Cancel export', exact: true }).click()
  await expect(panel(page).getByRole('status')).toContainText('Export cancelled')
  expect(downloaded).toBe(false)
})

test('includes only contributing screenshots in the prompt ZIP and references the actual row files', async ({ page }) => {
  await load(page, create([[0, 150, 300], [0, 150, 300]]), [
    annotation(1, 'comment', '1-1', .4, .2), annotation(2, 'region', '2-2', .15, .1),
  ])
  await page.getByRole('button', { name: 'Finalize to Prompt' }).click()
  const dialog = page.getByRole('dialog', { name: 'Prompt Generator' })
  await dialog.getByLabel('Screenshots in prompt ZIP').selectOption('rows')
  const download = page.waitForEvent('download')
  await dialog.getByRole('button', { name: 'Reference ZIP' }).click()
  const zip = unzipSync((await readDownload(await download)).bytes)
  const text = Buffer.from(zip['prompt.md']).toString(), m = JSON.parse(Buffer.from(zip['manifest.json']).toString())
  expect(m).toMatchObject({ mode: 'prompt', screenCount: 2 })
  expect(m.files.map((f: { file: string }) => f.file)).toEqual(['references/Row_01.png', 'references/Row_02.png'])
  expect(m.files.map((f: { frames: { id: string }[] }) => f.frames.map(frame => frame.id))).toEqual([['1-1'], ['2-2']])
  for (const [i, file] of m.files.entries()) {
    expect(text).toContain(`\`${file.file}\``)
    expect(pngSize(zip[file.file]).w).toBeGreaterThan(100)
    expect(text).toContain(i ? 'R2 C2' : 'R1 C1')
  }
  expect(text).not.toContain('references/01-r1-c1.png')
})

test('updates grouping after position changes and reports unreadable artboard images', async ({ page }) => {
  const frames = create([[0, 150], [0, 150]])
  frames[3].image = 'data:image/png;base64,AAECAwQ='
  await load(page, frames)
  await open(page)
  await expect(panel(page).locator('[data-count="rows"]')).toHaveText('2')
  await expect(panel(page).getByRole('alert')).toContainText('Could not render “R2 C2”')
  await root(page).press('Escape')
  await projectFrame(page, '2-1').click()
  const input = page.getByLabel('Y', { exact: true })
  await input.fill('500'); await input.press('Enter')
  await open(page)
  await expect(panel(page).locator('[data-count="rows"]')).toHaveText('3')
  await panel(page).getByLabel('Capture mode').selectOption('column')
  await expect(panel(page).locator('[data-count="columns"]')).toHaveText('2')
  await expect(panel(page).getByRole('img', { name: 'Screenshot preview: Column 1' })).toBeVisible()
})
