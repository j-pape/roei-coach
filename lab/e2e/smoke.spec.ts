import { expect, test } from '@playwright/test'
import { existsSync } from 'node:fs'
import { join } from 'node:path'

// Rooktest: draait de MediaPipe-pijplijn (model + WASM, lokaal geserveerd) echt in een browser
// op een synthetische clip zonder persoon. We verwachten: geen fouten, alle frames verwerkt,
// nul gedetecteerde personen. Dit bewijst NIET dat herkenning op echte roeibeelden werkt.
const clip = join(import.meta.dirname, '.generated', 'synthetic.webm')

test('MediaPipe-pijplijn draait zonder fouten en meldt "geen persoon"', async ({ page, baseURL }) => {
  const ownHost = new URL(baseURL!).hostname
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')

  const external: string[] = []
  const errors: string[] = []
  page.on('request', (r) => {
    const u = new URL(r.url())
    if (u.hostname !== ownHost && !r.url().startsWith('blob:') && !r.url().startsWith('data:'))
      external.push(r.url())
  })
  page.on('pageerror', (e) => errors.push(e.message))

  await page.goto('/')
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('video')).toBeVisible()
  await page.getByTestId('fps').fill('10')
  await page.getByTestId('run').click()

  const status = page.getByTestId('status')
  await expect(status).toHaveAttribute('data-state', /done|error/, { timeout: 150_000 })
  const text = await status.textContent()
  expect(text, `status: ${text}`).toContain('Klaar')
  // 2 s bij 10 fps = 20 frames, in alle frames geen persoon
  expect(text).toContain('20 frames')
  expect(text).toContain('in 20 frames is geen persoon gevonden')
  await expect(page.getByTestId('no-person')).toBeVisible()

  expect(errors).toEqual([])
  expect(external, 'geen verzoeken naar externe hosts').toEqual([])
})

test('ROI tekenen, tijdsbereik instellen en analyseren met uitsnede', async ({ page }) => {
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')
  await page.goto('/')
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('video')).toBeVisible()
  await page.getByTestId('fps').fill('10')

  await page.getByTestId('roi-draw').click()
  const box = (await page.getByTestId('viewport').boundingBox())!
  await page.mouse.move(box.x + box.width * 0.2, box.y + box.height * 0.2)
  await page.mouse.down()
  await page.mouse.move(box.x + box.width * 0.6, box.y + box.height * 0.7, { steps: 5 })
  await page.mouse.up()
  await expect(page.getByTestId('roi-info')).toContainText('breedte 0,4')

  // bereik 0,5 s .. 1,5 s: tijd instellen via de scrubber
  await page.evaluate(() => window.__roeiLab!.setup({ range: { startSec: 0.5, endSec: 1.5 } }))
  await page.getByTestId('run').click()
  const status = page.getByTestId('status')
  await expect(status).toHaveAttribute('data-state', /done|error/, { timeout: 150_000 })
  const text = (await status.textContent()) ?? ''
  expect(text, text).toContain('Klaar: 10 frames')

  const exp = await page.evaluate(() => window.__roeiLab!.exportJson())
  const doc = JSON.parse(exp!.text)
  expect(doc.schemaVersion).toBe(2)
  expect(doc.analysis.range).toEqual({ startSec: 0.5, endSec: 1.5 })
  expect(doc.analysis.rois[0].longSidePx).toBe(512)
  expect(doc.frames[0].index).toBe(5)
  expect(doc.frames[0].rois[0].w).toBeGreaterThan(0.3)
  expect(doc.frames).toHaveLength(10)
})

test('gewrichten annoteren: klikken, onzeker, ongedaan, opslaan, exporteren en importeren', async ({ page }) => {
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')
  await page.goto('/')
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('video')).toBeVisible()
  await page.getByTestId('gt-toggle').click()
  const canvas = page.getByTestId('gt-canvas')
  await expect(canvas).toBeVisible()
  await expect(page.getByTestId('gt-next')).toContainText('Voet')

  const box = (await canvas.boundingBox())!
  const at = (fx: number, fy: number) => ({ x: box.width * fx, y: box.height * fy })
  await canvas.click({ position: at(0.8, 0.8) }) // voet
  await canvas.click({ position: at(0.7, 0.7) }) // enkel
  await canvas.click({ position: at(0.3, 0.3) }) // verkeerd, ongedaan maken
  await page.getByTestId('gt-undo').click()
  await expect(page.getByTestId('gt-next')).toContainText('Knie')
  await canvas.click({ position: at(0.6, 0.6), modifiers: ['Shift'] }) // knie, onzeker
  await canvas.click({ position: at(0.5, 0.5) }) // heup
  await canvas.click({ position: at(0.4, 0.3) }) // schouder
  await page.getByTestId('gt-skip').click() // elleboog niet te zien
  await canvas.click({ position: at(0.6, 0.35) }) // pols
  await expect(page.getByTestId('gt-next')).toContainText('Alle gewrichten')
  await page.keyboard.press('Enter')
  await expect(page.getByTestId('gt-count')).toContainText('1 geannoteerde frames')

  const exp = await page.evaluate(() => window.__roeiLab!.exportGt())
  const doc = JSON.parse(exp.text)
  expect(doc.formatVersion).toBe(1)
  expect(doc.jointFrames).toHaveLength(1)
  const j = doc.jointFrames[0].joints
  expect(Object.keys(j).sort()).toEqual(['ankle', 'foot', 'hip', 'knee', 'shoulder', 'wrist'])
  expect(j.knee.unsure).toBe(true)
  expect(j.ankle.unsure).toBe(false)
  expect(j.foot.x).toBeGreaterThan(j.hip.x)

  // importeren herstelt de toestand
  await page.evaluate((t) => window.__roeiLab!.importGt(t), exp.text)
  await expect(page.getByTestId('gt-count')).toContainText('1 geannoteerde frames')
})

