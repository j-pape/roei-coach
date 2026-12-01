import { SIDE_INDICES } from './landmarks'
import type { Frame, Side } from './types'

export interface WristGateParams {
  /** Pols wijkt per frame meer dan dit (in romplengtes) af van de mediaan van de buurframes: sprong, dus verworpen. */
  wristJumpTorsos: number
  /** Buurframes aan elke kant voor de sprongtoets. */
  wristJumpNeighbours: number
  /** Pols meer dan dit (romplengtes) onder de kniehoogte: verworpen (bij de catch zijn de handen dicht bij de knieën, maar niet eronder). */
  wristBelowKneeTorsos: number
  /**
   * Identiteitstoets via de onderarm: de pols hoort op onderarmlengte van de elleboog te liggen. Met `forearmCheck` vervangt dit de
   * "onder de knie"-regel zodra de elleboog zichtbaar is (de hand bij de catch ligt gewoon onder het hoge kniepunt; zie docs hoofdstuk 14).
   * Zonder zichtbare elleboog blijft de "onder de knie"-regel gelden.
   */
  forearmCheck: boolean
  /** Toegestane onderarmlengte als factor van de mediane onderarmlengte. */
  forearmMin: number
  forearmMax: number
  /** Een weggevallen pols wordt tot zoveel seconden vanaf een geldig frame afgeleid uit elleboog + onderarm. */
  fallbackMaxGapSec: number
}

export const DEFAULT_WRIST_GATE: WristGateParams = {
  wristJumpTorsos: 0.5,
  wristJumpNeighbours: 2,
  wristBelowKneeTorsos: 0.15,
  forearmCheck: false,
  forearmMin: 0.6,
  forearmMax: 1.5,
  fallbackMaxGapSec: 0.4,
}

/**
 * Per frame of de pols plausibel is. Verworpen alleen bij (a) een sprong t.o.v. de buurframes of (b) een pols onder de kniehoogte.
 * Frames zonder pols (visibility te laag) of zonder persoon geven false. Handen dicht bij de knie bij de catch zijn gewoon geldig.
 */
export function wristPlausible(
  frames: Frame[],
  personIndex: number,
  side: Side,
  width: number,
  height: number,
  minVisibility: number,
  g: WristGateParams = DEFAULT_WRIST_GATE,
): boolean[] {
  const idx = SIDE_INDICES[side]
  const n = frames.length
  const wr: ({ x: number; y: number } | null)[] = new Array(n).fill(null)
  const kneeY: (number | null)[] = new Array(n).fill(null)
  const el: ({ x: number; y: number } | null)[] = new Array(n).fill(null)
  const torsos: number[] = []
  frames.forEach((f, i) => {
    const pose = f.persons[personIndex]?.smoothed
    if (!pose) return
    if (pose[idx.wrist]![3] >= minVisibility) wr[i] = { x: pose[idx.wrist]![0] * width, y: pose[idx.wrist]![1] * height }
    if (pose[idx.elbow]![3] >= minVisibility) el[i] = { x: pose[idx.elbow]![0] * width, y: pose[idx.elbow]![1] * height }
    if (pose[idx.knee]![3] >= minVisibility) kneeY[i] = pose[idx.knee]![1] * height
    if (pose[idx.shoulder]![3] >= minVisibility && pose[idx.hip]![3] >= minVisibility) {
      torsos.push(Math.hypot((pose[idx.shoulder]![0] - pose[idx.hip]![0]) * width, (pose[idx.shoulder]![1] - pose[idx.hip]![1]) * height))
    }
  })
  const T = torsos.length ? [...torsos].sort((a, b) => a - b)[torsos.length >> 1]! : 1
  const med = (a: number[]) => { const s = [...a].sort((x, y) => x - y); return s[s.length >> 1]! }
  const fa = wr.map((w, i) => (w && el[i] ? Math.hypot(w.x - el[i]!.x, w.y - el[i]!.y) : null)).filter((v): v is number => v !== null)
  const forearm = fa.length >= 5 ? med(fa) : null
  return wr.map((w, i) => {
    if (!w) return false
    if (g.forearmCheck && forearm !== null && el[i]) {
      const L = Math.hypot(w.x - el[i]!.x, w.y - el[i]!.y)
      if (L < g.forearmMin * forearm || L > g.forearmMax * forearm) return false
    } else {
      const ky = kneeY[i]
      if (ky !== null && ky !== undefined && w.y > ky + g.wristBelowKneeTorsos * T) return false
    }
    const nb: { x: number; y: number }[] = []
    for (let d = -g.wristJumpNeighbours; d <= g.wristJumpNeighbours; d++) {
      const q = i + d
      if (d !== 0 && q >= 0 && q < n && wr[q]) nb.push(wr[q]!)
    }
    if (nb.length >= 2) {
      const mx = med(nb.map((p) => p.x)), my = med(nb.map((p) => p.y))
      if (Math.hypot(w.x - mx, w.y - my) > g.wristJumpTorsos * T) return false
    }
    return true
  })
}

