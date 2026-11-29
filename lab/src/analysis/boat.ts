// Bootkader: de eigen verplaatsing van de boot per frame, met terugvallen (meerdere schatters + fusie, zie estimate.ts).
// Prioriteit: (1) romp-volgen (hull KLT), (later: pin/rigger-volgen), (later: één-klik voetsteun), (laatste redmiddel) heupgemiddelde.
// Zie docs/analyse-algoritmes.md hoofdstuk 14 en 15.
import type { Estimate } from './estimate'
import type { Pt } from './geometry'
import { SIDE_INDICES } from './landmarks'
import { gaussSmooth } from './strokes'
import { DEFAULT_BOAT_PARAMS, type BoatParams, type Frame, type Side } from './types'

export type BoatSource = 'hull' | 'hull-interp' | 'hipMean-bridge' | 'hipMean'

/** Bootkader per frame: offset (px, t.o.v. het eerste frame) = beeld - boot, dus boot = beeld - offset. */
export interface BoatFrame {
  /** Hoofdbron voor de hele clip: 'hull' (romp-volgen) of 'hipMean' (terugval). */
  source: 'hull' | 'hipMean'
  /** Gladgestreken verplaatsing per frame (pixels). */
  offset: Pt[]
  /** Per frame: gemeten door het romp-volgen (niet geïnterpoleerd of overbrugd). */
  measured: boolean[]
  /** Per frame de gebruikte schatter en het vertrouwen. */
  estimate: Estimate<Pt>[]
  /** Aandeel gemeten frames (alleen betekenisvol bij source 'hull'). */
  coverage: number
}

/** Heupgemiddelde (boxcar over `windowSec`, gecentreerd) in pixels, null waar de heup ontbreekt. Terugvalreferentie. */
export function hipMeanReference(frames: Frame[], personIndex: number, side: Side, width: number, height: number, windowSec: number, minVisibility = 0.1): (Pt | null)[] {
  const idx = SIDE_INDICES[side]
  const n = frames.length
  const hip: (Pt | null)[] = frames.map((f) => {
    const p = f.persons[personIndex]?.smoothed
    return p && p[idx.hip]![3] >= minVisibility ? { x: p[idx.hip]![0] * width, y: p[idx.hip]![1] * height } : null
  })
  const out: (Pt | null)[] = new Array(n).fill(null)
  const hs: number[] = []
  for (let i = 0; i < n; i++) if (hip[i]) hs.push(i)
  const half = windowSec / 2
  let a = 0, b = 0
  for (let k = 0; k < hs.length; k++) {
    const t = frames[hs[k]!]!.timeSec
    while (frames[hs[a]!]!.timeSec < t - half) a++
    if (b < k) b = k
    while (b + 1 < hs.length && frames[hs[b + 1]!]!.timeSec <= t + half) b++
    let sx = 0, sy = 0
    for (let q = a; q <= b; q++) { sx += hip[hs[q]!]!.x; sy += hip[hs[q]!]!.y }
    out[hs[k]!] = { x: sx / (b - a + 1), y: sy / (b - a + 1) }
  }
  return out
}

const hullConfidence = (inliers: number): number => Math.min(1, 0.5 + inliers / 40)

function smoothPoints(times: number[], pts: Pt[], sigma: number): Pt[] {
  if (sigma <= 0 || pts.length < 3) return pts
  const sx = gaussSmooth(times.map((t, i) => ({ t, v: pts[i]!.x })), sigma)
  const sy = gaussSmooth(times.map((t, i) => ({ t, v: pts[i]!.y })), sigma)
  return pts.map((_, i) => ({ x: sx[i]!.v, y: sy[i]!.v }))
}

/**
 * Bouwt het bootkader. Met voldoende gemeten romp-frames (>= minCoverage) is het hull-kader de primaire schatter: gemeten frames
 * zijn 'hull'; gaten tot maxBridgeSec worden lineair overbrugd ('hull-interp', lager vertrouwen); langere gaten volgen de beweging
 * van het heupgemiddelde, vastgehouden aan de laatste meting ('hipMean-bridge', laag vertrouwen). Is er te weinig dekking, dan is het
 * hele kader het heupgemiddelde ('hipMean'). De verplaatsing wordt daarna gladgestreken (Gauss, smoothingSigmaSec).
 */
