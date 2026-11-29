// Romp- en bootpunt-volgen in Node op de ruwe luma (Y-plane) van de video, met de hints uit de pose van een bestaande export.
// Zelfde pixelstap als de browser (src/analysis/hull.ts) en de Android-app (core/Hull.kt), maar zonder Chrome: ffmpeg levert het Y-vlak.
// Gebruik: node eval/pixel-track.mjs --clip J06 [--export out/hull1e4c/json/J06-roi.roei.json] [--tap x,y (genormaliseerd)] [--out out/tap/J06-pixels.json]
// Vereist `npm run build:analysis`. Uitvoer: { boat: [[tx,ty,ok,inliers]|null], tap: [...]|null, ms: {hull, tap} }.
import { spawn, execFileSync } from 'node:child_process'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const args = process.argv.slice(2)
const arg = (k, d) => (args.includes(k) ? args[args.indexOf(k) + 1] : d)
const clipId = arg('--clip')
const manifest = JSON.parse(readFileSync(join(import.meta.dirname, 'manifest.json'), 'utf8')).clips
const clip = manifest.find((c) => c.id === clipId)
if (!clip) throw new Error(`onbekende clip ${clipId}`)
const exportPath = resolve(import.meta.dirname, arg('--export', clipId.startsWith('J') ? `out/hull1e4c/json/${clipId}-roi.roei.json` : `out/json/${clipId}-roi.roei.json`))
const outPath = resolve(import.meta.dirname, arg('--out', `out/tap/${clipId}-pixels.json`))
const tapNorm = arg('--tap') ? arg('--tap').split(',').map(Number) : clip.footTap ? [clip.footTap.x, clip.footTap.y] : null
const doc = JSON.parse(readFileSync(exportPath, 'utf8'))
const W = doc.video.width, H = doc.video.height
const videoPath = resolve(import.meta.dirname, '../../testdata', clip.file)

// pts per bronframe (decodeervolgorde = presentatievolgorde na sortering)
const pts = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', videoPath], { maxBuffer: 1 << 28 })
  .toString().trim().split('\n').map(Number).filter((x) => Number.isFinite(x)).sort((a, b) => a - b)
// bronframe per exportframe: het dichtst bij de mediatijd
const want = doc.frames.map((f) => {
  let lo = 0, hi = pts.length - 1
  while (lo < hi) { const m = (lo + hi) >> 1; if (pts[m] < f.timeSec) lo = m + 1; else hi = m }
  return lo > 0 && Math.abs(pts[lo - 1] - f.timeSec) < Math.abs(pts[lo] - f.timeSec) ? lo - 1 : lo
})
const wantByFrame = new Map()
want.forEach((src, k) => { if (!wantByFrame.has(src)) wantByFrame.set(src, []); wantByFrame.get(src).push(k) })

const hullParams = { ...core.DEFAULT_HULL, ...(arg('--hullparams') ? JSON.parse(arg('--hullparams')) : {}) }
if (arg('--lk')) hullParams.lk = { ...core.DEFAULT_LK, ...JSON.parse(arg('--lk')) }
const hull = new core.HullTracker(hullParams)
const tapPx = tapNorm ? { x: tapNorm[0] * W, y: tapNorm[1] * H } : null
const tapParams = { ...core.DEFAULT_TAP_TRACK, ...(arg('--tapparams') ? JSON.parse(arg('--tapparams')) : {}) }
const noTap = args.includes('--no-tap')
const tap = tapPx && !noTap ? new core.HullTracker(tapParams, tapPx) : null
const skipHull = args.includes('--no-hull')
const boatOut = new Array(doc.frames.length).fill(null)
const tapOut = tap ? new Array(doc.frames.length).fill(null) : null
let msHull = 0, msTap = 0, nHull = 0, nTap = 0

function crop(frame, r) {
  const cw = r.x1 - r.x0, ch = r.y1 - r.y0
  const d = new Uint8Array(cw * ch)
  for (let y = 0; y < ch; y++) d.set(frame.subarray((r.y0 + y) * W + r.x0, (r.y0 + y) * W + r.x1), y * cw)
  return { data: d, width: cw, height: ch, ox: r.x0, oy: r.y0 }
}
function step(tracker, frame, k, which) {
  const f = doc.frames[k]
  const hint = core.hintFromPose(f.persons[0]?.raw, W, H, f.timeSec)
  const r = tracker.cropRegion(hint, W, H)
  if (!r || r.x1 - r.x0 < 16 || r.y1 - r.y0 < 16) return null
  const t0 = performance.now()
  const s = tracker.update(crop(frame, r), hint)
  const dt = performance.now() - t0
  if (which === 'hull') { msHull += dt; nHull++ } else { msTap += dt; nTap++ }
  return [s.tx, s.ty, s.ok ? 1 : 0, s.inliers]
}

const ff = spawn('ffmpeg', ['-v', 'error', '-i', videoPath, '-vf', 'extractplanes=y', '-f', 'rawvideo', '-pix_fmt', 'gray', '-'], { stdio: ['ignore', 'pipe', 'inherit'] })
let buf = Buffer.alloc(0), src = 0
const size = W * H
await new Promise((res, rej) => {
  ff.stdout.on('data', (chunk) => {
    buf = Buffer.concat([buf, chunk])
    while (buf.length >= size) {
      const frame = new Uint8Array(buf.buffer, buf.byteOffset, size)
      const ks = wantByFrame.get(src)
      if (ks) for (const k of ks) {
        if (!skipHull) boatOut[k] = step(hull, frame, k, 'hull')
        if (tap) tapOut[k] = step(tap, frame, k, 'tap')
      }
      buf = buf.subarray(size)
      src++
    }
  })
  ff.on('close', res)
  ff.on('error', rej)
})
mkdirSync(dirname(outPath), { recursive: true })
const res = { clip: clipId, tap: tapNorm, boat: boatOut, tapSamples: tapOut, msPerFrame: { hull: msHull / Math.max(1, nHull), tap: msPerTap(), frames: nHull } }
function msPerTap() { return msTap / Math.max(1, nTap) }
writeFileSync(outPath, JSON.stringify(res))
console.log(`${clipId}: ${nHull} frames, hull ${res.msPerFrame.hull.toFixed(1)} ms/frame${tap ? `, tap ${res.msPerFrame.tap.toFixed(1)} ms/frame` : ''} -> ${outPath}`)
