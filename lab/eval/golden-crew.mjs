// Golden data voor de ploegtiming (Kotlin-pariteit): J06 (slag uit golden/J06.json) + boeg (eval/out/boeg/J06-roi.roei.json) -> golden/J06-crew.json.
// Gebruik: node eval/golden-crew.mjs   (vereist `npm run build:analysis`). Zie docs/golden-data.md.
import { readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { loadSeatGroundtruth } from './seatGroundtruth.mjs'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const GOLD = resolve(import.meta.dirname, '../../android/core/src/test/resources/golden')
const g = JSON.parse(readFileSync(join(GOLD, 'J06.json'), 'utf8'))
const b = JSON.parse(readFileSync(join(import.meta.dirname, 'out/boeg/J06-roi.roei.json'), 'utf8'))
const W = 1920, H = 1080
const base = core.withDefaults(g.params.base)
const rawS = g.input.frames.map((f) => ({ index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }), ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}) }))
const r6 = (x) => Math.round(x * 1e6) / 1e6
const bowFrames = b.frames.map((f) => ({ i: f.index, t: f.timeSec, p: f.persons[0] ? f.persons[0].raw.flatMap((l) => [r6(l[0]), r6(l[1]), r6(l[3])]) : [] }))
// de boot is één stijf geheel: het bootkader (romp-volgen) van de slag geldt ook voor de boeg (zoals in de app: `hs.boat` op alle plaatsen)
const rawB = bowFrames.map((f, i) => ({ index: f.i, timeSec: f.t, persons: f.p.length ? [Array.from({ length: 33 }, (_, k) => [f.p[3 * k], f.p[3 * k + 1], 0, f.p[3 * k + 2]])] : [], ...(rawS[i].boat ? { boat: rawS[i].boat } : {}) }))
const fs = core.smoothFrames(rawS, base.smoothing), fb = core.smoothFrames(rawB, base.smoothing)
const tr = core.derive(fs, { width: W, height: H }, base).tracks[0]
const sideB = core.derive(fb, { width: W, height: H }, base).tracks[0].side
const boat = core.buildBoatFrame(fs, 0, tr.side, W, H, base.boat)
const sS = core.seatSignals(fs, 0, tr.side, tr.direction, W, H, 0.5, boat)
const sB = core.seatSignals(fb, 0, sideB, tr.direction, W, H, 0.5, boat)
const gt = loadSeatGroundtruth(join(import.meta.dirname, 'groundtruth'), 'J06', 'slag')
const ev = (t) => gt.events.filter((e) => e.type === t).map((e) => e.timeSec)
const cycles = core.cyclesFromEvents(ev('catch'), ev('finish'))
const dec = (v) => (v === null || v === undefined || !Number.isFinite(v) ? null : Math.round(v * 1e9) / 1e9)
const arr = (a) => a.map(dec)
const ev1 = (e) => ({ centre: dec(e.centreSec), lag: dec(e.lagSec), peak: dec(e.peak), turn: dec(e.turnSec), agree: e.agree })
const timings = cycles.map((cy) => core.strokeTiming(sS, sB, cy))
const metrics = timings.map((t) => { const m = core.crewStrokeMetrics(sS, sB, t); return Object.fromEntries(Object.entries(m).map(([k, v]) => [k, dec(v)])) })
const offs = (k) => timings.map((t) => t[k].lagSec).filter((x) => x !== null).map((x) => x * 1000)
const turns = (k) => timings.map((t) => t[k].turnSec).filter((x) => x !== null).map((x) => x * 1000)
const out = {
  format: 'crew-golden-1', note: 'J06: slag = golden/J06.json (input), boeg = hier; bootkader van de slag; coach-cycli van de slag',
  bow: { side: sideB, frames: bowFrames },
  direction: tr.direction,
  cycles: cycles.map((c) => ({ catchSec: c.catchSec, finishSec: c.finishSec, nextCatchSec: c.nextCatchSec })),
  expected: {
    stroke: { torsoPx: dec(sS.torsoPx), slide: arr(sS.slide), handle: arr(sS.handle), trunk: arr(sS.trunk) },
    bow: { torsoPx: dec(sB.torsoPx), slide: arr(sB.slide), handle: arr(sB.handle), trunk: arr(sB.trunk) },
    timing: timings.map((t) => ({ catch: ev1(t.catch), finish: ev1(t.finish), nextCatch: ev1(t.nextCatch) })),
    metrics,
    session: { catch: core.crewSessionSummary(offs('catch'), turns('catch')), finish: core.crewSessionSummary(offs('finish'), turns('finish')) },
  },
}
// 5c: verschil per segment (slag vs boeg) uit de eigen cyclusprofielen (beoordeling op de coach-cycli, beide plaatsen met het gedeelde bootkader)
const profS = core.assessedProfiles(fs, 0, tr.side, tr.direction, W, H, 0.5, cycles, base.boat).profiles
const profB = core.assessedProfiles(fb, 0, sideB, tr.direction, W, H, 0.5, cycles, base.boat).profiles
const segDiffs = cycles.map((cy, i) => core.crewSegmentDiff(core.sequenceTiming(profS[i]), cy.catchSec, core.sequenceTiming(profB[i]), cy.catchSec))
out.expected.segments = segDiffs
// 6.1: boordroeien: kunstmatige verdeling over twee groepen uit de J06-signalen (geen echte boordopname). Zes plaatsen, afwisselend bakboord/stuurboord (de slag op bakboord):
// even plaatsen = de slag-reeks, oneven = de boeg-reeks, elk met een eigen verschuiving (signalen, niet de skeletten: Kotlin past dezelfde `sampleAt`-verschuiving toe).
// J06 heeft richting +1 (spiegel rechts): de camera ziet bakboord, dus de groep stuurboord (1, 3, 5) is afgekeerd en gebruikt alleen heup en romp.
const SWEEP_SHIFTS_MS = [0, 0, 40, -30, -20, 130]
const shiftSig = (s, dt) => ({ times: s.times, torsoPx: s.torsoPx, ...Object.fromEntries(['slide', 'handle', 'trunk'].map((k) => [k, s.times.map((t) => core.sampleAt(s.times, s[k], t - dt, 0.2))])) })
const sweepSigs = SWEEP_SHIFTS_MS.map((ms, k) => shiftSig(k % 2 === 0 ? sS : sB, ms / 1000))
const sweepOar = core.defaultOarSides(6)
const groupsOut = core.crewGroups(sweepOar, 6, tr.direction).map((g) => {
  const lagMs = (st, kind) => (st[kind].lagSec === null ? null : st[kind].lagSec * 1000)
  const per = g.seats.map((k) => (k === g.refSeat ? null : cycles.map((cy) => core.crewGroupTiming(sweepSigs[g.refSeat], sweepSigs[k], cy, g.far))))
  const rows = (kind) => g.seats.map((k, i) => (per[i] === null ? cycles.map(() => 0) : per[i].map((st) => lagMs(st, kind))))
  const turns = (kind) => g.seats.map((k, i) => (per[i] === null ? cycles.map(() => 0) : per[i].map((st) => (st[kind].turnSec === null ? null : st[kind].turnSec * 1000))))
  const sess = (v, t) => core.crewGroupSummary(v.filter((x) => x !== null), t.filter((x) => x !== null), g.far)
  return {
    ...g, hasMedian: core.crewGroupHasMedian(g), comparable: core.crewGroupComparable(g),
    members: g.seats.map((k, i) => (per[i] === null ? { seat: k, ref: true } : {
      seat: k, ref: false,
      timing: per[i].map((st) => ({ catch: ev1(st.catch), finish: ev1(st.finish) })),
      session: { catch: sess(rows('catch')[i], turns('catch')[i]), finish: sess(rows('finish')[i], turns('finish')[i]) },
      // zonder begrenzing (alleen ter controle van de begrenzing op "mogelijk" aan de afgekeerde kant)
      uncappedKinds: { catch: core.crewSessionSummary(rows('catch')[i].filter((x) => x !== null), turns('catch')[i].filter((x) => x !== null)).kind, finish: core.crewSessionSummary(rows('finish')[i].filter((x) => x !== null), turns('finish')[i].filter((x) => x !== null)).kind },
    })),
    median: core.crewGroupHasMedian(g) ? Object.fromEntries(['catch', 'finish'].map((kind) => {
      const rel = core.crewGroupMedianReference(rows(kind))
      const rt = core.crewGroupMedianReference(turns(kind))
      return [kind, { rows: rel, sessions: g.seats.map((_, i) => sess(rel[i], rt[i])) }]
    })) : null,
  }
})
out.expected.sweep = { note: 'kunstmatige boordploeg uit J06: zes plaatsen, even = slag-reeks, oneven = boeg-reeks, verschoven met `shiftsMs` (signalen)', shiftsMs: SWEEP_SHIFTS_MS, oar: sweepOar, groups: groupsOut }
const clean = (o) => JSON.parse(JSON.stringify(o, (k, v) => (typeof v === 'number' ? dec(v) : v)))
writeFileSync(join(GOLD, 'J06-crew.json'), JSON.stringify(clean(out)))
console.log('J06-crew.json geschreven:', (JSON.stringify(out).length / 1e6).toFixed(2), 'MB', 'sessie catch', JSON.stringify(out.expected.session.catch), 'finish', JSON.stringify(out.expected.session.finish))
