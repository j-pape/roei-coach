import { describe, expect, it } from 'vitest'
import { DEFAULT_BOAT_PARAMS, LANDMARK_COUNT, LM, assessedProfiles, strokePlausibility, type BoatFrame, type Frame, type LegModel, type Pose } from '../src/analysis'

const W = 1280, H = 720, FPS = 30, T = 100
const cycle = { catchSec: 0.5, finishSec: 1.5, nextCatchSec: 3.0 }
const zeroBoat = (n: number): BoatFrame => ({
  source: 'hull', offset: Array.from({ length: n }, () => ({ x: 0, y: 0 })), measured: new Array(n).fill(true),
  estimate: Array.from({ length: n }, () => ({ value: { x: 0, y: 0 }, confidence: 1, source: 'hull' })), coverage: 1,
})

interface Opts { slideT?: number; mono?: boolean; finishDeg?: number; catchDeg?: number; ankleJitter?: number }
/** Roeier (richting 1: heup beweegt naar links = voortgang) met instelbare slide, kniehoeken en enkelspreiding in de boot. */
function build(o: Opts = {}): { frames: Frame[]; lm: LegModel } {
  const { slideT = 1.2, mono = true, finishDeg = 170, catchDeg = 45, ankleJitter = 0 } = o
  const n = 4 * FPS
  const frames: Frame[] = []
  const knee: ({ x: number; y: number } | null)[] = [], foot: ({ x: number; y: number } | null)[] = []
  const angAt = (t: number) => (Math.abs(t - cycle.finishSec) < 0.02 ? finishDeg : Math.abs(t - cycle.catchSec) < 0.02 ? catchDeg : 90)
  for (let i = 0; i < n; i++) {
    const t = i / FPS
    const f = Math.min(1, Math.max(0, (t - cycle.catchSec) / (cycle.finishSec - cycle.catchSec)))
    let hx = 700 - slideT * T * f
    if (!mono && f > 0 && f < 1) hx += 150 * Math.sin(6 * Math.PI * f) // heen en weer
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0])
    const put = (k: number, x: number, y: number, v = 0.95) => { pose[k] = [x / W, y / H, 0, v] }
    put(LM.leftHip, hx, 400)
    put(LM.leftShoulder, hx, 400 - T)
    put(LM.leftAnkle, 600 + ankleJitter * T * Math.sin(i * 1.7), 500, 0.9)
    frames.push({ index: i, timeSec: t, persons: [{ raw: pose, smoothed: pose }] })
    const k = { x: hx + 50, y: 450 }
    const a = angAt(t) * (Math.PI / 180)
    const v = { x: hx - k.x, y: 400 - k.y } // knie -> heup
    knee.push(k)
    foot.push({ x: k.x + (v.x * Math.cos(a) - v.y * Math.sin(a)), y: k.y + (v.x * Math.sin(a) + v.y * Math.cos(a)) })
  }
  return { frames, lm: { knee, foot, anchorInfo: { fromAnkle: null, fromCatch: null, disagreementT: null, used: 'x', estimate: null, boatSource: 'hull' }, thighT: 0.7, shankT: 0.6, torsoPx: T, ref: knee.map(() => 'hull' as const), footRel: foot.map(() => null), footConfidence: knee.map(() => 0.9), strokes: [], clampedFraction: 0 } }
}
const KNEE_ON = { ...DEFAULT_BOAT_PARAMS, finishKneeMinDeg: 150, catchKneeMaxDeg: 75 }
const run = (o: Opts = {}, p = DEFAULT_BOAT_PARAMS) => {
  const { frames, lm } = build(o)
  return strokePlausibility(frames, 0, 'left', 1, W, H, zeroBoat(frames.length), lm, cycle, p)
}

