// Batch-evaluatie van de testvideo's in ../testdata met dezelfde code als de UI (via window.__roeiLab).
// Gebruik: node eval/run.mjs [--only 17,21] [--modes full,roi] [--fps 30] [--workers 4] [--snapshots 6]
//                            [--out eval/out] [--report-only]
// Draait in Docker (zie compose.yaml, service `eval`): Chrome met H.264 is nodig voor de WhatsApp-bestanden.
import { spawn, spawnSync } from 'node:child_process'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { chromium } from '@playwright/test'

// Bestanden en mappen voor iedereen schrijfbaar, zodat ze op de host (andere gebruiker dan root in Docker) te wissen zijn.
process.umask(0)
import { buildReport } from './report.mjs'

// Scoring tegen ground truth (eval/groundtruth) aan het rapport toevoegen; vereist `npm run build:analysis`.
async function appendScoring() {
  try {
    const { appendScoringToReport } = await import('./score.mjs')
    const rows = await appendScoringToReport(outDir, join(root, 'eval', 'groundtruth'))
    console.log(`scoring toegevoegd aan report.md (${rows.length} rijen)`)
  } catch (e) {
    console.log(`scoring overgeslagen: ${e.message}`)
  }
}

const args = Object.fromEntries(
  process.argv.slice(2).map((a, i, all) => (a.startsWith('--') ? [a.slice(2), all[i + 1]?.startsWith('--') || all[i + 1] === undefined ? true : all[i + 1]] : [])).filter((x) => x.length),
)
const root = resolve(import.meta.dirname, '..')
const testdata = resolve(process.env.TESTDATA_DIR ?? join(root, '..', 'testdata'))
const outDir = resolve(root, args.out ?? 'eval/out')
const fps = Number(args.fps ?? 30)
const workers = Number(args.workers ?? 4)
const snapshots = Number(args.snapshots ?? 6)
const modes = String(args.modes ?? 'full,roi').split(',')
// --conf 0.25: lagere detectiedrempel; de modusnaam krijgt dan het achtervoegsel @0.25
const conf = args.conf ? Number(args.conf) : null
const suffix = conf === null ? '' : `@${conf}`
// Zelfde waarde als SEEK_EPSILON_SEC in src/pose/videoAnalysis.ts
const SEEK_EPSILON = 0.003
// --range 0:20 analyseert alleen dit tijdsbereik (s), bijv. voor lange 1080p-opnames
const rangeArg = args.range ? String(args.range).split(':').map(Number) : null
const only = args.only ? String(args.only).split(',').map((s) => s.padStart(2, '0')) : null
const manifest = JSON.parse(readFileSync(join(root, 'eval/manifest.json'), 'utf8'))

for (const d of ['json', 'png']) mkdirSync(join(outDir, d), { recursive: true })

const MODES = {
  full: { roi: false, runningMode: 'VIDEO' },
  roi: { roi: true, runningMode: 'VIDEO' },
  'roi-image': { roi: true, runningMode: 'IMAGE' },
}

if (args['report-only']) {
  const results = JSON.parse(readFileSync(join(outDir, 'results.json'), 'utf8'))
  writeFileSync(join(outDir, 'report.md'), buildReport(manifest, results, { fps }))
  await appendScoring()
  console.log('report.md opnieuw opgebouwd')
  process.exit(0)
}

