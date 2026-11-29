import { describe, expect, it } from 'vitest'
import { LANDMARK_COUNT, LM, averageCycle, averageProfile, cycleProfiles, cyclesFromEvents, driveProfiles, drivesFromEvents, segmentSeries, sequenceChecks, type Frame, type Pose } from '../src/analysis'

const W = 1280
const H = 720
const FPS = 30
const CYCLE = 2.4
const DRIVE = 1.0

// Normale CDF en dichtheid
const erf = (x: number) => { const t = 1 / (1 + 0.3275911 * Math.abs(x)); const y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x); return x >= 0 ? y : -y }
const Phi = (z: number) => 0.5 * (1 + erf(z / Math.SQRT2))

interface SegDef { amp: number; mu: number; sigma: number }
const LEGS: SegDef = { amp: 60, mu: 0.25, sigma: 0.12 }
const TRUNK: SegDef = { amp: 50, mu: 0.5, sigma: 0.12 }
const ARMS: SegDef = { amp: 40, mu: 0.75, sigma: 0.1 }

/** Positie van een segment t.o.v. zijn vorige punt (pixels, in de driverichting): cumulatief normaal in de drive, lineair terug in de recovery. */
let RECOVERY_MU: Record<string, number> | null = null // gewenste volgorde in de recover (aandeel van de recover)
function rel(def: SegDef, t: number): number {
  const u = t % CYCLE
  if (u < DRIVE) return def.amp * Phi((u - def.mu * DRIVE) / def.sigma)
  if (RECOVERY_MU) {
    const key = def === LEGS ? 'legs' : def === TRUNK ? 'trunk' : 'arms'
    return def.amp * (1 - Phi((u - DRIVE - RECOVERY_MU[key]! * (CYCLE - DRIVE)) / (0.1 * (CYCLE - DRIVE))))
  }
  return def.amp * (1 - (u - DRIVE) / (CYCLE - DRIVE))
}

function makeFrames(direction: 1 | -1, opts: { wristKnee?: [number, number][]; seconds?: number } = {}): Frame[] {
  const frames: Frame[] = []
  const n = Math.floor((opts.seconds ?? 20) * FPS)
  for (let i = 0; i < n; i++) {
    const t = i / FPS
    const boat = direction * -1 * 50 * t + 600 // de boot vaart door het beeld
    const sgn = -direction // drive = handen weg van de voeten
    const footX = boat
    const hipX = footX + sgn * rel(LEGS, t)
    const shX = hipX + sgn * rel(TRUNK, t)
    const wrX = shX + sgn * rel(ARMS, t)
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0])
    const put = (k: number, x: number, y: number) => { pose[k] = [x / W, y / H, 0, 0.95] }
    const gated = opts.wristKnee?.some(([a, b]) => t >= a && t < b)
    for (const side of ['left', 'right'] as const) {
      const L = side === 'left'
      put(L ? LM.leftAnkle : LM.rightAnkle, footX, 480)
      put(L ? LM.leftHip : LM.rightHip, hipX, 400)
      put(L ? LM.leftShoulder : LM.rightShoulder, shX, 300)
      put(L ? LM.leftKnee : LM.rightKnee, hipX - sgn * 120, 400)
      put(L ? LM.leftWrist : LM.rightWrist, gated ? hipX - sgn * 120 : wrX, gated ? 520 : 320)
    }
    frames.push({ index: i, timeSec: t, persons: [{ raw: pose, smoothed: pose }] })
  }
  return frames
}

// beginnen op t0 = 0 van de cyclus: de catch is bij u = 0
const driveList = (seconds: number) => {
  const out = []
  for (let c = CYCLE; c + DRIVE < seconds - 0.4; c += CYCLE) out.push({ catchSec: c, finishSec: c + DRIVE })
  return out
}

describe('bijdrage van benen, rug en armen', () => {
  for (const direction of [1, -1] as const) {
    it(`optelling = handvatsnelheid en piekvolgorde benen -> rug -> armen (richting ${direction})`, () => {
      const frames = makeFrames(direction)
      const series = segmentSeries(frames, 0, 'left', direction, W, H, 0.5)
      const ds = driveList(20)
      const prof = driveProfiles(series, ds)
      expect(prof.length).toBeGreaterThan(5)
      for (const p of prof) {
        expect(p.valid).toBe(true)
        // som = handvat
        p.handle.forEach((h, i) => { if (h !== null) expect(h).toBeCloseTo(p.legs[i]! + p.trunk[i]! + p.arms[i]!, 9) })
        // pieken ongeveer op 25 / 50 / 75 %
        expect(p.peakPct.legs!).toBeGreaterThan(18)
        expect(p.peakPct.legs!).toBeLessThan(32)
        expect(p.peakPct.trunk!).toBeGreaterThan(43)
        expect(p.peakPct.trunk!).toBeLessThan(57)
        expect(p.peakPct.arms!).toBeGreaterThan(68)
        expect(p.peakPct.arms!).toBeLessThan(82)
        expect(p.peakPct.legs!).toBeLessThan(p.peakPct.trunk!)
        expect(p.peakPct.trunk!).toBeLessThan(p.peakPct.arms!)
      }
    })

    it(`snelheden komen overeen met de bekende waarden in torso-lengtes per seconde (richting ${direction})`, () => {
      const frames = makeFrames(direction)
      const series = segmentSeries(frames, 0, 'left', direction, W, H, 0.5)
      const prof = driveProfiles(series, driveList(20))[3]!
      // bekende piek: amp / (sigma * sqrt(2 pi)) pixels per drive-seconde, gedeeld door de romplengte (100 px)
      const peakTruth = (d: SegDef) => d.amp / ((d.sigma * DRIVE) * Math.sqrt(2 * Math.PI)) / 100
      for (const [key, def] of [['legs', LEGS], ['trunk', TRUNK], ['arms', ARMS]] as const) {
        const peak = Math.max(...prof[key].filter((x): x is number => x !== null))
        expect(peak / peakTruth(def)).toBeGreaterThan(0.75)
        expect(peak / peakTruth(def)).toBeLessThan(1.1)
      }
    })
  }

  it('een pols onder de knie (polsfout) maakt geen nep-armpiek: de armcurve ontbreekt dan, de rest blijft', () => {
    const frames = makeFrames(1, { wristKnee: [[0, 40]] })
    const series = segmentSeries(frames, 0, 'left', 1, W, H, 0.5)
    const prof = driveProfiles(series, driveList(20))[2]!
    expect(prof.arms.every((x) => x === null)).toBe(true)
    expect(prof.legs.some((x) => x !== null)).toBe(true)
    expect(prof.peakPct.arms).toBeNull()
    expect(prof.valid).toBe(true)
    expect(series.handle.every((x) => x === null)).toBe(true)
  })

  it('drives uit events en gemiddelde van de laatste halen', () => {
    expect(drivesFromEvents([1, 4, 7], [2, 5, 11])).toEqual([{ catchSec: 1, finishSec: 2 }, { catchSec: 4, finishSec: 5 }])
    const series = segmentSeries(makeFrames(1), 0, 'left', 1, W, H, 0.5)
    const prof = driveProfiles(series, driveList(20))
    const avg = averageProfile(prof, 5, 3)!
    expect(avg.legs).toHaveLength(101)
    expect(averageProfile([], 0, 3)).toBeNull()
  })
})