export function buildBoatFrame(
  frames: Frame[],
  personIndex: number,
  side: Side,
  width: number,
  height: number,
  p: BoatParams = DEFAULT_BOAT_PARAMS,
  hipWindowSec = 2.4,
): BoatFrame {
  const n = frames.length
  const times = frames.map((f) => f.timeSec)
  const meas = frames.map((f) => !!f.boat && f.boat.ok)
  const have = frames.filter((f) => f.boat).length
  const coverage = n ? meas.filter(Boolean).length / n : 0
  const R = hipMeanReference(frames, personIndex, side, width, height, hipWindowSec)
  // heupgemiddelde-offset t.o.v. de eerste beschikbare waarde (continu doorgetrokken over ontbrekende heupen)
  const hipOff: Pt[] = []
  let first: Pt | null = null
  let lastR: Pt = { x: 0, y: 0 }
  for (let i = 0; i < n; i++) {
    if (R[i]) { if (!first) first = R[i]!; lastR = { x: R[i]!.x - first.x, y: R[i]!.y - first.y } }
    hipOff.push({ ...lastR })
  }
  if (have === 0 || coverage < p.minCoverage || meas.filter(Boolean).length < 2) {
    return {
      source: 'hipMean',
      offset: hipOff,
      measured: new Array(n).fill(false),
      estimate: hipOff.map((v) => ({ value: v, confidence: 0.2, source: 'hipMean' })),
      coverage,
    }
  }
  const raw: Pt[] = new Array(n)
  const est: Estimate<Pt>[] = new Array(n)
  const okIdx = meas.map((m, i) => (m ? i : -1)).filter((i) => i >= 0)
  const val = (i: number): Pt => ({ x: frames[i]!.boat!.tx, y: frames[i]!.boat!.ty })
  let k = 0
  for (let i = 0; i < n; i++) {
    if (meas[i]) {
      raw[i] = val(i)
      est[i] = { value: raw[i]!, confidence: hullConfidence(frames[i]!.boat!.inliers), source: 'hull' }
      continue
    }
    while (k + 1 < okIdx.length && okIdx[k + 1]! < i) k++
    const prevI = okIdx[k]! < i ? okIdx[k]! : -1
    const nextI = okIdx.find((q) => q > i) ?? -1
    if (prevI >= 0 && nextI >= 0 && times[nextI]! - times[prevI]! <= p.maxBridgeSec) {
      const f = (times[i]! - times[prevI]!) / (times[nextI]! - times[prevI]!)
      const a = val(prevI), b = val(nextI)
      raw[i] = { x: a.x + f * (b.x - a.x), y: a.y + f * (b.y - a.y) }
      est[i] = { value: raw[i]!, confidence: 0.5, source: 'hull-interp' }
    } else {
      const anchor = prevI >= 0 ? prevI : nextI
      const a = val(anchor)
      raw[i] = { x: a.x + (hipOff[i]!.x - hipOff[anchor]!.x), y: a.y + (hipOff[i]!.y - hipOff[anchor]!.y) }
      est[i] = { value: raw[i]!, confidence: 0.2, source: 'hipMean-bridge' }
    }
  }
  const offset = smoothPoints(times, raw, p.smoothingSigmaSec)
  return { source: 'hull', offset, measured: meas, estimate: est.map((e, i) => ({ ...e, value: offset[i]! })), coverage }
}

/** Bootkader volledig uit het heupgemiddelde (de terugval), los van eventuele romp-metingen. */
export function buildHipMeanBoat(frames: Frame[], personIndex: number, side: Side, width: number, height: number, hipWindowSec = 2.4): BoatFrame {
  return buildBoatFrame(frames.map((f) => ({ ...f, boat: undefined })), personIndex, side, width, height, DEFAULT_BOAT_PARAMS, hipWindowSec)
}

export interface StrokeQuality {
  /** Aandeel gemeten (niet overbrugde) frames in de slag. */
  okFraction: number
  /** Gemeten frames vlak bij catch en finish. */
  nearEvents: boolean
  /** Betrouwbaar: hull-kader, genoeg gemeten frames en een meting rond catch en finish. */
  reliable: boolean
  source: 'hull' | 'hipMean'
  /** Plausibiliteitscontroles van het gebruikte kader (leeg = alles plausibel); zie strokeAssess.ts. */
  checks?: string[]
  /** Controles die het hull-kader niet haalde (ook als het heupgemiddelde is gekozen). */
  hullChecks?: string[]
  /** Voetanker (beenmodel) van deze slag: gekozen bootreferentie ('hipMean' = terugval) en of geen enkele referentie een mogelijk been gaf. */
  legs?: { source: 'hull' | 'hipMean'; uncertain: boolean }
  /** Meetwaarden achter de controles. */
  metrics?: { slideT: number | null; finishKneeDeg: number | null; catchKneeDeg: number | null; monotonic: number | null; ankleSpreadT: number | null }
}

/** Betrouwbaarheid van het bootkader over één slag (catch, finish, volgende catch). */
export function strokeQuality(boat: BoatFrame, times: number[], c0: number, f0: number, c1: number, p: BoatParams = DEFAULT_BOAT_PARAMS): StrokeQuality {
  const at = (t: number) => { let b = 0; for (let i = 0; i < times.length; i++) if (Math.abs(times[i]! - t) < Math.abs(times[b]! - t)) b = i; return b }
  const i0 = at(c0), i1 = at(f0), i2 = at(c1)
  if (boat.source !== 'hull' || i2 <= i0) return { okFraction: 0, nearEvents: false, reliable: false, source: boat.source }
  let ok = 0
  for (let i = i0; i <= i2; i++) if (boat.measured[i]) ok++
  const okFraction = ok / (i2 - i0 + 1)
  const near = (i: number) => { for (let q = Math.max(0, i - p.nearEventFrames); q <= Math.min(times.length - 1, i + p.nearEventFrames); q++) if (boat.measured[q]) return true; return false }
  const nearEvents = near(i0) && near(i1)
  return { okFraction, nearEvents, reliable: okFraction >= p.minStrokeOkFraction && nearEvents, source: 'hull' }
}