// ---- ffprobe: echte presentatietijden van de videoframes ----
function probePts(file) {
  const r = spawnSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', file], { encoding: 'utf8', maxBuffer: 1 << 28 })
  if (r.status !== 0) return null
  return r.stdout.split('\n').filter(Boolean).map(Number).filter(Number.isFinite).sort((a, b) => a - b)
}
function floorPts(pts, t) {
  let lo = 0, hi = pts.length - 1, ans = 0
  while (lo <= hi) { const m = (lo + hi) >> 1; if (pts[m] <= t + 1e-4) { ans = m; lo = m + 1 } else hi = m - 1 }
  return pts[ans]
}
function nearestPts(pts, t) {
  const f = floorPts(pts, t)
  const i = pts.indexOf(f)
  const n = pts[i + 1]
  return n !== undefined && Math.abs(n - t) < Math.abs(f - t) ? n : f
}
function timingCheck(file, frames, nominalFps) {
  const pts = probePts(file)
  if (!pts) return null
  let mFloor = 0, mNearest = 0, maxFloor = 0, maxNearest = 0, dupGot = 0, dupExp = 0, prevGot = null, prevExp = null
  for (const f of frames) {
    const t = f.index / nominalFps + SEEK_EPSILON
    const fl = floorPts(pts, t)
    const ne = nearestPts(pts, t)
    const dFl = Math.abs(f.timeSec - fl)
    const dNe = Math.abs(f.timeSec - ne)
    if (dFl > 1e-3) mFloor++
    if (dNe > 1e-3) mNearest++
    maxFloor = Math.max(maxFloor, dFl)
    maxNearest = Math.max(maxNearest, dNe)
    if (prevGot !== null && Math.abs(f.timeSec - prevGot) < 1e-6) dupGot++
    if (prevExp !== null && Math.abs(fl - prevExp) < 1e-6) dupExp++
    prevGot = f.timeSec
    prevExp = fl
  }
  const deltas = pts.slice(1).map((v, i) => v - pts[i])
  const fast = deltas.filter((d) => d < 0.02).length
  return {
    sourceFrames: pts.length,
    sourceDurationSec: pts[pts.length - 1],
    sourceFpsMin: 1 / Math.max(...deltas),
    sourceFpsMax: 1 / Math.min(...deltas),
    fastFrameFraction: fast / deltas.length,
    mismatchVsFloor: mFloor,
    mismatchVsNearest: mNearest,
    maxDiffVsFloorSec: maxFloor,
    maxDiffVsNearestSec: maxNearest,
    duplicatesObserved: dupGot,
    duplicatesExpected: dupExp,
    framesChecked: frames.length,
  }
}

// ---- server ----
async function startServer() {
  if (!args['no-build'] || !existsSync(join(root, 'dist', 'index.html'))) {
    const b = spawnSync('npm', ['run', 'build'], { cwd: root, stdio: 'inherit' })
    if (b.status !== 0) throw new Error('build mislukt')
  }
  const port = 4173
  const p = spawn('npx', ['vite', 'preview', '--host', '127.0.0.1', '--port', String(port), '--strictPort'], { cwd: root, stdio: 'ignore' })
  for (let i = 0; i < 60; i++) {
    try { if ((await fetch(`http://127.0.0.1:${port}/`)).ok) return { p, url: `http://127.0.0.1:${port}/` } } catch { /* wacht */ }
    await new Promise((r) => setTimeout(r, 500))
  }
  throw new Error('preview-server start niet')
}

const clips = manifest.clips.filter((c) => c.view !== 'drone' && (!only || only.includes(c.id)) && (only || !c.id.startsWith('J')))
const jobs = []
for (const c of clips) for (const m of modes) {
  if (MODES[m].roi && !c.roi) continue
  jobs.push({ clip: c, mode: m })
}
console.log(`${jobs.length} taken (${clips.length} clips x ${modes.join(',')}) op ${fps} fps, ${workers} parallel`)

const { p: server, url } = await startServer()
const browser = await chromium.launch({
  channel: process.env.PLAYWRIGHT_CHROME_CHANNEL || undefined,
  args: ['--autoplay-policy=no-user-gesture-required'],
})
const results = existsSync(join(outDir, 'results.json')) && !args.fresh ? JSON.parse(readFileSync(join(outDir, 'results.json'), 'utf8')) : {}

