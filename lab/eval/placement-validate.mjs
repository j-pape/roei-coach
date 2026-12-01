// Validatie van de definitie van plaatsingstijd (catch) en uitdraaitijd (finish): handvat-keerpunt (turningCycle) tot "de hand beweegt echt terug/vooruit".
// Kandidaten per gebeurtenis: (a) handsnelheid >= 10 of 15% van de piek, (b) 0,05 of 0,10 T verplaatst, (c) benen (catch) of armen+romp (finish) beginnen te bewegen (>= 10% van hun piek).
// Referentie: coach-blad-in (catch) minus keerpunt; keerpunt minus coach-blad-uit (finish). Gebruik: node eval/placement-validate.mjs
import { readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { loadSeatGroundtruth } from './seatGroundtruth.mjs'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const GOLD = resolve(import.meta.dirname, '../../android/core/src/test/resources/golden')
const GT = join(import.meta.dirname, 'groundtruth')
const W = 1920, H = 1080
const clips = []
function load(id) {
  const g = JSON.parse(readFileSync(join(GOLD, `${id}.json`), 'utf8'))
  const base = core.withDefaults(g.params.base)
  const raw = g.input.frames.map((f) => ({ index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }), ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}) }))
  return { g, base, raw }
}
const ev = (gt, t) => gt.events.filter((e) => e.type === t).map((e) => e.timeSec).sort((a, b) => a - b)
function addClip(name, frames, base, gt, w, h) {
  const d = core.derive(frames, { width: w, height: h }, base); const tr = d.tracks[0]
  const cys = core.cyclesFromEvents(ev(gt, 'catch'), ev(gt, 'finish'))
  const a = core.assessedProfiles(frames, 0, tr.side, tr.direction, w, h, 0.5, cys, base.boat)
  clips.push({ name, cys, a })
}
for (const id of ['J06', 'J07', 'J03']) {
  const { g, base, raw } = load(id)
  const fr = core.smoothFrames(raw, base.smoothing)
  addClip(id + ' (slag)', fr, base, loadSeatGroundtruth(GT, id, 'slag'), g.video.width, g.video.height)
  if (id === 'J06') {
    const b = JSON.parse(readFileSync(join(import.meta.dirname, 'out/boeg/J06-roi.roei.json'), 'utf8'))
    const rawB = b.frames.map((f, i) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons.map((p) => p.raw), ...(raw[i].boat ? { boat: raw[i].boat } : {}) }))
    addClip('J06 (boeg)', core.smoothFrames(rawB, base.smoothing), base, loadSeatGroundtruth(GT, 'J06', 'boeg'), W, H)
  }
}
const cross = (t, v, i0, test) => { // eerste index >= i0 waar test(v) waar wordt; lineair geïnterpoleerd tussen het vorige en dit beeld
  for (let i = i0 + 1; i < t.length; i++) if (v[i] !== null && v[i - 1] !== null && test(v[i]) && !test(v[i - 1])) return { i, f: 0 }
  return null
}
function firstCrossing(t, sig, i0, thr, sign) { // sig*sign >= thr, sub-frame
  for (let i = i0 + 1; i < t.length; i++) {
    const a = sig[i - 1], b = sig[i]
    if (a === null || b === null) continue
    if (a * sign < thr && b * sign >= thr) return t[i - 1] + ((thr - a * sign) / (b * sign - a * sign)) * (t[i] - t[i - 1])
  }
  return null
}
const idxAt = (t, x) => { let b = 0; for (let i = 0; i < t.length; i++) if (Math.abs(t[i] - x) < Math.abs(t[b] - x)) b = i; return b }
const defs = ['a10', 'a15', 'b05', 'b10', 'c10']
const out = { catch: {}, finish: {}, refC: [], refF: [] }
for (const d of defs) { out.catch[d] = []; out.finish[d] = [] }
for (const c of clips) {
  const res = { catch: Object.fromEntries(defs.map((d) => [d, []])), finish: Object.fromEntries(defs.map((d) => [d, []])), refC: [], refF: [], tc: 0 }
  c.cys.forEach((cy, k) => {
    const s = c.a.series[k]; if (!s) return
    const od = core.strokeOdiagram(s, cy); const tn = od.turn
    if (!tn) return
    const t = s.times
    // positie p(t) = integraal van de handvatsnelheid (T), trapezium
    const p = new Array(t.length).fill(null); let acc = 0
    for (let i = 1; i < t.length; i++) { if (s.handle[i] !== null && s.handle[i - 1] !== null) acc += 0.5 * (s.handle[i] + s.handle[i - 1]) * (t[i] - t[i - 1]); p[i] = acc }
    // catch: keerpunt tn.catchSec; piek handvatsnelheid in de drive
    const ic = idxAt(t, tn.catchSec), iF = idxAt(t, tn.finishSec), iN = idxAt(t, tn.nextCatchSec)
    const driveV = s.handle.slice(ic, iF + 1).filter((x) => x !== null), peakD = Math.max(...driveV)
    const recV = s.handle.slice(iF, iN + 1).filter((x) => x !== null), peakR = Math.max(...recV.map((x) => -x))
    const legsPk = Math.max(...s.legs.slice(ic, iF + 1).filter((x) => x !== null))
    const armTr = s.arms.map((x, i) => (x !== null && s.trunk[i] !== null ? x + s.trunk[i] : null))
    const armPk = Math.max(...armTr.slice(iF, iN + 1).filter((x) => x !== null).map((x) => -x))
    const dur = (t0, t1) => (t1 === null ? null : (t1 - t0) * 1000)
    const pc = p[ic] ?? 0, pf = p[iF] ?? 0
    const crossP = (i0, ref, dist, sign) => { for (let i = i0 + 1; i < t.length; i++) { const a = p[i - 1], b = p[i]; if (a === null || b === null) continue; if ((a - ref) * sign < dist && (b - ref) * sign >= dist) return t[i - 1] + ((dist - (a - ref) * sign) / ((b - ref) * sign - (a - ref) * sign)) * (t[i] - t[i - 1]) } return null }
    res.catch.a10.push(dur(tn.catchSec, firstCrossing(t, s.handle, ic, 0.10 * peakD, 1)))
    res.catch.a15.push(dur(tn.catchSec, firstCrossing(t, s.handle, ic, 0.15 * peakD, 1)))
    res.catch.b05.push(dur(tn.catchSec, crossP(ic, pc, 0.05, 1)))
    res.catch.b10.push(dur(tn.catchSec, crossP(ic, pc, 0.10, 1)))
    res.catch.c10.push(dur(tn.catchSec, firstCrossing(t, s.legs, ic, 0.10 * legsPk, 1)))
    res.finish.a10.push(dur(tn.finishSec, firstCrossing(t, s.handle, iF, 0.10 * peakR, -1)))
    res.finish.a15.push(dur(tn.finishSec, firstCrossing(t, s.handle, iF, 0.15 * peakR, -1)))
    res.finish.b05.push(dur(tn.finishSec, crossP(iF, pf, 0.05, -1)))
    res.finish.b10.push(dur(tn.finishSec, crossP(iF, pf, 0.10, -1)))
    res.finish.c10.push(dur(tn.finishSec, firstCrossing(t, armTr, iF, 0.10 * armPk, -1)))
    res.refC.push((cy.catchSec - tn.catchSec) * 1000)
    res.refF.push((tn.finishSec - cy.finishSec) * 1000)
  })
  const f = (a) => { const v = a.filter((x) => x !== null && Number.isFinite(x)); return v.length ? `med ${core.median(v).toFixed(0)} sd ${(core.stdev(v) ?? 0).toFixed(0)} n=${v.length}` : 'n=0' }
  console.log(`${c.name}: referentie keerpunt->coach-catch: ${f(res.refC)} | coach-finish->keerpunt: ${f(res.refF)}`)
  for (const d of defs) console.log(`   ${d}: plaatsing(catch) ${f(res.catch[d])}   uitdraai(finish) ${f(res.finish[d])}`)
  for (const d of defs) { out.catch[d].push(...res.catch[d]); out.finish[d].push(...res.finish[d]) }
  out.refC.push(...res.refC); out.refF.push(...res.refF)
}
