import { existsSync, readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import {
  DEFAULT_KPI_PARAMS, KPI_IDS, PHASE_CALIBRATION, assessedProfiles, calibrateCycle, cyclesFromEvents, derive, smoothFrames, withDefaults, WEB_AXES, compareKpis, kpiInMeters, meanKpis, meanODiagram, phaseBand, phaseCurve, percentile, sessionQuality,
  spreadKpis, strokeKpis, torsoMetersFromHeight, webValues, type Cycle, type Kpis, type SegmentSeries,
} from '../src/analysis'

const FPS = 30
const D = 1.0 // drive (s)
const R = 1.5 // recover (s)
const AMP = { legs: 0.5, trunk: 0.3, arms: 0.2 } // som = 1 T/s

/** Synthetische segmentsnelheden: elk segment sin in de drive, -sin in de recover (sluit de lus); optioneel een extra stationaire drift in de recover. */
function synth(cycles: number, opts: { recoverDrift?: number; shift?: Partial<Record<'legs' | 'trunk' | 'arms', number>> } = {}): { series: SegmentSeries; cycles: Cycle[] } {
  const per = D + R
  const n = Math.round(per * cycles * FPS)
  const times = Array.from({ length: n }, (_, i) => i / FPS)
  const v = (s: 'legs' | 'trunk' | 'arms', t: number): number => {
    const u = t % per
    const sh = opts.shift?.[s] ?? 0
    if (u < D) {
      const uu = Math.min(Math.max(u - sh, 0), D)
      return AMP[s] * Math.sin((Math.PI * uu) / D)
    }
    const w = u - D
    return (-AMP[s] * D / R) * Math.sin((Math.PI * w) / R) + (opts.recoverDrift ?? 0) * (AMP[s] / 1)
  }
  const legs = times.map((t) => v('legs', t)), trunk = times.map((t) => v('trunk', t)), arms = times.map((t) => v('arms', t))
  const handle = times.map((_, i) => legs[i]! + trunk[i]! + arms[i]!)
  const cs: Cycle[] = []
  for (let k = 0; k < cycles - 1; k++) cs.push({ catchSec: k * per, finishSec: k * per + D, nextCatchSec: (k + 1) * per })
  return { series: { times, legs, trunk, arms, handle, torsoPx: 60, armsDerived: times.map(() => false) }, cycles: cs }
}

describe('strokeKpis (analytische sinusbaan)', () => {
  const { series, cycles } = synth(4)
  const r = strokeKpis(series, cycles[1]!)
  const k = r.kpis
  it('is geldig en sluit de lus', () => {
    expect(r.valid).toBe(true)
    expect(r.drift!).toBeLessThan(0.05)
  })
  it('haal, tempo en ritme', () => {
    const L = (2 * D) / Math.PI // V = 1 T/s
    expect(k.length!).toBeCloseTo(L, 2)
    expect(k.peakSpeed!).toBeCloseTo(1, 2)
    expect(k.peakPos!).toBeCloseTo(50, 0)
    expect(k.meanSpeed!).toBeCloseTo(L / D, 2)
    expect(k.spm!).toBeCloseTo(24, 6)
    expect(k.driveSec!).toBeCloseTo(1, 9)
    expect(k.recoverSec!).toBeCloseTo(1.5, 9)
    expect(k.rhythm!).toBeCloseTo(150, 6)
  })
  it('drukopbouw en -afbouw', () => {
    expect(k.pressureBuild!).toBeCloseTo(14.3, 0)
    expect(k.pressureDecay!).toBeCloseTo(71.8, 0)
  })
  it('aandelen en segmentgrootheden', () => {
    expect(k.shareLegs!).toBeCloseTo(50, 1)
    expect(k.shareTrunk!).toBeCloseTo(30, 1)
    expect(k.shareArms!).toBeCloseTo(20, 1)
    expect(k.legsPeak!).toBeCloseTo(0.5, 2)
    expect(k.legsPeakPos!).toBeCloseTo(50, 0)
    expect(k.legsLength!).toBeCloseTo(0.5 * k.length!, 2)
  })
  it('keersnelheid (d = 0,2 T): symmetrisch voor en na', () => {
    expect(k.catchAfter!).toBeCloseTo(37.9, 0)
    expect(k.catchBefore!).toBeCloseTo(37.9, 0)
    expect(k.catchAll!).toBeCloseTo(37.9, 0)
    expect(k.finishAfter!).toBeCloseTo(37.9, 0)
    expect(k.finishBefore!).toBeCloseTo(37.9, 0)
  })
  it('een kleinere draaiafstand geeft een snellere keer in de zin van meer % (T is korter in tijd)', () => {
    const small = strokeKpis(series, cycles[1]!, { ...DEFAULT_KPI_PARAMS, turnDistanceT: 0.1 }).kpis
    expect(small.catchAfter!).toBeLessThan(k.catchAfter!)
  })
  it('O-diagram: snelheid per positie, drive boven en recover onder nul', () => {
    const o = r.odiagram!
    expect(o.drive.handle).toHaveLength(101)
    expect(o.drive.handle[50]!).toBeCloseTo(1, 1)
    expect(o.drive.legs[50]!).toBeCloseTo(0.5, 1)
    expect(o.recovery.handle[50]!).toBeCloseTo(-(D / R), 1)
    expect(o.drive.handle[0]!).toBeLessThan(0.15)
    expect(o.recovery.handle.every((x) => x === null || x <= 0.05)).toBe(true)
  })
})

describe('strokeKpis (afwijzen)', () => {
  it('te veel gaten', () => {
    const { series, cycles } = synth(4)
    series.legs = series.legs.map((v, i) => (i > 70 && i < 100 ? null : v))
    const r = strokeKpis(series, cycles[1]!)
    expect(r.valid).toBe(false)
    expect(['coverage']).toContain(r.reason)
  })
  it('drift van de bootreferentie', () => {
    const { series, cycles } = synth(4, { recoverDrift: 0.5 })
    const r = strokeKpis(series, cycles[1]!)
    expect(r.valid).toBe(false)
    expect(r.reason).toBe('drift')
  })
  it('te korte haal', () => {
    const { series, cycles } = synth(4)
    series.legs = series.legs.map((v) => v! * 0.1); series.trunk = series.trunk.map((v) => v! * 0.1); series.arms = series.arms.map((v) => v! * 0.1)
    expect(strokeKpis(series, cycles[1]!).reason).toBe('length')
  })
  it('onmogelijke duur', () => {
    const { series } = synth(4)
    expect(strokeKpis(series, { catchSec: 0, finishSec: 0.1, nextCatchSec: 1 }).reason).toBe('duration')
  })
})

describe('segmentvolgorde zichtbaar in de positie van het maximum', () => {
  it('latere armen geven een hogere armsPeakPos', () => {
    const early = strokeKpis(synth(4).series, synth(4).cycles[1]!).kpis
    const late = synth(4, { shift: { arms: 0.15 } })
    const kl = strokeKpis(late.series, late.cycles[1]!)
    // de som verandert mee, maar de armspiek moet na de benenpiek liggen
    expect(kl.kpis.armsPeakPos!).toBeGreaterThan(early.armsPeakPos!)
  })
})

describe('plaatsingstijd en uitdraaitijd (handvat)', () => {
  const series = synth(4)
  const r = strokeKpis(series.series, series.cycles[1]!)
  it('komt overeen met de analytische waarde van de sinusbaan (0,05 T handvatverplaatsing)', () => {
    // drive: p(u) = (D/pi)(1 - cos(pi u / D)) bij handvatsnelheid sin => 0,05 T na D*acos(1 - 0,05*pi/D)/pi
    const place = (D * Math.acos(1 - (0.05 * Math.PI) / D)) / Math.PI * 1000
    const extract = (R * Math.acos(1 - (0.05 * Math.PI) / D)) / Math.PI * 1000
    expect(r.valid).toBe(true)
    expect(Math.abs(r.kpis.placementMs! - place)).toBeLessThan(3)
    expect(Math.abs(r.kpis.extractionMs! - extract)).toBeLessThan(3)
  })
  it('geen waarde als het handvat niet binnen 0,6 s 0,05 T verplaatst (geen gok)', () => {
    const slow = synth(4)
    const flat = { ...slow.series, legs: slow.series.legs.map((v) => (v === null ? null : v * 0.001)), trunk: slow.series.trunk.map((v) => (v === null ? null : v * 0.001)), arms: slow.series.arms.map((v) => (v === null ? null : v * 0.001)) }
    const q = strokeKpis({ ...flat, handle: flat.legs.map((v, i) => v! + flat.trunk[i]! + flat.arms[i]!) }, slow.cycles[1]!, { ...DEFAULT_KPI_PARAMS, minLengthT: 0 })
    expect(q.kpis.placementMs ?? null).toBeNull()
  })
})

describe('samenvatten, web en vergelijking', () => {
  const base = strokeKpis(synth(4).series, synth(4).cycles[1]!).kpis
  const mk = (over: Partial<Kpis>): Kpis => ({ ...base, ...over })
  it('gemiddelde en spreiding', () => {
    const m = meanKpis([mk({ length: 1 }), mk({ length: 3 }), mk({ length: null })])
    expect(m.length).toBe(2)
    expect(spreadKpis([mk({ length: 1 }), mk({ length: 3 })]).length!).toBeCloseTo(Math.SQRT2, 9)
    expect(spreadKpis([mk({ length: 1 })]).length).toBeNull()
    expect(meanKpis([]).length).toBeNull()
  })
  it('gemiddeld O-diagram', () => {
    const a = strokeKpis(synth(4).series, synth(4).cycles[1]!).odiagram!
    const m = meanODiagram([a, a])!
    expect(m.drive.handle[50]).toBeCloseTo(a.drive.handle[50]!, 9)
    expect(meanODiagram([])).toBeNull()
  })
  it('web: % van de referentie, null bij ontbrekende waarde', () => {
    const w = webValues(mk({ length: 1.1, recoverSec: null }), mk({ length: 1 }))
    expect(WEB_AXES).toHaveLength(10)
    expect(w[0]).toBeCloseTo(110, 9)
    expect(w[WEB_AXES.findIndex((a) => a.id === 'recoverSec')]).toBeNull()
  })
  it('vergelijking: drempel 10% en richting', () => {
    const rows = compareKpis(mk({ length: 1.5, driveSec: 1.5, spm: 30, recoverSec: 1.52 }), mk({ length: 1, driveSec: 1, spm: 24, recoverSec: 1.5 }))
    const row = (id: string) => rows.find((r) => r.id === id)!
    expect(row('length').verdict).toBe('good') // hoger is beter
    expect(row('driveSec').verdict).toBe('bad') // lager is beter
    expect(row('spm').verdict).toBe('bad') // moet gelijk zijn
    expect(row('recoverSec').verdict).toBe('neutral') // binnen 10%
    expect(row('length').diffPct!).toBeCloseTo(50, 9)
    expect(compareKpis(mk({ length: null }), mk({ length: 1 })).find((r) => r.id === 'length')!.verdict).toBe('unknown')
  })
  it('eenheden', () => {
    expect(torsoMetersFromHeight(1.78)).toBeCloseTo(0.5162, 4)
    expect(kpiInMeters('length', 2, 0.5)).toBe(1)
    expect(kpiInMeters('peakSpeed', 2, 0.5)).toBe(1)
    expect(kpiInMeters('rhythm', 140, 0.5)).toBe(140)
    expect(kpiInMeters('length', null, 0.5)).toBeNull()
    expect(sessionQuality(60, 30).positionErrorT).toBeCloseTo(2 / 60, 9)
    expect(KPI_IDS.length).toBe(35)
  })
})

describe('hoeken in de tijd', () => {
  it('percentiel en fasecurve', () => {
    expect(percentile([1, 2, 3, 4, 5], 0.5)).toBe(3)
    expect(percentile([1, 2, 3, 4], 0.25)).toBeCloseTo(1.75, 9)
    const times = Array.from({ length: 100 }, (_, i) => i / 10)
    const sig = times.map((t) => t)
    const c = phaseCurve(times, sig, { catchSec: 1, finishSec: 2, nextCatchSec: 3 }, 5)
    expect(c).toEqual([1, 1.5, 2, 2.5, 3])
    expect(phaseCurve(times, sig, { catchSec: 9, finishSec: 9.5, nextCatchSec: 10.5 }, 3)[2]).toBeNull()
  })
  it('band over halen', () => {
    const b = phaseBand([[1, 2], [2, null], [3, 4], [4, 6]])
    expect(b.p50[0]).toBeCloseTo(2.5, 9)
    expect(b.p25[0]).toBeCloseTo(1.75, 9)
    expect(b.p75[0]).toBeCloseTo(3.25, 9)
    expect(b.p50[1]).toBe(4)
    expect(phaseBand([[1], [2]]).p50[0]).toBeNull()
  })
})

describe('fasecalibratie', () => {
  it('schuift catch en finish vroeger', () => {
    const c = calibrateCycle({ catchSec: 10, finishSec: 11, nextCatchSec: 12.5 }, PHASE_CALIBRATION.hand)
    expect(c.catchSec).toBeCloseTo(9.71, 9)
    expect(c.finishSec).toBeCloseTo(10.71, 9)
    expect(c.nextCatchSec).toBeCloseTo(12.21, 9)
    expect(calibrateCycle({ catchSec: 10, finishSec: 11, nextCatchSec: 12.5 }, PHASE_CALIBRATION.cycle).finishSec).toBeCloseTo(10.74, 9)
  })
})

// J06 (tweeman, afstand) met de golden-invoer van de Kotlin-kern; wordt overgeslagen als dat bestand ontbreekt (docker-lab mount alleen lab/).
const GOLDEN = new URL('../../android/core/src/test/resources/golden/J06.json', import.meta.url)
const GT = new URL('../eval/groundtruth/J06.json', import.meta.url)
describe.skipIf(!existsSync(GOLDEN) || !existsSync(GT))('O-diagram J06: fysiologische volgorde', () => {
  const doc = JSON.parse(readFileSync(GOLDEN, 'utf8'))
  const gt = JSON.parse(readFileSync(GT, 'utf8'))
  const W = doc.video.width, H = doc.video.height
  const base = withDefaults(doc.params.base)
  const raw = doc.input.frames.map((f: any) => ({
    index: f.i, timeSec: f.t, persons: f.persons.map((p: number[]) => { const a: number[][] = []; for (let i = 0; i < p.length; i += 3) a.push([p[i]!, p[i + 1]!, 0, p[i + 2]!]); return a }),
    ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}),
  }))
  const frames = smoothFrames(raw, base.smoothing)
  const d = derive(frames, { width: W, height: H }, base)
  const tr = d.tracks[0]!
  const mv = base.signals.minVisibility
  const coach = cyclesFromEvents(gt.events.filter((e: any) => e.type === 'catch').map((e: any) => e.timeSec), gt.events.filter((e: any) => e.type === 'finish').map((e: any) => e.timeSec))
  const detected = d.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }))
  const orderOf = (cycles: typeof coach) => {
    const asr = assessedProfiles(frames, 0, tr.side, tr.direction, W, H, mv, cycles, base.boat)
    const res = cycles.map((c, k) => strokeKpis(asr.series[k]!, c))
    const ok = res.filter((r) => r.valid)
    const ordered = ok.filter((r) => r.kpis.legsPeakPos! < r.kpis.trunkPeakPos! && r.kpis.trunkPeakPos! < r.kpis.armsPeakPos!).length
    return { ok, ordered }
  }
  it('met de coach-halen: benen < rug < armen in elke haal, en de som is het handvat', () => {
    const { ok, ordered } = orderOf(coach)
    expect(ok.length).toBeGreaterThanOrEqual(10)
    expect(ordered).toBe(ok.length)
    for (const r of ok) {
      const o = r.odiagram!
      for (const side of [o.drive, o.recovery]) {
        side.handle.forEach((h, i) => {
          const parts = [side.legs[i], side.trunk[i], side.arms[i], side.rest[i]]
          if (h !== null && parts.every((x) => x !== null)) expect(parts.reduce((a, b) => a! + b!, 0)).toBeCloseTo(h, 9)
        })
      }
    }
  }, 120000)
  it('met de gedetecteerde halen (handmethode) is het venster ~0,3 s te laat; gecalibreerd klopt de volgorde weer', () => {
    const raw = orderOf(detected)
    const cal = orderOf(detected.map((c) => calibrateCycle(c, PHASE_CALIBRATION.hand)))
    expect(raw.ordered).toBeLessThan(raw.ok.length - 2)
    expect(cal.ordered).toBeGreaterThanOrEqual(cal.ok.length - 1)
    expect(cal.ok.length).toBeGreaterThanOrEqual(9)
  }, 120000)
})
