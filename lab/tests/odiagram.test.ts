import { describe, expect, it } from 'vitest'
import {
  selectStrokes, strokeKpis, strokeOdiagram, turningCycle, BEST_STROKE_COUNT, type Cycle, type SegmentSeries, type StrokeCandidate,
} from '../src/analysis'

const FPS = 30
const D = 1.0, R = 1.5, PER = D + R

/** Handvat: sinus in de drive, -sinus in de recover (sluit de lus); benen/rug/armen 50/30/20%. De drive begint op k*PER. */
function synth(cycles: number): { series: SegmentSeries; cycles: Cycle[] } {
  const n = Math.round(PER * cycles * FPS)
  const times = Array.from({ length: n }, (_, i) => i / FPS)
  const v = (t: number) => { const u = t % PER; return u < D ? Math.sin((Math.PI * u) / D) : (-D / R) * Math.sin((Math.PI * (u - D)) / R) }
  const handle = times.map(v)
  const part = (f: number) => handle.map((h) => h * f)
  const cs: Cycle[] = []
  for (let k = 0; k < cycles - 1; k++) cs.push({ catchSec: k * PER, finishSec: k * PER + D, nextCatchSec: (k + 1) * PER })
  return { series: { times, legs: part(0.5), trunk: part(0.3), arms: part(0.2), handle, torsoPx: 60, armsDerived: times.map(() => false) }, cycles: cs }
}

describe('keerpunten van het handvat', () => {
  const { series, cycles } = synth(5)
  it('vindt de keerpunten als het venster te laat of te vroeg ligt', () => {
    for (const shift of [-0.3, -0.15, 0, 0.2, 0.35]) {
      const cy = cycles[2]!
      const t = turningCycle(series, { catchSec: cy.catchSec + shift, finishSec: cy.finishSec + shift, nextCatchSec: cy.nextCatchSec + shift })!
      expect(t).not.toBeNull()
      expect(Math.abs(t.catchSec - cy.catchSec)).toBeLessThan(0.04)
      expect(Math.abs(t.finishSec - cy.finishSec)).toBeLessThan(0.04)
      expect(Math.abs(t.nextCatchSec - cy.nextCatchSec)).toBeLessThan(0.04)
    }
  })
  it('O-diagram begint en eindigt op ~0 ook bij een verschoven venster (het gewone venster niet)', () => {
    const cy = cycles[2]!
    const late = { catchSec: cy.catchSec + 0.3, finishSec: cy.finishSec + 0.3, nextCatchSec: cy.nextCatchSec + 0.3 }
    const plain = strokeKpis(series, late).odiagram!
    expect(plain.drive.handle[0]!).toBeGreaterThan(0.5)
    const turn = strokeOdiagram(series, late)
    expect(turn.result.valid).toBe(true)
    const h = turn.result.odiagram!.drive.handle
    expect(Math.abs(h[0]!)).toBeLessThan(0.1)
    expect(Math.abs(h[100]!)).toBeLessThan(0.1)
  })
  it('tijdkentallen op het gecalibreerde venster, handvatkentallen op de keerpunten', () => {
    const cy = cycles[2]!
    const cal = { catchSec: cy.catchSec + 0.2, finishSec: cy.finishSec + 0.1, nextCatchSec: cy.nextCatchSec + 0.2 } // gecalibreerd venster ligt iets naast de keerpunten
    const r = strokeOdiagram(series, cal).result
    expect(r.valid).toBe(true)
    expect(r.kpis.driveSec!).toBeCloseTo(0.9, 9)
    expect(r.kpis.recoverSec!).toBeCloseTo(1.6, 9)
    expect(r.kpis.spm!).toBeCloseTo(60 / 2.5, 9)
    expect(r.kpis.rhythm!).toBeCloseTo((1.6 / 0.9) * 100, 9)
    expect(r.kpis.length!).toBeCloseTo((2 * D) / Math.PI, 1) // de volledige haal tussen de keerpunten
  })
  it('geen keerpunt aan de rand van het venster of buiten de data', () => {
    const cy = cycles[2]!
    // venster 0,5 s te ver: het extreem ligt aan de rand van het zoekvenster
    expect(turningCycle(series, { catchSec: cy.catchSec + 0.6, finishSec: cy.finishSec + 0.6, nextCatchSec: cy.nextCatchSec + 0.6 })).toBeNull()
    expect(turningCycle(series, cycles[0]!)).toBeNull() // catch op t = 0: venster buiten de data
    expect(strokeOdiagram(series, cycles[0]!).result.reason).toBe('turning')
  })
})

describe('keuze van de beste halen', () => {
  const prof = (scale: number, shift = 0) => Array.from({ length: 101 }, (_, i) => scale * Math.sin((Math.PI * Math.min(100, Math.max(0, i + shift))) / 100))
  const cand = (index: number, over: Partial<StrokeCandidate> = {}): StrokeCandidate => ({ index, eligible: true, handle: prof(1), driveSec: 0.9, length: 2.5, ...over })
  it('neemt de vijf meest consistente en laat uitschieters weg', () => {
    const list = [cand(0, { handle: prof(1.6) }), cand(1), cand(2, { handle: prof(1.02) }), cand(3, { driveSec: 1.5 }), cand(4, { handle: prof(0.98) }), cand(5, { length: 1.2 }), cand(6, { handle: prof(1.01) }), cand(7, { handle: prof(0.99) })]
    const s = selectStrokes(list)
    expect(s.indices).toEqual([1, 2, 4, 6, 7])
    expect(s.auto).toBe(true)
    expect(s.eligibleIndices).toHaveLength(8)
    expect(BEST_STROKE_COUNT).toBe(5)
  })
  it('slaat niet-geschikte halen over en neemt er minder als er minder zijn', () => {
    const s = selectStrokes([cand(0, { eligible: false }), cand(1), cand(2), cand(3, { eligible: false, handle: prof(1) })])
    expect(s.indices).toEqual([1, 2])
    expect(selectStrokes([]).indices).toEqual([])
  })
  it('handmatige keuze: alleen geschikte halen, auto = false; de automatische keuze blijft beschikbaar', () => {
    const list = Array.from({ length: 7 }, (_, i) => cand(i, { handle: prof(1 + 0.01 * i) })).concat([cand(7, { eligible: false })])
    const s = selectStrokes(list, [6, 5, 7, 99, 6])
    expect(s.indices).toEqual([5, 6])
    expect(s.auto).toBe(false)
    expect(s.autoIndices).toHaveLength(5)
    expect(selectStrokes(list, []).indices).toEqual([])
  })
  it('is deterministisch bij gelijke scores (laagste index wint)', () => {
    const list = Array.from({ length: 8 }, (_, i) => cand(i))
    expect(selectStrokes(list).indices).toEqual([0, 1, 2, 3, 4])
  })
})
