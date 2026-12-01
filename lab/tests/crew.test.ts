import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  armsBiased, crewGroups, crewGroupComparable, crewGroupHasMedian, crewGroupMedianReference, crewGroupSummary, crewGroupTiming, assessedProfiles, sequenceTiming, CREW_SEGMENTS, bootstrapMedian, buildBoatFrame, crewMedianReference, crewSegmentDiff, crewSegmentSummary, defaultOarSides, cameraSide, crewConsistency, crewSessionSummary, crewStatement, cyclesFromEvents, derive, mulberry32, pairStrokes, parabolicPeak, pearson,
  quantile, seatSignals, smoothFrames, strokeTiming, turningTime, withDefaults, windowLag,
  type Frame, type RawFrame, type SeatSignals, type SequenceTiming,
} from '../src/analysis'

// Synthetische toets (acceptatiecriterium 3): de landmarkreeks van de slag in J06 wordt met 0, 10, 17, 33, 50 en 100 ms verschoven, met ruis
// van de grootte van de echte meetruis, en de schatter moet elke verschuiving terugvinden binnen +-15 ms.
const W = 1920, H = 1080
const gold = JSON.parse(readFileSync(join(__dirname, '../../android/core/src/test/resources/golden/J06.json'), 'utf8'))
const base = withDefaults(gold.params.base)
const rawStroke: RawFrame[] = gold.input.frames.map((f: any) => ({
  index: f.i, timeSec: f.t,
  persons: f.persons.map((p: number[]) => { const a: number[][] = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }),
  ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}),
}))

/** Catmull-Rom op een reeks (t_i, v_i) op tijdstip t (ongelijke stappen: lokaal genormaliseerd). */
function cubic(times: number[], v: number[], t: number): number {
  const n = times.length
  if (t <= times[0]!) return v[0]!
  if (t >= times[n - 1]!) return v[n - 1]!
  let lo = 0, hi = n - 1
  while (hi - lo > 1) { const m = (lo + hi) >> 1; if (times[m]! <= t) lo = m; else hi = m }
  const u = (t - times[lo]!) / (times[hi]! - times[lo]!)
  const p0 = v[Math.max(0, lo - 1)]!, p1 = v[lo]!, p2 = v[hi]!, p3 = v[Math.min(n - 1, hi + 1)]!
  return 0.5 * (2 * p1 + (-p0 + p2) * u + (2 * p0 - 5 * p1 + 4 * p2 - p3) * u * u + (-p0 + 3 * p1 - 3 * p2 + p3) * u ** 3)
}

function gauss(rnd: () => number): number {
  const a = Math.max(rnd(), 1e-12), b = rnd()
  return Math.sqrt(-2 * Math.log(a)) * Math.cos(2 * Math.PI * b)
}

/**
 * Verschoven kopie van de slag: de lichaamsbeweging (beeld minus bootverplaatsing) gaat `shift` later, de bootverplaatsing zelf blijft gelijk
 * (de boot is stijf en voor elke plaats dezelfde, ook de stootvormige snelheid binnen een haal), plus ruis (sigma in pixels op x en y).
 */
function shifted(shiftSec: number, sigmaPx: number, seed: number): RawFrame[] {
  const times = rawStroke.map((f) => f.timeSec)
  const offX = boat.offset.map((o) => o.x), offY = boat.offset.map((o) => o.y)
  const rnd = mulberry32(seed)
  const lm = (k: number, c: number) => rawStroke.map((f) => f.persons[0]![k]![c]!)
  const series = new Map<string, number[]>()
  for (let k = 0; k < 33; k++) for (const c of [0, 1, 3]) series.set(`${k}/${c}`, lm(k, c))
  return rawStroke.map((f, i) => ({
    index: f.index, timeSec: f.timeSec,
    persons: [Array.from({ length: 33 }, (_, k) => [
      cubic(times, series.get(`${k}/0`)!, times[i]! - shiftSec) + (offX[i]! - cubic(times, offX, times[i]! - shiftSec)) / W + (gauss(rnd) * sigmaPx) / W,
      cubic(times, series.get(`${k}/1`)!, times[i]! - shiftSec) + (offY[i]! - cubic(times, offY, times[i]! - shiftSec)) / H + (gauss(rnd) * sigmaPx) / H,
      0, f.persons[0]![k]![3]!,
    ])],
  }))
}

