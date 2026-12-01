// Slagen uit een riemhoekreeks (catch = meest naar voren = minimum, finish = meest naar achteren = maximum), arc, SPM,
// timing t.o.v. de slagroeier en koersstatistiek. Pure functies, getest op synthetische reeksen (tests/drone.test.ts).
import type { OarStroke } from './types'

export type Sig = (number | null)[]

export interface CycleParams {
  /** Minimale uitslag tussen een catch en een finish (graden) om als slag te tellen. */
  minSwingDeg: number
  /** Gladstrijken: venster in seconden (voortschrijdend gemiddelde). */
  smoothSec: number
  /** Minimale tijd tussen twee catches (s); 0,9 s = 66 spm. */
  minPeriodSec: number
}
export const DEFAULT_CYCLE_PARAMS: CycleParams = { minSwingDeg: 25, smoothSec: 0.1, minPeriodSec: 0.9 }

/** Vul gaten (null) lineair op tot `maxGapSec`; langere gaten blijven null. */
export function fillGaps(times: number[], sig: Sig, maxGapSec: number): Sig {
  const out = sig.slice()
  let i = 0
  while (i < sig.length) {
    if (sig[i] !== null) { i++; continue }
    let j = i
    while (j < sig.length && sig[j] === null) j++
    if (i > 0 && j < sig.length && times[j]! - times[i - 1]! <= maxGapSec) {
      const a = sig[i - 1]!, b = sig[j]!, ta = times[i - 1]!, tb = times[j]!
      for (let k = i; k < j; k++) out[k] = a + ((b - a) * (times[k]! - ta)) / (tb - ta)
    }
    i = j
  }
  return out
}

export function smoothSig(times: number[], sig: Sig, windowSec: number): Sig {
  const out: Sig = new Array(sig.length).fill(null)
  const half = windowSec / 2
  let lo = 0, hi = 0
  for (let i = 0; i < sig.length; i++) {
    if (sig[i] === null) continue
    while (times[lo]! < times[i]! - half) lo++
    while (hi < sig.length && times[hi]! <= times[i]! + half) hi++
    let s = 0, n = 0
    for (let k = lo; k < hi; k++) if (sig[k] !== null) { s += sig[k]!; n++ }
    out[i] = s / n
  }
  return out
}

/** Parabolische verfijning van een extremum rond index i: tijd van de top. */
function refine(times: number[], v: number[], i: number): number {
  if (i <= 0 || i >= v.length - 1) return times[i]!
  const ym = v[i - 1]!, y0 = v[i]!, yp = v[i + 1]!
  const den = ym - 2 * y0 + yp
  if (Math.abs(den) < 1e-9) return times[i]!
  const d = (0.5 * (ym - yp)) / den
  if (Math.abs(d) > 1) return times[i]!
  const h = d >= 0 ? times[i + 1]! - times[i]! : times[i]! - times[i - 1]!
  return times[i]! + d * h
}

/**
 * Zigzag-extremadetectie met hysterese: wisselt tussen "zoek minimum" en "zoek maximum"; een extremum geldt pas als het signaal er
 * minSwingDeg vanaf is teruggelopen. Geeft slagen (catch=min, daarna finish=max). Een slag = catch gevolgd door finish.
 */
export function detectStrokes(times: number[], angle: Sig, p: CycleParams = DEFAULT_CYCLE_PARAMS): OarStroke[] {
  // adaptief: eerst met de vaste drempel, dan opnieuw met de helft van de mediane uitslag (haalt ruisslagen en haperingen eruit)
  const first = detectStrokesOnce(times, angle, p)
  const med = median(first.map((s) => s.arcDeg))
  if (med !== null && 0.5 * med > p.minSwingDeg) return detectStrokesOnce(times, angle, { ...p, minSwingDeg: 0.5 * med })
  return first
}