export type WristSource = 'gemeten' | 'onderarm'

/**
 * Polsspoor met terugval (patroon meerdere schatters, hoofdstuk 15): (1) de gemeten pols als die de poort haalt; (2) anders elleboog +
 * onderarmlengte langs de laatste bekende onderarmrichting (hoogstens `fallbackMaxGapSec` van een geldig frame; als de elleboog zichtbaar is).
 * De bron wordt per frame teruggegeven zodat de afgeleide waarden als "afgeleid" gemarkeerd kunnen worden.
 */
export function wristTrack(
  frames: Frame[], personIndex: number, side: Side, width: number, height: number, minVisibility: number, g: WristGateParams = DEFAULT_WRIST_GATE,
): { pos: ({ x: number; y: number } | null)[]; source: (WristSource | null)[] } {
  const idx = SIDE_INDICES[side]
  const n = frames.length
  const ok = wristPlausible(frames, personIndex, side, width, height, minVisibility, g)
  const pos: ({ x: number; y: number } | null)[] = new Array(n).fill(null)
  const source: (WristSource | null)[] = new Array(n).fill(null)
  const el: ({ x: number; y: number } | null)[] = new Array(n).fill(null)
  const meas: ({ x: number; y: number } | null)[] = new Array(n).fill(null)
  frames.forEach((f, i) => {
    const pose = f.persons[personIndex]?.smoothed
    if (!pose) return
    if (pose[idx.elbow]![3] >= minVisibility) el[i] = { x: pose[idx.elbow]![0] * width, y: pose[idx.elbow]![1] * height }
    if (pose[idx.wrist]![3] >= minVisibility) meas[i] = { x: pose[idx.wrist]![0] * width, y: pose[idx.wrist]![1] * height }
  })
  const lens: number[] = []
  for (let i = 0; i < n; i++) if (ok[i] && el[i] && meas[i]) lens.push(Math.hypot(meas[i]!.x - el[i]!.x, meas[i]!.y - el[i]!.y))
  const L = lens.length >= 5 ? [...lens].sort((a, b) => a - b)[lens.length >> 1]! : null
  for (let i = 0; i < n; i++) if (ok[i]) { pos[i] = meas[i] ?? null; source[i] = 'gemeten' }
  if (L === null) return { pos, source }
  const times = frames.map((f) => f.timeSec)
  for (let i = 0; i < n; i++) {
    if (pos[i] || !el[i]) continue
    // dichtstbijzijnde geldige gemeten frame met elleboog binnen het venster
    let best = -1
    for (let d = 1; d < n; d++) {
      for (const q of [i - d, i + d]) {
        if (q >= 0 && q < n && ok[q] && el[q] && meas[q] && Math.abs(times[q]! - times[i]!) <= g.fallbackMaxGapSec && (best < 0 || Math.abs(times[q]! - times[i]!) < Math.abs(times[best]! - times[i]!))) best = q
      }
      if (best >= 0 || (i - d < 0 && i + d >= n)) break
    }
    if (best < 0) continue
    const vx = meas[best]!.x - el[best]!.x, vy = meas[best]!.y - el[best]!.y
    const len = Math.hypot(vx, vy) || 1
    pos[i] = { x: el[i]!.x + (vx / len) * L, y: el[i]!.y + (vy / len) * L }
    source[i] = 'onderarm'
  }
  return { pos, source }
}