describe('strokePlausibility', () => {
  it('plausibele slag: geen gefaalde controles', () => {
    const r = run()
    expect(r.codes).toEqual([])
    expect(r.metrics.slideT!).toBeGreaterThan(0.95)
    expect(r.metrics.finishKneeDeg!).toBeCloseTo(170, 0)
    expect(r.metrics.catchKneeDeg!).toBeCloseTo(45, 0)
  })
  it('slide te kort', () => expect(run({ slideT: 0.5 }).codes).toContain('slideShort'))
  it('slide te lang', () => expect(run({ slideT: 2.4 }).codes).toContain('slideLong'))
  it('knie-controles staan standaard uit (0.5.0): geen code bij een knie die niet strekt', () => { expect(run({ finishDeg: 120 }).codes).not.toContain('legsNotExtended'); expect(run({ catchDeg: 120 }).codes).not.toContain('catchTooOpen') })
  it('de knie-controles werken nog als ze met eigen grenzen worden aangezet', () => { expect(run({ finishDeg: 120 }, KNEE_ON).codes).toContain('legsNotExtended'); expect(run({ catchDeg: 120 }, KNEE_ON).codes).toContain('catchTooOpen') })
  it('heup beweegt niet gelijkmatig in de drive', () => { const r = run({ mono: false }); expect(r.codes).toContain('hipNotMonotonic') })
  it('voetanker beweegt: enkelspreiding in het bootkader boven de drempel', () => {
    const r = run({ ankleJitter: 1.2 })
    expect(r.codes).toContain('anchorMoves')
    expect(r.metrics.ankleSpreadT!).toBeGreaterThan(DEFAULT_BOAT_PARAMS.ankleSpreadMaxT)
  })
  it('een stilstaand voetpunt in de boot geeft geen anchorMoves, ook als de boot zelf beweegt', () => {
    const { frames, lm } = build()
    const n = frames.length
    // boot schuift 3 px per frame; de enkel beweegt in beeld mee
    const offset = Array.from({ length: n }, (_, i) => ({ x: 3 * i, y: 0 }))
    frames.forEach((f, i) => { f.persons[0]!.smoothed[LM.leftAnkle] = [(600 + 3 * i) / W, 500 / H, 0, 0.9] })
    const r = strokePlausibility(frames, 0, 'left', 1, W, H, { ...zeroBoat(n), offset }, lm, cycle)
    expect(r.codes).not.toContain('anchorMoves')
  })
  it('een onzekere enkel (te weinig frames) wordt niet beoordeeld', () => {
    const { frames, lm } = build({ ankleJitter: 1.5 })
    frames.forEach((f) => { f.persons[0]!.smoothed[LM.leftAnkle]![3] = 0.2 })
    expect(strokePlausibility(frames, 0, 'left', 1, W, H, zeroBoat(frames.length), lm, cycle).metrics.ankleSpreadT).toBeNull()
  })
})