function detectStrokesOnce(times: number[], angle: Sig, p: CycleParams): OarStroke[] {
  const n = times.length
  const filled = fillGaps(times, angle, 0.5)
  const sm = smoothSig(times, filled, p.smoothSec)
  const idx: number[] = []
  const v: number[] = []
  for (let i = 0; i < n; i++) if (sm[i] !== null) { idx.push(i); v.push(sm[i]!) }
  if (v.length < 3) return []
  const ts = idx.map((i) => times[i]!)
  type Ext = { k: number; kind: 'min' | 'max' }
  const ext: Ext[] = []
  let mode: 'unknown' | 'min' | 'max' = 'unknown'
  let kMin = 0, kMax = 0
  for (let k = 1; k < v.length; k++) {
    if (v[k]! < v[kMin]!) kMin = k
    if (v[k]! > v[kMax]!) kMax = k
    if (mode === 'unknown') {
      if (v[k]! - v[kMin]! >= p.minSwingDeg && kMin <= kMax) { ext.push({ k: kMin, kind: 'min' }); mode = 'max'; kMax = k }
      else if (v[kMax]! - v[k]! >= p.minSwingDeg && kMax <= kMin) { ext.push({ k: kMax, kind: 'max' }); mode = 'min'; kMin = k }
    } else if (mode === 'max') {
      if (v[kMax]! - v[k]! >= p.minSwingDeg) { ext.push({ k: kMax, kind: 'max' }); mode = 'min'; kMin = k }
    } else if (v[k]! - v[kMin]! >= p.minSwingDeg) { ext.push({ k: kMin, kind: 'min' }); mode = 'max'; kMax = k }
  }
  const strokes: OarStroke[] = []
  for (let e = 0; e + 1 < ext.length; e++) {
    const a = ext[e]!, b = ext[e + 1]!
    if (a.kind !== 'min' || b.kind !== 'max') continue
    strokes.push({
      tCatch: refine(ts, v, a.k), tFinish: refine(ts, v, b.k), catchDeg: v[a.k]!, finishDeg: v[b.k]!, arcDeg: v[b.k]! - v[a.k]!, periodSec: null,
    })
  }
  // minimale periode: te dicht op elkaar volgende catches (ruis) samenvoegen: behoud de diepste catch
  const out: OarStroke[] = []
  for (const s of strokes) {
    const last = out[out.length - 1]
    if (last && s.tCatch - last.tCatch < p.minPeriodSec) { if (s.catchDeg < last.catchDeg) out[out.length - 1] = s; continue }
    out.push(s)
  }
  for (let i = 0; i + 1 < out.length; i++) out[i]!.periodSec = out[i + 1]!.tCatch - out[i]!.tCatch
  return out
}

export function median(a: number[]): number | null {
  if (!a.length) return null
  const s = a.slice().sort((x, y) => x - y)
  const m = s.length >> 1
  return s.length % 2 ? s[m]! : (s[m - 1]! + s[m]!) / 2
}

/** Slagen per minuut uit de catch-tot-catch-perioden (mediaan, robuust). */
export function spmFromStrokes(strokes: OarStroke[]): number | null {
  const per = strokes.map((s) => s.periodSec).filter((x): x is number => x !== null && x > 0)
  const m = median(per)
  return m === null ? null : 60 / m
}

export interface SeatTiming { strokeIndex: number; catchMs: number | null; finishMs: number | null }

/**
 * Timing van een plaats t.o.v. de slagroeier: per haal van de slag het verschil (ms) van catch en finish met de dichtstbijzijnde catch/finish
 * van de plaats binnen een halve periode. Positief = later dan de slag. "De slag is de waarheid" (zoals bij het zijaanzicht).
 */