const fr: Frame[] = smoothFrames(rawStroke, base.smoothing)
const ds = derive(fr, { width: W, height: H }, base)
const tr = ds.tracks[0]!
const boat = buildBoatFrame(fr, 0, tr.side, W, H, base.boat)
const refSig = seatSignals(fr, 0, tr.side, tr.direction, W, H, 0.5, boat)

/**
 * Meetruis van de echte data: hoogfrequente ruis (px) uit de tweede differentie van de ruwe x-reeks (de beweging zelf is op 30 beelden/s
 * glad, dus x_i - (x_{i-1} + x_{i+1})/2 is vooral ruis; delen door sqrt(1,5) voor onafhankelijke ruis), mediaan over de rompdelen.
 */
function measuredNoisePx(): number {
  const out: number[] = []
  for (const k of [11, 12, 23, 24, 15, 16]) {
    const d: number[] = []
    for (let i = 1; i + 1 < rawStroke.length; i++) {
      d.push(((rawStroke[i]!.persons[0]![k]![0]! - (rawStroke[i - 1]!.persons[0]![k]![0]! + rawStroke[i + 1]!.persons[0]![k]![0]!) / 2) * W) / Math.sqrt(1.5))
    }
    const m = d.reduce((a, b) => a + b, 0) / d.length
    out.push(Math.sqrt(d.reduce((a, b) => a + (b - m) ** 2, 0) / d.length))
  }
  return quantile(out, 0.5)!
}

const cycles = cyclesFromEvents(
  JSON.parse(readFileSync(join(__dirname, '../eval/groundtruth/J06.json'), 'utf8')).events.filter((e: any) => e.type === 'catch').map((e: any) => e.timeSec),
  JSON.parse(readFileSync(join(__dirname, '../eval/groundtruth/J06.json'), 'utf8')).events.filter((e: any) => e.type === 'finish').map((e: any) => e.timeSec),
)

describe('ploegtiming: synthetische verschuiving (sub-frame)', () => {
  const sigma = measuredNoisePx()
  it('meetruis is realistisch (enkele px)', () => { expect(sigma).toBeGreaterThan(0.2); expect(sigma).toBeLessThan(10) })
  for (const shiftMs of [0, 10, 17, 33, 50, 100]) {
    it(`vindt ${shiftMs} ms terug binnen 15 ms (catch en finish)`, () => {
      const oth = seatSignals(smoothFrames(shifted(shiftMs / 1000, sigma, 1000 + shiftMs), base.smoothing), 0, tr.side, tr.direction, W, H, 0.5, boat)
      const errs: string[] = []
      for (const kind of ['catch', 'finish'] as const) {
        const est = cycles.map((c) => strokeTiming(refSig, oth, c)[kind].lagSec).filter((x): x is number => x !== null).map((x) => x * 1000)
        expect(est.length).toBeGreaterThanOrEqual(8)
        const med = quantile(est, 0.5)!
        const err90 = quantile(est.map((x) => Math.abs(x - shiftMs)), 0.9)!
        console.log(`verschuiving ${shiftMs} ms ${kind}: n=${est.length} mediaan ${med.toFixed(1)} ms, p90 |fout| ${err90.toFixed(1)} ms (ruis ${sigma.toFixed(2)} px)`)
        errs.push(`${kind}: ${med.toFixed(1)}`)
        if (Math.abs(med - shiftMs) > 15) errs.push('FOUT')
      }
      expect(errs.filter((e) => e === 'FOUT'), errs.join(' ')).toEqual([])
    })
  }
})


