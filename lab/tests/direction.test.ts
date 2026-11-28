import { describe, expect, it } from 'vitest'
import { detectDirection, pickSide, sideVisibilityScores } from '../src/analysis/direction'
import { smoothFrames } from '../src/analysis/oneEuro'
import { DEFAULT_PARAMS } from '../src/analysis/types'
import { makeRowerFrames } from './helpers/synthetic'

describe('richtingsdetectie', () => {
  for (const dir of [1, -1] as const) {
    it(`herkent richting ${dir}`, () => {
      const frames = smoothFrames(makeRowerFrames({ spm: 24, direction: dir, durationSec: 10 }), DEFAULT_PARAMS.smoothing)
      const r = detectDirection(frames, 1280, 0.5)
      expect(r.direction).toBe(dir)
      expect(r.confidence).toBeGreaterThan(0.95)
    })
  }

  it('geeft confidence 0 zonder bruikbare punten', () => {
    expect(detectDirection([], 1280, 0.5)).toEqual({ direction: 1, confidence: 0 })
  })
})

describe('zijdekeuze', () => {
  it('kiest de zijde met de hoogste zichtbaarheid', () => {
    const frames = smoothFrames(makeRowerFrames({ spm: 24, direction: 1, durationSec: 3 }), DEFAULT_PARAMS.smoothing)
    const scores = sideVisibilityScores(frames)
    expect(scores.left).toBeGreaterThan(scores.right)
    expect(pickSide(scores)).toBe('left')
    expect(pickSide({ left: 0.4, right: 0.8 })).toBe('right')
  })
})
