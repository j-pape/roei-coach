// Hint voor het romp-volgen uit de pose van hetzelfde frame (heup, romplengte, lichaamsomlijning), in volledig-frame-pixels.
// Zonder DOM, zodat de Kotlin-kern (core/HullHint.kt) en de Node-scripts dezelfde code delen.
import type { HullHint } from './hull'
import { LM } from './landmarks'
import type { Pose } from './types'

const VIS = 0.3

/** Hint uit de ruwe pose (genormaliseerd 0..1); gebruikt het gemiddelde van de zichtbare heupen/schouders. */
export function hintFromPose(pose: Pose | undefined, w: number, h: number, timeSec: number): HullHint {
  if (!pose) return { timeSec, hip: null, torsoPx: null, body: null }
  const mean = (ids: number[]): { x: number; y: number } | null => {
    const v = ids.map((i) => pose[i]).filter((l) => l && l[3] >= VIS)
    return v.length ? { x: (v.reduce((a, l) => a + l![0], 0) / v.length) * w, y: (v.reduce((a, l) => a + l![1], 0) / v.length) * h } : null
  }
  const hip = mean([LM.leftHip, LM.rightHip])
  const sh = mean([LM.leftShoulder, LM.rightShoulder])
  const vis = pose.filter((l) => l[3] >= VIS)
  const body = vis.length
    ? { x0: Math.min(...vis.map((l) => l[0])) * w, y0: Math.min(...vis.map((l) => l[1])) * h, x1: Math.max(...vis.map((l) => l[0])) * w, y1: Math.max(...vis.map((l) => l[1])) * h }
    : null
  return { timeSec, hip, torsoPx: hip && sh ? Math.hypot(hip.x - sh.x, hip.y - sh.y) : null, body }
}
