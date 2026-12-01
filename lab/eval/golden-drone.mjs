// Golden data voor de drone-kern (Kotlin-pariteit): lab -> android/core/src/test/resources/golden/drone-*.json (+ drone-frames/*.gray.gz).
// Gebruik: (cd lab && npx vite build -c eval/drone-vite.config.mjs) && node eval/golden-drone.mjs   (vereist eerst `node eval/drone-run.mjs <id>` voor de 5 clips)
// Waarom meetreeksen en geen frames voor de clips: 30 s 60 fps grijs 848x478 = ca. 700 MB per clip. De per-frame metingen (hoek per riem, koers) zijn
// ca. 30 kB per clip; de pixelstappen (romp, lijnscore) worden apart op 4 vaste frames getoetst (gzip, ca. 100 kB per frame).
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { gzipSync } from 'node:zlib'
import { join, resolve } from 'node:path'
import { streamGray, manifest, ROOT, SCRATCH } from './drone-lib.mjs'
import * as D from './.build-drone/drone.mjs'
const GOLD = resolve(import.meta.dirname, '../../android/core/src/test/resources/golden')
mkdirSync(join(GOLD, 'drone-frames'), { recursive: true })
const num = (x) => (x === null || x === undefined || !Number.isFinite(x) ? null : x)
const R = (a, d) => a.map((x) => (x === null ? null : +x.toFixed(d)))
const DEG = Math.PI / 180

// ---- 1. geometrie
const geo = { toBoat: [], oar: [], orient: [], heading: [] }
for (const axisDeg of [-90, -75.5, -20, 0, 33.3, 120, 200]) for (const [px, py] of [[10, -50], [-30, 12.5], [0, 0], [77.7, 140.1]]) {
  const pose = { cx: 100, cy: 200, axisRad: axisDeg * DEG }
  const q = D.toBoat({ x: px, y: py }, pose), p = D.fromBoat(q, pose)
  geo.toBoat.push({ axisRad: pose.axisRad, p: [px, py], q: [q.x, q.y], back: [p.x, p.y] })
}
for (const axisDeg of [-90, -61, 0, 45, 170]) for (const side of [1, -1]) for (const a of [-80, -33.3, 0, 12, 60, 75]) {
  const dir = D.oarDirectionImage(a, side, axisDeg * DEG)
  geo.oar.push({ axisRad: axisDeg * DEG, side, deg: a, dir: [dir.x, dir.y], angle: D.oarAngleDeg(dir, side, axisDeg * DEG) })
}
for (const m of [-3, -1.7, 0, 0.4, 1.57, 3, 3.5]) for (const hint of [-Math.PI / 2, 0, Math.PI]) geo.orient.push({ axis: m, hint, out: D.orientAxis(m, hint) })
for (const a of [-3, -1.5, 0, 1, 2.5, 4, 7]) geo.heading.push({ axisRad: a, deg: D.headingDeg(a), wrap: D.wrap180(a * 200) })
writeFileSync(join(GOLD, 'drone-geometry.json'), JSON.stringify(geo))

// ---- 2. cycli: synthetisch + 5 echte clips (meetreeksen)
function series(spm, fps, secs, shiftSec = 0, noise = 0, seed0 = 1) {
  const T = 60 / spm, times = [], ang = []
  let seed = seed0
  const rnd = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647 - 0.5 }
  for (let i = 0; i < secs * fps; i++) {
    const t = i / fps, ph = (((t - shiftSec) % T) + T) % T / T
    times.push(t); ang.push(-60 + 95 * (0.5 - 0.5 * Math.cos(Math.PI * 2 * ph)) + noise * rnd())
  }
  return { times, ang }
}
const strokesOut = (st) => st.map((s) => ({ tCatch: s.tCatch, tFinish: s.tFinish, catchDeg: s.catchDeg, finishDeg: s.finishDeg, arcDeg: s.arcDeg, periodSec: s.periodSec }))
const synth = []
for (const [spm, fps, secs, shift, noise, gap] of [[24, 60, 30, 0, 0, 0], [30, 30, 40, 0, 8, 1], [20, 60, 30, 0.08, 3, 0], [16, 60, 40, -0.05, 5, 1], [36, 30, 30, 0, 2, 0]]) {
  const { times, ang } = series(spm, fps, secs, shift, noise, 3 + spm)
  const a = R(ang.map((x, i) => (gap && i % 97 < 6 ? null : x)), 6) // zoals opgeslagen: de verwachte uitvoer komt uit dezelfde afgeronde reeks
  const ref = D.detectStrokes(times, series(24, fps, secs, 0, 0).ang)
  const st = D.detectStrokes(times, a)
  synth.push({ fps, angle: a, strokes: strokesOut(st), spm: num(D.spmFromStrokes(st)), spmAuto: num(D.spmAutocorr(times, a, fps)), refStrokes: strokesOut(ref), timing: D.timingVsStroke(ref, st) })
}
const clips = []
for (const id of ['06', '02', '03', '11', '09']) {
  const d = JSON.parse(readFileSync(`${SCRATCH}/json/${id}.json`, 'utf8'))
  const fps = d.fps, n = d.oars[0].angleDeg.length, times = Array.from({ length: n }, (_, i) => i / fps)
  const oars = d.oars.map((o) => ({ side: o.side, angle: o.angleDeg }))
  const [a, b] = [oars.find((o) => o.side === -1).angle, oars.find((o) => o.side === 1).angle]
  const comb = a.map((v, i) => (v !== null && b[i] !== null ? (v + b[i]) / 2 : v ?? b[i] ?? null))
  const hd = d.headingDeg
  const st = D.detectStrokes(times, comb)
  const sym = D.symmetryRmsDeg(a, b)
  const spm = D.spmFromStrokes(st), spmAuto = D.spmAutocorr(times, comb, fps)
  const coverage = d.oars.reduce((s, o) => s + o.angleDeg.filter((x) => x !== null).length / n, 0) / d.oars.length
  const validShare = d.valid.reduce((s, x) => s + x, 0) / n
  const pre = D.assessDrone({ pxPerM: d.pxPerM, validShare, coverage, seats: 1, symmetry: sym, spm, spmAuto, strokes: st.length })
  clips.push({ id, fps, oars, headingDeg: R(hd, 2), pxPerM: d.pxPerM, validShare, expected: {
    strokes: strokesOut(st), spm: num(spm), spmAuto: num(spmAuto), symmetry: sym, coverage, heading: D.headingStats(times, hd),
    portStrokes: strokesOut(D.detectStrokes(times, a)), precheck: pre,
  } })
}
const pcCases = [
  { pxPerM: 25, validShare: 1, coverage: 0.97, seats: 1, symmetry: { rms: 8, meanDiff: -3, n: 900 }, spm: 18, spmAuto: 18.2, strokes: 12 },
  { pxPerM: 12, validShare: 0.95, coverage: 0.9, seats: 1, symmetry: { rms: 8, meanDiff: -3, n: 900 }, spm: 18, spmAuto: 18.2, strokes: 12 },
  { pxPerM: 25, validShare: 0.7, coverage: 0.6, seats: 1, symmetry: { rms: 30, meanDiff: -14, n: 900 }, spm: 18, spmAuto: 41, strokes: 3 },
  { pxPerM: 25, validShare: 1, coverage: 1, seats: 4, symmetry: null, spm: null, spmAuto: null, strokes: 0 },
  { pxPerM: 30, validShare: 1, coverage: 1, seats: 1, symmetry: null, spm: null, spmAuto: null, strokes: 9 },
].map((i) => ({ input: i, expected: D.assessDrone(i) }))
writeFileSync(join(GOLD, 'drone-cycles.json'), JSON.stringify({ synth, clips, precheck: pcCases }))

