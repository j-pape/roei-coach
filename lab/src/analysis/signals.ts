import { angleAt, dist, inclinationFromVertical, type Pt } from './geometry'
import { SIDE_INDICES } from './landmarks'
import type { Direction, Frame, Pose, Side, Signals } from './types'

export interface FrameSignals {
  kneeAngleDeg: number | null
  hipAngleDeg: number | null
  trunkInclinationDeg: number | null
  elbowAngleDeg: number | null
  handPosition: number | null
}

/**
 * Berekent de afgeleide signalen voor één pose (gladgestreken landmarks).
 * Alle berekeningen gebeuren in pixelruimte (x*width, y*height) zodat hoeken niet
 * door de beeldverhouding vervormen.
 */
export function frameSignals(
  pose: Pose,
  side: Side,
  direction: Direction,
  width: number,
  height: number,
  minVisibility: number,
): FrameSignals {
  const idx = SIDE_INDICES[side]
  const get = (i: number): Pt | null => {
    const lm = pose[i]!
    return lm[3] >= minVisibility ? { x: lm[0] * width, y: lm[1] * height } : null
  }
  const shoulder = get(idx.shoulder)
  const elbow = get(idx.elbow)
  const wrist = get(idx.wrist)
  const hip = get(idx.hip)
  const knee = get(idx.knee)
  const ankle = get(idx.ankle)

  const out: FrameSignals = {
    kneeAngleDeg: null,
    hipAngleDeg: null,
    trunkInclinationDeg: null,
    elbowAngleDeg: null,
    handPosition: null,
  }
  if (hip && knee && ankle) out.kneeAngleDeg = angleAt(hip, knee, ankle)
  if (shoulder && hip && knee) out.hipAngleDeg = angleAt(shoulder, hip, knee)
  if (shoulder && hip) out.trunkInclinationDeg = inclinationFromVertical(hip, shoulder, direction)
  if (shoulder && elbow && wrist) out.elbowAngleDeg = angleAt(shoulder, elbow, wrist)
  if (shoulder && hip && wrist) {
    const torso = dist(shoulder, hip)
    if (torso > 1e-6) out.handPosition = (direction * (wrist.x - hip.x)) / torso
  }
  return out
}

export function computeSignals(
  frames: Frame[],
  personIndex: number,
  side: Side,
  direction: Direction,
  width: number,
  height: number,
  minVisibility: number,
): Signals {
  const s: Signals = {
    kneeAngleDeg: [],
    hipAngleDeg: [],
    trunkInclinationDeg: [],
    elbowAngleDeg: [],
    handPosition: [],
  }
  for (const f of frames) {
    const p = f.persons[personIndex]
    const v = p
      ? frameSignals(p.smoothed, side, direction, width, height, minVisibility)
      : {
          kneeAngleDeg: null,
          hipAngleDeg: null,
          trunkInclinationDeg: null,
          elbowAngleDeg: null,
          handPosition: null,
        }
    s.kneeAngleDeg.push(v.kneeAngleDeg)
    s.hipAngleDeg.push(v.hipAngleDeg)
    s.trunkInclinationDeg.push(v.trunkInclinationDeg)
    s.elbowAngleDeg.push(v.elbowAngleDeg)
    s.handPosition.push(v.handPosition)
  }
  return s
}
