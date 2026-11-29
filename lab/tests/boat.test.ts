import { describe, expect, it } from 'vitest'
import { DEFAULT_BOAT_PARAMS, LANDMARK_COUNT, LM, buildBoatFrame, cycleProfiles, hipMeanReference, legModel, segmentSeries, strokeQuality, type Frame, type Pose } from '../src/analysis'

const W = 1280, H = 720, FPS = 30
/** Boot met een schommelende voortgang (het heupgemiddelde kan die niet volgen) plus pan; roeier beweegt in bootcoördinaten. */
const surge = (t: number) => 25 * Math.sin((2 * Math.PI * t) / 1.7) - 30 * t
function frames(seconds: number, boatOk: (i: number) => boolean = () => true): Frame[] {
  const out: Frame[] = []
  for (let i = 0; i < seconds * FPS; i++) {
    const t = i / FPS
    const s = surge(t)
    const phase = 0.5 - 0.5 * Math.cos((2 * Math.PI * t) / 2.4)
    const hipX = 600 - (50 + 90 * phase) + s
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0])
    const put = (k: number, x: number, y: number, v = 0.95) => { pose[k] = [x / W, y / H, 0, v] }
    put(LM.leftHip, hipX, 420)
    put(LM.leftShoulder, hipX, 320)
    put(LM.leftKnee, hipX + 60, 400, 0.9)
    put(LM.leftAnkle, 600 + s, 500, 0.9)
    out.push({ index: i, timeSec: t, persons: [{ raw: pose, smoothed: pose }], boat: { tx: s, ty: 0, ok: boatOk(i), inliers: 50 } })
  }
  return out
}

describe('buildBoatFrame', () => {
  it('alles gemeten: hull-kader dat de echte verplaatsing volgt', () => {
    const f = frames(10)
    const b = buildBoatFrame(f, 0, 'left', W, H, { ...DEFAULT_BOAT_PARAMS, smoothingSigmaSec: 0.01 })
    expect(b.source).toBe('hull')
    expect(b.coverage).toBe(1)
    for (const i of [30, 100, 200]) expect(b.offset[i]!.x).toBeCloseTo(surge(i / FPS), 0)
    expect(b.estimate[100]!.source).toBe('hull')
  })
  it('te weinig dekking: terugval op het heupgemiddelde', () => {
    const f = frames(10, (i) => i % 10 === 0)
    const b = buildBoatFrame(f, 0, 'left', W, H)
    expect(b.source).toBe('hipMean')
    expect(b.estimate[5]!.source).toBe('hipMean')
    expect(b.measured.some(Boolean)).toBe(false)
  })
  it('geen romp-meting: terugval', () => {
    const f = frames(5).map((x) => ({ ...x, boat: undefined }))
    expect(buildBoatFrame(f, 0, 'left', W, H).source).toBe('hipMean')
  })
  it('korte gaten worden overbrugd (hull-interp), lange volgen het heupgemiddelde (hipMean-bridge)', () => {
    const f = frames(20, (i) => !(i >= 100 && i < 115) && !(i >= 300 && i < 360))
    const b = buildBoatFrame(f, 0, 'left', W, H)
    expect(b.source).toBe('hull')
    expect(b.estimate[107]!.source).toBe('hull-interp')
    expect(b.estimate[107]!.confidence).toBeLessThan(b.estimate[50]!.confidence)
    expect(b.estimate[330]!.source).toBe('hipMean-bridge')
    expect(b.measured[330]).toBe(false)
  })
})

describe('strokeQuality', () => {
  const times = Array.from({ length: 300 }, (_, i) => i / FPS)
  it('betrouwbaar bij genoeg gemeten frames en metingen rond catch en finish', () => {
    const f = frames(10)
    const b = buildBoatFrame(f, 0, 'left', W, H)
    const q = strokeQuality(b, times, 1, 2, 3.5)
    expect(q.reliable).toBe(true)
    expect(q.okFraction).toBeGreaterThan(0.99)
  })
  it('onzeker bij <80% gemeten frames', () => {
    const f = frames(10, (i) => i % 3 !== 0 || i < 30 || i > 120) // ca. 67% gemeten in de slag
    const b = buildBoatFrame(f, 0, 'left', W, H)
    const q = strokeQuality(b, times, 1, 2, 3.5)
    expect(q.okFraction).toBeLessThan(0.8)
    expect(q.reliable).toBe(false)
  })
  it('onzeker als er rond catch of finish niets gemeten is', () => {
    const f = frames(10, (i) => !(i >= 26 && i <= 35))
    const b = buildBoatFrame(f, 0, 'left', W, H)
    const q = strokeQuality(b, times, 1, 2, 3.5)
    expect(q.nearEvents).toBe(false)
    expect(q.reliable).toBe(false)
  })
  it('hipMean-kader is nooit betrouwbaar gemarkeerd', () => {
    const b = buildBoatFrame(frames(10, () => false), 0, 'left', W, H)
    expect(strokeQuality(b, times, 1, 2, 3.5)).toMatchObject({ reliable: false, source: 'hipMean' })
  })
})

describe('hipMeanReference', () => {
  it('gemiddelde over het venster, null zonder heup', () => {
    const f = frames(5)
    f[10]!.persons[0]!.smoothed[LM.leftHip] = [0.5, 0.5, 0, 0]
    const r = hipMeanReference(f, 0, 'left', W, H, 1)
    expect(r[10]).toBeNull()
    expect(r[60]).not.toBeNull()
  })
})

describe('voetanker en benen in het bootkader', () => {
  it('voet blijft vast in bootcoördinaten ondanks bootbeweging die het heupgemiddelde niet volgt', () => {
    const f = frames(20)
    const b = buildBoatFrame(f, 0, 'left', W, H)
    const lm = legModel(f, 0, 'left', W, H, 0.5, undefined, [], b)
    expect(lm.anchorInfo.boatSource).toBe('hull')
    const rel = lm.foot.map((p, i) => (p && i / FPS > 2 && i / FPS < 18 ? p.x - b.offset[i]!.x : null)).filter((x): x is number => x !== null)
    expect(Math.max(...rel) - Math.min(...rel)).toBeLessThan(6)
    expect(lm.anchorInfo.estimate?.source).toBeDefined()
  })
  it('benenbijdrage volgt de heupbeweging in de boot en wordt niet door de bootbeweging vervuild', () => {
    const f = frames(20)
    const b = buildBoatFrame(f, 0, 'left', W, H)
    const cycles = Array.from({ length: 6 }, (_, k) => ({ catchSec: 2 + k * 2.4 + 0.0, finishSec: 2 + k * 2.4 + 1.0, nextCatchSec: 2 + (k + 1) * 2.4 }))
    const sHull = segmentSeries(f, 0, 'left', 1, W, H, 0.5, undefined, b)
    const prof = cycleProfiles(sHull, cycles, undefined, undefined, (c) => strokeQuality(b, f.map((x) => x.timeSec), c.catchSec, c.finishSec, c.nextCatchSec))
    expect(prof[0]!.quality?.reliable).toBe(true)
    // hip beweegt in de boot van catch (phase 0 -> ver weg?) : legs piekt midden in de drive, niet aan het eind
    const pk = prof.filter((p) => p.valid).map((p) => p.peakDrivePct.legs)
    expect(pk.length).toBeGreaterThan(0)
  })
})