// ---- bouwstenen ----
const sig = (times: number[], f: (t: number) => number): (number | null)[] => times.map(f)
const grid = Array.from({ length: 300 }, (_, i) => i / 30)
const mkSeat = (f: (t: number) => number, g: (t: number) => number = f, h: (t: number) => number = f): SeatSignals => ({ times: grid, slide: sig(grid, f), handle: sig(grid, g), trunk: sig(grid, h), torsoPx: 60 })

describe('ploegtiming: bouwstenen', () => {
  it('pearson en parabool', () => {
    expect(pearson([1, 2, 3, 4], [2, 4, 6, 8.5])).toBeCloseTo(0.99838144, 6)
    expect(pearson([1, 1, 1], [1, 2, 3])).toBeNull()
    expect(parabolicPeak(0.8, 1, 0.8, 1 / 30)).toBeCloseTo(0, 12)
    // y = -(x - 0.25)^2 op x = -1, 0, 1 (stap 1): top op +0,25
    expect(parabolicPeak(-(1.25 ** 2), -(0.25 ** 2), -(0.75 ** 2), 1)).toBeCloseTo(0.25, 12)
    expect(parabolicPeak(1, 1, 1, 1)).toBeNull()
  })
  it('windowLag vindt een zuivere verschuiving met sub-frame precisie', () => {
    const f = (t: number) => Math.sin(2 * Math.PI * 0.45 * t) + 0.3 * Math.sin(2 * Math.PI * 0.9 * t + 1)
    for (const d of [0, 0.01, 0.017, -0.05, 0.1]) {
      const r = windowLag(mkSeat(f), mkSeat((t) => f(t - d)), 4.0, 5.0)
      expect(r.lagSec).not.toBeNull()
      expect(Math.abs(r.lagSec! - d)).toBeLessThan(0.004)
      expect(r.peak!).toBeGreaterThan(0.99)
    }
  })
  it('windowLag: venster buiten de opname, vlak signaal en lag op de rand geven null', () => {
    const f = (t: number) => Math.sin(2 * Math.PI * 0.45 * t)
    expect(windowLag(mkSeat(f), mkSeat(f), -0.5, 0.5).lagSec).toBeNull()
    expect(windowLag(mkSeat(() => 1), mkSeat(f), 4, 5).lagSec).toBeNull()
    expect(windowLag(mkSeat(f), mkSeat((t) => f(t - 0.45)), 4, 5).lagSec).toBeNull() // > maxLag: top ligt buiten het zoekbereik
  })
  it('turningTime: top van een parabool tussen de samples', () => {
    const f = (t: number) => -((t - 5.013) ** 2)
    expect(turningTime(grid, sig(grid, f), 4.5, 5.5, 'max')!).toBeCloseTo(5.013, 6)
    expect(turningTime(grid, sig(grid, f), 4.5, 5.5, 'min')).toBeNull() // minimum ligt op de rand van het venster
    expect(turningTime(grid, sig(grid, f), 5.3, 5.5, 'max')).toBeNull() // maximum buiten het venster: rand
  })
  it('pairStrokes koppelt op catch en finish binnen 0,4 s, hoogstens eenmaal', () => {
    const ref = [{ catchSec: 1, finishSec: 1.8, nextCatchSec: 3 }, { catchSec: 3, finishSec: 3.8, nextCatchSec: 5 }, { catchSec: 5, finishSec: 5.8, nextCatchSec: 7 }]
    const seat = [{ catchSec: 3.1, finishSec: 3.7, nextCatchSec: 5.1 }, { catchSec: 0.9, finishSec: 1.9, nextCatchSec: 3.1 }, { catchSec: 5.6, finishSec: 6.3, nextCatchSec: 7 }]
    expect(pairStrokes(ref, seat).pair).toEqual([1, 0, null])
  })
  it('mulberry32 en bootstrap zijn deterministisch (waarden ook in de Kotlin-test)', () => {
    const r = mulberry32(12345)
    const v = [r(), r(), r()]
    expect(v[0]).toBeCloseTo(0.9797282677609473, 12)
    expect(v[1]).toBeCloseTo(0.3067522644996643, 12)
    expect(v[2]).toBeCloseTo(0.484205421525985, 12)
    const ci = bootstrapMedian([10, 20, 30, 40, 50, 60, 70], 1000)!
    expect(ci.lo).toBeLessThan(ci.hi)
    expect(bootstrapMedian([10, 20, 30, 40, 50, 60, 70], 1000)).toEqual(ci)
    expect(bootstrapMedian([1], 100)).toBeNull()
  })
})

