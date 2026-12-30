import { test, expect, type Page } from '@playwright/test'

const shotDir = process.env.SHOT_DIR

// Records every canvas text, and whether Ubuntu Sans was loaded when the first one was drawn.
async function hook(page: Page) {
  await page.addInitScript(() => {
    const w = window as any
    w.texts = []
    w.fontAtFirstDraw = null
    const fill = CanvasRenderingContext2D.prototype.fillText
    CanvasRenderingContext2D.prototype.fillText = function (this: CanvasRenderingContext2D, s: string, x: number, y: number) {
      w.fontAtFirstDraw ??= Array.from(document.fonts).some((f) => f.family.includes('Ubuntu Sans') && f.status === 'loaded')
      const width = this.measureText(s).width
      const left = this.textAlign === 'right' ? x - width : this.textAlign === 'center' ? x - width / 2 : x
      const scale = this.canvas.width / this.canvas.clientWidth
      w.texts.push({ s, inside: left >= -0.5 && left + width <= this.canvas.width / scale + 0.5 })
      return fill.call(this, s, x, y)
    }
  })
}
const texts = (page: Page) => page.evaluate(() => (window as any).texts as { s: string; inside: boolean }[])
const clearTexts = (page: Page) => page.evaluate(() => { (window as any).texts = [] })
const row = (page: Page, table: 'catch-table' | 'recovery-table', n: number) => page.getByTestId(table).locator('tbody tr').nth(n).locator('td')

async function open(page: Page) {
  await page.goto('/roeihaal/', { waitUntil: 'networkidle' })
  await page.waitForFunction(() => (window as any).texts?.length > 0)
}

test.describe('stroke page without animation', () => {
  test.use({ reducedMotion: 'reduce' })
  test.beforeEach(async ({ page }) => { await hook(page); await open(page) })

  test('model results of the single with a good, on time, even stroke', async ({ page }) => {
    const s = (await texts(page)).map((t) => t.s)
    for (const v of ['Skiff (1x)', '21° vóór dwars', '0,79 s', '21,5%']) expect(s).toContain(v)
    expect(await page.evaluate(() => (window as any).fontAtFirstDraw)).toBe(true)
  })

  test('metres lost by a late or early catch, single and eight', async ({ page }) => {
    const lost = async (expected: string[]) => {
      await expect(row(page, 'catch-table', 1).nth(2)).toHaveText(expected[0]!)
      await expect(row(page, 'catch-table', 2).nth(2)).toHaveText(expected[1]!)
      await expect(row(page, 'catch-table', 3).nth(3)).toHaveText(expected[2]!)
    }
    await lost(['30 m achter', '72 m achter', '115 m achter'])
    await page.getByRole('button', { name: 'Acht (8+)' }).click()
    await lost(['31 m achter', '74 m achter', '107 m achter'])
  })

  test('controls are labelled, work with the keyboard and can be reset', async ({ page }) => {
    const reset = page.getByRole('button', { name: 'Alles goed' })
    await expect(reset).toBeDisabled()
    const eight = page.getByRole('group', { name: 'Boot' }).getByRole('button', { name: 'Acht (8+)' })
    await eight.focus()
    await page.keyboard.press('Enter')
    await expect(eight).toHaveAttribute('aria-pressed', 'true')
    await clearTexts(page)
    await page.getByRole('combobox', { name: 'Kracht' }).selectOption('laat')
    await page.getByRole('combobox', { name: 'Inpik' }).selectOption('veel')
    await page.getByRole('combobox', { name: 'Herstel' }).selectOption('pauze')
    await expect(row(page, 'catch-table', 2).first()).toHaveText('Veel te laat (0,25 s)')
    await expect(page.getByTestId('catch-table').locator('tr.on td').first()).toHaveText('Veel te laat (0,25 s)')
    await expect(page.getByTestId('recovery-table').locator('tr.on td').first()).toHaveText('Lange pauze')
    await expect.poll(async () => (await texts(page)).map((t) => t.s).join('\n')).toMatch(/Te laat: \d+% hogere piek voor dezelfde arbeid/)
    await reset.click()
    await expect(reset).toBeDisabled()
    await expect(page.getByRole('combobox', { name: 'Kracht' })).toHaveValue('goed')
    // the slider pauses and redraws
    const slider = page.getByRole('slider', { name: 'Haal' })
    await clearTexts(page)
    await slider.focus()
    await page.keyboard.press('ArrowRight')
    await expect.poll(async () => (await texts(page)).length).toBeGreaterThan(0)
  })

  test('reduced motion: no autoplay, play starts it', async ({ page }) => {
    await expect(page.getByRole('button', { name: 'Afspelen' })).toBeVisible()
    await clearTexts(page)
    await page.waitForTimeout(400)
    expect(await texts(page)).toEqual([])
    await page.getByRole('button', { name: 'Afspelen' }).click()
    await expect(page.getByRole('button', { name: 'Pauze' })).toBeVisible()
    await clearTexts(page)
    await expect.poll(async () => (await texts(page)).length).toBeGreaterThan(100)
  })

  test('canvas text stays inside the canvas in every state of the eight', async ({ page }) => {
    await page.getByRole('button', { name: 'Acht (8+)' }).click()
    const slider = page.getByRole('slider', { name: 'Haal' })
    await clearTexts(page)
    for (const mode of ['goed', 'laat', 'piek']) {
      await page.getByRole('combobox', { name: 'Kracht' }).selectOption(mode)
      for (const cat of ['op', 'veel', 'trap']) {
        await page.getByRole('combobox', { name: 'Inpik' }).selectOption(cat)
        for (const pos of ['20', '500', '960']) await slider.fill(pos)
      }
    }
    expect([...new Set((await texts(page)).filter((t) => !t.inside).map((t) => t.s))]).toEqual([])
  })
})