describe('volledige cyclus: drive en recover', () => {
  const cyclesFor = (seconds: number) => {
    const cs: number[] = [], fs: number[] = []
    for (let c = CYCLE; c + CYCLE < seconds - 0.2; c += CYCLE) { cs.push(c); fs.push(c + DRIVE) }
    cs.push(cs[cs.length - 1]! + CYCLE)
    return { cs, fs }
  }
  for (const direction of [1, -1] as const) {
    it(`herkent de bekende recover-volgorde armen -> rug -> benen (richting ${direction})`, () => {
      RECOVERY_MU = { arms: 0.2, trunk: 0.5, legs: 0.8 }
      try {
        const series = segmentSeries(makeFrames(direction), 0, 'left', direction, W, H, 0.5)
        const { cs, fs } = cyclesFor(20)
        const cycles = cyclesFromEvents(cs, fs)
        expect(cycles.length).toBeGreaterThan(5)
        const prof = cycleProfiles(series, cycles)
        for (const c of prof) {
          expect(c.valid).toBe(true)
          // echte tijdsverhoudingen: finish op drive/cyclus
          expect(c.finishFrac).toBeCloseTo(DRIVE / CYCLE, 6)
          // recover beweegt de andere kant op (negatief), drive positief
          const iF = Math.round(c.finishFrac * 200)
          expect(Math.max(...c.legs.slice(0, iF).filter((x): x is number => x !== null))).toBeGreaterThan(0.5)
          expect(Math.min(...c.arms.slice(iF).filter((x): x is number => x !== null))).toBeLessThan(-0.2)
          expect(c.peakDrivePct.legs!).toBeLessThan(c.peakDrivePct.trunk!)
          expect(c.peakDrivePct.trunk!).toBeLessThan(c.peakDrivePct.arms!)
          expect(Math.abs(c.peakRecoveryPct.arms! - 20)).toBeLessThan(10)
          expect(Math.abs(c.peakRecoveryPct.trunk! - 50)).toBeLessThan(10)
          expect(Math.abs(c.peakRecoveryPct.legs! - 80)).toBeLessThan(10)
          expect(sequenceChecks(c)).toEqual({ drive: 'ok', recovery: 'ok' })
        }
        expect(averageCycle(prof, 4, 3)!.legs).toHaveLength(201)
      } finally {
        RECOVERY_MU = null
      }
    })
  }

  it('slide (benen) vóór de rug in de recover wordt als "benen te vroeg" gemeld', () => {
    RECOVERY_MU = { arms: 0.3, trunk: 0.7, legs: 0.15 }
    try {
      const series = segmentSeries(makeFrames(1), 0, 'left', 1, W, H, 0.5)
      const { cs, fs } = cyclesFor(20)
      const prof = cycleProfiles(series, cyclesFromEvents(cs, fs))
      expect(prof.every((c) => sequenceChecks(c).recovery === 'slideEarly')).toBe(true)
    } finally {
      RECOVERY_MU = null
    }
  })

  it('armen en rug in de recover door elkaar (rug vóór armen) is geen fout; slide laatst blijft ok', () => {
    RECOVERY_MU = { arms: 0.5, trunk: 0.2, legs: 0.85 }
    try {
      const series = segmentSeries(makeFrames(1), 0, 'left', 1, W, H, 0.5)
      const { cs, fs } = cyclesFor(20)
      const prof = cycleProfiles(series, cyclesFromEvents(cs, fs))
      expect(prof.every((c) => sequenceChecks(c).recovery === 'ok')).toBe(true)
    } finally {
      RECOVERY_MU = null
    }
  })

  it('cyclesFromEvents negeert te lange of onvolledige cycli', () => {
    expect(cyclesFromEvents([1, 3.5, 20], [2, 4.5])).toEqual([{ catchSec: 1, finishSec: 2, nextCatchSec: 3.5 }])
    expect(cyclesFromEvents([1], [2])).toEqual([])
  })
})
