import { test, expect, type Page } from '@playwright/test'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'

const shotDir = process.env.SHOT_DIR
// Testvideo's staan lokaal in testdata/ (gitignored). In Docker is die map gemount op /testdata (zie compose.yaml, qa). Ontbreekt het bestand, dan slaat de test over.
const CLIP = `${process.env.TESTDATA_DIR ?? '/testdata'}/coaches/Jos/VID_20220525_182749.mp4`
// J06 (slag): startkader en voetenbord zoals in lab/eval/manifest.json; de tik op het midden van dat startkader geeft hetzelfde kader.
const J06 = { rower: { x: 0.63, y: 0.41 }, foot: { x: 0.6594, y: 0.4491 } }

test('analysepagina: laadt, noemt dat niets wordt geüpload, geen externe verzoeken', async ({ page }, info) => {
  const external: string[] = []
  const errors: string[] = []
  page.on('request', (r) => { if (!r.url().startsWith(info.project.use.baseURL ?? 'http://site') && !r.url().startsWith('blob:')) external.push(r.url()) })
  page.on('pageerror', (e) => errors.push(String(e)))
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()) })
  const res = await page.goto('/analyse/', { waitUntil: 'networkidle' })
  expect(res?.status()).toBe(200)
  await expect(page.locator('h1').first()).toHaveText('Analyseer een video')
  await expect(page).toHaveTitle(/Analyseer een video/)
  await expect(page.getByTestId('privacy-statement')).toContainText('Je video blijft op je eigen computer; er wordt niets geüpload.')
  await expect(page.getByTestId('analyse-app')).toHaveAttribute('data-phase', 'idle')
  await expect(page.getByTestId('choose-video')).toBeVisible()
  expect(await page.locator('link[rel=canonical]').getAttribute('href')).toBe('https://roei-coach.nl/analyse/')
  // tips, link naar de hulp, licentie
  await expect(page.locator('main a[href="/hulp/"]').first()).toBeVisible()
  expect(await page.locator('main').innerText()).toContain('Apache License 2.0')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true)
  expect(external).toEqual([])
  expect(errors).toEqual([])
  if (shotDir) await page.screenshot({ path: `${shotDir}/analyse-start-${info.project.name}.png`, fullPage: true })
})

test('nav en startpagina verwijzen naar /analyse/', async ({ page }) => {
  await page.goto('/')
  await expect(page.locator('header nav a[href="/analyse/"]')).toBeVisible()
  await expect(page.getByTestId('home-analyse')).toHaveAttribute('href', '/analyse/')
})

test('privacyverklaring beschrijft de lokale verwerking op de analysepagina', async ({ page }) => {
  await page.goto('/privacy/')
  const text = (await page.locator('main').innerText()).toLowerCase()
  expect(text).toContain('analyseer een video')
  expect(text).toContain('niet geüpload')
  expect(text).toContain('geen cookies')
})

test('zonder WebGL: duidelijke melding in plaats van een kapotte pagina', async ({ page }, info) => {
  await page.addInitScript(() => {
    const proto = HTMLCanvasElement.prototype as unknown as { getContext: (this: unknown, type: string, ...rest: unknown[]) => unknown }
    const orig = proto.getContext
    proto.getContext = function (type: string, ...rest: unknown[]) {
      if (type === 'webgl' || type === 'webgl2' || type === 'experimental-webgl') return null
      return orig.call(this, type, ...rest)
    }
  })
  const errors: string[] = []
  page.on('pageerror', (e) => errors.push(String(e)))
  await page.goto('/analyse/', { waitUntil: 'networkidle' })
  await expect(page.getByTestId('unsupported')).toContainText('WebGL')
  await expect(page.getByTestId('video-input')).toHaveCount(0)
  await expect(page.getByTestId('privacy-statement')).toBeVisible()
  expect(errors).toEqual([])
  if (shotDir) await page.screenshot({ path: `${shotDir}/analyse-geen-webgl-${info.project.name}.png`, fullPage: true })
})

test('een bestand dat geen video is wordt netjes geweigerd', async ({ page }) => {
  await page.goto('/analyse/', { waitUntil: 'networkidle' })
  await page.getByTestId('video-input').setInputFiles({ name: 'notities.txt', mimeType: 'text/plain', buffer: Buffer.from('hallo') })
  await expect(page.getByTestId('message')).toContainText('geen videobestand')
  await expect(page.getByTestId('analyse-app')).toHaveAttribute('data-phase', 'idle')
})

async function clickAt(page: Page, p: { x: number; y: number }) {
  // Positie in het beeld (genormaliseerd) naar schermcoördinaten (video staat object-fit: contain in de viewport). Een synthetische pointerdown met
  // komma-coördinaten geeft exact de gewenste genormaliseerde tik (een echte muisklik rondt af op hele CSS-pixels), zodat de uitkomst met het lab vergeleken kan worden.
  await page.getByTestId('viewport').scrollIntoViewIfNeeded()
  await page.getByTestId('viewport').evaluate((el, q) => {
    const v = el.querySelector('video') as HTMLVideoElement
    const r = el.getBoundingClientRect()
    const va = v.videoWidth / v.videoHeight
    const dw = Math.min(r.width, r.height * va)
    const dh = dw / va
    el.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, clientX: r.left + (r.width - dw) / 2 + q.x * dw, clientY: r.top + (r.height - dh) / 2 + q.y * dh }))
  }, p)
}

