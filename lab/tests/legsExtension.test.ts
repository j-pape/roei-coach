import { describe, expect, it } from 'vitest'
import { DEFAULT_LEGS_EXT, cutLegs, legsExtension, strokeKpis, type Cycle, type SegmentSeries } from '../src/analysis'

const FPS = 30
const per = 2.5, D = 1.0
const AMP = { legs: 0.5, trunk: 0.3, arms: 0.2 }

/** Reeks als in strokeMetrics.test.ts (sin in de drive, -sin in de recover), met een afstand heup-enkel die groeit tot `plateau` (s in de drive) en dan vlak is. */
function make(cycles: number, reachOf: (u: number) => number | null | undefined): { series: SegmentSeries; cycles: Cycle[] } {
  const n = Math.round(per * cycles * FPS)
  const times = Array.from({ length: n }, (_, i) => i / FPS)
  const v = (s: 'legs' | 'trunk' | 'arms', t: number) => {
    const u = t % per
    return u < D ? AMP[s] * Math.sin((Math.PI * u) / D) : ((-AMP[s] * D) / (per - D)) * Math.sin((Math.PI * (u - D)) / (per - D))
  }
  const legs = times.map((t) => v('legs', t)), trunk = times.map((t) => v('trunk', t)), arms = times.map((t) => v('arms', t))
  const handle = times.map((_, i) => legs[i]! + trunk[i]! + arms[i]!)
  const reach = reachOf === undefined ? undefined : times.map((t) => reachOf(t % per) ?? null)
  const cs: Cycle[] = []
  for (let k = 0; k < cycles - 1; k++) cs.push({ catchSec: k * per, finishSec: k * per + D, nextCatchSec: (k + 1) * per })
  return { series: { times, legs, trunk, arms, handle, torsoPx: 60, armsDerived: times.map(() => false), reach }, cycles: cs }
}
// afstand 1,0 -> 1,6 T in 0,6 s en dan vlak (met een beetje ruis); in de recover weer terug
const ramp = (u: number) => (u <= 0.6 ? 1.0 + u : 1.6 + 0.005 * Math.sin(40 * u))

describe('legsExtension (strekmoment)', () => {
  const { series } = make(3, ramp)
  it('vindt het begin van het plateau (eerste moment binnen 0,05 T van het maximum)', () => {
    const e = legsExtension(series, per, per + D)
    expect(e.uncertain).toBe(false)
    // 5-puntsgemiddelde: de groei is 1 T/s, dus 0,05 T onder het maximum is ca. 0,05 s voor het einde van de groei
    expect(e.sec! - per).toBeGreaterThan(0.5)
    expect(e.sec! - per).toBeLessThan(0.62)
  })
  it('een plateau dat later begint geeft een later moment', () => {
    const late = make(3, (u) => (u <= 0.8 ? 1.0 + 0.75 * u : 1.6))
    const e = legsExtension(late.series, per, per + D)
    expect(e.sec! - per).toBeGreaterThan(0.7)
  })
  it('terugval (≈) zonder reach, met te weinig geldige punten, zonder groei of met een onmogelijk lang been', () => {
    expect(legsExtension(make(3, undefined as never).series, per, per + D)).toEqual({ sec: null, uncertain: true })
    expect(legsExtension(make(3, (u) => (u < 0.1 ? 1.2 : null)).series, per, per + D)).toEqual({ sec: null, uncertain: true })
    expect(legsExtension(make(3, () => 1.4).series, per, per + D)).toEqual({ sec: null, uncertain: true })
    expect(legsExtension(make(3, (u) => (u <= 0.6 ? 1.4 + u : 2.0)).series, per, per + D)).toEqual({ sec: null, uncertain: true })
    expect(DEFAULT_LEGS_EXT.maxReachT).toBeLessThan(2)
  })
})

describe('cutLegs', () => {
  const times = Array.from({ length: 10 }, (_, i) => i)
  const legs = [0, 1, 2, 2, 2, 1, 0.5, -0.5, -1, -1]
  it('zonder strekmoment ongewijzigd', () => {
    const c = cutLegs(times, legs, null, 4)
    expect(c.legs).toEqual(legs)
    expect(c.rest.every((x) => x === 0)).toBe(true)
  })
  it('vanaf het strekmoment tot de finish 0, en na de finish zolang de benen nog positief zijn; legs + rest = origineel', () => {
    const c = cutLegs(times, legs, 2, 4)
    expect(c.legs).toEqual([0, 1, 0, 0, 0, 0, 0, -0.5, -1, -1])
    c.legs.forEach((v, i) => expect(v! + c.rest[i]!).toBeCloseTo(legs[i]!, 12))
  })
  it('na het einde van de haal ongewijzigd', () => {
    const c = cutLegs(times, legs, 2, 4, 6)
    expect(c.legs.slice(6)).toEqual(legs.slice(6))
  })
})

describe('strokeKpis met strekmoment', () => {
  const { series, cycles } = make(4, ramp)
  const r = strokeKpis(series, cycles[1]!)
  const k = r.kpis
  it('benen na het strekmoment 0, rest vult aan tot het handvat (som = handvat)', () => {
    expect(r.valid).toBe(true)
    const o = r.odiagram!
    for (const side of [o.drive, o.recovery]) side.handle.forEach((h, i) => { if (h !== null) expect(side.legs[i]! + side.trunk[i]! + side.arms[i]! + side.rest[i]!).toBeCloseTo(h, 9) })
    expect(Math.max(...o.drive.legs.slice(90).map((x) => Math.abs(x!)))).toBeLessThan(1e-9)
    expect(Math.max(...o.drive.rest.slice(90).map((x) => Math.abs(x!)))).toBeGreaterThan(0.1)
  })
  it('aandelen over benen (tot het strekmoment), rug en armen tellen op tot 100; niet toegewezen apart', () => {
    expect(k.shareLegs! + k.shareTrunk! + k.shareArms!).toBeCloseTo(100, 9)
    expect(k.shareLegs!).toBeLessThan(50)
    expect(k.restShare!).toBeGreaterThan(5)
    expect(k.legsExtPct!).toBeGreaterThan(50)
    expect(k.legsExtPct!).toBeLessThan(65)
  })
  it('terugval zonder reach: oude uitkomst (50/30/20), geen strekmoment, niets niet-toegewezen', () => {
    const fb = make(4, undefined as never)
    const q = strokeKpis(fb.series, fb.cycles[1]!).kpis
    expect(q.shareLegs!).toBeCloseTo(50, 1)
    expect(q.legsExtPct).toBeNull()
    expect(q.restShare!).toBeCloseTo(0, 9)
  })
})
