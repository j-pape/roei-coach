import { test, expect, type Locator, type Page } from '@playwright/test'

const shotDir = process.env.SHOT_DIR
const nav = (page: Page) => page.getByRole('navigation', { name: 'Hoofdmenu' })
const toggle = (page: Page) => nav(page).getByRole('button', { name: 'Roeihaal' })
const link = (page: Page, name: 'Haal per boottype' | 'De start') => nav(page).getByRole('link', { name })
async function open(page: Page, path = '/') {
  await page.goto(path, { waitUntil: 'networkidle' })
  await expect(toggle(page)).toBeVisible() // hydrated
}

test('mouse or tap: opens, navigates and closes', async ({ page }, info) => {
  await open(page)
  const press = (l: Locator) => (info.project.use.hasTouch ? l.tap() : l.click())
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
  await expect(toggle(page)).toHaveAttribute('aria-controls', 'menu-roeihaal')
  await expect(link(page, 'De start')).toBeHidden()
  await press(toggle(page))
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'true')
  await press(toggle(page))
  await expect(link(page, 'De start')).toBeHidden()
  await press(toggle(page))
  await press(link(page, 'De start'))
  await expect(page).toHaveURL(/\/roeihaal\/start\/$/)
  await expect(page.locator('h1')).toHaveText('De start per boottype')
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
  await expect(toggle(page)).toHaveClass(/active/)
  await press(toggle(page))
  await expect(link(page, 'De start')).toHaveAttribute('aria-current', 'page')
  await expect(link(page, 'Haal per boottype')).not.toHaveAttribute('aria-current', 'page')
  // a press outside closes
  await press(page.locator('h1'))
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
  await press(toggle(page))
  await press(link(page, 'Haal per boottype'))
  await expect(page.locator('h1')).toHaveText('De haal per boottype')
  await expect(toggle(page)).toHaveClass(/active/)
  // navigating back closes an open menu
  await press(toggle(page))
  await page.goBack()
  await expect(page.locator('h1')).toHaveText('De start per boottype')
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
  await open(page, '/hulp/')
  await expect(toggle(page)).not.toHaveClass(/active/)
})

test('keyboard: Enter and Space toggle, Escape returns focus, leaving closes', async ({ page }) => {
  await open(page)
  await toggle(page).focus()
  await page.keyboard.press('Enter')
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'true')
  await page.keyboard.press('Space')
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
  await page.keyboard.press('Space')
  await page.keyboard.press('Tab')
  await expect(link(page, 'Haal per boottype')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
  await expect(toggle(page)).toBeFocused()
  await page.keyboard.press('Enter')
  for (let i = 0; i < 3; i++) await page.keyboard.press('Tab')
  await expect(toggle(page)).toHaveAttribute('aria-expanded', 'false')
})

test('panel stays in the viewport, lies over the page and above the control bar', async ({ page }) => {
  for (const width of [320, 355, 430, 700, 1100]) {
    await page.setViewportSize({ width, height: 850 })
    await open(page, '/roeihaal/start/')
    const before = await page.locator('h1').boundingBox()
    await toggle(page).click()
    expect(await page.locator('h1').boundingBox()).toEqual(before)
    const panel = (await page.locator('#menu-roeihaal').boundingBox())!
    expect(panel.x).toBeGreaterThanOrEqual(0)
    expect(panel.x + panel.width).toBeLessThanOrEqual(width)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
    // both links are on top: nothing covers their centre
    for (const name of ['Haal per boottype', 'De start'] as const) {
      expect(await link(page, name).evaluate((a) => { const r = a.getBoundingClientRect(); return a.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2)) })).toBe(true)
    }
    if (shotDir) await page.screenshot({ path: `${shotDir}/submenu-open-${width}.png`, clip: { x: 0, y: 0, width, height: 360 } })
  }
})

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })
  test('the static HTML has both links behind a native disclosure', async ({ page }) => {
    await page.goto('/')
    const menu = nav(page)
    await expect(menu.locator('a[href="/roeihaal/"]')).toBeHidden()
    await menu.locator('summary', { hasText: 'Roeihaal' }).click()
    await expect(menu.locator('a[href="/roeihaal/"]')).toBeVisible()
    await menu.locator('a[href="/roeihaal/start/"]').click()
    await expect(page.locator('h1')).toHaveText('De start per boottype')
  })
})
