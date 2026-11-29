import { LM, LANDMARK_COUNT } from '../../src/analysis/landmarks'
import type { Direction, Pose, RawFrame } from '../../src/analysis/types'
import { gauss, rng, strokeShape } from './synthetic'

export interface CycleOpts {
  spm: number
  direction: Direction
  durationSec?: number
  fps?: number
  noise?: number
  seed?: number
  /** pixels */
  width?: number
  height?: number
  t0?: number
  /** heupminimum loopt zoveel s achter op het kniemininimum */
  hipLagSec?: number
  /** perioden (begin, eind in s) waarin de enkel niet zichtbaar is */
  ankleHidden?: [number, number][]
  /** perioden zonder persoon */
  gaps?: [number, number][]
  /** polsen op de knie (zoals bij de catch) in deze perioden, met hoge zichtbaarheid */
  wristOnKnee?: [number, number][]
  /** polsen en ellebogen onzichtbaar */
  armsHidden?: [number, number][]
  dropFraction?: number
}

const deg = (d: number) => (d * Math.PI) / 180

/**
 * Roeier opgebouwd met voorwaartse kinematica uit hoekcurves: kniehoek en heuphoek zijn minimaal bij de catch,
 * ellebooghoek is minimaal bij de finish (catch + 1/3 cyclus). Camera staat stil; de boot vaart door het beeld.
 */
export function makeCycleFrames(o: CycleOpts): RawFrame[] {
  const { spm, direction: d, durationSec = 30, fps = 30, noise = 0.002, seed = 5, t0 = 0.4, hipLagSec = 0 } = o
  const W = o.width ?? 1280
  const H = o.height ?? 720
  const rand = rng(seed + spm)
  const n = Math.floor(durationSec * fps)
  const T = 60 / spm
  const L = 70 // pixels: dijbeen
  const frames: RawFrame[] = []
  const inRange = (t: number, rs?: [number, number][]) => !!rs?.some(([a, b]) => t >= a && t < b)
  for (let i = 0; i < n; i++) {
    const t = i / fps
    if (inRange(t, o.gaps) || (o.dropFraction && rand() < o.dropFraction)) {
      frames.push({ index: i, timeSec: t, persons: [] })
      continue
    }
    const s = strokeShape(t, spm, t0) // 1 = catch, 0 = finish
    const sh = strokeShape(t - hipLagSec, spm, t0)
    const K = 55 + 115 * (1 - s) // knie: 55 (catch) .. 170 (finish)
    const Hh = 35 + 80 * (1 - sh) // heup: 35 .. 115
    const E = 55 + 115 * s // elleboog: 55 (finish) .. 170 (catch)
    const alpha = deg(10)
    const cx = 300 + i * 1.2 // pan
    const hip = { x: cx, y: 400 }
    const px = (ang: number, len: number) => ({ x: Math.cos(ang) * len, y: -Math.sin(ang) * len }) // y-up -> beeld
    const thigh = px(alpha, L)
    const knee = { x: hip.x + thigh.x, y: hip.y + thigh.y }
    const shank = px(alpha + Math.PI + deg(K), L)
    const ankle = { x: knee.x + shank.x, y: knee.y + shank.y }
    const trunk = px(alpha + deg(Hh), 1.1 * L)
    const shoulder = { x: hip.x + trunk.x, y: hip.y + trunk.y }
    const upper = px(deg(-60), 0.8 * L)
    const elbow = { x: shoulder.x + upper.x, y: shoulder.y + upper.y }
    const fore = px(deg(120) - deg(E), 0.8 * L)
    const wrist = { x: elbow.x + fore.x, y: elbow.y + fore.y }
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0.1])
    const put = (idx: number, pt: { x: number; y: number }, vis = 0.95) => {
      // spiegelen voor richting -1: x rond het beeldmidden
      const x = d === 1 ? pt.x : W - pt.x
      pose[idx] = [x / W + noise * gauss(rand), pt.y / H + noise * gauss(rand), 0, vis]
    }
    const ankleVis = inRange(t, o.ankleHidden) ? 0.2 : 0.9
    const armsVis = inRange(t, o.armsHidden) ? 0.2 : 0.9
    const wr = inRange(t, o.wristOnKnee) ? { x: knee.x, y: knee.y + 60 } : wrist
    for (const side of ['left', 'right'] as const) {
      const I = side === 'left'
      put(I ? LM.leftShoulder : LM.rightShoulder, shoulder)
      put(I ? LM.leftHip : LM.rightHip, hip)
      put(I ? LM.leftKnee : LM.rightKnee, knee)
      put(I ? LM.leftAnkle : LM.rightAnkle, ankle, ankleVis)
      put(I ? LM.leftElbow : LM.rightElbow, elbow, armsVis)
      put(I ? LM.leftWrist : LM.rightWrist, wr, inRange(t, o.wristOnKnee) ? 0.99 : armsVis)
    }
    frames.push({ index: i, timeSec: t, persons: [pose] })
  }
  void T
  return frames
}

export const truthCatches = (spm: number, durationSec: number, t0 = 0.4): number[] => {
  const T = 60 / spm
  const out: number[] = []
  // top van de afgeronde vorm ligt op t0 + k T (de vorm is symmetrisch om u = 0 binnen de afronding)
  for (let t = t0; t < durationSec; t += T) out.push(t)
  return out
}
