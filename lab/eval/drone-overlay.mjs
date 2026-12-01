// Tekent boot-as, riemlijnen en hoeklabels op frames. Gebruik: node eval/drone-overlay.mjs <id> t1,t2,... [zoom]
// of: node eval/drone-overlay.mjs <id> auto N  (N frames gelijkmatig verdeeld, contactvel). Leest SCRATCH/json/<id>.json.
import { spawnSync } from 'node:child_process'
import { readFileSync, mkdirSync } from 'node:fs'
import { join } from 'node:path'
import { manifest, ROOT, SCRATCH } from './drone-lib.mjs'
const [id, timesArg, zoomArg] = process.argv.slice(2)
const clip = manifest().find((c) => c.id === id)
const d = JSON.parse(readFileSync(`${SCRATCH}/json/${id}.json`, 'utf8'))
const W = clip.width, H = clip.height
const DEG = Math.PI / 180
const times = timesArg === 'auto' ? Array.from({ length: Number(zoomArg ?? 12) }, (_, i) => d.start + 1 + (i * (d.dur - 2)) / Number(zoomArg ?? 12)) : timesArg.split(',').map(Number)
const outDir = `${SCRATCH}/overlay/${id}`
mkdirSync(outDir, { recursive: true })
const COL = [[255, 60, 60], [60, 160, 255], [60, 220, 90], [255, 200, 0], [220, 80, 255], [0, 220, 220], [255, 140, 0], [200, 200, 200]]

function line(rgb, x0, y0, x1, y1, c) {
  const n = Math.ceil(Math.hypot(x1 - x0, y1 - y0))
  for (let i = 0; i <= n; i++) {
    const x = Math.round(x0 + ((x1 - x0) * i) / n), y = Math.round(y0 + ((y1 - y0) * i) / n)
    if (x < 0 || y < 0 || x >= W || y >= H) continue
    const j = 3 * (y * W + x); rgb[j] = c[0]; rgb[j + 1] = c[1]; rgb[j + 2] = c[2]
  }
}
export function frameAt(t) {
  const r = spawnSync('ffmpeg', ['-v', 'error', '-ss', String(t), '-i', join(ROOT, 'testdata', clip.file), '-frames:v', '1', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], { maxBuffer: 1e8 })
  return new Uint8Array(r.stdout)
}
const files = []
for (const t of times) {
  const i = Math.min(d.poses.length - 1, Math.max(0, Math.round((t - d.start) * d.fps)))
  const [cx, cy, ax] = d.poses[i]
  const rgb = frameAt(t)
  if (rgb.length !== W * H * 3) { console.log('geen frame bij', t); continue }
  const c = Math.cos(ax), s = Math.sin(ax)
  const L = d.poses[i][3]
  const sc = Math.max(0.3, Math.min(3, L / d.refLengthPx)), sigma = d.rig.sigma * sc
  if (!d.valid[i]) line(rgb, 5, 5, 60, 5, [255, 0, 0])
  line(rgb, cx - c * L * 0.7, cy - s * L * 0.7, cx + c * L * 0.7, cy + s * L * 0.7, [255, 255, 0])
  const labels = []
  d.oars.forEach((o, k) => {
    const a = o.angleDeg[i]
    const pu = o.pivotU * sc, pv = o.pivotV * sc
    const px = cx - s * pu + c * pv, py = cy + c * pu + s * pv
    if (a === null) { line(rgb, px - 2, py, px + 2, py, [255, 0, 255]); return }
    const du = o.side * Math.cos(a * DEG), dv = -Math.sin(a * DEG)
    const dx = -s * du + c * dv, dy = c * du + s * dv
    const col = COL[k % COL.length]
    line(rgb, px, py, px + dx * 2.05 * sigma, py + dy * 2.05 * sigma, col)
    labels.push({ x: px + dx * 2.1 * sigma, y: py + dy * 2.1 * sigma, a })
  })
  const zoom = Number(timesArg === 'auto' ? 3 : zoomArg ?? 3)
  // uitsnede rond de boot
  const R = Math.round(Math.max(2.6 * sigma, 90))
  const x0 = Math.max(0, Math.min(W - 2 * R, Math.round(cx - R))), y0 = Math.max(0, Math.min(H - 2 * R, Math.round(cy - R)))
  const dt = labels.map((l) => `drawtext=text='${l.a.toFixed(0)}':x=${((l.x - x0) * zoom - 12).toFixed(0)}:y=${((l.y - y0) * zoom - 8).toFixed(0)}:fontsize=16:fontcolor=white:box=1:boxcolor=black@0.6`)
  dt.push(`drawtext=text='${clip.id} t=${t.toFixed(1)}s':x=4:y=4:fontsize=16:fontcolor=yellow:box=1:boxcolor=black@0.6`)
  const out = `${outDir}/t${t.toFixed(1)}.png`
  const vf = [`crop=${2 * R}:${2 * R}:${x0}:${y0}`, `scale=iw*${zoom}:ih*${zoom}:flags=bicubic`, ...dt].join(',')
  const r = spawnSync('ffmpeg', ['-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', `${W}x${H}`, '-i', '-', '-vf', vf, out], { input: Buffer.from(rgb) })
  if (r.status !== 0) console.log(String(r.stderr).slice(0, 300)); else files.push(out)
}
if (timesArg === 'auto') {
  const cols = 4
  const r = spawnSync('ffmpeg', ['-v', 'error', '-y', '-framerate', '1', '-pattern_type', 'glob', '-i', `${outDir}/t*.png`, '-vf', `scale=480:-1,tile=${cols}x${Math.ceil(files.length / cols)}`, '-frames:v', '1', `${SCRATCH}/overlay/${id}-sheet.png`])
  if (r.status !== 0) console.log(String(r.stderr))
}
console.log(files.length, 'overlays in', outDir)
