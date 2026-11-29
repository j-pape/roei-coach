// Haaldetectie op basis van heup- en kniehoek (cyclussignaal) met periodeschatting.
// Camerapan en zoom hebben geen invloed: alleen hoeken tussen punten van hetzelfde lichaam.
// Zie docs/analyse-algoritmes.md.
import { angleAt, dist, type Pt } from './geometry'
import { DEFAULT_WRIST_GATE, wristPlausible, type WristGateParams } from './gates'
import type { LegModel } from './legs'
import { SIDE_INDICES } from './landmarks'
import { assembleStrokes, gaussSmooth } from './strokes'
import type { CycleParams, Direction, Frame, Side, StrokeEvent, StrokeParams, StrokeResult } from './types'

export interface CycleInputs {
  times: number[]
  knee: (number | null)[]
  hip: (number | null)[]
  /** Ellebooghoek, alleen met geldige (niet-verworpen) pols. */
  elbow: (number | null)[]
  /** direction * (pols.x - schouder.x) / torso; minimaal bij de finish. */
  wristShoulder: (number | null)[]
  ankleVis: number[]
}

/** Haalt de benodigde reeksen uit de gladgestreken landmarks. Pols binnen `wristKneeMinTorsos` van de knie wordt verworpen. */
export function cycleInputs(
  frames: Frame[],
  personIndex: number,
  side: Side,
  direction: Direction,
  width: number,
  height: number,
  minVisibility: number,
  gate: WristGateParams = DEFAULT_WRIST_GATE,
  legs: LegModel | null = null,
): CycleInputs {
  const idx = SIDE_INDICES[side]
  const wristOk = wristPlausible(frames, personIndex, side, width, height, minVisibility, gate)
  const out: CycleInputs = { times: [], knee: [], hip: [], elbow: [], wristShoulder: [], ankleVis: [] }
  for (const [fi, f] of frames.entries()) {
    out.times.push(f.timeSec)
    const p = f.persons[personIndex]?.smoothed
    if (!p) {
      out.knee.push(null)
      out.hip.push(null)
      out.elbow.push(null)
      out.wristShoulder.push(null)
      out.ankleVis.push(0)
      continue
    }
    const get = (i: number): Pt | null => (p[i]![3] >= minVisibility ? { x: p[i]![0] * width, y: p[i]![1] * height } : null)
    const sh = get(idx.shoulder)
    const hp = get(idx.hip)
    const kn = legs ? (legs.knee[fi] ?? null) : get(idx.knee)
    const an = legs ? (legs.foot[fi] ?? null) : get(idx.ankle)
    let wr = wristOk[fi] ? get(idx.wrist) : null
    const el = get(idx.elbow)
    const torso = sh && hp ? dist(sh, hp) : 0
    if (wr && torso <= 1e-6) wr = null
    out.hip.push(sh && hp && kn ? angleAt(sh, hp, kn) : null)
    out.knee.push(hp && kn && an ? angleAt(hp, kn, an) : null)
    out.elbow.push(sh && el && wr ? angleAt(sh, el, wr) : null)
    out.wristShoulder.push(sh && wr && torso > 1e-6 ? (direction * (wr.x - sh.x)) / torso : null)
    out.ankleVis.push(legs ? (an ? 1 : 0) : an ? p[idx.ankle]![3] : 0)
  }
  return out
}

interface S {
  t: number
  v: number
}

function percentile(sorted: number[], q: number): number {
  const pos = (sorted.length - 1) * q
  const lo = Math.floor(pos)
  const hi = Math.ceil(pos)
  return sorted[lo]! + (sorted[hi]! - sorted[lo]!) * (pos - lo)
}

/** Normalisatie: mediaan eraf, gedeeld door het bereik P5..P95. null bij te weinig spreiding. */
function normaliser(values: (number | null)[]): ((x: number) => number) | null {
  const v = values.filter((x): x is number => x !== null).sort((a, b) => a - b)
  if (v.length < 8) return null
  const range = percentile(v, 0.95) - percentile(v, 0.05)
  if (range < 1e-6) return null
  const med = percentile(v, 0.5)
  return (x) => (x - med) / range
}

