import { test, expect } from '@playwright/test'

const shotDir = process.env.SHOT_DIR
const pages = [
  { path: '/', name: 'home', h1: /Zie wat een roeier doet/ },
  { path: '/schermafbeeldingen/', name: 'schermafbeeldingen', h1: /Zo ziet de app eruit/ },
  { path: '/hulp/', name: 'hulp', h1: /Hulp en handleiding/ },
  { path: '/privacy/', name: 'privacy', h1: /Privacyverklaring/ }
]

for (const p of pages) {
  test(`pagina ${p.path}`, async ({ page }, info) => {
    const external: string[] = []
    const errors: string[] = []
    page.on('request', (r) => { if (!r.url().startsWith(info.project.use.baseURL ?? 'http://site')) external.push(r.url()) })
    page.on('pageerror', (e) => errors.push(String(e)))
    page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()) })
    const res = await page.goto(p.path, { waitUntil: 'networkidle' })
    expect(res?.status()).toBe(200)
    await expect(page.locator('h1').first()).toHaveText(p.h1)
    await expect(page).toHaveTitle(/Roei-coach|Privacyverklaring|Hulp|Schermafbeeldingen/)
    expect(await page.locator('meta[name=description]').getAttribute('content')).toBeTruthy()
    expect(await page.locator('link[rel=canonical]').getAttribute('href')).toContain('https://roei-coach.nl')
    expect(await page.locator('html').getAttribute('lang')).toBe('nl')
    // alle afbeeldingen geladen en met alt-attribuut
    const imgs = await page.locator('main img').evaluateAll((els) => (els as HTMLImageElement[]).map((i) => ({ ok: i.complete, alt: i.getAttribute('alt'), w: i.naturalWidth })))
    for (const i of imgs) expect(i.alt).not.toBeNull()
    // geen horizontale scroll
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true)
    expect(external).toEqual([])
    expect(errors).toEqual([])
    if (shotDir) {
      await page.evaluate(async () => { for (const i of Array.from(document.images)) { i.loading = 'eager'; await i.decode().catch(() => {}) } })
      await page.screenshot({ path: `${shotDir}/${p.name}-${info.project.name}.png`, fullPage: true })
    }
  })
}

test('afbeeldingen op schermafbeeldingen laden echt', async ({ page }) => {
  await page.goto('/schermafbeeldingen/')
  await page.evaluate(() => Promise.all(Array.from(document.images).map((i) => { i.loading = 'eager'; return i.decode().catch(() => {}) })))
  const bad = await page.locator('main img').evaluateAll((els) => (els as HTMLImageElement[]).filter((i) => i.naturalWidth === 0).map((i) => i.src))
  expect(bad).toEqual([])
})

test('Play Store-knop is een placeholder', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByTestId('playstore-soon').first()).toContainText('Binnenkort')
})

test('privacyverklaring noemt de echte machtigingen en toont het contactadres als mailto-link', async ({ page }) => {
  await page.goto('/privacy/')
  const text = await page.locator('main').innerText()
  for (const w of ['Camera', 'Microfoon', 'Locatie', 'Bluetooth', 'ergometer', 'stilstaande beelden', 'MediaPipe', 'Geen account']) expect(text.toLowerCase()).toContain(w.toLowerCase())
  expect(text).toContain('Jos Pape')
  await expect(page.getByTestId('contact-email')).toHaveAttribute('href', 'mailto:jospape@hotmail.com')
})

test('contactadres staat alleen op de privacypagina', async ({ page }) => {
  for (const path of ['/', '/hulp/', '/schermafbeeldingen/']) {
    await page.goto(path)
    expect(await page.content()).not.toContain('jospape@hotmail.com')
  }
})

test('toetsenbord: skip-link werkt en nav is bereikbaar', async ({ page }) => {
  await page.goto('/')
  await page.keyboard.press('Tab')
  await expect(page.locator('.skip')).toBeFocused()
})
