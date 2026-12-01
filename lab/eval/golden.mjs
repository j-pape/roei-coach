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

// getikt bootpunt (voetenbord): pixelstap-uitvoer van eval/pixel-track.mjs (out/tap/<clip>-pixels.json) en het punt uit manifest.json
const manifest = JSON.parse(readFileSync(join(import.meta.dirname, 'manifest.json'), 'utf8')).clips
function loadTap(id, W, H) {
  const p = join(import.meta.dirname, 'out/tap', `${id}-pixels.json`)
  const m = manifest.find((c) => c.id === id)
  if (!existsSync(p) || !m?.footTap) return null
  const px = JSON.parse(readFileSync(p, 'utf8'))
  if (!px.tapSamples) return null
  return { samples: px.tapSamples, point: { x: m.footTap.x * W, y: m.footTap.y * H }, norm: m.footTap }
}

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

const boatOut = (b) => (b ? { source: b.source, coverage: b.coverage, offset: pts(b.offset), measured: b.measured.map((x) => (x ? 1 : 0)), estConfidence: b.estimate.map((e) => e.confidence), estSource: b.estimate.map((e) => e.source) } : null)

function scenario(frames, tr, W, H, mv, params, cycles, tapPoint) {
  const side = tr.side, dir = tr.direction
  const boat = core.buildBoatFrame(frames, 0, side, W, H, params.boat)
  const tapBoat = frames.some((f) => f.tap) ? core.buildBoatFrame(frames, 0, side, W, H, params.boat, 2.4, 'tap') : null
  const catches = cycles.map((c) => c.catchSec)
  const ser = core.segmentSeries(frames, 0, side, dir, W, H, mv, undefined, boat)
  const serHip = core.segmentSeries(frames, 0, side, dir, W, H, mv, undefined, null)
  const lm = core.legModel(frames, 0, side, W, H, mv, undefined, catches, boat, true, { tapBoat, tapPoint })
  const lmHip = core.legModel(frames, 0, side, W, H, mv, undefined, catches, null)
  const assessed = core.assessedProfiles(frames, 0, side, dir, W, H, mv, cycles, params.boat, undefined, undefined, tapPoint)
  const legOut = (m) => ({
    knee: pts(m.knee), foot: pts(m.foot), ref: m.ref, footConfidence: m.footConfidence, footRel: pts(m.footRel),
    thighT: m.thighT, shankT: m.shankT, torsoPx: m.torsoPx, clampedFraction: m.clampedFraction, strokes: m.strokes,
    anchor: { fromAnkle: pt(m.anchorInfo.fromAnkle), fromCatch: pt(m.anchorInfo.fromCatch), disagreementT: m.anchorInfo.disagreementT, used: m.anchorInfo.used, boatSource: m.anchorInfo.boatSource, est: m.anchorInfo.estimate ? { value: pt(m.anchorInfo.estimate.value), confidence: m.anchorInfo.estimate.confidence, source: m.anchorInfo.estimate.source } : null },
  })
  const serOut = (s) => ({ legs: s.legs, trunk: s.trunk, arms: s.arms, handle: s.handle, torsoPx: s.torsoPx, armsDerived: s.armsDerived.map((b) => (b ? 1 : 0)), reach: s.reach })
  const profiles = assessed.profiles.map(profileOut)
  const n = 5
  // kentallen en O-diagram per haal (strokeMetrics.ts) uit de segmentreeks van de gekozen bron, volgorde/timing in ms (segments.ts)
  const kpiRes = assessed.profiles.map((p, k) => core.strokeKpis(assessed.series[k], cycles[k]))
  const good = (k) => kpiRes[k].valid && assessed.profiles[k].quality?.reliable
  const goodIdx = kpiRes.map((_, k) => k).filter(good)
  const meanK = goodIdx.length ? core.meanKpis(goodIdx.map((k) => kpiRes[k].kpis)) : null
  // O-diagram op de keerpunten van het handvat met de benen uit de kniehoek, en de keuze van de beste halen voor het gemiddelde (v0.4.1)
  const odRes = cycles.map((c, k) => core.strokeOdiagram(assessed.series[k], c))
  const cands = cycles.map((_, k) => {
    const q = assessed.profiles[k].quality
    const od = odRes[k]
    return { index: k, eligible: !!q?.reliable && q.source !== 'hipMean' && od.result.valid, handle: od.result.odiagram?.drive.handle ?? [], driveSec: od.turn ? od.turn.finishSec - od.turn.catchSec : 0, length: od.result.kpis.length ?? 0 }
  })
  const selAuto = core.selectStrokes(cands)
  const manualIn = selAuto.eligibleIndices.length > 1 ? [selAuto.eligibleIndices[selAuto.eligibleIndices.length - 1], selAuto.eligibleIndices[0], 9999] : [9999]
  const selManual = core.selectStrokes(cands, manualIn)
  const selKpis = (idx) => (idx.length ? { mean: core.meanKpis(idx.map((k) => odRes[k].result.kpis)), spread: core.spreadKpis(idx.map((k) => odRes[k].result.kpis)), odiagram: core.meanODiagram(idx.map((k) => odRes[k].result.odiagram)) } : null)
  const odSummary = {
    strokes: odRes.map((o) => ({ valid: o.result.valid, reason: o.result.reason, turn: o.turn, drift: o.result.drift, kpis: o.result.kpis, odiagram: o.result.odiagram })),
    candidates: cands.map((c) => ({ index: c.index, eligible: c.eligible })),
    auto: { selection: selAuto, summary: selKpis(selAuto.indices) },
    manual: { input: manualIn, selection: selManual, summary: selKpis(selManual.indices) },
  }
  const kpiSummary = {
    n: goodIdx.length,
    mean: meanK,
    spread: goodIdx.length ? core.spreadKpis(goodIdx.map((k) => kpiRes[k].kpis)) : null,
    odiagram: goodIdx.length ? core.meanODiagram(goodIdx.map((k) => kpiRes[k].odiagram)) : null,
    web: meanK && kpiRes.length && kpiRes[0].valid ? core.webValues(kpiRes[0].kpis, meanK) : null,
    compare: meanK && kpiRes.length && kpiRes[0].valid ? core.compareKpis(kpiRes[0].kpis, meanK) : null,
  }
  return {
    cycles,
    calibrated: { hand: cycles.map((c) => core.calibrateCycle(c, core.PHASE_CALIBRATION.hand)), cycle: cycles.map((c) => core.calibrateCycle(c, core.PHASE_CALIBRATION.cycle)) },
    kpis: kpiRes,
    kpiSummary,
    odSummary,
    timing: assessed.profiles.map((p) => core.sequenceTiming(p)),
    boat: boatOut(boat),
    tapBoat: boatOut(tapBoat),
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
  // getikt bootpunt: ruwe metingen per frame (invoer, de beeldverwerking zelf is niet geport voor de golden) en het punt in pixels
  const tapIn = loadTap(clip.id, W, H)
  if (tapIn) raw.forEach((f, i) => { const t = tapIn.samples[i]; if (t) f.tap = { tx: t[0], ty: t[1], ok: !!t[2], inliers: t[3] } })
  const tapPoint = tapIn ? tapIn.point : null
  const input = {
    ...(tapIn ? { footTap: { x: tapIn.point.x, y: tapIn.point.y, norm: [tapIn.norm.x, tapIn.norm.y] } } : {}),
    frames: raw.map((f) => ({
      i: f.index, t: f.timeSec, boat: f.boat ? [f.boat.tx, f.boat.ty, f.boat.ok ? 1 : 0, f.boat.inliers] : null,
      ...(tapIn ? { tap: f.tap ? [f.tap.tx, f.tap.ty, f.tap.ok ? 1 : 0, f.tap.inliers] : null } : {}),
      persons: f.persons.map((p) => p.flatMap((l) => [l[0], l[1], l[3]])),
    })),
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
  const sc = { detected: scenario(frames, tr, W, H, mv, base, detCycles, tapPoint), coach: scenario(frames, tr, W, H, mv, base, coachCycles, tapPoint) }
  // het heupgemiddelde-kader apart (ook zonder hull-metingen)
  const hip = core.buildHipMeanBoat(frames, 0, side, W, H)
  const hipRef = core.hipMeanReference(frames, 0, side, W, H, 2.4)

  const step = 10
  const smoothed = { step, frames: frames.filter((_, i) => i % step === 0).map((f) => ({ i: f.index, persons: f.persons.map((p) => p.smoothed.flatMap((l) => [l[0], l[1]])) })) }

  // ---- offline-modus (opgenomen video, zoals de app): zero-phase smoothing + heupgemiddelde met naar binnen geschoven randen, met romp- en bootpunt-volgen
  const rawNoBoat = raw
  const mp = core.paramsForMode('offline', base)
  const framesOff = core.smoothFrames(rawNoBoat, mp.analysis.smoothing)
  const mkOff = (method) => ({ ...mp.analysis, strokes: { ...mp.analysis.strokes, method, cycle: { ...mp.analysis.strokes.cycle, legModel: 'detected' } } })
  const dHandOff = core.derive(framesOff, { width: W, height: H }, mkOff('hand'))
  const dCycleOff = core.derive(framesOff, { width: W, height: H }, mkOff('cycle'))
  const trOff = dHandOff.tracks[0]
  const offCycles = dCycleOff.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }))
  const assessedOff = core.assessedProfiles(framesOff, 0, trOff.side, trOff.direction, W, H, mv, offCycles, mp.analysis.boat, mp.segments, mp.legs, tapPoint)
  const lmOff = assessedOff.legs
  const offline = {
    smoothed: { step: 10, frames: framesOff.filter((_, i) => i % 10 === 0).map((f) => ({ i: f.index, persons: f.persons.map((p) => p.smoothed.flatMap((l) => [l[0], l[1]])) })) },
    track: { side: trOff.side, direction: trOff.direction },
    strokes: { hand: strokeResult(dHandOff.strokes), cycle: strokeResult(dCycleOff.strokes) },
    cycles: offCycles,
    boat: boatOut(assessedOff.boat),
    tapBoat: boatOut(assessedOff.tapBoat),
    legs: { knee: pts(lmOff.knee), foot: pts(lmOff.foot), ref: lmOff.ref, thighT: lmOff.thighT, shankT: lmOff.shankT, torsoPx: lmOff.torsoPx, strokes: lmOff.strokes },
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

// ---- pixelstap: synthetische beeldreeks (deterministisch, alleen +,-,* op doubles en 32-bit-gehele-getalbewerkingen) voor de pariteit van
// Hull.kt met hull.ts. De Kotlin-test genereert dezelfde beelden en vergelijkt de uitvoer per frame. ----
{
  const hash2 = (ix, iy, seed) => {
    let h = (Math.imul(ix, 374761393) + Math.imul(iy, 668265263) + Math.imul(seed, 1274126177)) | 0
    h = Math.imul(h ^ (h >>> 13), 1274126177) | 0
    h = (h ^ (h >>> 16)) >>> 0
    return h / 4294967296
  }
  const noise = (x, y, seed) => {
    const xi = Math.floor(x), yi = Math.floor(y)
    const fx = x - xi, fy = y - yi
    const sx = fx * fx * (3 - 2 * fx), sy = fy * fy * (3 - 2 * fy)
    const a = hash2(xi, yi, seed), b = hash2(xi + 1, yi, seed), c = hash2(xi, yi + 1, seed), d = hash2(xi + 1, yi + 1, seed)
    return (a * (1 - sx) + b * sx) * (1 - sy) + (c * (1 - sx) + d * sx) * sy
  }
  const tex = (x, y, seed) => {
    const v = 20 + 90 * noise(x / 5, y / 5, seed) + 80 * noise(x / 11, y / 11, seed + 1) + 60 * noise(x / 27, y / 27, seed + 2)
    return Math.max(0, Math.min(255, Math.floor(v + 0.5)))
  }
  const W = 900, H = 500, N = 70
  const motion = (i) => ({ tx: 3.2 * i + 25 * Math.sin(i * 0.2), ty: 0.8 * i - 6 * Math.sin(i * 0.13) })
  const scene = { width: W, height: H, frames: N, fps: 30, tapNorm: [0.6667, 0.58], torsoPx: 60 }
  const tap = { x: scene.tapNorm[0] * W, y: scene.tapNorm[1] * H }
  const trackers = { hull: new core.HullTracker(core.DEFAULT_HULL), tap: new core.HullTracker(core.DEFAULT_TAP_TRACK, tap), hullApp: new core.HullTracker(core.APP_HULL), tapApp: new core.HullTracker(core.APP_TAP_TRACK, tap) }
  const out = { scene, tap, frames: [] }
  for (let i = 0; i < N; i++) {
    const m = motion(i)
    const hip = { x: 450 + 0.9 * m.tx, y: 250 + 0.9 * m.ty }
    const hint = { timeSec: i / 30, hip: i === 20 ? null : hip, torsoPx: i % 7 === 3 ? null : scene.torsoPx, body: { x0: hip.x - 40, y0: hip.y - 110, x1: hip.x + 60, y1: hip.y + 20 } }
    const fr = { i, hint: { t: hint.timeSec, hip: hint.hip ? [hint.hip.x, hint.hip.y] : null, torso: hint.torsoPx, body: [hint.body.x0, hint.body.y0, hint.body.x1, hint.body.y1] } }
    // frames 40-44: andere beelden (het volgen mislukt en moet herstellen)
    const blank = i >= 40 && i <= 44
    for (const which of ['hull', 'tap', 'hullApp', 'tapApp']) {
      const tr = trackers[which]
      const r = tr.cropRegion(hint, W, H)
      if (!r) { fr[which] = null; continue }
      const w = r.x1 - r.x0, h = r.y1 - r.y0
      const data = new Uint8Array(w * h)
      for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) data[y * w + x] = blank ? tex(r.x0 + x, r.y0 + y, 77) : tex(r.x0 + x - m.tx, r.y0 + y - m.ty, 5)
      const s = tr.update({ data, width: w, height: h, ox: r.x0, oy: r.y0 }, hint)
      fr[which] = { region: [r.x0, r.y0, r.x1, r.y1], tx: s.tx, ty: s.ty, ok: s.ok ? 1 : 0, inliers: s.inliers }
    }
    out.frames.push(fr)
  }
  writeFileSync(join(outDir, 'hull-synthetic.json'), emit(clean(out)) + '\n')
  const ok = (w) => out.frames.filter((f) => f[w]?.ok).length
  console.log(`hull-synthetic: ${N} frames, ok romp ${ok('hull')}, ok punt ${ok('tap')}`)
}