/** Gefuseerd cyclussignaal: heup- en kniehoek (knie gewogen naar enkelzichtbaarheid). Minimaal bij de catch. */
export function fuseCycle(inp: CycleInputs, p: CycleParams, minVisibility: number): (number | null)[] {
  const nh = normaliser(inp.hip)
  const nk = normaliser(inp.knee)
  return inp.times.map((_, i) => {
    let num = 0
    let den = 0
    const h = inp.hip[i]
    if (nh && h !== null && h !== undefined) {
      num += p.hipWeight * nh(h)
      den += p.hipWeight
    }
    const k = inp.knee[i]
    if (nk && k !== null && k !== undefined) {
      const w = p.kneeWeight * Math.max(0, Math.min(1, (inp.ankleVis[i]! - minVisibility) / Math.max(1e-6, 1 - minVisibility)))
      const wEff = Math.max(w, 0.05 * p.kneeWeight)
      num += wEff * nk(k)
      den += wEff
    }
    return den > 0 ? num / den : null
  })
}

export interface PeriodEstimate {
  timeSec: number
  periodSec: number
  autocorr: number
}

const GRID_HZ = 30
const MAX_INTERP_GAP_SEC = 0.25

/** Periode per tijdvenster met een gemaskeerde, genormaliseerde autocorrelatie. */
export function estimatePeriods(samples: S[], p: CycleParams): PeriodEstimate[] {
  if (samples.length < 20) return []
  const t0 = samples[0]!.t
  const t1 = samples[samples.length - 1]!.t
  const n = Math.floor((t1 - t0) * GRID_HZ) + 1
  const x = new Float64Array(n)
  const m = new Uint8Array(n)
  let j = 0
  for (let g = 0; g < n; g++) {
    const tg = t0 + g / GRID_HZ
    while (j + 1 < samples.length && samples[j + 1]!.t < tg) j++
    const a = samples[j]!
    const b = samples[Math.min(j + 1, samples.length - 1)]!
    if (b.t === a.t) {
      if (Math.abs(a.t - tg) <= 1 / GRID_HZ) {
        x[g] = a.v
        m[g] = 1
      }
      continue
    }
    if (tg >= a.t && tg <= b.t && b.t - a.t <= MAX_INTERP_GAP_SEC) {
      x[g] = a.v + ((b.v - a.v) * (tg - a.t)) / (b.t - a.t)
      m[g] = 1
    }
  }
  const win = Math.min(n, Math.round(p.periodWindowSec * GRID_HZ))
  const hop = Math.max(1, Math.round(p.periodHopSec * GRID_HZ))
  const out: PeriodEstimate[] = []
  const starts: number[] = []
  for (let s = 0; s + win <= n; s += hop) starts.push(s)
  if (starts.length === 0 || starts[starts.length - 1]! + win < n) starts.push(Math.max(0, n - win))
  for (const s of new Set(starts)) {
    const e = s + win
    let sum = 0
    let cnt = 0
    for (let g = s; g < e; g++) if (m[g]) { sum += x[g]!; cnt++ }
    if (cnt < 0.4 * win) continue
    const mean = sum / cnt
    const lagMin = Math.max(2, Math.floor((60 / p.maxSpm) * GRID_HZ))
    const lagMax = Math.min(Math.floor((60 / p.minSpm) * GRID_HZ), Math.floor(win * 0.6))
    const R = new Float64Array(lagMax + 2)
    for (let L = lagMin - 1; L <= lagMax + 1; L++) {
      let num = 0, d1 = 0, d2 = 0, c = 0
      for (let g = s; g + L < e; g++) {
        if (!m[g] || !m[g + L]) continue
        const a = x[g]! - mean
        const b = x[g + L]! - mean
        num += a * b
        d1 += a * a
        d2 += b * b
        c++
      }
      R[L] = c >= 0.3 * win && d1 > 0 && d2 > 0 ? num / Math.sqrt(d1 * d2) : -1
    }
    let rMax = -1
    for (let L = lagMin; L <= lagMax; L++) rMax = Math.max(rMax, R[L]!)
    if (rMax < p.minAutocorr) continue
    let best = -1
    for (let L = lagMin; L <= lagMax; L++) {
      if (R[L]! >= 0.85 * rMax && R[L]! >= R[L - 1]! && R[L]! >= R[L + 1]!) {
        best = L
        break
      }
    }
    if (best < 0) continue
    // parabolische verfijning
    const y0 = R[best - 1]!, y1 = R[best]!, y2 = R[best + 1]!
    const den = y0 - 2 * y1 + y2
    const off = den < 0 ? (0.5 * (y0 - y2)) / den : 0
    out.push({ timeSec: t0 + (s + win / 2) / GRID_HZ, periodSec: (best + Math.max(-1, Math.min(1, off))) / GRID_HZ, autocorr: y1 })
  }
  return out
}