describe('ploegtiming: uitspraken', () => {
  it('per haal nooit stellig; geen uitspraak zonder meting of betrouwbare slag-haal', () => {
    expect(crewStatement({ offsetMs: null, strokeReliable: true }).kind).toBe('none')
    expect(crewStatement({ offsetMs: 200, strokeReliable: false }).kind).toBe('none')
    expect(crewStatement({ offsetMs: 49.9, strokeReliable: true }).kind).toBe('within')
    expect(crewStatement({ offsetMs: -30, strokeReliable: true }).kind).toBe('within')
    expect(crewStatement({ offsetMs: 60, strokeReliable: true }).kind).toBe('possible')
    expect(crewStatement({ offsetMs: -400, strokeReliable: true }).kind).toBe('possible')
  })
  const turn = (v: number, n = 6) => Array(n).fill(v)
  it('sessie: minstens 5 halen; < 60 ms binnen de marge; 60-100 mogelijk; stellig vanaf 100', () => {
    expect(crewSessionSummary([80, 90, 70, 85]).kind).toBe('none')
    expect(crewSessionSummary([10, -20, 30, 5, -10, 20]).kind).toBe('within')
    expect(crewSessionSummary([-61, -62, -63, -60, -64, -65]).kind).toBe('possible')
    expect(crewSessionSummary([-40, -35, -45, -38, -42, -37]).kind).toBe('within')
    expect(crewSessionSummary([80, 90, 70, 85, 75, 95, 60], turn(80)).kind).toBe('possible')
    expect(crewSessionSummary([120, 130, 110, 125, 115, 135, 140], turn(120)).kind).toBe('statement')
    expect(crewSessionSummary([-120, -130, -110, -125, -115, -135, -140], turn(-120)).kind).toBe('statement')
  })
  it('sessie: stellig eist keerpunt in dezelfde richting en interval zonder 0', () => {
    const o = [120, 130, 110, 125, 115, 135, 140]
    expect(crewSessionSummary(o, []).kind).toBe('possible')
    expect(crewSessionSummary(o, turn(-120)).kind).toBe('possible')
    expect(crewSessionSummary(o, turn(60)).kind).toBe('possible')
    expect(crewSessionSummary([150, -90, 200, -120, 140, 130, -100, 160], turn(150)).kind).not.toBe('statement')
  })
  it('consistentie: sd en p90 rond de eigen mediaan', () => {
    const r = crewSessionSummary([-30, -35, -25, -30, -32, -28])
    expect(r.sdMs!).toBeLessThan(10)
    expect(crewConsistency(r.sdMs, 'catch')).toBe('stable')
    expect(crewConsistency(80, 'finish')).toBe('varies')
    expect(crewConsistency(null, 'finish')).toBeNull()
  })
})


// ---- 5c: segmentverschillen, referentie, boordroeien ----
const seg = (l: number | null, t: number | null, a: number | null) => ({ legs: l, trunk: t, arms: a })
const mkTiming = (d: number): SequenceTiming => ({
  driveMs: 800, recoveryMs: 1400,
  drivePeakMs: seg(100 + d, 300, 600 + 2 * d), recoveryPeakMs: seg(700, 300 - d, null),
  driveOnsetMs: seg(20, 150 + d, 400), recoveryOnsetMs: seg(500, 100, 50 + d),
  drive: 'ok', recovery: 'ok', driveFindings: [], recoveryFindings: [], statement: 'firm',
} as unknown as SequenceTiming)

