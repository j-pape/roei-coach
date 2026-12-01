// Ploegtiming-toets op J06 (slag + boeg): tegen de coach-markeringen per plaats. Rapporteert herhaalbaarheid, nauwkeurigheid, uitspraken en koppeling.
// Gebruik: node eval/crew-eval.mjs [--events coach|detected] [--verbose]   (bouwt niets; eerst `npm run build:analysis`)
// Het bow-spoor komt uit eval/out/boeg/J06-roi.roei.json (oude enkelvoudige volgcamera); het nieuwe per-plaats-volgen is een latere stap.
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { loadSeatGroundtruth } from './seatGroundtruth.mjs'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const args = process.argv.slice(2)
const evMode = args.includes('--events') ? args[args.indexOf('--events') + 1] : 'coach'
const g = JSON.parse(readFileSync(join(import.meta.dirname, '../../android/core/src/test/resources/golden/J06.json'), 'utf8'))
const b = JSON.parse(readFileSync(join(import.meta.dirname, 'out/boeg/J06-roi.roei.json'), 'utf8'))
const W = 1920, H = 1080
const base = core.withDefaults(g.params.base)
const rawS = g.input.frames.map((f) => ({ index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }), ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}) }))
// de boot is één stijf geheel: het romp-volgen van de slag geldt ook voor de boeg
const rawB = b.frames.map((f, i) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons.map((p) => p.raw), ...(rawS[i].boat ? { boat: rawS[i].boat } : {}) }))
const fs = core.smoothFrames(rawS, base.smoothing), fb = core.smoothFrames(rawB, base.smoothing)
const ds = core.derive(fs, { width: W, height: H }, base), db = core.derive(fb, { width: W, height: H }, base)
const tr = ds.tracks[0], trB = db.tracks[0]
const boat = core.buildBoatFrame(fs, 0, tr.side, W, H, base.boat)
const sigS = core.seatSignals(fs, 0, tr.side, tr.direction, W, H, 0.5, boat)
const sigB = core.seatSignals(fb, 0, trB.side, tr.direction, W, H, 0.5, boat)
const gtDir = join(import.meta.dirname, 'groundtruth')
const gS = loadSeatGroundtruth(gtDir, 'J06', 'slag'), gB = loadSeatGroundtruth(gtDir, 'J06', 'boeg')
const ev = (gt, t) => gt.events.filter((e) => e.type === t).map((e) => e.timeSec).sort((x, y) => x - y)
const cS = ev(gS, 'catch'), fS = ev(gS, 'finish'), cB = ev(gB, 'catch'), fB = ev(gB, 'finish')
const mk = (d) => d.strokes.strokes.map((s) => core.calibrateCycle({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }, core.PHASE_CALIBRATION[base.strokes.method]))
const cycles = evMode === 'coach' ? core.cyclesFromEvents(cS, fS) : mk(ds)
const cyclesB = evMode === 'coach' ? core.cyclesFromEvents(cB, fB) : mk(db)
const near = (arr, t) => arr.reduce((a, x) => (Math.abs(x - t) < Math.abs(a - t) ? x : a), arr[0])
// betrouwbaarheid per haal (beoordeling op het gecalibreerde venster, zoals de app)
const assess = (frames, tracks, cys) => { const a = core.assessedProfiles(frames, 0, tracks.side, tracks.direction, W, H, 0.5, cys, base.boat); return a.profiles.map((p) => !!p.quality?.reliable) }
const relS = assess(fs, tr, cycles)
const pairing = core.pairStrokes(cycles, cyclesB).pair
const relB = assess(fb, trB, cyclesB)
const rows = cycles.map((cy, k) => {
  const st = core.strokeTiming(sigS, sigB, cy)
  const ac = near(cB, near(cS, cy.catchSec)) - near(cS, cy.catchSec), af = near(fB, near(fS, cy.finishSec)) - near(fS, cy.finishSec)
  return { k, st, annC: Math.abs(ac) < 0.4 ? ac * 1000 : null, annF: Math.abs(af) < 0.4 ? af * 1000 : null, strokeRel: relS[k], seatRel: pairing[k] !== null ? relB[pairing[k]] : false }
})
const ms = (x) => (x === null || x === undefined ? null : x * 1000)
const f0 = (x) => (x === null || x === undefined ? '  n/a' : x.toFixed(0).padStart(5))
console.log(`J06 slag+boeg, haalmarkeringen: ${evMode}, ${rows.length} halen; bootkader ${boat.source}; betrouwbaar slag ${relS.filter(Boolean).length}, boeg ${relB.filter(Boolean).length}; gekoppeld ${pairing.filter((x) => x !== null).length}/${rows.length}`)
if (args.includes('--verbose')) {
  console.log(' k  tijd | catch: lag turn r eens ann | finish: lag turn r eens ann')
  for (const r of rows) console.log(String(r.k).padStart(2), r.st.catch.centreSec?.toFixed(1).padStart(5), '|', f0(ms(r.st.catch.lagSec)), f0(ms(r.st.catch.turnSec)), (r.st.catch.peak ?? 0).toFixed(2), r.st.catch.agree ? 'j' : 'n', r.annC === null ? ' n/a' : r.annC.toFixed(0).padStart(4), '|', f0(ms(r.st.finish.lagSec)), f0(ms(r.st.finish.turnSec)), (r.st.finish.peak ?? 0).toFixed(2), r.st.finish.agree ? 'j' : 'n', r.annF === null ? ' n/a' : r.annF.toFixed(0).padStart(4))
}
const out = {}
for (const [name, key, ann] of [['catch', 'catch', 'annC'], ['finish', 'finish', 'annF']]) {
  const v = rows.map((r) => ms(r.st[key].lagSec)).filter((x) => x !== null)
  const med = core.median(v)
  const a = rows.map((r) => r[ann]).filter((x) => x !== null)
  const err = rows.flatMap((r) => (r.st[key].lagSec !== null && r[ann] !== null ? [Math.abs(r.st[key].lagSec * 1000 - r[ann])] : []))
  const within = v.filter((x) => Math.abs(x) < 50).length
  const stm = rows.map((r) => core.crewStatement({ offsetMs: ms(r.st[key].lagSec), strokeReliable: r.strokeRel }))
  const cnt = (k) => stm.filter((s) => s.kind === k).length
  console.log(`${name}: n=${v.length} mediaan ${med.toFixed(1)} sd ${core.stdev(v).toFixed(1)} p90|x-med| ${core.quantile(v.map((x) => Math.abs(x - med)), 0.9).toFixed(1)} | geannoteerd mediaan ${core.median(a).toFixed(1)} sd ${core.stdev(a).toFixed(1)} | mediaan |gemeten-geannoteerd| ${core.median(err).toFixed(1)} p90 ${core.quantile(err, 0.9).toFixed(1)} | binnen 50 ms: ${within}/${v.length} (${(100 * within / v.length).toFixed(0)}%) | uitspraken per haal geen/binnen/mogelijk ${cnt('none')}/${cnt('within')}/${cnt('possible')} (stellig: nooit) | kruiscorr.=keerpunt (<=40 ms) ${rows.filter((r) => r.st[key].agree).length}/${rows.length}`)
  out[name] = core.crewSessionSummary(v, rows.map((r) => ms(r.st[key].turnSec)).filter((x) => x !== null))
  console.log(`  sessie: n=${out[name].n} mediaan ${out[name].medianMs.toFixed(1)} ms, 90%-interval [${out[name].ci?.lo.toFixed(1)}, ${out[name].ci?.hi.toFixed(1)}] -> ${out[name].kind}; consistentie sd ${out[name].sdMs?.toFixed(1)} p90 ${out[name].p90Ms?.toFixed(1)} (${core.crewConsistency(out[name].sdMs, name)})`)
}
// SPM per haal: eigen robuuste tempo van beide plaatsen (zoals de app toont) en het verschil
const spmS = ds.strokes.strokes.map((s) => ({ t: s.catchTimeSec, spm: s.spmRobust })), spmB = db.strokes.strokes.map((s) => ({ t: s.catchTimeSec, spm: s.spmRobust }))
const d = spmS.flatMap((s) => { const o = near(spmB.map((x) => x.t), s.t); const q = spmB.find((x) => x.t === o); return Math.abs(o - s.t) < 0.4 ? [Math.abs(s.spm - q.spm)] : [] })
console.log(`SPM per haal (gedetecteerd, robuust): slag ${spmS.length} halen, boeg ${spmB.length}; verschil |slag-boeg| max ${Math.max(...d).toFixed(2)} mediaan ${core.median(d).toFixed(2)}, ${d.filter((x) => x <= 0.5).length}/${d.length} binnen 0,5`)
// SPM per plaats uit de lags (de slag is de waarheid): periode van de plaats = periode van de slag + (lag volgende catch - lag catch)
const dl = rows.flatMap((r, k) => { const c = r.st.catch.lagSec, n = r.st.nextCatch.lagSec; if (c === null || n === null) return []; const T = cycles[k].nextCatchSec - cycles[k].catchSec; return [Math.abs(60 / (T + (n - c)) - 60 / T)] })
console.log(`SPM per haal uit de lags: n=${dl.length}, verschil |slag-boeg| max ${Math.max(...dl).toFixed(2)} mediaan ${core.median(dl).toFixed(2)}, ${dl.filter((x) => x <= 0.5).length}/${dl.length} binnen 0,5`)