// ---- 3. romp en lijnscore op vaste frames (gzip), Viterbi en z-score
const frames = [['06', 12.0], ['03', 13.0], ['11', 14.0], ['02', 15.0]]
const cases = []
for (const [id, t] of frames) {
  const c = manifest().find((x) => x.id === id), d = JSON.parse(readFileSync(`${SCRATCH}/json/${id}.json`, 'utf8'))
  let f = null
  for await (const g of streamGray(join(ROOT, 'testdata', c.file), { w: c.width, h: c.height, fps: 1, start: t, dur: 1.5 })) { f = g; break }
  writeFileSync(join(GOLD, 'drone-frames', `${id}.gray.gz`), gzipSync(Buffer.from(f.data), { level: 9 }))
  const fresh = D.detectHull(f, null)
  const hinted = D.detectHull(f, fresh ? { cx: fresh.cx, cy: fresh.cy } : null)
  const pose = hinted ?? fresh
  const sigma = d.rig.sigma
  const oars = [-1, 1].map((side) => {
    const o = d.oars.find((x) => x.side === side)
    const spec = { seat: 0, side, pivot: { x: o.pivotU, y: o.pivotV } }
    const b0 = new Float32Array(D.N_BINS), b1 = new Float32Array(D.N_BINS), bl = new Float32Array(D.N_BINS)
    D.scoreOarFrame(f, pose, spec, sigma, b0)
    D.scoreOarFrame(f, pose, spec, sigma, b1, bl, D.TRACK_OFFSETS)
    const z = D.zscore(b1)
    const arg = (b) => { let k = 0; for (let i = 1; i < b.length; i++) if (b[i] > b[k]) k = i; return D.ANGLE_MIN + k }
    return { side, pivot: [o.pivotU, o.pivotV], bins: Array.from(b0), binsTrack: Array.from(b1), blade: Array.from(bl), z: Array.from(z), argBins: arg(b0), argTrack: arg(b1) }
  })
  cases.push({ id, file: `drone-frames/${id}.gray.gz`, w: f.w, h: f.h, fresh, hinted, sigma, pose, oars })
}
let seed = 12345
const rnd = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647 }
const T = 60, un = Array.from({ length: T }, (_, t) => { const u = new Float32Array(D.N_BINS); const peak = Math.round(40 + 30 * Math.sin(t / 6)); for (let i = 0; i < D.N_BINS; i++) u[i] = rnd() * 2 - 1 + 6 * Math.exp(-((i - peak) ** 2) / 8); return u })
const vit = D.viterbi(un, un.map((_, t) => (t % 7 === 0 ? 3 : 4.67)), 2.0)
const zin = new Float32Array(D.N_BINS).map(() => rnd() * 50)
const med = D.medianPerBin(un)
writeFileSync(join(GOLD, 'drone-oars.json'), JSON.stringify({ cases, viterbi: { unary: un.map((u) => Array.from(u)), maxStep: un.map((_, t) => (t % 7 === 0 ? 3 : 4.67)), lambda: 2.0, path: vit.path, z: vit.z }, zscore: { input: Array.from(zin), out: Array.from(D.zscore(zin)) }, medianPerBin: Array.from(med) }))
console.log('golden geschreven in', GOLD)