describe('ploegtiming 5c: verschil per segment, referentie, boordroeien', () => {
  it('crewSegmentDiff: tijden op de gemeenschappelijke tijdas, recover vanaf catch + stuwtijd', () => {
    const r = crewSegmentDiff(mkTiming(0), 10, mkTiming(10), 10.03)
    // drive: plaats later = +30 ms catch-verschil + eigen verschil
    expect(r.drivePeak.legs).toBeCloseTo(40, 9)
    expect(r.drivePeak.trunk).toBeCloseTo(30, 9)
    expect(r.drivePeak.arms).toBeCloseTo(50, 9)
    expect(r.driveOnset.legs).toBeCloseTo(30, 9)
    expect(r.driveOnset.trunk).toBeCloseTo(40, 9)
    // recover: dezelfde stuwtijd (800 ms) bij beide, dus catch-verschil + eigen verschil
    expect(r.recoveryOnset.arms).toBeCloseTo(40, 9)
    expect(r.recoveryPeak.trunk).toBeCloseTo(20, 9)
    expect(r.recoveryPeak.arms).toBeNull() // een ontbrekende piek geeft geen verschil
    // een andere stuwtijd verschuift de recover
    const slow = { ...mkTiming(0), driveMs: 900 }
    expect(crewSegmentDiff(mkTiming(0), 10, slow, 10).recoveryPeak.legs).toBeCloseTo(100, 9)
  })
  it('crewSegmentSummary is nooit stellig, ook niet bij een groot constant verschil', () => {
    const v = [150, 160, 140, 155, 145, 150, 148, 152]
    expect(crewSessionSummary(v, v).kind).toBe('statement') // met een tweede schatter zou het stellig zijn
    expect(crewSegmentSummary(v).kind).toBe('possible')
    expect(crewSegmentSummary([10, 20, -10, 5, 0, 12]).kind).toBe('within')
    expect(crewSegmentSummary([10, 20, -10]).kind).toBe('none') // te weinig halen
  })
  it('crewMedianReference: t.o.v. de mediaan van alle plaatsen, minstens 3 waarden', () => {
    const r = crewMedianReference([[0, 0, 0], [30, 40, null], [-10, 50, 20], [10, -20, 60]])
    expect(r).toEqual([[-5, -20, -20], [25, 20, null], [-15, 30, 0], [5, -40, 40]])
    expect(crewMedianReference([[0, 0], [10, null]])[1]).toEqual([null, null])
  })
  it('zonder pols (boordroeien) bepaalt het lichaam de lag, met pols trekt een vertekende pols eraan', () => {
    const f = (t: number) => Math.cos(2 * Math.PI * 0.45 * t)
    const ref = mkSeat(f)
    const oth = mkSeat((t) => f(t - 0.05), (t) => f(t - 0.2), (t) => f(t - 0.05))
    const cy = { catchSec: 4.444, finishSec: 5.555, nextCatchSec: 6.666 }
    const without = strokeTiming(ref, oth, cy, undefined, undefined, false).catch
    const withH = strokeTiming(ref, oth, cy).catch
    expect(Math.abs(without.lagSec! - 0.05)).toBeLessThan(0.005)
    expect(Math.abs(without.turnSec! - 0.05)).toBeLessThan(0.005)
    expect(Math.abs(withH.lagSec! - 0.05)).toBeGreaterThan(0.02)
  })
  it('armsBiased en kant van de camera', () => {
    expect(cameraSide(1)).toBe('port'); expect(cameraSide(-1)).toBe('starboard')
    expect(armsBiased('port', 1)).toBe(false); expect(armsBiased('starboard', 1)).toBe(true)
    expect(armsBiased('port', -1)).toBe(true); expect(armsBiased('starboard', -1)).toBe(false)
    expect(armsBiased('none', 1)).toBe(false); expect(armsBiased('none', -1)).toBe(false)
    expect(defaultOarSides(4)).toEqual(['port', 'starboard', 'port', 'starboard'])
  })
})

