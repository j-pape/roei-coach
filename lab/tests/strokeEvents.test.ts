import { describe, expect, it } from 'vitest'
import { analyse } from '../src/analysis/pipeline'
import { refineStrokeEvents } from '../src/analysis/strokeEvents'
import { assembleStrokes } from '../src/analysis/strokes'
import { DEFAULT_PARAMS, type StrokeEvent, type StrokeResult } from '../src/analysis/types'
import { makeRowerFrames } from './helpers/synthetic'

const FPS = 30
const sigmoid = (x: number) => 1 / (1 + Math.exp(-x))
const ev = (t: number): StrokeEvent => ({ timeSec: t, value: 0 })

/** Handhoogte: omhoog bij het blad erin (catch), omlaag bij het blad eruit (finish), met geleidelijke flanken (~0,12 s). */
function handHeight(catchesAt: number[], finishesAt: number[], times: number[]): number[] {
  return times.map((t) => {
    let h = 0
    for (const c of catchesAt) h += 0.4 * sigmoid((t - c) / 0.04)
    for (const f of finishesAt) h -= 0.4 * sigmoid((t - f) / 0.04)
    return h
  })
}

describe('catch en finish uit de handhoogte (strokeEvents)', () => {
  const T = 2.4
  const trueC = [2, 2 + T, 2 + 2 * T, 2 + 3 * T, 2 + 4 * T]
  const trueF = trueC.map((c) => c + 0.8)
  const times = Array.from({ length: 16 * FPS }, (_, i) => i / FPS)
  const hh = handHeight(trueC, trueF, times)

  it('zet catch en finish op de grootste stijg- en daalsnelheid, ook als de handpositie-extrema 250 ms te laat liggen', () => {
    const anchors: StrokeResult = { catches: trueC.map((c) => ev(c + 0.25)), finishes: trueF.map((f) => ev(f + 0.27)), strokes: [] }
    const res = refineStrokeEvents(times, hh, anchors, DEFAULT_PARAMS.strokes)
    expect(res.catches).toHaveLength(trueC.length)
    expect(res.finishes).toHaveLength(trueF.length)
    res.catches.forEach((c, i) => expect(Math.abs(c.timeSec - trueC[i]!)).toBeLessThan(0.034))
    res.finishes.forEach((f, i) => expect(Math.abs(f.timeSec - trueF[i]!)).toBeLessThan(0.034))
    // de halen zijn opnieuw samengesteld uit de nieuwe events: drive 0,8 s, recover 1,6 s
    expect(res.strokes).toHaveLength(trueC.length - 1)
    for (const s of res.strokes) {
      expect(s.driveDurationSec).toBeCloseTo(0.8, 1)
      expect(s.recoveryDurationSec).toBeCloseTo(1.6, 1)
      expect(s.spm).toBeCloseTo(25, 0)
    }
  })

  it('laat de events ongemoeid zonder handhoogte (alles null)', () => {
    const catches = trueC.map((c) => ev(c + 0.25))
    const finishes = trueF.map((f) => ev(f + 0.27))
    const anchors: StrokeResult = { catches, finishes, strokes: assembleStrokes(catches, finishes, DEFAULT_PARAMS.strokes) }
    const res = refineStrokeEvents(times, times.map(() => null), anchors, DEFAULT_PARAMS.strokes)
    expect(res).toBe(anchors)
  })

  it('valt per event terug op het anker als de volgorde catch < finish < catch zou breken', () => {
    // de daling bij 4,7 s ligt vóór de stijging bij 4,95 s, maar na de finish-anker-venster-start: verfijnen zou de finish vóór de catch zetten
    const h = handHeight([4.95], [4.7], times)
    const anchors: StrokeResult = { catches: [ev(5.0)], finishes: [ev(5.2)], strokes: [] }
    const res = refineStrokeEvents(times, h, anchors, DEFAULT_PARAMS.strokes)
    expect(res.finishes[0]!.timeSec).toBeGreaterThan(res.catches[0]!.timeSec)
  })
})

describe('strokes.eventDefinition in de analyse', () => {
  const raw = makeRowerFrames({ spm: 24, direction: 1, durationSec: 20 })
  const size = { width: 1280, height: 720 }

  it('standaard (hand) en expliciet hand geven hetzelfde resultaat', () => {
    const a = analyse(raw, size, DEFAULT_PARAMS)
    const b = analyse(raw, size, { ...DEFAULT_PARAMS, strokes: { ...DEFAULT_PARAMS.strokes, eventDefinition: 'hand' } })
    expect(b.strokes).toEqual(a.strokes)
  })

  it('blade: even veel halen, events in de juiste volgorde, tempo ongewijzigd', () => {
    const a = analyse(raw, size, DEFAULT_PARAMS)
    const b = analyse(raw, size, { ...DEFAULT_PARAMS, strokes: { ...DEFAULT_PARAMS.strokes, eventDefinition: 'blade' } })
    expect(a.strokes.strokes.length).toBeGreaterThan(5)
    expect(b.strokes.strokes.length).toBeGreaterThanOrEqual(a.strokes.strokes.length - 1)
    for (const s of b.strokes.strokes) {
      expect(s.finishTimeSec).toBeGreaterThan(s.catchTimeSec)
      expect(s.nextCatchTimeSec).toBeGreaterThan(s.finishTimeSec)
      expect(s.spm).toBeGreaterThan(22)
      expect(s.spm).toBeLessThan(26)
    }
  })

  it('cycle-methode blijft ongemoeid door de optie', () => {
    const cyc = { ...DEFAULT_PARAMS.strokes, method: 'cycle' as const }
    const a = analyse(raw, size, { ...DEFAULT_PARAMS, strokes: cyc })
    const b = analyse(raw, size, { ...DEFAULT_PARAMS, strokes: { ...cyc, eventDefinition: 'blade' } })
    expect(b.strokes).toEqual(a.strokes)
  })
})