describe('assessedProfiles: keuze tussen hull-kader en heupgemiddelde', () => {
  // synthetische roeier waarvan het bootsignaal (hull) fout is: de bootmetingen drijven weg, waardoor de heupverplaatsing in de boot onzin wordt
  const mk = (boatTx: (t: number) => number, slide = 1.2, tapTx?: (t: number) => number) => {
    const { frames } = build({ slideT: 1.2 })
    // een lange clip met meerdere slagen zodat het heupgemiddelde-kader zinnig is
    const out: Frame[] = []
    const period = 2.4
    for (let i = 0; i < 30 * FPS; i++) {
      const t = i / FPS
      const ph = (t % period) / period
      const f = ph < 0.4 ? ph / 0.4 : 1 - (ph - 0.4) / 0.6 // heen en terug
      const hx = 700 - slide * T * f
      const base = frames[0]!
      const pose = base.persons[0]!.smoothed.map((l) => [...l]) as Pose
      const put = (k: number, x: number, y: number, v = 0.95) => { pose[k] = [x / W, y / H, 0, v] }
      put(LM.leftHip, hx, 400); put(LM.leftShoulder, hx, 400 - T); put(LM.leftKnee, hx + 50, 450); put(LM.leftAnkle, 600, 500, 0.9); put(LM.leftWrist, hx - 80, 380)
      out.push({ index: i, timeSec: t, persons: [{ raw: pose, smoothed: pose }], boat: { tx: boatTx(t), ty: 0, ok: true, inliers: 60 }, ...(tapTx ? { tap: { tx: tapTx(t), ty: 0, ok: true, inliers: 30 } } : {}) })
    }
    return out
  }
  const cycles = Array.from({ length: 8 }, (_, k) => ({ catchSec: (k + 1) * 2.4, finishSec: (k + 1) * 2.4 + 0.96, nextCatchSec: (k + 2) * 2.4 }))
  const loose = { ...DEFAULT_BOAT_PARAMS, finishKneeMinDeg: 0, catchKneeMaxDeg: 180 }
  it('hull-kader dat een boot volgt die niet beweegt terwijl de heup wel beweegt: slag onzeker of heupgemiddelde', () => {
    // hull zegt: de boot beweegt mee met de heup (verkeerd gelockt op het lichaam) -> heupverplaatsing in de boot ~0
    const frames = mk((t) => { const ph = (t % 2.4) / 2.4; const f = ph < 0.4 ? ph / 0.4 : 1 - (ph - 0.4) / 0.6; return -1.2 * T * f })
    const r = assessedProfiles(frames, 0, 'left', 1, W, H, 0.5, cycles, loose)
    expect(r.boat.source).toBe('hull')
    const q = r.profiles[2]!.quality!
    expect(q.hullChecks).toContain('slideShort')
    // het heupgemiddelde-kader haalt alle controles: de slag wordt daaruit genomen
    expect(q.source).toBe('hipMean')
    expect(q.reliable).toBe(true)
  })
  it('hull faalt en het heupgemiddelde ook (te kleine beweging): slag onzeker, gefaalde controles blijven zichtbaar', () => {
    const frames = mk(() => 0, 0.3)
    const q = assessedProfiles(frames, 0, 'left', 1, W, H, 0.5, cycles, loose).profiles[2]!.quality!
    expect(q.source).toBe('hull')
    expect(q.reliable).toBe(false)
    expect(q.checks).toContain('slideShort')
  })
  it('romp fout maar het getikte bootpunt goed: de slag komt uit het voetenbord (bron tap), betrouwbaar', () => {
    // romp lockt op het lichaam (beweegt mee met de heup), het getikte punt staat stil in de boot
    const hullBad = (t: number) => { const ph = (t % 2.4) / 2.4; const f = ph < 0.4 ? ph / 0.4 : 1 - (ph - 0.4) / 0.6; return -1.2 * T * f }
    const frames = mk(hullBad, 1.2, () => 0)
    const r = assessedProfiles(frames, 0, 'left', 1, W, H, 0.5, cycles, loose, undefined, undefined, { x: 600, y: 500 })
    expect(r.boat.source).toBe('hull')
    expect(r.tapBoat?.source).toBe('tap')
    const q = r.profiles[3]!.quality!
    expect(q.hullChecks).toContain('slideShort')
    expect(q.source).toBe('tap')
    expect(q.reliable).toBe(true)
    expect(q.checks).toEqual([])
    // zonder het getikte punt blijft alleen het heupgemiddelde als terugval
    const without = assessedProfiles(frames.map((f) => ({ ...f, tap: undefined })), 0, 'left', 1, W, H, 0.5, cycles, loose)
    expect(without.tapBoat).toBeNull()
    expect(without.profiles[3]!.quality!.source).toBe('hipMean')
  })
  it('romp goed: het getikte punt telt niet mee (prioriteit romp), ook als het punt iets anders zegt', () => {
    const frames = mk(() => 0, 1.2, () => 5)
    const q = assessedProfiles(frames, 0, 'left', 1, W, H, 0.5, cycles, loose).profiles[3]!.quality!
    expect(q.source).toBe('hull')
    expect(q.reliable).toBe(true)
  })
  it('betrouwbaar hull-kader (de boot beweegt niet): slagen blijven hull en betrouwbaar', () => {
    const frames = mk(() => 0)
    const r = assessedProfiles(frames, 0, 'left', 1, W, H, 0.5, cycles, loose)
    const q = r.profiles[3]!.quality!
    expect(q.hullChecks, JSON.stringify(q)).toEqual([])
    expect(q.source).toBe('hull')
    expect(q.reliable).toBe(true)
    expect(q.hullChecks).toEqual([])
  })
})
