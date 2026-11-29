// Golden data voor de Kotlin-analysekern (android/core): pipeline-invoer en -uitvoer per clip.
// Gebruik: node eval/golden.mjs [--out ../android/core/src/test/resources/golden]   (vereist `npm run build:analysis`;
// `npm run golden` doet dat zelf). Formaat: docs/golden-data.md.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const args = process.argv.slice(2)
const outDir = resolve(args.includes('--out') ? args[args.indexOf('--out') + 1] : join(import.meta.dirname, '../../android/core/src/test/resources/golden'))
mkdirSync(outDir, { recursive: true })

// bron-exports (pijplijninvoer: ruwe landmarks + romp-volgresultaat) en ground truth (coach-cycli)
const CLIPS = [
  { id: 'J03', file: 'out/hull1e4c/json/J03-roi.roei.json', gt: 'groundtruth/J03.json' },
  { id: 'J06', file: 'out/hull1e4c/json/J06-roi.roei.json', gt: 'groundtruth/J06.json' },
  { id: 'J07', file: 'out/hull1e4c/json/J07-roi.roei.json', gt: 'groundtruth/J07.json' },
  // 31: oudere export zonder romp-volgen en zonder params: test de terugval op het heupgemiddelde en withDefaults
  { id: '31', file: 'out/json/31-roi.roei.json', gt: 'groundtruth/31.json' },
]

const DEC = 1e9
/** Rondt af op 9 decimalen; NaN/Infinity en undefined worden null. */
function clean(v) {
  if (typeof v === 'number') return Number.isFinite(v) ? Math.round(v * DEC) / DEC : null
  if (v === undefined) return null
  if (Array.isArray(v)) return v.map(clean)
  if (v && typeof v === 'object') {
    const o = {}
    for (const [k, x] of Object.entries(v)) if (x !== undefined) o[k] = clean(x)
    return o
  }
  return v
}
const pt = (p) => (p ? [p.x, p.y] : null)
const pts = (a) => a.map(pt)

/** JSON met sleutels op eigen regels (niveau < 2) en verder compact: leesbaar in git zonder enorm te worden. */
function emit(v, level = 0) {
  if (level < 2 && v && typeof v === 'object' && !Array.isArray(v)) {
    const pad = ' '.repeat(level + 1)
    return '{\n' + Object.entries(v).map(([k, x]) => `${pad}${JSON.stringify(k)}: ${emit(x, level + 1)}`).join(',\n') + '\n' + ' '.repeat(level) + '}'
  }
  if (Array.isArray(v) && v.length > 0 && v.every((x) => x && typeof x === 'object') && v.length > 3) return '[\n' + v.map((x) => JSON.stringify(x)).join(',\n') + '\n]'
  return JSON.stringify(v)
}

const strokeResult = (r) => ({
  catches: r.catches.map((e) => ({ t: e.timeSec, v: e.value })),
  finishes: r.finishes.map((e) => ({ t: e.timeSec, v: e.value })),
  strokes: r.strokes,
})

const profileOut = (p) => ({ ...p, quality: p.quality })

function scenario(frames, tr, W, H, mv, params, cycles, hipBoatFrame) {
  const side = tr.side, dir = tr.direction
  const boat = core.buildBoatFrame(frames, 0, side, W, H, params.boat)
  const catches = cycles.map((c) => c.catchSec)
  const ser = core.segmentSeries(frames, 0, side, dir, W, H, mv, undefined, boat)
  const serHip = core.segmentSeries(frames, 0, side, dir, W, H, mv, undefined, null)
  const lm = core.legModel(frames, 0, side, W, H, mv, undefined, catches, boat)
  const lmHip = core.legModel(frames, 0, side, W, H, mv, undefined, catches, null)
  const assessed = core.assessedProfiles(frames, 0, side, dir, W, H, mv, cycles, params.boat)
  const legOut = (m) => ({
    knee: pts(m.knee), foot: pts(m.foot), ref: m.ref, footConfidence: m.footConfidence, footRel: pts(m.footRel),
    thighT: m.thighT, shankT: m.shankT, torsoPx: m.torsoPx, clampedFraction: m.clampedFraction, strokes: m.strokes,
    anchor: { fromAnkle: pt(m.anchorInfo.fromAnkle), fromCatch: pt(m.anchorInfo.fromCatch), disagreementT: m.anchorInfo.disagreementT, used: m.anchorInfo.used, boatSource: m.anchorInfo.boatSource, est: m.anchorInfo.estimate ? { value: pt(m.anchorInfo.estimate.value), confidence: m.anchorInfo.estimate.confidence, source: m.anchorInfo.estimate.source } : null },
  })
  const serOut = (s) => ({ legs: s.legs, trunk: s.trunk, arms: s.arms, handle: s.handle, torsoPx: s.torsoPx, armsDerived: s.armsDerived.map((b) => (b ? 1 : 0)) })
  const profiles = assessed.profiles.map(profileOut)
  const n = 5
  return {
    cycles,
    boat: { source: boat.source, coverage: boat.coverage, offset: pts(boat.offset), measured: boat.measured.map((b) => (b ? 1 : 0)), estConfidence: boat.estimate.map((e) => e.confidence), estSource: boat.estimate.map((e) => e.source) },
    series: serOut(ser),
    seriesHipMean: serOut(serHip),
    legs: legOut(lm),
    legsHipMean: legOut(lmHip),
    profiles,
    sequence: profiles.map((p) => core.sequenceChecks(p)),
    average: profiles.length ? core.averageCycle(profiles, profiles.length - 1, n) : null,
    averageUpTo: { upTo: Math.min(3, profiles.length - 1), n, value: profiles.length ? core.averageCycle(profiles, Math.min(3, profiles.length - 1), n) : null },
  }
}