describe('ploegtiming 6.1: groepen per kant van de riem', () => {
  it('crewGroups: twee groepen (even/oneven), referentie = de achterste plaats van de groep, kant van de camera bepaalt de afgekeerde groep', () => {
    const g = crewGroups(defaultOarSides(8), 8, 1) // spiegel rechts: de camera ziet bakboord
    expect(g).toEqual([
      { oar: 'port', seats: [0, 2, 4, 6], refSeat: 0, far: false },
      { oar: 'starboard', seats: [1, 3, 5, 7], refSeat: 1, far: true },
    ])
    const m = crewGroups(defaultOarSides(8), 8, -1) // gespiegeld: stuurboord is de zichtbare kant
    expect(m.map((x) => x.far)).toEqual([true, false])
    // 4-: slag en plaats 3 aan de ene kant, 2 en boeg aan de andere
    expect(crewGroups(defaultOarSides(4), 4, 1).map((x) => [x.seats, x.refSeat])).toEqual([[[0, 2], 0], [[1, 3], 1]])
  })
  it('na een wissel van kant of een verloren plaats: nieuwe groepen en nieuwe referentie', () => {
    // plaats 0 en 3 stuurboord, plaats 1 en 2 bakboord: de referentie van bakboord is plaats 1
    const g = crewGroups(['starboard', 'port', 'port', 'starboard'], 4, 1)
    expect(g.map((x) => [x.oar, x.seats, x.refSeat])).toEqual([['starboard', [0, 3], 0], ['port', [1, 2], 1]])
    // alles aan dezelfde kant: één groep
    expect(crewGroups(['port', 'port', 'port', 'port'], 4, 1)).toEqual([{ oar: 'port', seats: [0, 1, 2, 3], refSeat: 0, far: false }])
    // een korte lijst (verloren plaats) telt als skullen voor de ontbrekende plaats: eigen groep
    expect(crewGroups(['port'], 2, 1).map((x) => x.oar)).toEqual(['port', 'none'])
  })
  it('skullen (1x, 2x, 4x): één groep, slag als referentie, nooit afgekeerd', () => {
    for (const d of [1, -1] as const) {
      expect(crewGroups(['none', 'none', 'none', 'none'], 4, d)).toEqual([{ oar: 'none', seats: [0, 1, 2, 3], refSeat: 0, far: false }])
      expect(crewGroups([], 2, d)).toEqual([{ oar: 'none', seats: [0, 1], refSeat: 0, far: false }])
    }
  })
  it('een groep van één roeier (2-) heeft geen vergelijking; ploeggemiddelde pas vanaf drie', () => {
    const two = crewGroups(defaultOarSides(2), 2, 1)
    expect(two.map(crewGroupComparable)).toEqual([false, false])
    const four = crewGroups(defaultOarSides(4), 4, 1)
    expect(four.map(crewGroupComparable)).toEqual([true, true])
    expect(four.map(crewGroupHasMedian)).toEqual([false, false])
    const eight = crewGroups(defaultOarSides(8), 8, 1)
    expect(eight.map(crewGroupHasMedian)).toEqual([true, true])
    // 8+ met twee groepen van 4 en 3 roeiers (een plaats verloren): nog steeds beide met mediaan; met 2 niet
    expect(crewGroupHasMedian({ oar: 'port', seats: [0, 2], refSeat: 0, far: false })).toBe(false)
    expect(crewGroupHasMedian({ oar: 'port', seats: [0, 2, 4], refSeat: 0, far: false })).toBe(true)
  })
  it('crewGroupMedianReference: mediaan binnen de groep, alleen vanaf drie plaatsen', () => {
    const three = [[0, 0, 0], [30, 40, null], [-10, 50, 20]]
    expect(crewGroupMedianReference(three)).toEqual(crewMedianReference(three))
    expect(crewGroupMedianReference(three)[1]).toEqual([30, 0, null])
    expect(crewGroupMedianReference([[0, 0, 0], [10, 20, 30]])).toEqual([[null, null, null], [null, null, null]])
  })
  it('aan de afgekeerde kant: alleen heup en romp (pols telt niet), ook als de pols een eigen fase heeft', () => {
    const f = (t: number) => Math.cos(2 * Math.PI * 0.45 * t)
    const ref = mkSeat(f)
    const oth = mkSeat((t) => f(t - 0.05), (t) => f(t - 0.2), (t) => f(t - 0.05))
    const cy = { catchSec: 4.444, finishSec: 5.555, nextCatchSec: 6.666 }
    const far = crewGroupTiming(ref, oth, cy, true).catch
    const near = crewGroupTiming(ref, oth, cy, false).catch
    expect(Math.abs(far.lagSec! - 0.05)).toBeLessThan(0.005)
    expect(Math.abs(far.turnSec! - 0.05)).toBeLessThan(0.005)
    expect(Math.abs(near.lagSec! - 0.05)).toBeGreaterThan(0.02) // dezelfde invoer met pols: de pols trekt eraan
    // de referentie-pols doet ook niet mee: een vertekende referentie-pols verandert de afgekeerde schatting niet
    const bad = mkSeat(f, (t) => f(t - 0.3), f)
    expect(crewGroupTiming(bad, oth, cy, true).catch.lagSec).toBeCloseTo(far.lagSec!, 9)
  })
  it('aan de afgekeerde kant nooit stellig: hoogstens "mogelijk"; aan de zichtbare kant blijft de regel', () => {
    const v = [120, 130, 110, 125, 115, 135, 140]
    const turn = v.map(() => 120)
    expect(crewGroupSummary(v, turn, false).kind).toBe('statement')
    expect(crewGroupSummary(v, turn, true).kind).toBe('possible')
    expect(crewGroupSummary(v.map((x) => -x), turn.map((x) => -x), true).kind).toBe('possible')
    // de rest van het beleid blijft gelijk
    expect(crewGroupSummary([10, -20, 30, 5, -10, 20], [], true).kind).toBe('within')
    expect(crewGroupSummary([80, 90, 70, 85], [], true).kind).toBe('none')
    expect(crewGroupSummary([80, 90, 70, 85, 75, 95], [80], true).kind).toBe('possible')
  })
})