async function runJob({ clip, mode }) {
  const key = `${clip.id}-${mode}${suffix}`
  const file = join(testdata, clip.file)
  const t0 = Date.now()
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const page = await ctx.newPage()
  const logs = []
  page.on('pageerror', (e) => logs.push(`pageerror: ${e.message}`))
  page.on('console', (m) => { if (m.type() === 'error') logs.push(`console: ${m.text()}`) })
  const res = { id: clip.id, mode: mode + suffix, ok: false, logs }
  try {
    await page.goto(url)
    await page.getByTestId('video-input').setInputFiles(file)
    await page.waitForFunction(() => (window.__roeiLab?.state().video.width ?? 0) > 0, null, { timeout: 60000 })
    const m = MODES[mode]
    await page.evaluate(
      (o) => window.__roeiLab.setup(o),
      { fps, runningMode: m.runningMode, roi: m.roi ? clip.roi : null, follow: true, longSidePx: 512, range: rangeArg ? { startSec: rangeArg[0], endSec: rangeArg[1] } : null, model: args.model ?? 'heavy', ...(conf === null ? {} : { minConfidence: conf }) },
    )
    await page.evaluate(() => window.__roeiLab.run())
    const st = await page.evaluate(() => window.__roeiLab.state())
    res.state = st
    if (st.message.startsWith('Fout') || st.frames === 0) throw new Error(st.message || 'geen frames')
    const exp = await page.evaluate(() => window.__roeiLab.exportJson())
    writeFileSync(join(outDir, 'json', `${key}.roei.json`), exp.text)
    const doc = JSON.parse(exp.text)
    res.doc = summarise(doc)
    if (mode === 'full' && suffix === '') res.timingCheck = timingCheck(file, doc.frames, fps)
    // snapshots, gelijk verdeeld over het bereik
    const n = doc.frames.length
    for (let k = 0; k < snapshots; k++) {
      const f = doc.frames[Math.min(n - 1, Math.floor(((k + 0.5) / snapshots) * n))]
      const dataUrl = await page.evaluate((t) => window.__roeiLab.snapshot(t), f.timeSec)
      writeFileSync(join(outDir, 'png', `${key}-${k + 1}.png`), Buffer.from(dataUrl.split(',')[1], 'base64'))
    }
    res.ok = true
  } catch (e) {
    res.error = String(e?.message ?? e)
  } finally {
    await ctx.close()
  }
  res.seconds = Math.round((Date.now() - t0) / 1000)
  console.log(`${res.ok ? 'ok ' : 'FOUT'} ${key} ${res.seconds}s ${res.error ?? ''}`)
  return res
}

// ---- samenvatting per run uit de JSON-export ----
const JOINTS = { foot: ['heel', 'footIndex'], ankle: ['ankle'], knee: ['knee'], hip: ['hip'], shoulder: ['shoulder'], elbow: ['elbow'], wrist: ['wrist'] }
const IDX = {
  left: { shoulder: 11, elbow: 13, wrist: 15, hip: 23, knee: 25, ankle: 27, heel: 29, footIndex: 31 },
  right: { shoulder: 12, elbow: 14, wrist: 16, hip: 24, knee: 26, ankle: 28, heel: 30, footIndex: 32 },
}
const BODY = [0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32]
const median = (a) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); const m = s.length >> 1; return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2 }
const quant = (a, q) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); const p = (s.length - 1) * q; const lo = Math.floor(p), hi = Math.ceil(p); return s[lo] + (s[hi] - s[lo]) * (p - lo) }
const mean = (a) => (a.length ? a.reduce((x, y) => x + y, 0) / a.length : null)

