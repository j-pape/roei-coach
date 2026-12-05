// Optie 1 van het verbeterplan: maakt een betere invoer voor MediaPipe de schouder/heup/hand-punten beter en vooral de
// drift binnen de haal kleiner? Draait dezelfde frames als de meetlat (4 clips) met varianten van model en uitsnede
// in headless Chromium (WASM, CPU) en scoort ze met landmark-drift-extra.mjs op de goedgekeurde ground truth.
//
// Varianten (zelfde frames, zelfde nominale raster van 30 fps, zelfde One Euro-filter als de analyse):
//   a  volgend kader (ROI-tracker zoals de app), full-model            (referentie, eigen run op JPEG-frames)
//   b  volgend kader, heavy-model
//   c  vast kader per clip (omlijning van a over het hele venster + 28% marge), full-model, lange zijde 768 px
//   d  vast kader, heavy-model
//   e  contrastvariant: luminantie-rek (2e-98e percentiel) op de uitsnede, bovenop de beste van b-d (--e-base)
// Gebruik: node eval/input-variants.mjs [--clips J03,J06,J06-boeg,J07] [--variants a,b,c,d] [--e-base d] [--pad 0.28]
// Uitvoer: eval/out/variants/<variant>/<clip>.json (export-achtig, met msPerFrame).
// Modellen: lab/public/models (scripts/fetch-models.mjs, gitignored). Vereist `npm run build:analysis` en ffmpeg.
import { execFileSync } from 'node:child_process'
import { createServer } from 'node:http'
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { extname, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { chromium } from '@playwright/test'
import { DRIFT_CLIPS } from './drift-clips.mjs'

const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const ONLY = flag('clips', DRIFT_CLIPS.map((c) => c.id).join(',')).split(',')
const VARIANTS = flag('variants', 'a,b,c,d').split(',')
const E_BASE = flag('e-base', null)
const PAD = Number(flag('pad', 0.28))
const ROOT = resolve(import.meta.dirname, '..')
const EVAL = import.meta.dirname
const OUT = join(EVAL, 'out', 'variants')
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const load = (p) => JSON.parse(readFileSync(resolve(EVAL, p), 'utf8'))
const manifest = load('manifest.json').clips

const VDEF = {
  a: { model: 'full', mode: 'follow', long: 512, contrast: false },
  b: { model: 'heavy', mode: 'follow', long: 512, contrast: false },
  c: { model: 'full', mode: 'fixed', long: 768, contrast: false },
  d: { model: 'heavy', mode: 'fixed', long: 768, contrast: false },
}
if (E_BASE) { VDEF.e = { ...VDEF[E_BASE], contrast: true }; if (!VARIANTS.includes('e')) VARIANTS.push('e') }

// ---- frames als JPEG uit de video (op mediatijd van de export-frames) ----
function extractJpegs(videoPath, times, dir) {
  const pts = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', videoPath], { maxBuffer: 1 << 28 })
    .toString().trim().split('\n').map(Number).filter(Number.isFinite).sort((a, b) => a - b)
  const nearest = (t) => { let lo = 0, hi = pts.length - 1; while (lo < hi) { const m = (lo + hi) >> 1; if (pts[m] < t) lo = m + 1; else hi = m } return lo > 0 && Math.abs(pts[lo - 1] - t) < Math.abs(pts[lo] - t) ? lo - 1 : lo }
  const ns = [...new Set(times.map(nearest))].sort((a, b) => a - b)
  for (let k = 0; k < ns.length; k += 150) {
    const part = ns.slice(k, k + 150)
    execFileSync('ffmpeg', ['-v', 'error', '-y', '-i', videoPath, '-vf', `select='${part.map((n) => `eq(n\\,${n})`).join('+')}'`, '-fps_mode', 'passthrough', '-q:v', '2', join(dir, `t${k}_%04d.jpg`)], { maxBuffer: 1 << 26 })
    const files = readdirSync(dir).filter((f) => f.startsWith(`t${k}_`)).sort()
    files.forEach((f, i) => renameSync(join(dir, f), join(dir, `${part[i]}.jpg`)))
  }
  return times.map((t) => nearest(t))
}

// ---- statische server: lab-map (modellen, wasm, bundles, analysis) en tijdelijke frames ----
function serve(tmpDir) {
  const types = { '.mjs': 'text/javascript', '.js': 'text/javascript', '.wasm': 'application/wasm', '.jpg': 'image/jpeg', '.task': 'application/octet-stream', '.html': 'text/html' }
  const srv = createServer((req, res) => {
    const url = decodeURIComponent(req.url.split('?')[0])
    if (url === '/') { res.writeHead(200, { 'content-type': 'text/html' }); return res.end('<html></html>') }
    let body = null
    try {
      if (url.startsWith('/frames/')) body = readFileSync(join(tmpDir, url.slice(8)))
      else if (/^\/(node_modules\/@mediapipe|public\/(models|wasm)|eval\/\.build)\//.test(url)) body = readFileSync(join(ROOT, url))
    } catch { /* 404 */ }
    res.writeHead(body ? 200 : 404, { 'content-type': types[extname(url)] ?? 'application/octet-stream', 'cache-control': 'no-store' })
    res.end(body ?? '')
  })
  return new Promise((ok) => srv.listen(0, '127.0.0.1', () => ok(srv)))
}

// ---- in de pagina: één variant over één clip ----
const PAGE_RUN = async ({ port, model, mode, long, contrast, frames, vw, vh, fps, initial, fixed }) => {
  const vis = await import(`http://127.0.0.1:${port}/node_modules/@mediapipe/tasks-vision/vision_bundle.mjs`)
  const core = await import(`http://127.0.0.1:${port}/eval/.build/analysis.mjs`)
  const fileset = await vis.FilesetResolver.forVisionTasks(`http://127.0.0.1:${port}/public/wasm`)
  const lm = await vis.PoseLandmarker.createFromOptions(fileset, {
    baseOptions: { modelAssetPath: `http://127.0.0.1:${port}/public/models/pose_landmarker_${model}.task`, delegate: 'CPU' },
    runningMode: 'VIDEO', numPoses: 1, minPoseDetectionConfidence: 0.5, minPosePresenceConfidence: 0.5, minTrackingConfidence: 0.5,
  })
  const tracker = mode === 'follow' ? new core.RoiTracker(initial, core.DEFAULT_ROI_PARAMS, { width: vw, height: vh, fps }) : null
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d', { willReadFrequently: true })
  const out = []
  let msSum = 0
  for (const f of frames) {
    const img = await new Promise((ok, no) => { const im = new Image(); im.onload = () => ok(im); im.onerror = no; im.src = `http://127.0.0.1:${port}/frames/${f.src}.jpg` })
    const roi = tracker ? tracker.roi : fixed
    const { width, height } = core.cropSizePx(roi, vw, vh, long)
    canvas.width = width; canvas.height = height
    ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(img, roi.x * vw, roi.y * vh, roi.w * vw, roi.h * vh, 0, 0, width, height)
    if (contrast) {
      const d = ctx.getImageData(0, 0, width, height), px = d.data, hist = new Array(256).fill(0)
      for (let i = 0; i < px.length; i += 4) hist[Math.round(0.299 * px[i] + 0.587 * px[i + 1] + 0.114 * px[i + 2])]++
      const n = width * height
      let acc = 0, lo = 0, hi = 255
      for (let v = 0; v < 256; v++) { acc += hist[v]; if (acc >= 0.02 * n) { lo = v; break } }
      acc = 0
      for (let v = 255; v >= 0; v--) { acc += hist[v]; if (acc >= 0.02 * n) { hi = v; break } }
      const sc = 255 / Math.max(1, hi - lo)
      for (let i = 0; i < px.length; i += 4) for (let c = 0; c < 3; c++) px[i + c] = Math.max(0, Math.min(255, (px[i + c] - lo) * sc))
      ctx.putImageData(d, 0, 0)
    }
    const t0 = performance.now()
    const res = lm.detectForVideo(canvas, Math.round((f.index / fps) * 1000))
    msSum += performance.now() - t0
    const persons = res.landmarks.map((p) => core.mapPoseFromRoi(p.map((l) => [l.x, l.y, l.z, l.visibility ?? 0]), roi))
    if (tracker) tracker.update(persons[0] ?? null)
    out.push({ index: f.index, timeSec: f.timeSec, persons, roi })
  }
  lm.close()
  return { frames: out, msPerFrame: msSum / frames.length }
}

mkdirSync(OUT, { recursive: true })
const tmp = mkdtempSync(join(tmpdir(), 'input-variants-'))
const srv = await serve(tmp)
const port = srv.address().port
const browser = await chromium.launch()
const page = await browser.newPage()
page.setDefaultTimeout(0)
await page.goto(`http://127.0.0.1:${port}/`)
const results = {}
try {
  for (const c of DRIFT_CLIPS.filter((x) => ONLY.includes(x.id))) {
    const doc = load(c.exp), gt = load(c.gt)
    const m = manifest.find((x) => x.id === c.manifestId)
    const videoPath = resolve(ROOT, '..', 'testdata', m.file)
    const W = doc.video.width, H = doc.video.height, fps = doc.analysis.fps || 30
    const tg = gt.jointFrames.filter((f) => f.joints.oarlock).map((f) => f.timeSec)
    const lo = Math.min(...tg) - 1.5, hi = Math.max(...tg) + 0.3
    const sel = doc.frames.filter((f) => f.timeSec >= lo && f.timeSec <= hi)
    const dir = join(tmp, c.id); mkdirSync(dir)
    const idx = extractJpegs(videoPath, sel.map((f) => f.timeSec), dir)
    const frames = sel.map((f, k) => ({ index: f.index, timeSec: f.timeSec, src: `${c.id}/${idx[k]}` }))
    const initial = doc.analysis.rois[0].initial
    const params = core.withDefaults(doc.analysis.params ?? {})
    console.log(`${c.id}: ${frames.length} frames (${lo.toFixed(1)} tot ${hi.toFixed(1)} s)`)
    let fixed = null
    for (const v of VARIANTS) {
      const def = VDEF[v]
      if (def.mode === 'fixed' && !fixed) {
        const a = results[`${c.id}/a`]
        if (!a) throw new Error('vast kader heeft variant a nodig (draai a mee)')
        let x0 = 1, y0 = 1, x1 = 0, y1 = 0
        for (const f of a.frames) { const b = f.persons[0] && core.poseBounds(f.persons[0], 0.4); if (b) { x0 = Math.min(x0, b.x); y0 = Math.min(y0, b.y); x1 = Math.max(x1, b.x + b.w); y1 = Math.max(y1, b.y + b.h) } }
        const w = (x1 - x0) * (1 + 2 * PAD), h = (y1 - y0) * (1 + 2 * PAD)
        fixed = core.clampRoi({ x: (x0 + x1) / 2 - w / 2, y: (y0 + y1) / 2 - h / 2, w, h })
        console.log(`  vast kader ${Math.round(fixed.w * W)}x${Math.round(fixed.h * H)} px op (${Math.round(fixed.x * W)}, ${Math.round(fixed.y * H)})`)
      }
      const t0 = Date.now()
      const r = await page.evaluate(PAGE_RUN, { port, model: def.model, mode: def.mode, long: def.long, contrast: def.contrast, frames, vw: W, vh: H, fps, initial, fixed })
      results[`${c.id}/${v}`] = r
      const raw = r.frames.map((f) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons.map((p) => p.map((l) => [l[0], l[1], 0, l[3]])) }))
      const smoothed = core.smoothFrames(raw, params.smoothing)
      const out = {
        schemaVersion: 2, video: doc.video,
        analysis: { fps, model: { name: `pose_landmarker_${def.model}` }, variant: v, definition: def, msPerFrame: r.msPerFrame, fixedRoi: def.mode === 'fixed' ? fixed : null, params: doc.analysis.params },
        frames: smoothed.map((f, k) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons.map((p, j) => ({ raw: raw[k].persons[j], smoothed: p.smoothed })) })),
        tracks: doc.tracks,
      }
      mkdirSync(join(OUT, v), { recursive: true })
      writeFileSync(join(OUT, v, `${c.id}.json`), JSON.stringify(out))
      const detected = r.frames.filter((f) => f.persons.length).length
      console.log(`  ${v}: ${r.msPerFrame.toFixed(1)} ms/frame, ${detected}/${r.frames.length} met persoon, ${((Date.now() - t0) / 1000).toFixed(0)} s`)
    }
    for (const f of readdirSync(dir)) rmSync(join(dir, f))
  }
} finally {
  await browser.close()
  srv.close()
  rmSync(tmp, { recursive: true, force: true })
}
console.log(`Uitvoer in ${OUT}`)