export function periodAt(est: PeriodEstimate[], t: number): number | null {
  if (est.length === 0) return null
  if (t <= est[0]!.timeSec) return est[0]!.periodSec
  for (let i = 0; i + 1 < est.length; i++) {
    const a = est[i]!, b = est[i + 1]!
    if (t <= b.timeSec) return a.periodSec + ((b.periodSec - a.periodSec) * (t - a.timeSec)) / (b.timeSec - a.timeSec)
  }
  return est[est.length - 1]!.periodSec
}

interface Cand {
  t: number
  v: number
  prom: number
}

/** Lokale minima met prominentie (hoogte tot de laagste omringende "pas" aan beide kanten). */
function minima(sm: S[]): Cand[] {
  const out: Cand[] = []
  for (let i = 1; i + 1 < sm.length; i++) {
    const v = sm[i]!.v
    if (!(v <= sm[i - 1]!.v && v < sm[i + 1]!.v)) continue
    let lmax = v
    for (let k = i - 1; k >= 0; k--) { if (sm[k]!.v < v) break; lmax = Math.max(lmax, sm[k]!.v) }
    let rmax = v
    for (let k = i + 1; k < sm.length; k++) { if (sm[k]!.v < v) break; rmax = Math.max(rmax, sm[k]!.v) }
    out.push({ t: sm[i]!.t, v, prom: Math.min(lmax, rmax) - v })
  }
  return out
}

/** Catch-kandidaten: reeks minima met een onderlinge afstand van ongeveer de periode, robuust voor ontbrekende slagen. */
export function pickCatches(sm: S[], est: PeriodEstimate[], p: CycleParams): Cand[] {
  const cands = minima(sm).filter((c) => c.prom >= 0.5 * p.minProminence)
  const events: Cand[] = []
  const used = new Set<Cand>()
  const tEnd = sm[sm.length - 1]!.t
  const tStart = sm[0]!.t
  const extend = (from: Cand, dirSign: 1 | -1) => {
    let cur = from.t
    let miss = 0
    for (;;) {
      const T = periodAt(est, cur)
      if (T === null) return
      const lo = dirSign === 1 ? cur + (1 - p.spacingTolerance) * T : cur - (1 + p.spacingTolerance) * T
      const hi = dirSign === 1 ? cur + (1 + p.spacingTolerance) * T : cur - (1 - p.spacingTolerance) * T
      if (lo > tEnd || hi < tStart) return
      let best: Cand | null = null
      let bestScore = Infinity
      for (const c of cands) {
        if (used.has(c) || c.t < lo || c.t > hi) continue
        const score = c.v + (0.3 * Math.abs(Math.abs(c.t - cur) - T)) / T
        if (score < bestScore) { best = c; bestScore = score }
      }
      if (best) {
        used.add(best)
        events.push(best)
        cur = best.t
        miss = 0
      } else {
        miss++
        if (miss > p.maxMissedBeats) return
        cur += dirSign * T
      }
    }
  }
  for (;;) {
    let seed: Cand | null = null
    for (const c of cands) {
      if (used.has(c) || c.prom < p.minProminence) continue
      const T = periodAt(est, c.t)
      if (T === null) continue
      // alleen een nieuwe reeks beginnen op een plek die geen enkele bestaande reeks had kunnen bereiken
      if (events.some((e) => Math.abs(e.t - c.t) < (1 + p.spacingTolerance) * T)) continue
      if (!seed || c.v < seed.v) seed = c
    }
    if (!seed) break
    used.add(seed)
    events.push(seed)
    extend(seed, 1)
    extend(seed, -1)
  }
  return events.sort((a, b) => a.t - b.t)
}

