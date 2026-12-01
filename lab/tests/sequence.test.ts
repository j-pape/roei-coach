import { describe, expect, it } from 'vitest'
import { DEFAULT_SEQUENCE_PARAMS, cycleProfiles, cyclesFromEvents, sequenceChecks, sequenceTiming, segmentSeries, type CycleProfile, type SegmentName } from '../src/analysis'

const POINTS = 201
const CATCH = 10, FINISH = 11, NEXT = 12.5 // drive 1,0 s, recover 1,5 s
const FRAC = (FINISH - CATCH) / (NEXT - CATCH)
const IF = Math.round(FRAC * (POINTS - 1)) // 80

/** Een profiel met opgegeven piektijden (% van drive / recover) en gladde bulten als curves. */
function profile(drivePct: [number | null, number | null, number | null], recPct: [number | null, number | null, number | null], extra: Partial<CycleProfile> = {}): CycleProfile {
  const names: SegmentName[] = ['legs', 'trunk', 'arms']
  const bump = (i: number, centre: number, w: number, sign: number) => sign * Math.exp(-((i - centre) ** 2) / (2 * w * w))
  const curves = names.map((_, k) => {
    const d = drivePct[k], r = recPct[k]
    return Array.from({ length: POINTS }, (_, i) => {
      let v = 0
      if (d !== null) v += bump(i, (d / 100) * IF, 8, 1)
      if (r !== null) v += bump(i, IF + (r / 100) * (POINTS - 1 - IF), 10, -0.6)
      return v
    })
  })
  return {
    strokeIndex: 0, catchSec: CATCH, finishSec: FINISH, nextCatchSec: NEXT, finishFrac: FRAC,
    legs: curves[0]!, trunk: curves[1]!, arms: curves[2]!, rest: curves[0]!.map(() => 0), legsExtSec: null, legsExtUncertain: true,
    peakDrivePct: { legs: drivePct[0], trunk: drivePct[1], arms: drivePct[2] },
    peakRecoveryPct: { legs: recPct[0], trunk: recPct[1], arms: recPct[2] },
    valid: true, armsDerivedFraction: 0,
    quality: { okFraction: 1, nearEvents: true, reliable: true, source: 'hull' },
    ...extra,
  }
}

describe('sequenceTiming', () => {
  it('goede volgorde: ok, ms uit de piekfasen', () => {
    const t = sequenceTiming(profile([25, 50, 75], [80, 50, 20]))
    expect(t.driveMs).toBeCloseTo(1000, 0)
    expect(t.recoveryMs).toBeCloseTo(1500, 0)
    expect(t.drive).toBe('ok')
    expect(t.recovery).toBe('ok')
    expect(t.statement).toBe('firm')
    expect(t.drivePeakMs.legs!).toBeCloseTo(250, 0)
    expect(t.drivePeakMs.trunk!).toBeCloseTo(500, 0)
    expect(t.recoveryPeakMs.arms!).toBeCloseTo(300, 0)
    expect(t.recoveryPeakMs.legs!).toBeCloseTo(1200, 0)
    // start vóór de piek
    expect(t.driveOnsetMs.legs!).toBeLessThan(t.drivePeakMs.legs!)
    expect(t.driveOnsetMs.trunk!).toBeGreaterThan(t.driveOnsetMs.legs!)
    expect(t.recoveryOnsetMs.arms!).toBeLessThan(t.recoveryPeakMs.arms!)
  })
  it('rug opent te vroeg: 80 ms voor de benen', () => {
    const t = sequenceTiming(profile([40, 32, 75], [80, 50, 20]))
    expect(t.drive).toBe('early')
    expect(t.driveFindings).toHaveLength(1)
    expect(t.driveFindings[0]!.kind).toBe('trunkBeforeLegs')
    expect(t.driveFindings[0]!.leadMs).toBeCloseTo(80, 0)
    expect(t.driveFindings[0]!.firm).toBe(false) // 80 ms: alleen "mogelijk" (marge 50, stellig vanaf 100 ms)
  })
  it('armen buigen te vroeg, en beide te vroeg', () => {
    const a = sequenceTiming(profile([40, 60, 30], [80, 50, 20]))
    expect(a.driveFindings.map((f) => f.kind)).toEqual(['armsBeforeLegs'])
    expect(a.driveFindings[0]!.firm).toBe(true) // 100 ms
    const b = sequenceTiming(profile([40, 30, 20], [80, 50, 20]))
    expect(b.driveFindings.map((f) => f.kind)).toEqual(['trunkBeforeLegs', 'armsBeforeLegs'])
  })
  it('een verschil binnen de marge telt niet (maar de ms blijven zichtbaar)', () => {
    const t = sequenceTiming(profile([40, 38, 75], [80, 50, 20])) // 20 ms
    expect(t.drive).toBe('ok')
    expect(t.drivePeakMs.legs! - t.drivePeakMs.trunk!).toBeCloseTo(20, 0)
    expect(sequenceChecks(profile([40, 38, 75], [80, 50, 20])).drive).toBe('trunkEarly') // het oude oordeel kent geen marge
  })
  it('slide te vroeg in de recover', () => {
    const t = sequenceTiming(profile([25, 50, 75], [20, 50, 80]))
    expect(t.recovery).toBe('early')
    expect(t.recoveryFindings.map((f) => f.kind).sort()).toEqual(['legsBeforeArms', 'legsBeforeTrunk'].sort())
    const trunkOnly = sequenceTiming(profile([25, 50, 75], [60, 80, 20]))
    // benen (60%) vóór rug (80%) en vóór armen (20%)? armen zijn vroeger dan de benen: alleen de rug
    expect(trunkOnly.recoveryFindings.map((f) => f.kind)).toEqual(['legsBeforeTrunk'])
    expect(trunkOnly.recoveryFindings[0]!.leadMs).toBeCloseTo(0.2 * t.recoveryMs, 0)
  })
  it('ontbrekende pieken: onbekend, geen uitspraak', () => {
    const t = sequenceTiming(profile([25, null, 75], [null, null, null]))
    expect(t.drive).toBe('unknown')
    expect(t.recovery).toBe('unknown')
    expect(t.statement).toBe('none')
    expect(t.driveOnsetMs.trunk).toBeNull()
  })
  it('onzekere haal of afgeleide armen: voorbehoud, en geen armuitspraak', () => {
    const unsure = sequenceTiming(profile([25, 50, 75], [80, 50, 20], { quality: { okFraction: 1, nearEvents: true, reliable: false, source: 'hull' } }))
    expect(unsure.statement).toBe('tentative')
    const derived = sequenceTiming(profile([40, 60, 30], [80, 50, 20], { armsDerivedFraction: 0.8 }))
    expect(derived.statement).toBe('tentative')
    expect(derived.driveFindings).toHaveLength(0) // armen te vroeg wordt niet gemeld als de pols niet gemeten is
    expect(DEFAULT_SEQUENCE_PARAMS.marginMs).toBe(50)
  })
  it('bootreferentie heupgemiddelde: alleen met voorbehoud', () => {
    const t = sequenceTiming(profile([25, 50, 75], [80, 50, 20], { quality: { okFraction: 1, nearEvents: true, reliable: true, source: 'hipMean' } }))
    expect(t.statement).toBe('tentative')
  })
  it('ongeldig profiel geeft geen uitspraak', () => {
    expect(sequenceTiming(profile([25, 50, 75], [80, 50, 20], { valid: false })).statement).toBe('none')
  })
})
void cycleProfiles; void cyclesFromEvents; void segmentSeries
