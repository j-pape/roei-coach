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