function parabola(s: S[], i: number): number {
  if (i <= 0 || i >= s.length - 1) return s[i]!.t
  const a = s[i - 1]!, c = s[i]!, b = s[i + 1]!
  const denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
  if (denom === 0) return c.t
  const A = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
  const B = (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
  if (A === 0) return c.t
  const ts = -B / (2 * A)
  return ts > a.t && ts < b.t ? ts : c.t
}

/** Tijd van het extremum van `series` in [t0, t1]; null bij te weinig of te randgebonden data. */
function extremumTime(
  times: number[],
  series: (number | null)[],
  t0: number,
  t1: number,
  kind: 'min' | 'max',
  sigma: number,
  needCoverage: number,
  edgeFraction: number,
): number | null {
  const raw: S[] = []
  for (let i = 0; i < times.length; i++) {
    const v = series[i]
    if (v !== null && v !== undefined && times[i]! >= t0 - 3 * sigma && times[i]! <= t1 + 3 * sigma) raw.push({ t: times[i]!, v })
  }
  const inside = raw.filter((s) => s.t >= t0 && s.t <= t1)
  if (inside.length < 4) return null
  if (inside[inside.length - 1]!.t - inside[0]!.t < needCoverage * (t1 - t0)) return null
  const sm = gaussSmooth(raw, sigma)
  let best = -1
  for (let i = 0; i < sm.length; i++) {
    if (sm[i]!.t < t0 || sm[i]!.t > t1) continue
    if (best < 0 || (kind === 'min' ? sm[i]!.v < sm[best]!.v : sm[i]!.v > sm[best]!.v)) best = i
  }
  if (best < 0) return null
  const tt = parabola(sm, best)
  if (edgeFraction > 0 && (tt < t0 + edgeFraction * (t1 - t0) || tt > t1 - edgeFraction * (t1 - t0))) return null
  return tt
}

/**
 * Haaldetectie met heup- en kniehoek. Catch = minimum van de kniehoek (verfijnd met het heupminimum),
 * finish = minimum van de ellebooghoek / pols-schouderafstand, anders het heupmaximum (achteroverlig).
 */
export function detectStrokesCycle(inp: CycleInputs, params: StrokeParams, minVisibility: number): StrokeResult {
  const p = params.cycle
  const empty: StrokeResult = { catches: [], finishes: [], strokes: [] }
  const fused = fuseCycle(inp, p, minVisibility)
  const raw: S[] = []
  for (let i = 0; i < inp.times.length; i++) if (fused[i] !== null) raw.push({ t: inp.times[i]!, v: fused[i]! })
  if (raw.length < 20) return empty
  const est = estimatePeriods(raw, p)
  if (est.length === 0) return empty
  const sm = gaussSmooth(raw, p.smoothingSigmaSec)
  const picked = pickCatches(sm, est, p)
  if (picked.length === 0) return empty

  const sigmaLoc = Math.max(0.02, p.smoothingSigmaSec * 0.6)
  const catches: StrokeEvent[] = picked.map((c) => {
    const T = periodAt(est, c.t) ?? 2.4
    const w = 0.15 * T
    const tk = extremumTime(inp.times, inp.knee, c.t - w, c.t + w, 'min', sigmaLoc, 0.6, 0)
    const th = extremumTime(inp.times, inp.hip, c.t - w, c.t + w, 'min', sigmaLoc, 0.6, 0)
    let t = c.t
    if (tk !== null && th !== null) t = Math.abs(tk - th) <= 0.1 * T ? (p.kneeWeight * tk + p.hipWeight * th) / (p.kneeWeight + p.hipWeight) : tk
    else if (tk !== null) t = tk
    else if (th !== null) t = th
    return { timeSec: t + p.catchOffsetSec, value: c.v }
  })

  const finishes: StrokeEvent[] = []
  for (let k = 0; k < catches.length; k++) {
    const c0 = catches[k]!.timeSec
    const next = catches[k + 1]?.timeSec
    const T = next !== undefined && next - c0 <= params.maxStrokeSec ? next - c0 : (periodAt(est, c0) ?? 2.4)
    if (next === undefined && c0 + p.finishWindowEnd * T > inp.times[inp.times.length - 1]!) continue
    const t0 = c0 + p.finishWindowStart * T
    const t1 = c0 + p.finishWindowEnd * T
    const te = extremumTime(inp.times, inp.elbow, t0, t1, 'min', sigmaLoc, 0.6, 0.08)
    const tw = extremumTime(inp.times, inp.wristShoulder, t0, t1, 'min', sigmaLoc, 0.6, 0.08)
    let t: number | null = null
    if (te !== null && tw !== null) t = Math.abs(te - tw) <= 0.1 * T ? (te + tw) / 2 : te
    else t = te ?? tw
    if (t === null) t = extremumTime(inp.times, inp.hip, t0, t1, 'max', sigmaLoc, 0.6, 0.0)
    if (t === null) continue
    finishes.push({ timeSec: t, value: 0 })
  }
  return { catches, finishes, strokes: assembleStrokes(catches, finishes, params) }
}
