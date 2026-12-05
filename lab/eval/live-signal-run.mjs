// Stap 1 van "Live eenvoudig": draait pose-modellen (lite/full/heavy) op 30 en 15 fps over de HELE clip van de meetlat (J03, J06, J06-boeg, J07)
// en schrijft de ruwe landmarks per beeld weg. Daarna scoort live-signal-score.mjs de haaldetectie (SPM, catch, finish, haal/recover-verhouding).
// Zelfde onderdelen als input-variants.mjs: volgend kader (RoiTracker), headless Chromium, WASM op de CPU, JPEG-beelden uit ffmpeg.
// Gebruik: node eval/live-signal-run.mjs --models lite,full,heavy --fps 30,15 [--clips J03,J06,J06-boeg,J07]
// Uitvoer: eval/out/live/<model>-<fps>/<clip>.json  ({ msPerFrame, fps, frames:[{index,timeSec,persons}] }). Modellen: lab/public/models (niet in git).
// Het lite-model staat niet in scripts/fetch-models.mjs; haal het handmatig op:
//   curl -o lab/public/models/pose_landmarker_lite.task https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task
//   (sha256 59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a). LIVE_FRAMES_DIR=<map> bewaart de JPEG-beelden tussen runs (anders tijdelijk).
// Opties: --limit N (alleen de eerste N beelden, voor tijdmetingen), --out <map onder eval/out>. Meet je ms per beeld, draai dan een proces tegelijk (parallel vertekent ca. 2x).
import { execFileSync } from 'node:child_process'
import { createServer } from 'node:http'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { extname, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { chromium } from '@playwright/test'
import { DRIFT_CLIPS } from './drift-clips.mjs'

const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const CLIPS = flag('clips', DRIFT_CLIPS.map((c) => c.id).join(',')).split(',')
const MODELS = flag('models', 'lite,full,heavy').split(',')
const FPSES = flag('fps', '30,15').split(',').map(Number)
const ROOT = resolve(import.meta.dirname, '..')
const EVAL = import.meta.dirname
const LIMIT = Number(flag('limit', 0))
const OUT = join(EVAL, 'out', flag('out', 'live'))
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const load = (p) => JSON.parse(readFileSync(resolve(EVAL, p), 'utf8'))
const manifest = load('manifest.json').clips

function extractJpegs(videoPath, times, dir) {
  const pts = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', videoPath], { maxBuffer: 1 << 28 })
    .toString().trim().split('\n').map(Number).filter(Number.isFinite).sort((a, b) => a - b)
  const nearest = (t) => { let lo = 0, hi = pts.length - 1; while (lo < hi) { const m = (lo + hi) >> 1; if (pts[m] < t) lo = m + 1; else hi = m } return lo > 0 && Math.abs(pts[lo - 1] - t) < Math.abs(pts[lo] - t) ? lo - 1 : lo }
  const ns = [...new Set(times.map(nearest))].sort((a, b) => a - b)
  for (let k = 0; k < ns.length; k += 150) {
    const part = ns.slice(k, k + 150)
    execFileSync('ffmpeg', ['-v', 'error', '-y', '-i', videoPath, '-vf', `select='${part.map((n) => `eq(n\\,${n})`).join('+')}',setpts=N/(30*TB)`, '-fps_mode', 'passthrough', '-q:v', '2', join(dir, `t${k}_%04d.jpg`)], { maxBuffer: 1 << 26 })
    const files = readdirSync(dir).filter((f) => f.startsWith(`t${k}_`)).sort()
    files.forEach((f, i) => renameSync(join(dir, f), join(dir, `${part[i]}.jpg`)))
  }
  return times.map((t) => nearest(t))
}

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

// In de pagina: één model, één fps, één clip. Volgend kader zoals de app (RoiTracker), uitsnede met lange zijde 512 px.
const PAGE_RUN = async ({ port, model, frames, vw, vh, fps, initial, params }) => {
  const vis = await import(`http://127.0.0.1:${port}/node_modules/@mediapipe/tasks-vision/vision_bundle.mjs`)
  const core = await import(`http://127.0.0.1:${port}/eval/.build/analysis.mjs`)
  const fileset = await vis.FilesetResolver.forVisionTasks(`http://127.0.0.1:${port}/public/wasm`)
  const lm = await vis.PoseLandmarker.createFromOptions(fileset, {
    baseOptions: { modelAssetPath: `http://127.0.0.1:${port}/public/models/pose_landmarker_${model}.task`, delegate: 'CPU' },
    runningMode: 'VIDEO', numPoses: 1, minPoseDetectionConfidence: 0.5, minPosePresenceConfidence: 0.5, minTrackingConfidence: 0.5,
  })
  const tracker = new core.RoiTracker(initial, core.DEFAULT_ROI_PARAMS, { width: vw, height: vh, fps })
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d', { willReadFrequently: true })
  const out = []
  const ms = []
  let seq = 0
  for (const f of frames) {
    const img = await new Promise((ok, no) => { const im = new Image(); im.onload = () => ok(im); im.onerror = no; im.src = `http://127.0.0.1:${port}/frames/${f.src}.jpg` })
    const roi = tracker.roi
    const { width, height } = core.cropSizePx(roi, vw, vh, 512)
    canvas.width = width; canvas.height = height
    ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(img, roi.x * vw, roi.y * vh, roi.w * vw, roi.h * vh, 0, 0, width, height)
    const t0 = performance.now()
    const res = lm.detectForVideo(canvas, Math.round((seq++ * 1000) / fps))
    ms.push(performance.now() - t0)
    const persons = res.landmarks.map((p) => core.mapPoseFromRoi(p.map((l) => [l.x, l.y, l.z, l.visibility ?? 0]), roi))
    tracker.update(persons[0] ?? null)
    out.push({ index: f.index, timeSec: f.timeSec, persons: persons.map((p) => p.map((l) => [l[0], l[1], 0, l[3]])) })
  }
  lm.close()
  ms.sort((a, b) => a - b)
  return { frames: out, msPerFrame: ms.reduce((a, b) => a + b, 0) / ms.length, msMedian: ms[ms.length >> 1], msP90: ms[Math.floor(ms.length * 0.9)] }
}

mkdirSync(OUT, { recursive: true })
const tmp = process.env.LIVE_FRAMES_DIR ?? mkdtempSync(join(tmpdir(), 'live-signal-'))
mkdirSync(tmp, { recursive: true })
const srv = await serve(tmp)
const port = srv.address().port
const browser = await chromium.launch()
const page = await browser.newPage()
page.setDefaultTimeout(0)
await page.goto(`http://127.0.0.1:${port}/`)
try {
  for (const c of DRIFT_CLIPS.filter((x) => CLIPS.includes(x.id))) {
    const doc = load(c.exp)
    const m = manifest.find((x) => x.id === c.manifestId)
    const videoPath = resolve(ROOT, '..', 'testdata', m.file)
    const W = doc.video.width, H = doc.video.height
    const all = doc.frames
    const dir = join(tmp, c.id); mkdirSync(dir, { recursive: true })
    const idxFile = join(dir, 'idx.json')
    const idx = existsSync(idxFile) ? JSON.parse(readFileSync(idxFile, 'utf8')) : (() => { const x = extractJpegs(videoPath, all.map((f) => f.timeSec), dir); writeFileSync(idxFile, JSON.stringify(x)); return x })()
    const frames30 = all.slice(0, LIMIT || undefined).map((f, k) => ({ index: f.index, timeSec: f.timeSec, src: `${c.id}/${idx[k]}` }))
    const initial = doc.analysis.rois[0].initial
    console.log(`${c.id}: ${frames30.length} beelden`)
    for (const model of MODELS.filter((m) => m !== 'none')) for (const fps of FPSES) {
      const step = Math.round(30 / fps)
      const frames = frames30.filter((_, k) => k % step === 0)
      const t0 = Date.now()
      const r = await page.evaluate(PAGE_RUN, { port, model, frames, vw: W, vh: H, fps, initial })
      const dd = join(OUT, `${model}-${fps}`); mkdirSync(dd, { recursive: true })
      writeFileSync(join(dd, `${c.id}.json`), JSON.stringify({ clip: c.id, model, fps, msPerFrame: r.msPerFrame, msMedian: r.msMedian, msP90: r.msP90, video: doc.video, frames: r.frames }))
      console.log(`  ${model}-${fps}: ${r.msPerFrame.toFixed(1)} ms/beeld (mediaan ${r.msMedian.toFixed(1)}), ${r.frames.filter((f) => f.persons.length).length}/${r.frames.length} met persoon, ${((Date.now() - t0) / 1000).toFixed(0)} s`)
    }
  }
} finally {
  await browser.close()
  srv.close()
  if (!process.env.LIVE_FRAMES_DIR) rmSync(tmp, { recursive: true, force: true })
}
