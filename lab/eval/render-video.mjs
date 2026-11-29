// Rendert een overlay-video (origineel beeld + skelet + kader + HUD met tijd, SPM en catch/finish-flits)
// uit een eerder gemaakte JSON-export van de batch-evaluatie.
// Gebruik: node eval/render-video.mjs --jobs 31:roi,21:roi [--no-zoom] [--out eval/out]
// De ingezoomde inset (roeier + blad, linksonder) staat standaard aan; --no-zoom zet hem uit.
import { spawn, spawnSync } from 'node:child_process'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { chromium } from '@playwright/test'

process.umask(0)
const args = Object.fromEntries(
  process.argv.slice(2).map((a, i, all) => (a.startsWith('--') ? [a.slice(2), all[i + 1]?.startsWith('--') || all[i + 1] === undefined ? true : all[i + 1]] : [])).filter((x) => x.length),
)
const root = resolve(import.meta.dirname, '..')
const testdata = resolve(process.env.TESTDATA_DIR ?? join(root, '..', 'testdata'))
const outDir = resolve(root, args.out ?? 'eval/out')
const manifest = JSON.parse(readFileSync(join(root, 'eval/manifest.json'), 'utf8'))
const gtId = args.gt ? String(args.gt) : null
const gtDoc = gtId ? JSON.parse(readFileSync(join(root, 'eval', 'groundtruth', `${gtId}.json`), 'utf8')) : null
const ref = gtDoc ? { catches: gtDoc.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), finishes: gtDoc.events.filter((e) => e.type === 'finish').map((e) => e.timeSec) } : undefined
const jobs = String(args.jobs ?? '31:roi').split(',').map((j) => j.split(':'))
mkdirSync(join(outDir, 'video'), { recursive: true })

if (!args['no-build'] || !existsSync(join(root, 'dist', 'index.html'))) {
  if (spawnSync('npm', ['run', 'build'], { cwd: root, stdio: 'inherit' }).status !== 0) throw new Error('build mislukt')
}
const port = 4174
const server = spawn('npx', ['vite', 'preview', '--host', '127.0.0.1', '--port', String(port), '--strictPort'], { cwd: root, stdio: 'ignore' })
for (let i = 0; i < 60; i++) {
  try { if ((await fetch(`http://127.0.0.1:${port}/`)).ok) break } catch { /* wacht */ }
  await new Promise((r) => setTimeout(r, 500))
}
const browser = await chromium.launch({ channel: process.env.PLAYWRIGHT_CHROME_CHANNEL || undefined })

for (const [id, mode] of jobs) {
  const clip = manifest.clips.find((c) => c.id === id.padStart(2, '0'))
  const jsonPath = join(args.src ? resolve(root, String(args.src)) : join(outDir, 'json'), `${clip.id}-${mode}.roei.json`)
  const text = readFileSync(jsonPath, 'utf8')
  const doc = JSON.parse(text)
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const page = await ctx.newPage()
  await page.goto(`http://127.0.0.1:${port}/`)
  await page.getByTestId('video-input').setInputFiles(join(testdata, clip.file))
  await page.waitForFunction(() => (window.__roeiLab?.state().video.width ?? 0) > 0, null, { timeout: 60000 })
  await page.evaluate(([t, n]) => window.__roeiLab.importJson(t, n), [text, `${clip.id}-${mode}.roei.json`])
  if (ref) await page.evaluate((r) => {
    const cs = [...r.catches].sort((a, b) => a - b), fs = [...r.finishes].sort((a, b) => a - b)
    const cycles = []
    for (let i = 0; i + 1 < cs.length; i++) { const f = fs.find((x) => x > cs[i] && x < cs[i + 1]); if (f !== undefined && cs[i + 1] - cs[i] <= 6) cycles.push({ catchSec: cs[i], finishSec: f, nextCatchSec: cs[i + 1] }) }
    window.__roeiLab.setCycles(cycles)
  }, ref)
  const tmp = mkdtempSync(join(outDir, 'video', `tmp-${clip.id}-`))
  const t0 = Date.now()
  for (let i = 0; i < doc.frames.length; i++) {
    const url = await page.evaluate(([t, z, r]) => window.__roeiLab.renderOverlayFrame(t, { zoom: z, ref: r }), [doc.frames[i].timeSec, !args['no-zoom'], ref ?? undefined])
    writeFileSync(join(tmp, `${String(i).padStart(5, '0')}.jpg`), Buffer.from(url.split(',')[1], 'base64'))
  }
  await ctx.close()
  const outFile = join(outDir, 'video', args.outName ? String(args.outName) : `${clip.id}-overlay.mp4`)
  const r = spawnSync('ffmpeg', ['-y', '-loglevel', 'error', '-framerate', String(doc.analysis.fps), '-i', join(tmp, '%05d.jpg'),
    '-vf', 'scale=trunc(iw/2)*2:trunc(ih/2)*2', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-crf', '20', '-movflags', '+faststart', outFile], { stdio: 'inherit' })
  rmSync(tmp, { recursive: true, force: true })
  console.log(`${r.status === 0 ? 'ok' : 'FOUT'} ${outFile} (${doc.frames.length} frames, ${Math.round((Date.now() - t0) / 1000)}s)`)
}
await browser.close()
server.kill()
