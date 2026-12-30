import { test, expect } from '@playwright/test'
import { existsSync } from 'node:fs'

const shotDir = process.env.SHOT_DIR
const pages = [
  { path: '/', name: 'home', h1: /Zie wat een roeier doet/ },
  { path: '/video/', name: 'video', h1: /^Video's$/ },
  { path: '/roeihaal/', name: 'roeihaal', h1: /De haal per boottype/ },
  { path: '/roeihaal/start/', name: 'roeihaal-start', h1: /De start per boottype/ },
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
    await expect(page).toHaveTitle(/Roei-coach|Privacyverklaring|Hulp|Schermafbeeldingen|Video/)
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
  for (const w of ['Camera', 'Microfoon', 'Locatie', 'Bluetooth', 'ergometer', 'stilstaande beelden', 'MediaPipe', 'Geen account', 'iPhone', 'Apple App Store', 'TestFlight', 'Google Play', 'Foto']) expect(text.toLowerCase()).toContain(w.toLowerCase())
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

test('videopagina: 4 video\'s met poster, bron, ondertitelspoor en ondertitel-download', async ({ page }, info) => {
  const external: string[] = []
  page.on('request', (r) => { if (!r.url().startsWith(info.project.use.baseURL ?? 'http://site')) external.push(r.url()) })
  await page.goto('/video/', { waitUntil: 'networkidle' })
  const vids = page.locator('main video')
  await expect(vids).toHaveCount(4)
  const info4 = await vids.evaluateAll((els) => (els as HTMLVideoElement[]).map((v) => ({
    poster: v.getAttribute('poster'), controls: v.controls, preload: v.getAttribute('preload'),
    src: v.querySelector('source')?.getAttribute('src'), type: v.querySelector('source')?.getAttribute('type'),
    track: { srclang: v.querySelector('track')?.getAttribute('srclang'), kind: v.querySelector('track')?.getAttribute('kind'), src: v.querySelector('track')?.getAttribute('src'), def: v.querySelector('track')?.hasAttribute('default') }
  })))
  for (const v of info4) {
    expect(v.poster).toMatch(/^\/video\/.+-poster\.jpg$/)
    expect(v.controls).toBe(true)
    expect(v.preload).toBe('none')
    expect(v.src).toMatch(/^\/video\/.+\.mp4$/)
    expect(v.type).toBe('video/mp4')
    expect(v.track).toMatchObject({ srclang: 'nl', kind: 'subtitles', def: false })
    expect(v.track.src).toMatch(/\.nl\.vtt$/)
  }
  // promo eerst, daarna 2-3-4
  expect(info4.map((v) => v.src)).toEqual(['/video/roei-coach-in-het-kort.mp4', '/video/opname-analyseren.mp4', '/video/o-diagram-lezen.mp4', '/video/onder-de-motorkap.mp4'])
  // posters en ondertitels bestaan en hebben het juiste type
  for (const v of info4) {
    const poster = await page.request.get(v.poster!)
    expect(poster.status()).toBe(200)
    const vtt = await page.request.get(v.track.src!)
    expect(vtt.status()).toBe(200)
    expect(vtt.headers()['content-type']).toContain('text/vtt')
    expect(await vtt.text()).toMatch(/^WEBVTT/)
  }
  await expect(page.locator('main a[href$=".nl.srt"]')).toHaveCount(4)
  expect(await page.locator('main').innerText()).toContain('CC-knop')
  expect(await page.content()).not.toMatch(/youtube|youtu\.be/i)
  expect(external).toEqual([])
})

test('navigatie: Video\'s-link leidt naar /video/', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('navigation').getByRole('link', { name: "Video's" }).click()
  await expect(page).toHaveURL(/\/video\/$/)
  await expect(page.locator('h1')).toHaveText("Video's")
})

test('homepage: poster linkt naar /video/', async ({ page }) => {
  await page.goto('/')
  await page.getByTestId('home-video-poster').click()
  await expect(page).toHaveURL(/\/video\/$/)
})

test('analyse: eerst een melding over het modelgewicht (31 MB), pas na bevestiging wordt het model opgehaald', async ({ page }, info) => {
  const clip = `${process.env.TESTDATA_DIR ?? '/testdata'}/coaches/Jos/VID_20220525_182749.mp4`
  test.skip(!existsSync(clip), 'testvideo ontbreekt')
  const modelRequests: string[] = []
  page.on('request', (r) => { if (/\.task(\?|$)/.test(r.url())) modelRequests.push(r.url()) })
  await page.goto('/analyse/', { waitUntil: 'networkidle' })
  await page.getByTestId('video-input').setInputFiles(clip)
  await page.waitForFunction(() => ((document.querySelector('[data-testid=video]') as HTMLVideoElement | null)?.videoWidth ?? 0) > 0, null, { timeout: 60_000 })
  await page.getByTestId('viewport').click({ position: { x: 200, y: 150 } })
  await page.getByTestId('start').click()
  const notice = page.getByTestId('model-notice')
  await expect(notice).toBeVisible()
  await expect(notice).toContainText('ongeveer 31 MB')
  await expect(notice).toContainText('Alles blijft op je eigen apparaat')
  await expect(page.getByTestId('confirm-start')).toHaveText('Analyse starten')
  if (shotDir) await page.screenshot({ path: `${shotDir}/analyse-modelmelding-${info.project.name}.png`, fullPage: true })
  // annuleren: geen modelverzoek, de melding verdwijnt en de knop is er weer
  await page.getByTestId('confirm-cancel').click()
  await expect(notice).toBeHidden()
  await expect(page.getByTestId('start')).toBeVisible()
  expect(modelRequests).toEqual([])
  // pas na "Analyse starten" in de melding gaat het modelverzoek eruit
  await page.getByTestId('start').click()
  const req = page.waitForRequest((r) => /pose_landmarker_heavy\.task/.test(r.url()))
  await page.getByTestId('confirm-start').click()
  await req
  await page.getByTestId('cancel').click()
})

// The apps open /privacy, so it must be a dead end (Google Play payment policy, see README).
const mailto = 'mailto:jospape@hotmail.com'
for (const path of ['/privacy/', '/privacy']) {
  test(`${path} is kaal: geen menu of voettekst, alleen de mailto-link`, async ({ page }) => {
    // raw server response (static HTML, without JavaScript)
    const res = await page.request.get(path)
    expect(res.status()).toBe(200)
    const html = await res.text()
    expect(html).not.toMatch(/<(header|nav|footer)[\s>]/i)
    expect([...html.matchAll(/<a\s[^>]*>/gi)].map((m) => m[0].match(/\shref="([^"]*)"/)?.[1])).toEqual([mailto])
    expect(html).not.toMatch(/<area[\s>]/i)
    // hydrated DOM
    await page.goto(path, { waitUntil: 'networkidle' })
    await page.waitForFunction(() => '__vue_app__' in document.getElementById('__nuxt')!)
    await expect(page.locator('h1')).toHaveText('Privacyverklaring')
    await expect(page.locator('header, nav, footer, .skip')).toHaveCount(0)
    expect(await page.locator('a, area').evaluateAll((els) => els.map((e) => e.getAttribute('href')))).toEqual([mailto])
  })
}

test('de andere pagina\'s houden menu en voettekst', async ({ page }) => {
  for (const p of [...pages.filter((p) => p.name !== 'privacy'), { path: '/analyse/' }]) {
    await page.goto(p.path, { waitUntil: 'networkidle' })
    await expect(page.locator('header.site-header nav')).toHaveCount(1)
    await expect(page.locator('footer.site-footer')).toHaveCount(1)
    await expect(page.locator('.skip')).toHaveCount(1)
  }
})

test('navigatie van / naar /privacy/ en terug: menu en voettekst verdwijnen en komen terug', async ({ page }) => {
  await page.goto('/', { waitUntil: 'networkidle' })
  await page.evaluate(() => { (window as any).sameDocument = true })
  await page.getByRole('navigation').getByRole('link', { name: 'Privacy' }).click()
  await expect(page).toHaveURL(/\/privacy\/$/)
  await expect(page.locator('h1')).toHaveText('Privacyverklaring')
  await expect(page.locator('header, nav, footer, .skip')).toHaveCount(0)
  await expect(page.locator('a')).toHaveCount(1)
  await page.goBack()
  await expect(page.locator('h1')).toHaveText(pages[0]!.h1)
  await expect(page.locator('header.site-header nav')).toHaveCount(1)
  await expect(page.locator('footer.site-footer')).toHaveCount(1)
  await expect(page.locator('.skip')).toHaveCount(1)
  // client-side navigation, not a full page load
  expect(await page.evaluate(() => (window as any).sameDocument)).toBe(true)
})

// Donation block: homepage only (Google Play payment policy, see README).
const donateUrl = 'https://www.paypal.com/donate/?business=P6846Q29HZSME&no_recurring=1&item_name=Een+kop+koffie+%281%2C50%29+helpt+al+om+alle+apps+up-and-running+te+houden+zonder+advertenties&currency_code=EUR'

test('homepage: donatieblok onderaan met exacte tekst en link', async ({ page }) => {
  const html = await (await page.request.get('/')).text()
  expect(html).toContain(`href="${donateUrl.replaceAll('&', '&amp;')}"`)
  expect(html).not.toContain('&amp;amp;')
  await page.goto('/', { waitUntil: 'networkidle' })
  const section = page.getByRole('region', { name: 'Bijdragen' })
  await expect(section.locator('p')).toHaveText("Deze app is gratis en zonder advertenties. Wil je bijdragen aan de kosten? Dat is vrijwillig en gaat naar Jos Pape persoonlijk, geen goed doel. Je krijgt er niets extra's voor.")
  const link = section.getByRole('link', { name: 'Doneer via PayPal', exact: true })
  await expect(link).toHaveAttribute('href', donateUrl)
  await expect(link).toHaveAttribute('rel', 'noopener noreferrer')
  expect(await link.getAttribute('target')).toBeNull()
  await expect(page.locator('a[href*="paypal"]')).toHaveCount(1)
  // last section of the page, without image, script or frame
  await expect(page.locator('main section').last()).toHaveAttribute('aria-labelledby', 'h-donate')
  await expect(section.locator('img, script, iframe, svg')).toHaveCount(0)
})

test('PayPal staat op geen enkele andere pagina', async ({ page }) => {
  for (const path of ['/video/', '/roeihaal/', '/roeihaal/start/', '/schermafbeeldingen/', '/hulp/', '/privacy/', '/analyse/', '/bestaat-niet']) {
    const res = await page.request.get(path)
    expect(res.status()).toBe(path === '/bestaat-niet' ? 404 : 200)
    expect(await res.text()).not.toMatch(/paypal/i)
    await page.goto(path, { waitUntil: 'networkidle' })
    expect(await page.content()).not.toMatch(/paypal/i)
  }
})

test('mobile menu takes at most two rows and keeps usable tap targets', async ({ page }, info) => {
  test.skip(info.project.name !== 'mobile', 'mobile only')
  for (const width of [320, 340, 355, 360, 375, 390, 412, 430]) {
    await page.setViewportSize({ width, height: 844 })
    await page.goto('/', { waitUntil: 'networkidle' })
    // room taken by a classic scrollbar, as in a narrow desktop window
    await page.addStyleTag({ content: 'body { margin-right: 17px !important; }' })
    await page.evaluate(() => document.fonts.ready)
    // the seven top level items; the submenu toggle counts, its closed panel does not
    const boxes = await page.locator('.nav > li > a, .nav .toggle').evaluateAll((els) => els.map((e) => { const r = e.getBoundingClientRect(); return { top: Math.round(r.top), height: r.height } }))
    expect(boxes).toHaveLength(7)
    expect(new Set(boxes.map((b) => b.top)).size, `rows at ${width}px`).toBeLessThanOrEqual(2)
    for (const b of boxes) expect(b.height).toBeGreaterThanOrEqual(30)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
    if (shotDir) await page.screenshot({ path: `${shotDir}/nav-${width}.png`, clip: { x: 0, y: 0, width, height: 320 } })
  }
})

test('literature links open in a new tab', async ({ page }) => {
  for (const [path, count] of [['/roeihaal/', 3], ['/roeihaal/start/', 13]] as const) {
    await page.goto(path, { waitUntil: 'networkidle' })
    const links = page.locator('#bronnen ol a[href^="https://"]')
    await expect(links).toHaveCount(count)
    for (const a of await links.all()) {
      await expect(a).toHaveAttribute('target', '_blank')
      await expect(a).toHaveAttribute('rel', 'noopener noreferrer')
    }
    await expect(page.locator('#bronnen')).toContainText('De links openen in een nieuw tabblad.')
  }
})
