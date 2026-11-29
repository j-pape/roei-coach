import { describe, expect, it } from 'vitest'
import { applyRobustTempo, TEMPO_TOLERANCE } from '../src/analysis/tempo'
import { assembleStrokes } from '../src/analysis/strokes'
import { analyse } from '../src/analysis/pipeline'
import { DEFAULT_PARAMS } from '../src/analysis/types'
import { makeRowerFrames } from './helpers/synthetic'
import type { PeriodEstimate } from '../src/analysis/cycle'
import type { Stroke, StrokeEvent } from '../src/analysis/types'

function strokesFromCatches(catches: number[]): Stroke[] {
  const c: StrokeEvent[] = catches.map((t) => ({ timeSec: t, value: 1 }))
  const f: StrokeEvent[] = catches.slice(0, -1).map((t, i) => ({ timeSec: (t + catches[i + 1]!) / 2 - 0.3, value: 0 }))
  return assembleStrokes(c, f, DEFAULT_PARAMS.strokes)
}
// periode 2,5 s (24 SPM) overal
const periods: PeriodEstimate[] = [
  { timeSec: 0, periodSec: 2.5, autocorr: 0.9 },
  { timeSec: 30, periodSec: 2.5, autocorr: 0.9 },
]

describe('robuuste SPM (catch-interval met terugval op periode)', () => {
  it('houdt een haal binnen de tolerantie en vervangt een afwijkende', () => {
    // catch-intervallen 2,9 s (20,7 SPM, -14%), 2,5 s (24, ok), 2,3 s (26,1, +8,7%), 2,6 s (23,1, ok)
    const s = strokesFromCatches([0, 2.9, 5.4, 7.7, 10.3])
    const r = applyRobustTempo(s, periods, 3)
    expect(r.map((x) => x.tempoEstimated)).toEqual([true, false, true, false])
    expect(r[0]!.spmRobust).toBeCloseTo(24, 6)
    expect(r[1]!.spmRobust).toBeCloseTo(60 / 2.5, 6)
    expect(r[2]!.spmRobust).toBeCloseTo(24, 6)
    expect(r[3]!.spmRobust).toBeCloseTo(60 / 2.6, 6)
    expect(r[0]!.spm).toBeCloseTo(60 / 2.9, 6) // het origineel blijft bewaard
  })

  it('tolerantie van 8% als grens', () => {
    expect(TEMPO_TOLERANCE).toBe(0.08)
    const within = strokesFromCatches([0, 60 / (24 * 1.079)]) // 7,9% te snel
    expect(applyRobustTempo(within, periods, 3)[0]!.tempoEstimated).toBe(false)
    const outside = strokesFromCatches([0, 60 / (24 * 1.09)])
    expect(applyRobustTempo(outside, periods, 3)[0]!.tempoEstimated).toBe(true)
  })

  it('zonder periodeschatting blijft alles zoals het was', () => {
    const s = strokesFromCatches([0, 2.9, 5.4])
    const r = applyRobustTempo(s, [], 3)
    expect(r.every((x) => !x.tempoEstimated && x.spmRobust === x.spm && x.rollingSpmRobust === x.rollingSpm)).toBe(true)
  })

  it('voortschrijdende SPM middelt over de robuuste duur en breekt bij een gat in de keten', () => {
    const s = strokesFromCatches([0, 2.5, 5.0, 7.5])
    const r = applyRobustTempo(s, periods, 3)
    for (const x of r) expect(x.rollingSpmRobust).toBeCloseTo(24, 6)
    // een gat: tweede reeks begint bij 20 s
    const gap = [...strokesFromCatches([0, 2.5]), ...strokesFromCatches([20, 22.5])]
    const rg = applyRobustTempo(gap, periods, 3)
    expect(rg[1]!.rollingSpmRobust).toBeCloseTo(24, 6)
  })

  it('pijplijn op een synthetische roeier: schone invoer geeft spmRobust gelijk aan spm', () => {
    const raw = makeRowerFrames({ spm: 24, durationSec: 30, fps: 30, seed: 1, direction: 1 })
    const res = analyse(raw, { width: 1280, height: 720 }, { ...DEFAULT_PARAMS, strokes: { ...DEFAULT_PARAMS.strokes, method: 'hand' } })
    expect(res.strokes.strokes.length).toBeGreaterThan(5)
    for (const s of res.strokes.strokes) {
      expect(typeof s.tempoEstimated).toBe('boolean')
      expect(Math.abs(s.spmRobust - 24)).toBeLessThanOrEqual(0.5)
    }
  })
})
