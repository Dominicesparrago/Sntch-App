import { readFile } from 'node:fs/promises'
import { expect, test } from '@playwright/test'

test('keeps prototype form values out of interaction history and respects reduced motion', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.goto('/')
  await page.getByRole('textbox', { name: 'Search screens' }).fill('Teacher sign in')
  await page.getByRole('button', { name: 'Teacher sign in', exact: true }).click()
  await page.getByRole('button', { name: 'Prototype', exact: true }).click()
  const demo = page.frameLocator('iframe[title="Interactive SNTCH screen"]')
  // The bundled HTML demo only has an email input; exercise the same sandbox listener with a password control.
  const password = demo.locator('#em')
  await password.evaluate(el => { (el as HTMLInputElement).type = 'password' })
  await password.click()
  await password.fill('904731')
  const panel = page.getByRole('complementary', { name: 'Live interaction' })
  await expect(panel.locator('.live-now')).toContainText('Activate button')
  expect(await page.locator('.live-pulse').evaluate(el => el.getAnimations({ subtree: true }).length)).toBe(0)
  await panel.getByRole('button', { name: 'Live Interaction', exact: true }).click()
  await panel.getByText('Interaction history', { exact: true }).click()
  const [file] = await Promise.all([page.waitForEvent('download'), panel.getByRole('button', { name: 'Export activity JSON' }).click()])
  const text = await readFile((await file.path())!, 'utf8')
  expect(text).not.toContain('904731')
  expect(JSON.parse(text).some((event: { screenId?: string; elementId?: string; action?: string }) =>
    event.screenId === '04-teacher-login' && event.action === 'activate' && event.elementId?.endsWith(':#em'))).toBe(true)
  await panel.getByRole('button', { name: 'Clear history' }).click()
  await expect(panel.locator('.live-expanded li')).toHaveCount(0)
  await panel.getByText('Live Interaction Settings', { exact: true }).click()
  await panel.getByLabel('Enable live interaction indicator').uncheck()
  await expect(panel.getByRole('button', { name: 'Live Interaction Off' })).toBeVisible()
})
