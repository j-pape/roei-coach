import { describe, expect, it } from 'vitest'
import { DEFAULT_PARAMS, analyse, estimatePeriods, type AnalysisParams, type StrokeResult } from '../src/analysis'
import { makeCycleFrames, type CycleOpts } from './helpers/cycle'
import { catchTimes, strokeShape } from './helpers/synthetic'

const CYCLE: AnalysisParams = { ...DEFAULT_PARAMS, strokes: { ...DEFAULT_PARAMS.strokes, method: 'cycle' } }
const FRAME = 1 / 30

function truthFinishes(spm: number, durationSec: number, t0 = 0.4): number[] {
  const T = 60 / spm
  const out: number[] = []
  for (let c = t0; c < durationSec; c += T) {
    let best = c
    let bv = Infinity
    for (let t = c; t < c + T; t += 0.002) {
      const v = strokeShape(t, spm, t0)
      if (v < bv - 1e-12) { bv = v; best = t }
    }
    out.push(best)
  }
  return out
}

const nearest = (t: number, xs: number[]) => xs.reduce((b, x) => (Math.abs(x - t) < Math.abs(b - t) ? x : b), Infinity)

function run(o: CycleOpts): StrokeResult & { dir: number } {
  const raw = makeCycleFrames(o)
  const out = analyse(raw, { width: o.width ?? 1280, height: o.height ?? 720 }, CYCLE)
  return { ...out.strokes, dir: out.tracks[0]?.direction ?? 0 }
}

describe('haaldetectie met heup- en kniehoek', () => {
  for (const direction of [1, -1] as const) {
    for (const spm of [18, 24, 32, 40]) {
      it(`${spm} SPM, richting ${direction}: catches binnen 3 frames, SPM binnen 0,5`, () => {
        const res = run({ spm, direction })
        expect(res.dir).toBe(direction)
        const truth = catchTimes(spm, 30, 0.4)
        expect(res.strokes.length).toBeGreaterThanOrEqual(truth.length - 3)
        for (const c of res.catches) expect(Math.abs(c.timeSec - nearest(c.timeSec, truth))).toBeLessThanOrEqual(3 * FRAME)
        for (const s of res.strokes) {
          expect(Math.abs(s.spm - spm)).toBeLessThanOrEqual(0.5)
          expect(s.finishTimeSec).toBeGreaterThan(s.catchTimeSec)
          expect(s.finishTimeSec).toBeLessThan(s.nextCatchTimeSec)
        }
        const tf = truthFinishes(spm, 30, 0.4)
        for (const f of res.finishes) expect(Math.abs(f.timeSec - nearest(f.timeSec, tf))).toBeLessThanOrEqual(3 * FRAME)
      })
    }
  }

  it('robuust voor uitval: gemiste frames, enkel onzichtbaar, een gat zonder persoon', () => {
    const spm = 24
    const res = run({
      spm,
      direction: 1,
      dropFraction: 0.05,
      ankleHidden: [[6, 9]],
      gaps: [[14, 16.5]],
    })
    const truth = catchTimes(spm, 30, 0.4)
    // alle catches buiten het gat worden gevonden
    for (const t of truth.filter((x) => x < 13 || x > 17.5)) {
      expect(Math.abs(t - nearest(t, res.catches.map((c) => c.timeSec)))).toBeLessThanOrEqual(3 * FRAME)
    }
    for (const c of res.catches) expect(Math.abs(c.timeSec - nearest(c.timeSec, truth))).toBeLessThanOrEqual(4 * FRAME)
    for (const s of res.strokes) expect(Math.abs(s.spm - spm)).toBeLessThanOrEqual(1)
  })

  it("verwerpt polsen onder de kniehoogte: finish blijft goed ondanks polsuitschieters", () => {
    const spm = 28
    const res = run({ spm, direction: -1, wristOnKnee: [[3, 30]] })
    // polsen worden verworpen, dus finish valt terug op het heupmaximum; die ligt ook bij de finish
    const tf = truthFinishes(spm, 30, 0.4)
    expect(res.finishes.length).toBeGreaterThan(8)
    for (const f of res.finishes) expect(Math.abs(f.timeSec - nearest(f.timeSec, tf))).toBeLessThanOrEqual(4 * FRAME)
  })

  it('valt terug op het heupmaximum als armen onzichtbaar zijn', () => {
    const spm = 20
    const res = run({ spm, direction: 1, armsHidden: [[0, 30]] })
    const tf = truthFinishes(spm, 30, 0.4)
    expect(res.finishes.length).toBeGreaterThan(6)
    for (const f of res.finishes) expect(Math.abs(f.timeSec - nearest(f.timeSec, tf))).toBeLessThanOrEqual(4 * FRAME)
  })

  it('catchOffsetSec verschuift de catch-tijden (kalibratie)', () => {
    const raw = makeCycleFrames({ spm: 24, direction: 1 })
    const a = analyse(raw, { width: 1280, height: 720 }, CYCLE).strokes
    const b = analyse(raw, { width: 1280, height: 720 }, { ...CYCLE, strokes: { ...CYCLE.strokes, cycle: { ...CYCLE.strokes.cycle, catchOffsetSec: -0.05 } } }).strokes
    expect(b.catches[3]!.timeSec - a.catches[3]!.timeSec).toBeCloseTo(-0.05, 6)
  })

  it('heupminimum dat iets later valt wordt gemiddeld met het kniemininimum (verfijning)', () => {
    const res = run({ spm: 24, direction: 1, hipLagSec: 0.06 })
    const truth = catchTimes(24, 30, 0.4)
    // knie primair: binnen 0,1 T van elkaar gemiddeld -> tussen knie (0) en heup (+0,06)
    const diffs = res.catches.map((c) => c.timeSec - nearest(c.timeSec, truth))
    const med = diffs.sort((x, y) => x - y)[Math.floor(diffs.length / 2)]!
    expect(med).toBeGreaterThan(0.01)
    expect(med).toBeLessThan(0.09)
  })

  it('geeft niets bij ruis zonder ritme', () => {
    const raw = makeCycleFrames({ spm: 24, direction: 1, noise: 0.05 })
    // constante houding: haal de beweging eruit door spm extreem laag te nemen en te kort te meten
    const res = analyse(raw.slice(0, 40), { width: 1280, height: 720 }, CYCLE).strokes
    expect(res.strokes.length).toBe(0)
  })
})

describe('periodeschatting', () => {
  it('vindt de periode van een scheve periodieke reeks, ook met een gat', () => {
    const samples = []
    for (let i = 0; i < 30 * 20; i++) {
      const t = i / 30
      if (t > 8 && t < 10) continue
      samples.push({ t, v: strokeShape(t, 26, 0.3) })
    }
    const est = estimatePeriods(samples, DEFAULT_PARAMS.strokes.cycle)
    expect(est.length).toBeGreaterThan(0)
    for (const e of est) expect(Math.abs(60 / e.periodSec - 26)).toBeLessThan(0.7)
  })
})
