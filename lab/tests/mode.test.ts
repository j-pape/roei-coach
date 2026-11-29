import { describe, expect, it } from 'vitest'
import { slidingMean } from '../src/analysis/geometry'
import { smoothFrames } from '../src/analysis/oneEuro'
import { paramsForMode } from '../src/analysis/mode'
import { DEFAULT_PARAMS, type RawFrame } from '../src/analysis/types'

describe('slidingMean (heupgemiddelde)', () => {
  const times = Array.from({ length: 100 }, (_, i) => i / 10) // 10 Hz, 10 s
  // periodiek signaal met periode 2,4 s: een volledig venster middelt het weg
  const vals = times.map((t) => Math.sin((2 * Math.PI * t) / 2.4))

  it('zonder randverschuiving: gelijk aan het klassieke venster dat aan de randen korter wordt', () => {
    const m = slidingMean(times, vals, 2.4, false)
    // midden van de clip: volledig venster, gemiddelde ~ 0
    expect(Math.abs(m[50]!)).toBeLessThan(0.05)
    // aan de rand: halve periode, sterk vertekend
    expect(Math.abs(m[0]!)).toBeGreaterThan(0.3)
  })

  it('met randverschuiving: ook aan de randen een volledige periode, dus geen vertekening', () => {
    const m = slidingMean(times, vals, 2.4, true)
    for (const k of [0, 3, 10, 50, 90, 97, 99]) expect(Math.abs(m[k]!)).toBeLessThan(0.06)
  })

  it('midden van de clip is in beide varianten identiek', () => {
    const a = slidingMean(times, vals, 2.4, false)
    const b = slidingMean(times, vals, 2.4, true)
    for (let k = 15; k < 85; k++) expect(b[k]).toBeCloseTo(a[k]!, 12)
  })

  it('kortere clip dan het venster: gemiddelde over alles, geen crash', () => {
    const m = slidingMean([0, 0.5, 1], [1, 2, 3], 2.4, true)
    expect(m).toEqual([2, 2, 2])
  })
})

describe('zero-phase One Euro (offline)', () => {
  const fps = 30
  const mk = (): RawFrame[] =>
    Array.from({ length: 150 }, (_, i) => {
      const t = i / fps
      const x = 0.5 + 0.1 * Math.sin(2 * Math.PI * 0.4 * t) // 0,4 Hz heupbeweging
      const pose = Array.from({ length: 33 }, () => [x, 0.5, 0, 1] as [number, number, number, number])
      return { index: i, timeSec: t, persons: [pose] }
    })
  const lag = (frames: ReturnType<typeof smoothFrames>) => {
    // verschuiving (frames) waarmee het gefilterde signaal het best bij het ruwe past
    let best = 0, bestErr = Infinity
    for (let s = -4; s <= 4; s++) {
      let err = 0, n = 0
      for (let i = 30; i < 120; i++) { err += (frames[i]!.persons[0]!.smoothed[0]![0] - frames[i + s]!.persons[0]!.raw[0]![0]) ** 2; n++ }
      if (err / n < bestErr) { bestErr = err / n; best = s }
    }
    return best
  }
  it('geeft geen vertraging, ook niet bij een snelle beweging (voorwaarts filter loopt achter)', () => {
    const raw = mk()
    const fwd = smoothFrames(raw, { ...DEFAULT_PARAMS.smoothing, minCutoffHz: 0.6, beta: 0 })
    const zp = smoothFrames(raw, { ...DEFAULT_PARAMS.smoothing, minCutoffHz: 0.6, beta: 0, twoPass: true })
    expect(lag(fwd)).toBeLessThan(0) // het gefilterde signaal loopt achter op het ruwe
    expect(lag(zp)).toBe(0)
  })
  it('de standaardparameters zijn causaal (twoPass staat uit); live en offline verschillen alleen in de vlaggen', () => {
    expect(DEFAULT_PARAMS.smoothing.twoPass).toBeUndefined()
    const live = paramsForMode('live')
    const off = paramsForMode('offline')
    expect(live.analysis.smoothing.twoPass).toBe(false)
    expect(off.analysis.smoothing.twoPass).toBe(false) // zero-phase is beschikbaar maar niet standaard (zie mode.ts)
    expect(live.legs.edgeShift).toBe(false)
    expect(off.legs.edgeShift && off.segments.edgeShift && off.boat.edgeShift).toBe(true)
  })
})