test.describe('analyse van een echte clip (J06)', () => {
  test.skip(!existsSync(CLIP), `testvideo ontbreekt (${CLIP}); testdata/ blijft lokaal`)
  test.setTimeout(20 * 60_000)

  test('end-to-end: kies, tik, analyseer, resultaten', async ({ page }, info) => {
    test.skip(info.project.name === 'mobile', 'zware test: alleen desktop')
    const errors: string[] = []
    const foreign: string[] = []
    const base = info.project.use.baseURL ?? 'http://site'
    page.on('pageerror', (e) => errors.push(String(e)))
    // MediaPipe probeert een telemetrieverzoek naar odml.pa.googleapis.com; de CSP (connect-src 'self') blokkeert dat. Alleen dat bekende geval is toegestaan.
    page.on('console', (m) => { if (m.type() === 'error' && !/odml\.pa\.googleapis\.com|XNNPACK/.test(m.text())) errors.push(m.text()) })
    page.on('request', (r) => { if (!r.url().startsWith(base) && !r.url().startsWith('blob:') && !r.url().startsWith('data:')) foreign.push(r.url()) })
    page.on('requestfinished', (r) => { if (foreign.includes(r.url())) errors.push(`extern verzoek geslaagd: ${r.url()}`) })
    await page.goto('/analyse/', { waitUntil: 'networkidle' })
    await page.getByTestId('video-input').setInputFiles(CLIP)
    await expect(page.getByTestId('step-pick')).toBeVisible()
    await page.waitForFunction(() => ((document.querySelector('[data-testid=video]') as HTMLVideoElement | null)?.videoWidth ?? 0) > 0, null, { timeout: 60_000 })
    await expect(page.getByTestId('start')).toBeDisabled()
    await clickAt(page, J06.rower)
    await expect(page.getByTestId('tap-status')).toContainText('Roeier aangetikt')
    await page.locator('details', { hasText: 'Voetenbord aanwijzen (optioneel)' }).locator('summary').click()
    await page.getByTestId('foot-pick').click()
    await clickAt(page, J06.foot)
    // deterministisch en overal beschikbaar: alleen de CPU (de GPU-route wordt in headless Chrome niet gegarandeerd)
    await page.locator('details', { hasText: 'Instellingen' }).locator('summary').click()
    await page.getByTestId('cpu-only').check()
    await expect(page.getByTestId('start')).toBeEnabled()
    if (shotDir) await page.screenshot({ path: `${shotDir}/analyse-kiezen-${info.project.name}.png`, fullPage: true })

    const t0 = Date.now()
    await page.getByTestId('start').click()
    await page.getByTestId('confirm-start').click()
    await expect(page.getByTestId('step-running')).toBeVisible()
    await expect(page.getByTestId('cancel')).toBeVisible()
    await expect(page.getByTestId('progress')).toBeVisible()
    if (shotDir) {
      await page.waitForFunction(() => /\d+%/.test(document.querySelector('[data-testid=eta]')?.textContent ?? '') && !/^0%/.test(document.querySelector('[data-testid=eta]')?.textContent?.trim() ?? '0%'), null, { timeout: 120_000 })
      await page.screenshot({ path: `${shotDir}/analyse-voortgang-${info.project.name}.png`, fullPage: true })
    }
    await expect(page.getByTestId('results')).toBeVisible({ timeout: 18 * 60_000 })
    const seconds = (Date.now() - t0) / 1000
    console.log(`J06 analyse klaar in ${seconds.toFixed(0)} s`)

    await expect(page.getByTestId('verdict')).toHaveAttribute('data-level', 'good')
    await expect(page.getByTestId('odiagram')).toBeVisible()
    await expect(page.getByTestId('shares')).toBeVisible()
    for (const id of ['strokes', 'spm', 'ratio', 'length', 'placement', 'extraction']) await expect(page.locator(`[data-fig=${id}]`)).toBeVisible()
    const rows = await page.getByTestId('stroke-table').locator('tbody tr').count()
    expect(rows).toBeGreaterThanOrEqual(8)
    // volgbeeld: standaard ingezoomd op de roeier met het hele beeld als inset; de schakelaar wisselt naar het hele beeld
    await expect(page.getByTestId('inset')).toBeVisible()
    await expect(page.getByTestId('follow-toggle')).toContainText('volg roeier')
    const zoomed = await page.getByTestId('viewport').evaluate((el) => (el.querySelector('.stage') as HTMLElement).getBoundingClientRect().width / el.getBoundingClientRect().width)
    expect(zoomed).toBeGreaterThan(1.5) // het venster is 16 romplengtes breed (J06: ca. de helft van het beeld, dus 2x ingezoomd)
    await page.getByTestId('follow-toggle').click()
    await expect(page.getByTestId('inset')).toHaveCount(0)
    await expect(page.getByTestId('follow-toggle')).toContainText('heel beeld')
    await page.getByTestId('follow-toggle').click()
    await expect(page.getByTestId('inset')).toBeVisible()
    if (shotDir) {
      await page.getByTestId('results').scrollIntoViewIfNeeded()
      await page.getByTestId('scrubber').evaluate((el: HTMLInputElement) => { el.value = '12.4'; el.dispatchEvent(new Event('input', { bubbles: true })) })
      await page.waitForTimeout(800)
      await page.screenshot({ path: `${shotDir}/analyse-resultaat-${info.project.name}.png`, fullPage: true })
    }

    // de resultaten als bestand: vergelijkbaar met het lab (zie README, "Vergelijking met het lab")
    const [dl] = await Promise.all([page.waitForEvent('download'), page.getByTestId('download').click()])
    const path = await dl.path()
    const doc = JSON.parse(readFileSync(path, 'utf8'))
    mkdirSync('test-results', { recursive: true })
    writeFileSync('test-results/analyse-j06-web.json', JSON.stringify(doc))
    expect(doc.strokes.length).toBe(rows)
    expect(doc.analysis.delegate).toBe('CPU')
    expect(doc.averageStrokes.length).toBeGreaterThanOrEqual(3)
    expect(foreign.filter((u) => !u.startsWith('https://odml.pa.googleapis.com/'))).toEqual([])
    expect(errors).toEqual([])
  })

  test('mobiel: korte analyse (laatste 12 s) geeft resultaten met volgbeeld', async ({ page }, info) => {
    test.skip(info.project.name !== 'mobile', 'alleen op het mobiele profiel (desktop doet de volledige clip)')
    await page.goto('/analyse/', { waitUntil: 'networkidle' })
    await page.getByTestId('video-input').setInputFiles(CLIP)
    await page.waitForFunction(() => ((document.querySelector('[data-testid=video]') as HTMLVideoElement | null)?.videoWidth ?? 0) > 0, null, { timeout: 60_000 })
    await page.getByTestId('scrubber').evaluate((el: HTMLInputElement) => { el.value = '14'; el.dispatchEvent(new Event('input', { bubbles: true })) })
    await page.waitForTimeout(500)
    await clickAt(page, { x: 0.63, y: 0.41 })
    await page.locator('details', { hasText: 'Instellingen' }).locator('summary').click()
    await page.getByTestId('cpu-only').check()
    await page.locator('label', { hasText: '30 seconden' }).click()
    await page.getByTestId('start').click()
    await page.getByTestId('confirm-start').click()
    await expect(page.getByTestId('results')).toBeVisible({ timeout: 15 * 60_000 })
    await expect(page.getByTestId('inset')).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true)
    // de haaltabel past op 390 px zonder horizontaal scrollen (laatste kolom niet afgesneden)
    expect(await page.getByTestId('stroke-table').evaluate((el) => { const w = el.parentElement as HTMLElement; return w.scrollWidth <= w.clientWidth + 1 })).toBe(true)
    if (shotDir) {
      await page.getByTestId('scrubber').evaluate((el: HTMLInputElement) => { el.value = '18'; el.dispatchEvent(new Event('input', { bubbles: true })) })
      await page.waitForTimeout(800)
      await page.screenshot({ path: `${shotDir}/analyse-resultaat-${info.project.name}.png`, fullPage: true })
    }
  })

  test('annuleren stopt de analyse en laat de keuzes staan', async ({ page }, info) => {
    test.skip(info.project.name === 'mobile', 'zware test: alleen desktop')
    await page.goto('/analyse/', { waitUntil: 'networkidle' })
    await page.getByTestId('video-input').setInputFiles(CLIP)
    await page.waitForFunction(() => ((document.querySelector('[data-testid=video]') as HTMLVideoElement | null)?.videoWidth ?? 0) > 0, null, { timeout: 60_000 })
    await clickAt(page, J06.rower)
    await page.locator('details', { hasText: 'Instellingen' }).locator('summary').click()
    await page.getByTestId('cpu-only').check()
    await page.getByTestId('start').click()
    await page.getByTestId('confirm-start').click()
    await expect(page.getByTestId('step-running')).toBeVisible()
    await page.waitForFunction(() => /[1-9]\d*%/.test(document.querySelector('[data-testid=eta]')?.textContent ?? ''), null, { timeout: 120_000 })
    await page.getByTestId('cancel').click()
    await expect(page.getByTestId('step-pick')).toBeVisible({ timeout: 30_000 })
    await expect(page.getByTestId('message')).toContainText('Geannuleerd')
    await expect(page.getByTestId('start')).toBeEnabled() // de tik blijft staan
  })
})
