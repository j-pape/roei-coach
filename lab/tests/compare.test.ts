import { describe, expect, it } from 'vitest'
import { compareWithReference } from '../src/analysis/compare'
import { detectStrokes } from '../src/analysis/strokes'
import { DEFAULT_PARAMS, type Annotation } from '../src/analysis/types'
import { catchTimes, makeHandSignal } from './helpers/synthetic'

describe('vergelijking met referentie', () => {
  const { times, values } = makeHandSignal({ spm: 24, durationSec: 20 })
  const detected = detectStrokes(times, values, DEFAULT_PARAMS.strokes)

  it('geeft verschillen in ms en SPM-fout voor perfecte referenties dicht bij nul', () => {
    const ref: Annotation[] = catchTimes(24, 20)
      .slice(1, 6)
      .map((t) => ({ type: 'catch', timeSec: t }))
    const c = compareWithReference(detected, ref)
    expect(c.matches).toHaveLength(5)
    expect(c.missedReference).toHaveLength(0)
    for (const m of c.matches) expect(Math.abs(m.diffMs)).toBeLessThan(40)
    expect(c.spm).toHaveLength(4)
    expect(c.meanAbsSpmError).toBeLessThan(0.5)
  })

  it('markeert een referentie zonder detectie in de buurt als gemist', () => {
    const c = compareWithReference(detected, [{ type: 'catch', timeSec: 1.4 }])
    expect(c.missedReference).toHaveLength(1)
    expect(c.matches).toHaveLength(0)
  })

  it('koppelt elke detectie hooguit één keer', () => {
    const t = detected.catches[3]!.timeSec
    const c = compareWithReference(detected, [
      { type: 'catch', timeSec: t },
      { type: 'catch', timeSec: t + 0.05 },
    ])
    expect(c.matches).toHaveLength(1)
    expect(c.missedReference).toHaveLength(1)
  })

  it('telt extra detecties zonder referentie', () => {
    const c = compareWithReference(detected, [])
    expect(c.extraDetectedCount).toBe(detected.catches.length + detected.finishes.length)
    expect(c.meanAbsSpmError).toBeNull()
  })
})