function summarise(doc) {
  const W = doc.video.width, H = doc.video.height
  const track = doc.tracks[0]
  const frames = doc.frames
  const n = frames.length
  const out = { frames: n, fps: doc.analysis.fps, timing: doc.analysis.timing, side: track?.side ?? null, direction: track?.direction ?? null, directionConfidence: track?.directionConfidence ?? null }
  const withPerson = frames.filter((f) => f.persons.length > 0)
  out.personFrames = withPerson.length
  out.pctPerson = n ? (100 * withPerson.length) / n : 0
  if (!track) { out.vis = {}; out.strokes = 0; out.flags = ['geen persoon in de hele video']; return out }
  const idx = IDX[track.side]
  out.vis = {}
  for (const [name, keys] of Object.entries(JOINTS)) {
    const vals = []
    for (const f of withPerson) for (const k of keys) vals.push(f.persons[0].raw[idx[k]][3])
    out.vis[name] = mean(vals)
  }
  // zichtbaarheid-gewogen aandeel punten >= 0.5 (bruikbaar)
  out.usable = {}
  for (const [name, keys] of Object.entries(JOINTS)) {
    const vals = []
    for (const f of withPerson) for (const k of keys) vals.push(f.persons[0].raw[idx[k]][3] >= 0.5 ? 1 : 0)
    out.usable[name] = mean(vals)
  }
  // grootte van de roeier: hoogte van de omlijning van de lichaamspunten (volledig frame, pixels) en opgeschaald
  const heights = [], heightsScaled = [], widths = []
  for (const f of withPerson) {
    const p = f.persons[0].raw
    const pts = BODY.map((i) => p[i]).filter((l) => l[3] >= 0.3)
    if (pts.length < 4) continue
    const ys = pts.map((l) => l[1] * H), xs = pts.map((l) => l[0] * W)
    const hpx = Math.max(...ys) - Math.min(...ys)
    heights.push(hpx)
    widths.push(Math.max(...xs) - Math.min(...xs))
    const fr = f.rois?.[0] ?? f.roi
    const ar = doc.analysis.rois?.[0] ?? doc.analysis.roi
    if (fr && ar) {
      const scale = ar.longSidePx / Math.max(fr.w * W, fr.h * H)
      heightsScaled.push(hpx * scale)
    }
  }
  out.sizePx = { height: median(heights), width: median(widths), heightScaled: median(heightsScaled), heightFractionOfFrame: median(heights) === null ? null : median(heights) / H }
  // strokes
  const st = doc.strokes.strokes
  const spm = st.map((s) => s.spm)
  out.strokes = st.length
  out.catches = doc.strokes.catches.length
  out.spm = { median: median(spm), p25: quant(spm, 0.25), p75: quant(spm, 0.75), min: spm.length ? Math.min(...spm) : null, max: spm.length ? Math.max(...spm) : null }
  // vlaggen
  const flags = []
  if (track.directionConfidence < 0.8) flags.push(`richting onzeker (${track.directionConfidence.toFixed(2)})`)
  // richtingsflips: per-frame teken van (knie+enkel - heup) tegenover de totale richting
  let disagree = 0, counted = 0
  for (const f of withPerson) {
    const p = f.persons[0].smoothed
    const hip = p[idx.hip]
    if (hip[3] < 0.5) continue
    let s = 0
    for (const k of ['knee', 'ankle']) if (p[idx[k]][3] >= 0.5) s += (p[idx[k]][0] - hip[0]) * W
    if (s === 0) continue
    counted++
    if (Math.sign(s) !== track.direction) disagree++
  }
  out.dirFlipFraction = counted ? disagree / counted : null
  if (out.dirFlipFraction !== null && out.dirFlipFraction > 0.1) flags.push(`richtingsflips ${(100 * out.dirFlipFraction).toFixed(0)}% van de frames`)
  const bad = spm.filter((v) => v < 14 || v > 48).length
  out.implausibleSpm = bad
  if (bad > 0) flags.push(`${bad} halen met SPM buiten 14-48`)
  if (out.spm.median !== null && (out.spm.median < 14 || out.spm.median > 48)) flags.push(`mediaan-SPM ${out.spm.median.toFixed(1)} onwaarschijnlijk`)
  // grote sprongen: heup verplaatst > 0.5 torso-lengte tussen opeenvolgende frames (<= 0.1 s)
  let jumps = 0
  let prev = null
  for (const f of frames) {
    const p = f.persons[0]?.smoothed
    if (!p) { prev = null; continue }
    const hip = p[idx.hip], sh = p[idx.shoulder]
    if (hip[3] < 0.5 || sh[3] < 0.5) { prev = null; continue }
    const torso = Math.hypot((sh[0] - hip[0]) * W, (sh[1] - hip[1]) * H)
    if (prev && f.timeSec - prev.t <= 0.1 && torso > 1) {
      const d = Math.hypot((hip[0] - prev.x) * W, (hip[1] - prev.y) * H)
      if (d > 0.5 * torso) jumps++
    }
    prev = { x: hip[0], y: hip[1], t: f.timeSec }
  }
  out.jumps = jumps
  if (jumps > 0) flags.push(`${jumps} grote sprongen van de heup`)
  if (out.pctPerson < 50) flags.push(`persoon in slechts ${out.pctPerson.toFixed(0)}% van de frames`)
  out.flags = flags
  return out
}

// ---- pool ----
const queue = [...jobs]
async function worker() {
  for (;;) {
    const j = queue.shift()
    if (!j) return
    const r = await runJob(j)
    results[`${j.clip.id}-${j.mode}${suffix}`] = r
    writeFileSync(join(outDir, 'results.json'), JSON.stringify(results))
  }
}
await Promise.all(Array.from({ length: workers }, worker))
await browser.close()
server.kill()
writeFileSync(join(outDir, 'report.md'), buildReport(manifest, results, { fps }))
await appendScoring()
console.log('klaar; rapport:', join(outDir, 'report.md'))
