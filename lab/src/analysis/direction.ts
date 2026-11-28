import { SIDE_INDICES } from './landmarks'
import type { Direction, Frame, Side } from './types'

export interface SideScores {
  left: number
  right: number
}

const SIDE_VIS_KEYS = ['shoulder', 'elbow', 'wrist', 'hip', 'knee', 'ankle'] as const

/**
 * Gemiddelde zichtbaarheid (0..1) per zijde over alle frames met persoon `personIndex`,
 * over schouder, elleboog, pols, heup, knie en enkel.
 */
export function sideVisibilityScores(frames: Frame[], personIndex = 0): SideScores {
  const sums = { left: 0, right: 0 }
  let n = 0
  for (const f of frames) {
    const p = f.persons[personIndex]
    if (!p) continue
    n++
    for (const side of ['left', 'right'] as const) {
      const idx = SIDE_INDICES[side]
      let s = 0
      for (const k of SIDE_VIS_KEYS) s += p.raw[idx[k]]![3]
      sums[side] += s / SIDE_VIS_KEYS.length
    }
  }
  return n === 0 ? { left: 0, right: 0 } : { left: sums.left / n, right: sums.right / n }
}

export function pickSide(scores: SideScores): Side {
  return scores.right > scores.left ? 'right' : 'left'
}

export interface DirectionResult {
  direction: Direction
  /** 0..1: 1 = in alle frames wijzen knie en enkel dezelfde kant op. */
  confidence: number
}

/**
 * Bepaalt naar welke kant van het beeld de voeten van de roeier wijzen
 * (+1 = naar rechts / +x, -1 = naar links).
 *
 * De bovenbenen wijzen vanaf de heup altijd naar de voeten, ongeacht de fase van de haal.
 * Per frame, per zijde, per punt (knie, enkel) met zichtbaarheid >= minVisibility tellen we
 * (x_punt - x_heup) in pixels op. Het teken van de som is de richting.
 */
export function detectDirection(
  frames: Frame[],
  width: number,
  minVisibility: number,
  personIndex = 0,
): DirectionResult {
  let sum = 0
  let sumAbs = 0
  for (const f of frames) {
    const p = f.persons[personIndex]
    if (!p) continue
    for (const side of ['left', 'right'] as const) {
      const idx = SIDE_INDICES[side]
      const hip = p.smoothed[idx.hip]!
      if (hip[3] < minVisibility) continue
      for (const k of ['knee', 'ankle'] as const) {
        const lm = p.smoothed[idx[k]]!
        if (lm[3] < minVisibility) continue
        const d = (lm[0] - hip[0]) * width
        sum += d
        sumAbs += Math.abs(d)
      }
    }
  }
  if (sumAbs === 0) return { direction: 1, confidence: 0 }
  return { direction: sum >= 0 ? 1 : -1, confidence: Math.abs(sum) / sumAbs }
}