export function timingVsStroke(stroke: OarStroke[], seat: OarStroke[]): SeatTiming[] {
  const res: SeatTiming[] = []
  stroke.forEach((s, i) => {
    const half = (s.periodSec ?? 2) / 2
    let bc: number | null = null, bf: number | null = null
    for (const q of seat) {
      const dc = q.tCatch - s.tCatch
      if (Math.abs(dc) <= half && (bc === null || Math.abs(dc) < Math.abs(bc))) bc = dc
      const df = q.tFinish - s.tFinish
      if (Math.abs(df) <= half && (bf === null || Math.abs(df) < Math.abs(bf))) bf = df
    }
    res.push({ strokeIndex: i, catchMs: bc === null ? null : bc * 1000, finishMs: bf === null ? null : bf * 1000 })
  })
  return res
}

export function meanSd(a: number[]): { mean: number; sd: number } | null {
  if (!a.length) return null
  const m = a.reduce((x, y) => x + y, 0) / a.length
  const sd = Math.sqrt(a.reduce((x, y) => x + (y - m) ** 2, 0) / a.length)
  return { mean: m, sd }
}

/** Roerslag/koers: spreiding en uitslag van de heading (graden) over de reeks; yaw-snelheid in graden/s. */
export function headingStats(times: number[], headingDeg: Sig): { meanDeg: number; sdDeg: number; p2pDeg: number; maxRateDegS: number } | null {
  const v: number[] = [], t: number[] = []
  headingDeg.forEach((h, i) => { if (h !== null) { v.push(h); t.push(times[i]!) } })
  if (v.length < 3) return null
  const ms = meanSd(v)!
  let maxRate = 0
  const sm = smoothSig(t, v, 0.5) as number[]
  for (let i = 1; i < sm.length; i++) maxRate = Math.max(maxRate, Math.abs((sm[i]! - sm[i - 1]!) / (t[i]! - t[i - 1]!)))
  return { meanDeg: ms.mean, sdDeg: ms.sd, p2pDeg: Math.max(...v) - Math.min(...v), maxRateDegS: maxRate }
}

/** Symmetrie bij scullen: RMS-verschil (graden) tussen de hoekreeksen van links en rechts, gelijke tijdstippen. */
export function symmetryRmsDeg(a: Sig, b: Sig): { rms: number; meanDiff: number; n: number } | null {
  const d: number[] = []
  for (let i = 0; i < a.length; i++) if (a[i] !== null && b[i] !== null) d.push(a[i]! - b[i]!)
  if (d.length < 5) return null
  const m = d.reduce((x, y) => x + y, 0) / d.length
  return { rms: Math.sqrt(d.reduce((x, y) => x + y * y, 0) / d.length), meanDiff: m, n: d.length }
}

/**
 * Onafhankelijke SPM-schatting uit de autocorrelatie van de (gemiddelde) hoekreeks over 1,2 tot 6 s, voor de kruiscontrole op de slagdetector.
 * `angle` mag gaten (null) hebben; null als er te weinig overlappende paren zijn.
 */
export function spmAutocorr(times: number[], angle: Sig, fps: number, minSec = 1.2, maxSec = 6): number | null {
  const n = angle.length
  const vals = angle.filter((x): x is number => x !== null)
  if (vals.length < fps * 6) return null
  const mu = vals.reduce((a, b) => a + b, 0) / vals.length
  const L0 = Math.round(minSec * fps), L1 = Math.round(maxSec * fps)
  const r: number[] = []
  let best = 0
  for (let L = L0; L <= L1; L++) {
    let s = 0, c = 0
    for (let i = 0; i + L < n; i += 2) if (angle[i] !== null && angle[i + L] !== null) { s += (angle[i]! - mu) * (angle[i + L]! - mu); c++ }
    const v = c > 50 ? s / c : 0
    r.push(v)
    if (v > best) best = v
  }
  // eerste lokale top die minstens 90% van het maximum haalt (anders wint bij een zuivere reeks soms een veelvoud van de periode)
  let bestL = 0
  for (let k = 1; k + 1 < r.length; k++) if (r[k]! >= 0.9 * best && best > 0 && r[k]! >= r[k - 1]! && r[k]! >= r[k + 1]!) { bestL = L0 + k; break }
  void times
  return bestL ? 60 / (bestL / fps) : null
}
