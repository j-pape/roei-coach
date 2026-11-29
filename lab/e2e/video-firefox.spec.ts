import { expect, test } from '@playwright/test'
import { existsSync } from 'node:fs'
import { join } from 'node:path'

// Controleert in Chromium én Firefox dat de zichtbare video echt een nieuw beeld toont bij stappen en afspelen
// op een 1080p-clip met lange GOP (Firefox: seeks zijn duur; zie store.ts, seekPresent/pump).
const clip = join(import.meta.dirname, '.generated', 'long-gop-1080.webm')

test('stappen en afspelen tonen echt nieuwe beelden (1080p, lange GOP)', async ({ page, browserName }) => {
  test.skip(!existsSync(clip), 'Eerst `sh scripts/make-test-clip.sh` draaien (vereist ffmpeg).')
  test.setTimeout(120_000)
  await page.goto('/')
  await page.getByTestId('video-input').setInputFiles(clip)
  await page.waitForFunction(() => (window.__roeiLab?.state().video.width ?? 0) > 0)

  const probe = () =>
    page.evaluate(() => {
      const v = document.querySelector('video[data-testid=video]') as HTMLVideoElement
      const c = document.createElement('canvas')
      c.width = 96
      c.height = 54
      const x = c.getContext('2d')!
      x.drawImage(v, 0, 0, 96, 54)
      const d = x.getImageData(0, 0, 96, 54).data
      let s = 0
      for (let i = 0; i < d.length; i += 4) s = (s * 31 + d[i]! + d[i + 1]! * 3 + d[i + 2]! * 7) >>> 0
      return { sig: s, t: v.currentTime, seeking: v.seeking }
    })
  const press = (key: string) => page.keyboard.press(key)
  const settle = () => page.waitForFunction(() => !(document.querySelector('video[data-testid=video]') as HTMLVideoElement).seeking, null, { timeout: 15_000 })

  // 1. stap voor stap vooruit: elk volgend beeld is nieuw
  const seen = new Set<number>([(await probe()).sig])
  for (let i = 0; i < 6; i++) {
    await press('ArrowRight')
    await page.waitForTimeout(900)
    await settle()
    seen.add((await probe()).sig)
  }
  expect(seen.size, `${browserName}: 7 verschillende beelden na 6 stappen`).toBe(7)

  // 2. terug
  const before = (await probe()).sig
  await press('ArrowLeft')
  await page.waitForTimeout(1500)
  await settle()
  expect((await probe()).sig).not.toBe(before)

  // 3. snel achter elkaar indrukken: er blijft geen seek hangen en het beeld verandert
  const b = await probe()
  for (let i = 0; i < 5; i++) await press('ArrowRight')
  await page.waitForTimeout(4000)
  await settle()
  const a = await probe()
  expect(a.sig).not.toBe(b.sig)
  expect(a.t).toBeGreaterThan(b.t)

  // 4. afspelen: geen programmatische seeks, tijd loopt en beelden veranderen
  const res = await page.evaluate(async () => {
    const v = document.querySelector('video[data-testid=video]') as HTMLVideoElement
    let seeks = 0
    v.addEventListener('seeking', () => seeks++)
    const sigs = new Set<number>()
    const grab = () => {
      const c = document.createElement('canvas')
      c.width = 96
      c.height = 54
      const x = c.getContext('2d')!
      x.drawImage(v, 0, 0, 96, 54)
      const d = x.getImageData(0, 0, 96, 54).data
      let s = 0
      for (let i = 0; i < d.length; i += 4) s = (s * 31 + d[i]! + d[i + 1]! * 3 + d[i + 2]! * 7) >>> 0
      sigs.add(s)
    }
    const t0 = v.currentTime
    document.dispatchEvent(new Event('x'))
    window.dispatchEvent(new KeyboardEvent('keydown', { key: ' ' }))
    for (let i = 0; i < 20; i++) {
      await new Promise((r) => setTimeout(r, 100))
      grab()
    }
    window.dispatchEvent(new KeyboardEvent('keydown', { key: ' ' }))
    return { seeks, distinct: sigs.size, advanced: v.currentTime - t0 }
  })
  expect(res.seeks, 'geen seeks tijdens afspelen').toBe(0)
  expect(res.advanced).toBeGreaterThan(0.5)
  expect(res.distinct).toBeGreaterThanOrEqual(5)
})