describe('ploegtiming 6.1: golden boordploeg (J06, kunstmatige verdeling)', () => {
  const sw = JSON.parse(readFileSync(join(__dirname, '../../android/core/src/test/resources/golden/J06-crew.json'), 'utf8')).expected.sweep
  it('twee groepen, de afgekeerde zonder pols, offsets per groep t.o.v. de eigen referentie teruggevonden', () => {
    expect(sw.groups.map((g: any) => [g.oar, g.seats, g.refSeat, g.far, g.hasMedian])).toEqual([['port', [0, 2, 4], 0, false, true], ['starboard', [1, 3, 5], 1, true, true]])
    const med = (g: number, seat: number, kind: string) => sw.groups[g].members.find((m: any) => m.seat === seat).session[kind].medianMs
    // verschuivingen (ms) t.o.v. de eigen referentie: plaats 2 +40, 4 -20, 3 -30, 5 +130 (bij 5 telt de verschuiving van de referentie 0 mee)
    expect(Math.abs(med(0, 2, 'catch') - 40)).toBeLessThan(15); expect(Math.abs(med(0, 4, 'finish') + 20)).toBeLessThan(15)
    expect(Math.abs(med(1, 3, 'catch') + 30)).toBeLessThan(15); expect(Math.abs(med(1, 5, 'catch') - 130)).toBeLessThan(15)
  })
  it('aan de afgekeerde kant begrensd op "mogelijk": dezelfde reeks zou zonder begrenzing stellig zijn', () => {
    const m5 = sw.groups[1].members.find((m: any) => m.seat === 5)
    expect(m5.uncappedKinds).toEqual({ catch: 'statement', finish: 'statement' })
    expect([m5.session.catch.kind, m5.session.finish.kind]).toEqual(['possible', 'possible'])
    for (const g of sw.groups) for (const m of g.members) if (!m.ref && !g.far) expect(['within', 'possible', 'statement']).toContain(m.session.catch.kind)
  })
})