for (const clip of CLIPS) {
  const path = join(import.meta.dirname, clip.file)
  if (!existsSync(path)) { console.warn(`overgeslagen: ${clip.id} (${path} ontbreekt)`); continue }
  const doc = JSON.parse(readFileSync(path, 'utf8'))
  const gt = JSON.parse(readFileSync(join(import.meta.dirname, clip.gt), 'utf8'))
  const W = doc.video.width, H = doc.video.height, fps = doc.analysis.fps
  const base = core.withDefaults(doc.analysis.params ?? {})

  // invoer: ruwe landmarks (x,y,v; z wordt niet gebruikt in de uitvoer en valt weg), romp-volgen, tijd
  const raw = doc.frames.map((f) => ({
    index: f.index,
    timeSec: f.timeSec,
    persons: f.persons.map((p) => p.raw.map((l) => [l[0], l[1], 0, l[3]])),
    ...(f.boat ? { boat: f.boat } : {}),
  }))
  const input = {
    frames: raw.map((f) => ({ i: f.index, t: f.timeSec, boat: f.boat ? [f.boat.tx, f.boat.ty, f.boat.ok ? 1 : 0, f.boat.inliers] : null, persons: f.persons.map((p) => p.flatMap((l) => [l[0], l[1], l[3]])) })),
  }
  // de pijplijn draait op precies de ingevoerde (afgeronde) waarden
  const frames = core.smoothFrames(raw, base.smoothing)
  const mv = base.signals.minVisibility

  const mk = (method, legModelKind) => ({ ...base, strokes: { ...base.strokes, method, cycle: { ...base.strokes.cycle, legModel: legModelKind } } })
  const pHand = mk('hand', 'detected'), pCycle = mk('cycle', 'detected'), pCycleIk = mk('cycle', 'constrained')
  const dHand = core.derive(frames, { width: W, height: H }, pHand)
  const dCycle = core.derive(frames, { width: W, height: H }, pCycle)
  const dCycleIk = core.derive(frames, { width: W, height: H }, pCycleIk)
  const tr = dHand.tracks[0]
  const side = tr.side

  // tussenresultaten van de cyclusmethode
  const ci = core.cycleInputs(frames, 0, side, tr.direction, W, H, mv, { ...core.DEFAULT_WRIST_GATE, wristJumpTorsos: base.strokes.cycle.wristJumpTorsos, wristJumpNeighbours: 2, wristBelowKneeTorsos: base.strokes.cycle.wristBelowKneeTorsos }, null)
  const fused = core.fuseCycle(ci, base.strokes.cycle, mv)
  const samples = []
  for (let i = 0; i < ci.times.length; i++) if (fused[i] !== null) samples.push({ t: ci.times[i], v: fused[i] })
  const periods = core.estimatePeriods(samples, base.strokes.cycle)
  const gate = { ...core.DEFAULT_WRIST_GATE, forearmCheck: true }
  const wt = core.wristTrack(frames, 0, side, W, H, mv, gate)
  const wp = core.wristPlausible(frames, 0, side, W, H, mv)

  // volgcamera: de tracker opnieuw afspelen over de ruwe pose van slot 0 (zoals videoAnalysis.ts), uitsnede = kader vóór de update
  const r0 = doc.analysis.rois?.[0]?.initial ?? { x: 0.3, y: 0.3, w: 0.2, h: 0.2 }
  const tracker = new core.RoiTracker(r0, core.DEFAULT_ROI_PARAMS, { width: W, height: H, fps })
  const rois = [], wides = []
  let maxRecDiff = 0
  frames.forEach((f, i) => {
    const r = tracker.roi
    rois.push([r.x, r.y, r.w, r.h])
    const rec = doc.frames[i].rois?.[0]
    if (rec) maxRecDiff = Math.max(maxRecDiff, Math.abs(rec.x - r.x), Math.abs(rec.y - r.y), Math.abs(rec.w - r.w), Math.abs(rec.h - r.h))
    const w = core.wideWindow(r, core.DEFAULT_ROI_PARAMS.roiWidthTorsos, tr.direction, W, H)
    wides.push([w.x, w.y, w.w, w.h])
    tracker.update(f.persons[0]?.raw ?? null)
  })

  // scenario's: gedetecteerde cycli (cyclusmethode) en coach-cycli (ground truth)
  const detCycles = dCycle.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }))
  const coachCycles = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
  const sc = { detected: scenario(frames, tr, W, H, mv, base, detCycles), coach: scenario(frames, tr, W, H, mv, base, coachCycles) }
  // het heupgemiddelde-kader apart (ook zonder hull-metingen)
  const hip = core.buildHipMeanBoat(frames, 0, side, W, H)
  const hipRef = core.hipMeanReference(frames, 0, side, W, H, 2.4)

  const step = 10
  const smoothed = { step, frames: frames.filter((_, i) => i % step === 0).map((f) => ({ i: f.index, persons: f.persons.map((p) => p.smoothed.flatMap((l) => [l[0], l[1]])) })) }

  // ---- offline-modus (opgenomen video, zonder romp-volgen zoals de app): zero-phase smoothing + heupgemiddelde met naar binnen geschoven randen
  const rawNoBoat = raw.map((f) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons }))
  const mp = core.paramsForMode('offline', base)
  const framesOff = core.smoothFrames(rawNoBoat, mp.analysis.smoothing)
  const mkOff = (method) => ({ ...mp.analysis, strokes: { ...mp.analysis.strokes, method, cycle: { ...mp.analysis.strokes.cycle, legModel: 'detected' } } })
  const dHandOff = core.derive(framesOff, { width: W, height: H }, mkOff('hand'))
  const dCycleOff = core.derive(framesOff, { width: W, height: H }, mkOff('cycle'))
  const trOff = dHandOff.tracks[0]
  const offCycles = dCycleOff.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }))
  const assessedOff = core.assessedProfiles(framesOff, 0, trOff.side, trOff.direction, W, H, mv, offCycles, mp.analysis.boat, mp.segments, mp.legs)
  const lmOff = assessedOff.legs
  const offline = {
    smoothed: { step: 10, frames: framesOff.filter((_, i) => i % 10 === 0).map((f) => ({ i: f.index, persons: f.persons.map((p) => p.smoothed.flatMap((l) => [l[0], l[1]])) })) },
    track: { side: trOff.side, direction: trOff.direction },
    strokes: { hand: strokeResult(dHandOff.strokes), cycle: strokeResult(dCycleOff.strokes) },
    cycles: offCycles,
    legs: { knee: pts(lmOff.knee), foot: pts(lmOff.foot), thighT: lmOff.thighT, shankT: lmOff.shankT, torsoPx: lmOff.torsoPx, strokes: lmOff.strokes },
    profiles: assessedOff.profiles.map((p) => ({ valid: p.valid, finishFrac: p.finishFrac, quality: p.quality })),
  }

  const golden = {
    format: 1,
    clip: clip.id,
    video: { fileName: doc.video.fileName, width: W, height: H, fps, frameCount: frames.length },
    params: { base, variants: { hand: { method: 'hand', legModel: 'detected' }, cycle: { method: 'cycle', legModel: 'detected' }, cycleIk: { method: 'cycle', legModel: 'constrained' } } },
    roiInitial: r0,
    input,
    offline,
    expected: {
      smoothed,
      tracks: dHand.tracks.map((t) => ({ personIndex: t.personIndex, side: t.side, sideScores: t.sideScores, direction: t.direction, directionConfidence: t.directionConfidence, signals: t.signals })),
      wrist: { plausible: wp.map((b) => (b ? 1 : 0)), pos: pts(wt.pos), source: wt.source },
      cycle: { inputs: { knee: ci.knee, hip: ci.hip, elbow: ci.elbow, wristShoulder: ci.wristShoulder, ankleVis: ci.ankleVis }, fused, periods },
      strokes: { hand: strokeResult(dHand.strokes), cycle: strokeResult(dCycle.strokes), cycleIk: strokeResult(dCycleIk.strokes) },
      hipMean: { reference: pts(hipRef), boat: { source: hip.source, offset: pts(hip.offset), estConfidence: hip.estimate.map((e) => e.confidence), estSource: hip.estimate.map((e) => e.source) } },
      scenarios: sc,
      roi: { rois, wide: wides },
    },
  }
  const text = emit(clean(golden))
  writeFileSync(join(outDir, `${clip.id}.json`), text + '\n')
  const kb = (text.length / 1024).toFixed(0)
  console.log(`${clip.id}: ${frames.length} frames, side ${side}, dir ${tr.direction}, slagen hand/cycle/cycleIk ${dHand.strokes.strokes.length}/${dCycle.strokes.strokes.length}/${dCycleIk.strokes.strokes.length}, cycli det/coach ${detCycles.length}/${coachCycles.length}, boot ${sc.detected.boat.source} (${(sc.detected.boat.coverage * 100).toFixed(0)}%), roi-replay maxafw t.o.v. export ${maxRecDiff.toExponential(1)}, ${kb} KB`)
}
