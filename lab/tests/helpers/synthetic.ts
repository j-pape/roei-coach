import { LM, LANDMARK_COUNT } from '../../src/analysis/landmarks'
import type { Direction, Pose, RawFrame } from '../../src/analysis/types'

/** Deterministische PRNG (mulberry32). */
export function rng(seed: number): () => number {
  let a = seed >>> 0
  return () => {
    a = (a + 0x6d2b79f5) >>> 0
    let t = a
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

export function gauss(rand: () => number): number {
  const u = Math.max(rand(), 1e-12)
  const v = rand()
  return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v)
}

export const DRIVE_FRACTION = 1 / 3
/** Breedte (als fractie van de cyclus) waarmee de keerpunten worden afgerond. */
const CORNER_WIDTH = 0.04

/** Hoekig verloop: 1 -> 0 in de drive (1/3 van de cyclus), 0 -> 1 in de recovery (2/3). */
function sharpShape(u: number): number {
  const w = ((u % 1) + 1) % 1
  return w < DRIVE_FRACTION ? 1 - w / DRIVE_FRACTION : (w - DRIVE_FRACTION) / (1 - DRIVE_FRACTION)
}

/**
 * Genormaliseerde haalfase s(t) in 0..1: 1 = catch (handen vooruit), 0 = finish.
 * Asymmetrisch (drive : recovery = 1 : 2) met ongeveer rechte flanken en afgeronde keerpunten,
 * zoals een echte handbeweging. De cyclus begint op t0 (faseverloop u = 0 = scherpe catch).
 */
export function strokeShape(t: number, spm: number, t0 = 0.3): number {
  const T = 60 / spm
  const u = (t - t0) / T
  const n = 24
  let sum = 0
  for (let k = 0; k < n; k++) sum += sharpShape(u + CORNER_WIDTH * ((k + 0.5) / n - 0.5))
  return sum / n
}

/** Tijdstippen van de top (catch) van de afgeronde vorm: numeriek bepaald, per cyclus. */
export const catchTimes = (spm: number, durationSec: number, t0 = 0.3): number[] => {
  const T = 60 / spm
  let bestU = 0
  let best = -Infinity
  for (let k = -500; k <= 500; k++) {
    const u = k / 10000
    const v = strokeShape(t0 + u * T, spm, t0)
    if (v > best + 1e-12) {
      best = v
      bestU = u
    }
  }
  const out: number[] = []
  for (let t = t0 + bestU * T; t < durationSec; t += T) if (t >= 0) out.push(t)
  return out
}

export interface TrajectoryOpts {
  spm: number
  durationSec?: number
  fps?: number
  noise?: number
  dropped?: number
  seed?: number
  t0?: number
}

/** Handpositie-signaal (torso-lengtes) met ruis en weggevallen frames (null). */
export function makeHandSignal(o: TrajectoryOpts): { times: number[]; values: (number | null)[] } {
  const { spm, durationSec = 30, fps = 30, noise = 0.01, dropped = 4, seed = 1, t0 = 0.3 } = o
  const rand = rng(seed + spm)
  const n = Math.floor(durationSec * fps)
  const times: number[] = []
  const values: (number | null)[] = []
  for (let i = 0; i < n; i++) {
    const t = i / fps
    times.push(t)
    values.push(0.1 + 1.1 * strokeShape(t, spm, t0) + noise * gauss(rand))
  }
  // een paar losse weggevallen frames en één dubbele
  for (let k = 0; k < dropped; k++) {
    const i = 20 + Math.floor(rand() * (n - 40))
    values[i] = null
    if (k === 0) values[i + 1] = null
  }
  return { times, values }
}

/** Een eenvoudige roeier als 33 landmarks (alleen zijde 'left' en 'right' gelijk, rechterzijde iets verschoven). */
export function makeRowerFrames(
  o: TrajectoryOpts & { direction: Direction; width?: number; height?: number },
): RawFrame[] {
  const { spm, durationSec = 20, fps = 30, noise = 0.0015, direction, seed = 3, t0 = 0.3 } = o
  const width = o.width ?? 1280
  const height = o.height ?? 720
  const rand = rng(seed + spm)
  const n = Math.floor(durationSec * fps)
  const frames: RawFrame[] = []
  const hipX = 0.5
  const hipY = 0.62
  const torsoPx = 0.2 * height // schouder-heup in pixels
  for (let i = 0; i < n; i++) {
    const t = i / fps
    const s = strokeShape(t, spm, t0) // 1 = catch
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [hipX, hipY, 0, 0.1])
    const set = (idx: number, xPx: number, yPx: number, vis = 0.95) => {
      pose[idx] = [
        hipX + (direction * xPx) / width + noise * gauss(rand),
        hipY + yPx / height + noise * gauss(rand),
        0,
        vis,
      ]
    }
    // romphelling: +25 graden (voorover) bij catch, -20 bij finish
    const incl = ((-20 + 45 * s) * Math.PI) / 180
    const shoulderX = torsoPx * Math.sin(incl)
    const shoulderY = -torsoPx * Math.cos(incl)
    // handen: x van heup in torso-lengtes 0.1 .. 1.2
    const handX = (0.1 + 1.1 * s) * torsoPx
    // knie: dichter bij de heup (in x) bij finish... bij catch knie hoog en dichtbij
    const kneeX = torsoPx * (0.9 + 0.5 * (1 - s))
    const kneeY = -torsoPx * 0.25 * s
    const ankleX = torsoPx * (0.9 + 0.5 * (1 - s) + 0.9 * s) + 0.0
    const ankleY = torsoPx * 0.45
    for (const [sh, el, wr, hp, kn, an, he, fi] of [
      [LM.leftShoulder, LM.leftElbow, LM.leftWrist, LM.leftHip, LM.leftKnee, LM.leftAnkle, LM.leftHeel, LM.leftFootIndex],
      [LM.rightShoulder, LM.rightElbow, LM.rightWrist, LM.rightHip, LM.rightKnee, LM.rightAnkle, LM.rightHeel, LM.rightFootIndex],
    ] as const) {
      const vis = sh === LM.leftShoulder ? 0.95 : 0.6
      set(sh, shoulderX, shoulderY, vis)
      set(wr, handX, shoulderY * 0.55, vis)
      set(el, (shoulderX + handX) / 2, shoulderY * 0.6 + torsoPx * 0.15 * (1 - s), vis)
      set(hp, 0, 0, vis)
      set(kn, kneeX, kneeY, vis)
      set(an, ankleX, ankleY, vis)
      set(he, ankleX - torsoPx * 0.1, ankleY + torsoPx * 0.05, vis)
      set(fi, ankleX + torsoPx * 0.15, ankleY + torsoPx * 0.05, vis)
    }
    pose[LM.nose] = [hipX + (direction * (shoulderX * 1.1)) / width, hipY + (shoulderY * 1.3) / height, 0, 0.9]
    frames.push({ index: i, timeSec: t, persons: [pose] })
  }
  return frames
}