describe('ploegtiming 5c: plausibiliteit segmentverschillen en boordploeg zonder vals alarm', () => {
  const crewGold = JSON.parse(readFileSync(join(__dirname, '../../android/core/src/test/resources/golden/J06-crew.json'), 'utf8'))
  const picks = ['driveOnset', 'drivePeak', 'recoveryOnset', 'recoveryPeak'] as const
  it('J06 slag vs boeg: waarden binnen een halve haal, sessie nooit stellig, per haal nooit stellig', () => {
    let firm = 0
    for (const sg of CREW_SEGMENTS) for (const pk of picks) {
      const v: number[] = crewGold.expected.segments.map((d: any) => d[pk][sg]).filter((x: number | null) => x !== null)
      expect(v.every((x) => Math.abs(x) < 500)).toBe(true)
      const sum = crewSegmentSummary(v)
      expect(sum.kind).not.toBe('statement')
      if (sum.n >= 5) expect(Math.abs(sum.medianMs!)).toBeLessThan(250)
      for (const x of v) if (!['within', 'possible'].includes(crewStatement({ offsetMs: x, strokeReliable: true }).kind)) firm++
    }
    expect(firm).toBe(0)
  })
  it('uniforme boordploeg (kopieen van de slag, +-10 ms, alternerende kanten): nooit "mogelijk" of stellig', () => {
    const sigma = measuredNoisePx()
    const oar = defaultOarSides(8)
    const withBoat = (fs: RawFrame[]) => fs.map((f, i) => ({ ...f, ...(rawStroke[i]!.boat ? { boat: rawStroke[i]!.boat } : {}) }))
    const profRef = assessedProfiles(fr, 0, tr.side, tr.direction, W, H, 0.5, cycles, base.boat).profiles.map((p) => sequenceTiming(p))
    // 6.1: groepen per kant; elke plaats t.o.v. de referentie van de eigen groep (de achterste plaats met dezelfde kant). Plaats 1 (shift 0) is de referentie van de tweede groep.
    const groups = crewGroups(oar, 8, tr.direction)
    const shifts = [0, 0, 4, -6, 10, -3, 8, -10]
    const frs = shifts.map((ms, k) => smoothFrames(withBoat(shifted(ms / 1000, sigma, 2000 + k)), base.smoothing))
    const sigs = frs.map((f, k) => (k === 0 ? refSig : seatSignals(f, 0, tr.side, tr.direction, W, H, 0.5, boat)))
    for (let k = 1; k < 8; k++) {
      const g = groups.find((x) => x.seats.includes(k))!
      if (g.refSeat === k) continue
      const t = cycles.map((c) => crewGroupTiming(sigs[g.refSeat]!, sigs[k]!, c, g.far))
      for (const kind of ['catch', 'finish'] as const) {
        const sum = crewGroupSummary(t.map((x) => x[kind].lagSec).filter((x): x is number => x !== null).map((x) => x * 1000), t.map((x) => x[kind].turnSec).filter((x): x is number => x !== null).map((x) => x * 1000), g.far)
        expect(sum.kind, `plaats ${k} ${kind} ${sum.medianMs}`).toBe('within')
        expect(Math.abs(sum.medianMs! - (shifts[k]! - shifts[g.refSeat]!))).toBeLessThan(15)
      }
      const prof = assessedProfiles(frs[k]!, 0, tr.side, tr.direction, W, H, 0.5, cycles, base.boat).profiles.map((p) => sequenceTiming(p))
      const d = cycles.map((c, i) => crewSegmentDiff(profRef[i]!, c.catchSec, prof[i]!, c.catchSec))
      for (const sg of CREW_SEGMENTS) for (const pk of picks) {
        const sum = crewSegmentSummary(d.map((x) => x[pk][sg]).filter((x): x is number => x !== null))
        expect(['within', 'none'], `plaats ${k} ${sg} ${pk} ${sum.kind} ${sum.medianMs}`).toContain(sum.kind)
      }
    }
  }, 120000)
})