test('tijdens de analyse zijn afspelen en stappen uit en verschijnt de melding; C/F en export werken zonder analyse', async ({ page }) => {
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')
  await page.goto('/')
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('video')).toBeVisible()

  // zonder analyse: stappen verplaatst het beeld, C en F markeren, referentie exporteren
  await page.waitForFunction(() => (window.__roeiLab?.state().video.width ?? 0) > 0)
  await page.keyboard.press('ArrowRight')
  await expect.poll(() => page.evaluate(() => (document.querySelector('video[data-testid=video]') as HTMLVideoElement).currentTime)).toBeGreaterThan(0)
  await expect(page.getByTestId('time')).not.toContainText('0:00.00 /')
  const t1 = await page.getByTestId('time').textContent()
  await page.keyboard.press('c')
  await page.keyboard.press('ArrowRight')
  await expect(page.getByTestId('time')).not.toHaveText(t1!)
  await page.keyboard.press('f')
  await expect(page.getByTestId('annotation-list').locator('li')).toHaveCount(2)
  await expect(page.getByTestId('gt-export')).toBeEnabled()
  const exp = await page.evaluate(() => window.__roeiLab!.exportGt())
  expect(JSON.parse(exp.text).events).toHaveLength(2)

  // tijdens de analyse
  await page.getByTestId('fps').fill('2')
  await page.getByTestId('run').click()
  await expect(page.getByTestId('analysing-note')).toContainText('Tijdens de analyse is afspelen uitgeschakeld')
  await expect(page.getByTestId('step-forward')).toBeDisabled()
  await expect(page.getByTestId('play')).toBeDisabled()
  const before = await page.evaluate(() => (document.querySelector('video[data-testid=video]') as HTMLVideoElement).currentTime)
  await page.keyboard.press('ArrowRight')
  expect(await page.evaluate(() => (document.querySelector('video[data-testid=video]') as HTMLVideoElement).currentTime)).toBe(before)
  await expect(page.getByTestId('status')).toHaveAttribute('data-state', /done|error/, { timeout: 150_000 })
  await expect(page.getByTestId('step-forward')).toBeEnabled()
})

test('markeringen blijven bewaard na herladen van de pagina', async ({ page }) => {
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')
  await page.goto('/')
  await page.evaluate(() => localStorage.clear())
  await page.reload()
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('video')).toBeVisible()
  await page.waitForFunction(() => (window.__roeiLab?.state().video.width ?? 0) > 0)
  await page.keyboard.press('ArrowRight')
  await page.waitForTimeout(600)
  await page.keyboard.press('c')
  await page.keyboard.press('ArrowRight')
  await page.waitForTimeout(600)
  await page.keyboard.press('f')
  await expect(page.getByTestId('annotation-list').locator('li')).toHaveCount(2)

  await page.reload()
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('restored-notice')).toContainText('Markeringen hersteld: 1 catches, 1 finishes')
  await expect(page.getByTestId('annotation-list').locator('li')).toHaveCount(2)

  await page.getByTestId('clear-saved').click()
  await expect(page.getByTestId('annotation-list')).toHaveCount(0)
  await page.reload()
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('video')).toBeVisible()
  await expect(page.getByTestId('restored-notice')).toHaveCount(0)
})

test('paneel bijdrage benen/rug/armen verschijnt met eerlijke toelichting en weergavekeuze', async ({ page }) => {
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')
  await page.goto('/')
  await page.getByTestId('video-input').setInputFiles(clip)
  await expect(page.getByTestId('segments-panel')).toBeVisible()
  await expect(page.getByTestId('segments-panel')).toContainText('geen kracht te meten')
  await expect(page.getByTestId('seg-canvas')).toBeVisible()
  await page.getByTestId('seg-mode').selectOption('share')
  await expect(page.getByTestId('segments-panel')).toContainText('catch')
})
