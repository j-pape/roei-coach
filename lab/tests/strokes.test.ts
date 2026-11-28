import { describe, expect, it } from 'vitest'
import { analyse } from '../src/analysis/pipeline'
import { detectStrokes } from '../src/analysis/strokes'
import { DEFAULT_PARAMS } from '../src/analysis/types'
import { catchTimes, makeHandSignal, makeRowerFrames } from './helpers/synthetic'

const FPS = 30
const FRAME = 1 / FPS

function nearest(t: number, xs: number[]): number {
  return xs.reduce((best, x) => (Math.abs(x - t) < Math.abs(best - t) ? x : best), Infinity)
}

describe('haaldetectie op synthetische handsignalen', () => {
  for (const spm of [18, 24, 32, 40]) {
    for (const seed of [1, 2, 3]) {
      it(`${spm} SPM, ruis en weggevallen frames (seed ${seed})`, () => {
        const { times, values } = makeHandSignal({ spm, fps: FPS, seed, noise: 0.01 })
        const res = detectStrokes(times, values, DEFAULT_PARAMS.strokes)
        const truth = catchTimes(spm, 30)

        // elke gedetecteerde catch ligt binnen 1 frame van een echte catch
        expect(res.catches.length).toBeGreaterThanOrEqual(truth.length - 2)
        for (const c of res.catches) {
          expect(Math.abs(c.timeSec - nearest(c.timeSec, truth))).toBeLessThanOrEqual(FRAME)
        }
        // en omgekeerd: geen echte catch (op de randen na) wordt gemist
        for (const t of truth.filter((x) => x > 1 && x < 28)) {
          expect(Math.abs(t - nearest(t, res.catches.map((c) => c.timeSec)))).toBeLessThanOrEqual(FRAME)
        }
        // SPM binnen 0.5
        expect(res.strokes.length).toBeGreaterThanOrEqual(truth.length - 3)
        for (const s of res.strokes) {
          expect(Math.abs(s.spm - spm)).toBeLessThanOrEqual(0.5)
          expect(Math.abs(s.rollingSpm - spm)).toBeLessThanOrEqual(0.5)
          expect(s.finishTimeSec).toBeGreaterThan(s.catchTimeSec)
          expect(s.finishTimeSec).toBeLessThan(s.nextCatchTimeSec)
          // drive : recovery ongeveer 1 : 2
          expect(s.recoveryDurationSec / s.driveDurationSec).toBeGreaterThan(1.6)
          expect(s.recoveryDurationSec / s.driveDurationSec).toBeLessThan(2.4)
        }
      })
    }
  }

  it('vindt niets in een stilstaand signaal met alleen ruis', () => {
    const times = Array.from({ length: 300 }, (_, i) => i / FPS)
    const values = times.map((_, i) => 0.5 + 0.01 * Math.sin(i * 12.9898))
    const res = detectStrokes(times, values, DEFAULT_PARAMS.strokes)
    expect(res.catches).toHaveLength(0)
    expect(res.strokes).toHaveLength(0)
  })

  it('onderdrukt een dubbele piek binnen de minimale haalduur', () => {
    const { times, values } = makeHandSignal({ spm: 24, noise: 0, dropped: 0 })
    // forceer een dip van 0.4 s rond de eerste recovery-top (> prominentie, < minimale haalduur)
    const t = catchTimes(24, 30)[2]!
    const v = values.map((x, i) => (x !== null && Math.abs(times[i]! - t) < 0.08 ? x - 0.5 : x))
    const res = detectStrokes(times, v, DEFAULT_PARAMS.strokes)
    const near = res.catches.filter((c) => Math.abs(c.timeSec - t) < 0.5)
    expect(near.length).toBeLessThanOrEqual(2)
    for (const s of res.strokes) expect(s.durationSec).toBeGreaterThanOrEqual(1)
  })

  it('geeft niets terug bij te weinig data', () => {
    expect(detectStrokes([0, 1], [0, 1], DEFAULT_PARAMS.strokes).strokes).toEqual([])
  })
})

describe('volledige keten op een synthetische roeier (beide richtingen)', () => {
  for (const dir of [1, -1] as const) {
    for (const spm of [18, 24, 32, 40]) {
      it(`richting ${dir}, ${spm} SPM`, () => {
        const raw = makeRowerFrames({ spm, direction: dir, durationSec: 20 })
        const out = analyse(raw, { width: 1280, height: 720 }, DEFAULT_PARAMS)
        const track = out.tracks[0]!
        expect(track.direction).toBe(dir)
        expect(track.side).toBe('left')
        const truth = catchTimes(spm, 20)
        expect(out.strokes.strokes.length).toBeGreaterThanOrEqual(truth.length - 3)
        for (const s of out.strokes.strokes) expect(Math.abs(s.spm - spm)).toBeLessThanOrEqual(0.5)
        for (const c of out.strokes.catches) {
          // One Euro-filter op de landmarks geeft wat vertraging: catches mogen max 2 frames afwijken
          expect(Math.abs(c.timeSec - nearest(c.timeSec, truth))).toBeLessThanOrEqual(2 * FRAME)
        }
        // handen vooruit: handPosition rond de catch is groot en positief
        const hp = track.signals.handPosition.filter((v): v is number => v !== null)
        expect(Math.max(...hp)).toBeGreaterThan(1)
      })
    }
  }
})