test('animation runs, stops on leaving and resumes after navigating back without errors', async ({ page }, info) => {
  const external: string[] = []
  const errors: string[] = []
  page.on('request', (r) => { if (!r.url().startsWith(info.project.use.baseURL ?? 'http://site')) external.push(r.url()) })
  page.on('pageerror', (e) => errors.push(String(e)))
  page.on('console', (m) => { if (m.type() === 'error' || m.type() === 'warning') errors.push(m.text()) })
  await hook(page)
  await page.goto('/', { waitUntil: 'networkidle' })
  await page.evaluate(() => { (window as any).sameDocument = true })
  const nav = page.getByRole('navigation', { name: 'Hoofdmenu' })
  const drawing = async () => { await clearTexts(page); await expect.poll(async () => (await texts(page)).length).toBeGreaterThan(100) }
  for (let i = 0; i < 2; i++) {
    await nav.getByRole('button', { name: 'Roeihaal' }).click()
    await nav.getByRole('link', { name: 'Haal per boottype' }).click()
    await expect(page.locator('h1')).toHaveText('De haal per boottype')
    await drawing()
    await nav.getByRole('link', { name: 'Hulp' }).click()
    await expect(page.locator('h1')).toHaveText('Hulp en handleiding')
    await clearTexts(page)
    await page.waitForTimeout(400)
    expect(await texts(page)).toEqual([])
  }
  await page.goBack()
  await expect(page.locator('h1')).toHaveText('De haal per boottype')
  await drawing()
  expect(await page.evaluate(() => (window as any).sameDocument)).toBe(true)
  expect(external).toEqual([])
  expect(errors).toEqual([])
})

test('control bar sticks on a large screen only, nav fits and nothing scrolls sideways', async ({ page }, info) => {
  await page.goto('/roeihaal/', { waitUntil: 'networkidle' })
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
  await page.evaluate(() => window.scrollTo({ top: 1400, behavior: 'instant' }))
  const top = await page.locator('.rh-bar').evaluate((e) => e.getBoundingClientRect().top)
  if (info.project.name === 'desktop') expect(top).toBe(0)
  else expect(top).toBeLessThan(0)
  // source references stay visible below the sticky bar
  await page.getByRole('link', { name: '[2]' }).click()
  const target = page.locator('#bron-2')
  await expect(target).toBeInViewport()
  await expect.poll(async () => {
    const bar = await page.locator('.rh-bar').evaluate((e) => e.getBoundingClientRect().bottom)
    return (await target.evaluate((e) => e.getBoundingClientRect().top)) >= Math.max(0, bar)
  }).toBe(true)
  if (shotDir) {
    await page.evaluate(() => window.scrollTo({ top: 0, behavior: 'instant' }))
    await page.screenshot({ path: `${shotDir}/roeihaal-top-${info.project.name}.png` })
  }
})

test('rower weight: heavier is slower and pitches more, the reset goes back to 80 kg', async ({ page }) => {
  await hook(page)
  await open(page)
  const weight = page.getByRole('slider', { name: 'Gewicht per roeier' })
  const line = page.getByTestId('weight-line')
  const reset = page.getByRole('button', { name: 'Alles goed' })
  await expect(line).toHaveCount(0)
  const at80 = await page.getByTestId('recovery-table').innerText()
  await weight.fill('90')
  await expect(line).toContainText('Met 90 kg en hetzelfde vermogen als een roeier van 80 kg: 33 m achter over 2000 m, en boeg en hek dompen 0,')
  await expect(line).toContainText('cm meer.')
  await expect(line).toContainText('veranderen niet met het gewicht.')
  await expect(reset).toBeEnabled()
  await weight.fill('60')
  await expect(line).toContainText('80 m voor over 2000 m')
  await expect(line).toContainText('cm minder.')
  // drive time and slip belong to the blade model: unchanged
  await clearTexts(page)
  await weight.fill('100')
  await expect.poll(async () => (await texts(page)).map((t) => t.s)).toEqual(expect.arrayContaining(['0,79 s', '21,5%']))
  await reset.click()
  await expect(weight).toHaveValue('80')
  await expect(line).toHaveCount(0)
  await expect(reset).toBeDisabled()
  expect(await page.getByTestId('recovery-table').innerText()).toBe(at80)
  await weight.focus()
  await page.keyboard.press('ArrowRight')
  await expect(weight).toHaveAttribute('aria-valuetext', '81 kg')
  await expect(line).toContainText('Met 81 kg')
})

test('control bar with the weight stays low enough to leave the animation visible', async ({ page }, info) => {
  const sizes = info.project.name === 'mobile' ? [[320, 700], [355, 760], [390, 844], [430, 932]] : [[900, 700], [1100, 800]]
  for (const [width, height] of sizes) {
    await page.setViewportSize({ width: width!, height: height! })
    await page.goto('/roeihaal/', { waitUntil: 'networkidle' })
    await page.getByRole('slider', { name: 'Gewicht per roeier' }).fill('105')
    const bar = await page.locator('.rh-bar').evaluate((e) => ({ height: e.getBoundingClientRect().height, sticky: getComputedStyle(e).position === 'sticky' }))
    console.log(`control bar at ${width}x${height}: ${Math.round(bar.height)} px, sticky ${bar.sticky}`)
    if (bar.sticky) expect(bar.height).toBeLessThan(height! * .3)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
    if (shotDir) await page.screenshot({ path: `${shotDir}/haal-bar-${width}.png` })
  }
})
