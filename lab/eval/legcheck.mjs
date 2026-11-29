// Contactvel om te controleren of het getekende dijbeen en onderbeen (beperkt beenmodel) op het echte been liggen.
// Gebruik: node eval/legcheck.mjs <clip-id> <export.json> <groundtruth.json> <uitvoermap> [--detected]
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { spawnSync, spawn } from 'node:child_process'
import { chromium } from '@playwright/test'
process.umask(0)
const [id, jsonPath, gtPath, outDir] = process.argv.slice(2)
const detected = process.argv.includes('--detected')
const root = resolve(import.meta.dirname, '..')
const testdata = resolve(process.env.TESTDATA_DIR ?? join(root, '..', 'testdata'))
const manifest = JSON.parse(readFileSync(join(root, 'eval/manifest.json'), 'utf8'))
const clip = manifest.clips.find((c) => c.id === id)
const text = readFileSync(jsonPath, 'utf8'), gt = JSON.parse(readFileSync(gtPath, 'utf8'))
mkdirSync(outDir, { recursive: true })
const cs = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec).sort((a, b) => a - b)
const fs = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec).sort((a, b) => a - b)
const times = []
for (const k of [2, 6]) {
  const c = cs[k], f = fs.find((x) => x > c), n = cs[k + 1]
  times.push(c, c + (f - c) / 3, c + (2 * (f - c)) / 3, f, f + (n - f) / 3, f + (2 * (n - f)) / 3)
}
// extra frames waarin de enkel niet gedetecteerd is (lage zekerheid) maar de roeier er wel is: het beperkte beenmodel moet het been dan toch tonen
{
  const d0 = JSON.parse(text)
  const tr0 = d0.tracks[0]
  const ankleIdx = tr0.side === 'left' ? 27 : 28
  const first = cs[2], last = cs[cs.length - 3]
  const miss = d0.frames.filter((f) => f.timeSec >= first && f.timeSec <= last && f.persons[0] && f.persons[0].raw[ankleIdx][3] < 0.5).map((f) => f.timeSec)
  const pick = []
  for (let k = 0; k < 4 && miss.length; k++) pick.push(miss[Math.floor(((k + 0.5) / 4) * miss.length)])
  console.log(`frames met ontbrekende enkel in het venster: ${miss.length}; getoond: ${pick.map((t) => t.toFixed(2)).join(' ')}`)
  times.push(...pick)
}
const port = 4175
const server = spawn('npx', ['vite', 'preview', '--host', '127.0.0.1', '--port', String(port), '--strictPort'], { cwd: root, stdio: 'ignore' })
for (let i = 0; i < 60; i++) { try { if ((await fetch(`http://127.0.0.1:${port}/`)).ok) break } catch { /* wacht */ } await new Promise((r) => setTimeout(r, 500)) }
const browser = await chromium.launch({ channel: process.env.PLAYWRIGHT_CHROME_CHANNEL || undefined })
const page = await (await browser.newContext({ viewport: { width: 1280, height: 900 } })).newPage()
await page.goto(`http://127.0.0.1:${port}/`)
await page.getByTestId('video-input').setInputFiles(join(testdata, clip.file))
await page.waitForFunction(() => (window.__roeiLab?.state().video.width ?? 0) > 0, null, { timeout: 60000 })
await page.evaluate(([t, n]) => window.__roeiLab.importJson(t, n), [text, 'x.roei.json'])
await page.evaluate((r) => {
  const cs2 = r.c, fs2 = r.f
  window.__roeiLab.setCycles(cs2.map((c, i) => { const f = fs2.find((x) => x > c && x < (cs2[i + 1] ?? Infinity)); return f === undefined || cs2[i + 1] === undefined || cs2[i + 1] - c > 6 ? null : { catchSec: c, finishSec: f, nextCatchSec: cs2[i + 1] } }).filter(Boolean))
}, { c: cs, f: fs })
await page.evaluate((d) => window.__roeiLab.setLegs(d ? 'detected' : 'constrained'), detected)
const files = []
for (let i = 0; i < times.length; i++) {
  const url = await page.evaluate((t) => window.__roeiLab.snapshot(t, 640, true), times[i])
  const f = join(outDir, `${id}-${detected ? 'detected' : 'ik'}-${String(i + 1).padStart(2, '0')}.png`)
  writeFileSync(f, Buffer.from(url.split(',')[1], 'base64'))
  files.push(f)
}
await browser.close(); server.kill()
const sheet = join(outDir, `${id}-${detected ? 'detected' : 'ik'}-sheet.png`)
// 4 kolommen x 3 rijen, elk vak 640 breed (hoogte uit de eerste tegel)
const inputs = files.flatMap((f) => ['-i', f])
const cols = 4
const fc = files.map((_, i) => `[${i}:v]scale=480:360:force_original_aspect_ratio=decrease,pad=480:360:(ow-iw)/2:(oh-ih)/2:black[v${i}]`).join(';') + ';' + files.map((_, i) => `[v${i}]`).join('') + `xstack=inputs=${files.length}:layout=` + files.map((_, i) => `${(i % cols) * 480}_${Math.floor(i / cols) * 360}`).join('|')
const r = spawnSync('ffmpeg', ['-v', 'error', '-y', ...inputs, '-filter_complex', fc, '-frames:v', '1', sheet], { stdio: 'inherit' })
console.log(r.status === 0 ? `ok ${sheet}` : 'FOUT sheet', times.map((t) => t.toFixed(2)).join(' '))
