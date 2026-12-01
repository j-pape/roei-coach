// Tekent de riemhoekreeksen (en optioneel slagmarkeringen) als PNG. Gebruik: node eval/drone-chart.mjs <id> [t0 t1]
import { spawnSync } from 'node:child_process'
import { readFileSync, mkdirSync } from 'node:fs'
import { SCRATCH } from './drone-lib.mjs'
import * as D from './.build-drone/drone.mjs'
const [id, a0, a1] = process.argv.slice(2)
const d = JSON.parse(readFileSync(`${SCRATCH}/json/${id}.json`, 'utf8'))
const n = d.oars[0].angleDeg.length
const times = Array.from({ length: n }, (_, i) => i / d.fps)
const t0 = Number(a0 ?? 0), t1 = Number(a1 ?? times[n - 1])
const W = 1600, H = 420, M = 40
const rgb = new Uint8Array(W * H * 3).fill(255)
const px = (x, y, c) => { x = Math.round(x); y = Math.round(y); if (x < 0 || y < 0 || x >= W || y >= H) return; const j = 3 * (y * W + x); rgb[j] = c[0]; rgb[j + 1] = c[1]; rgb[j + 2] = c[2] }
const X = (t) => M + ((t - t0) / (t1 - t0)) * (W - 2 * M), Y = (a) => H - M - ((a + 90) / 180) * (H - 2 * M)
for (const a of [-60, -30, 0, 30, 60]) for (let x = M; x < W - M; x++) px(x, Y(a), a === 0 ? [150, 150, 150] : [225, 225, 225])
const COL = [[220, 40, 40], [40, 120, 230], [40, 180, 70], [230, 170, 0], [180, 60, 220], [0, 190, 190], [240, 120, 0], [90, 90, 90]]
const strokesAll = []
d.oars.forEach((o, k) => {
  const c = COL[k % COL.length]
  let prev = null
  o.angleDeg.forEach((a, i) => {
    if (a === null || times[i] < t0 || times[i] > t1) { prev = null; return }
    const x = X(times[i]), y = Y(a)
    if (prev) for (let s = 0; s <= 1; s += 0.25) { px(prev.x + (x - prev.x) * s, prev.y + (y - prev.y) * s, c); px(prev.x + (x - prev.x) * s, prev.y + (y - prev.y) * s + 1, c) }
    prev = { x, y }
  })
  for (const s of o.strokes) { for (const [t, v] of [[s.tCatch, s.catchDeg], [s.tFinish, s.finishDeg]]) if (t >= t0 && t <= t1) for (let dx = -3; dx <= 3; dx++) for (let dy = -3; dy <= 3; dy++) px(X(t) + dx, Y(v) + dy, [0, 0, 0]) }
})
const vf = [60, 0, -60].map((a) => `drawtext=text='${a}':x=4:y=${Math.round(Y(a)) - 8}:fontsize=14:fontcolor=gray`)
for (let t = Math.ceil(t0 / 5) * 5; t <= t1; t += 5) vf.push(`drawtext=text='${t}s':x=${Math.round(X(t)) - 10}:y=${H - 25}:fontsize=14:fontcolor=gray`)
vf.push(`drawtext=text='clip ${id}  SPM ${d.spm?.toFixed(1)}  rood=bakboord blauw=stuurboord  catch=min finish=max (zwarte punten)':x=50:y=8:fontsize=16:fontcolor=black`)
mkdirSync(`${SCRATCH}/chart`, { recursive: true })
const out = `${SCRATCH}/chart/${id}.png`
const r = spawnSync('ffmpeg', ['-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', `${W}x${H}`, '-i', '-', '-vf', vf.join(','), out], { input: Buffer.from(rgb) })
console.log(r.status === 0 ? out : String(r.stderr))
