// Draait de drone-analyse op één clip. Gebruik: node eval/drone-run.mjs <id> [start] [dur]
// Bouw eerst: npx vite build -c eval/drone-vite.config.mjs
import { streamGray, manifest, ROOT, SCRATCH } from './drone-lib.mjs'
import * as D from './.build-drone/drone.mjs'
import { join } from 'node:path'
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
const [id, startS = '0', durS = '40'] = process.argv.slice(2)
const clip = manifest().find((c) => c.id === id)
const cc = JSON.parse(readFileSync(join(ROOT, 'lab/eval/drone-clips.json'), 'utf8'))[id]
const file = join(ROOT, 'testdata', clip.file)
const fps = Math.round(clip.avgFps)
const start = Number(startS), dur = Math.min(Number(durS), clip.durationSec - start)
const cfg = D.BOAT_PRESETS[cc.boat]
const t0 = Date.now()
const res = await D.analyzeDrone({
  width: clip.width, height: clip.height, fps, config: cfg,
  hint: cc.hint ? { cx: cc.hint[0], cy: cc.hint[1] } : undefined,
  frames: () => streamGray(file, { w: clip.width, h: clip.height, fps, start, dur }),
  onProgress: (m) => console.log(' ', m),
})
mkdirSync(SCRATCH + '/json', { recursive: true })
const slim = { id, start, dur, fps, boat: cc.boat, rig: res.rig, refLengthPx: res.refLengthPx, valid: res.valid.map((v) => (v ? 1 : 0)), spm: res.spm, spmAuto: res.spmAuto, precheck: res.precheck, pxPerM: res.pxPerM, seats: res.seats, heading: res.heading, symmetry: res.symmetry, warnings: res.warnings,
  oars: res.oars.map((o) => ({ ...o, angleDeg: o.angleDeg.map((a) => (a === null ? null : +a.toFixed(1))), score: o.score.map((s) => +s.toFixed(1)), blade: o.blade.map((s) => +s.toFixed(1)) })),
  poses: res.poses.map((p) => [+p.cx.toFixed(1), +p.cy.toFixed(1), +p.axisRad.toFixed(4), +p.lengthPx.toFixed(1)]), headingDeg: res.headingDeg.map((h) => (h === null ? null : +h.toFixed(2))) }
writeFileSync(`${SCRATCH}/json/${id}.json`, JSON.stringify(slim))
const f1 = (x) => (x == null ? '-' : x.toFixed(1))
console.log(`clip ${id} precheck ${res.precheck.level}${res.precheck.reasons.length ? ' [' + res.precheck.reasons.join('; ') + ']' : ''} pxPerM ${res.pxPerM.toFixed(1)} spmAuto ${res.spmAuto?.toFixed(1)}`)
console.log(`clip ${id} ${cc.boat} ${((Date.now() - t0) / 1000).toFixed(1)}s  SPM ${f1(res.spm)}  heading sd ${f1(res.heading?.sdDeg)} p2p ${f1(res.heading?.p2pDeg)}`)
for (const s of res.seats) console.log(`  seat ${s.seat}: n=${s.strokes} catch ${f1(s.catchDeg?.mean)}±${f1(s.catchDeg?.sd)} finish ${f1(s.finishDeg?.mean)}±${f1(s.finishDeg?.sd)} arc ${f1(s.arcDeg?.mean)}±${f1(s.arcDeg?.sd)}  lag c ${f1(s.catchLagMs?.mean)}±${f1(s.catchLagMs?.sd)}ms f ${f1(s.finishLagMs?.mean)}ms`)
for (const o of res.oars) console.log(`  oar seat ${o.seat} side ${o.side} coverage ${(o.coverage * 100).toFixed(0)}% strokes ${o.strokes.length}`)
console.log('  symmetry', JSON.stringify(res.symmetry))
