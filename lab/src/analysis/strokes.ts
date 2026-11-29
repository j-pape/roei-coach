import type { Stroke, StrokeEvent, StrokeParams, StrokeResult } from './types'

const LOCALISE_WINDOW_SEC = 0.15

interface Sample {
  t: number
  v: number
}

/** Gauss-gladstrijking (zero-fase) op onregelmatige, geldige samples. Gewichten worden genormaliseerd. */
export function gaussSmooth(samples: Sample[], sigmaSec: number): Sample[] {
  if (sigmaSec <= 0) return samples.slice()
  const reach = 3 * sigmaSec
  const out: Sample[] = []
  let lo = 0
  for (let i = 0; i < samples.length; i++) {
    const t = samples[i]!.t
    while (samples[lo]!.t < t - reach) lo++
    let num = 0
    let den = 0
    for (let j = lo; j < samples.length && samples[j]!.t <= t + reach; j++) {
      const dt = samples[j]!.t - t
      const w = Math.exp(-(dt * dt) / (2 * sigmaSec * sigmaSec))
      num += w * samples[j]!.v
      den += w
    }
    out.push({ t, v: num / den })
  }
  return out
}

function percentile(sorted: number[], q: number): number {
  const pos = (sorted.length - 1) * q
  const lo = Math.floor(pos)
  const hi = Math.ceil(pos)
  return sorted[lo]! + (sorted[hi]! - sorted[lo]!) * (pos - lo)
}

interface Extremum {
  kind: 'max' | 'min'
  /** index in de gladgestreken samples */
  i: number
}

/** Hysterese-zigzag: wisselende maxima en minima waartussen de zwaai groter is dan `thr`. */
function zigzag(v: number[], thr: number): Extremum[] {
  const out: Extremum[] = []
  if (v.length < 3) return out
  let mode: 'any' | 'max' | 'min' = 'any'
  let candMax = 0
  let candMin = 0
  for (let i = 1; i < v.length; i++) {
    const x = v[i]!
    if (x > v[candMax]!) candMax = i
    if (x < v[candMin]!) candMin = i
    if (mode === 'any') {
      if (v[candMax]! - x > thr) {
        if (candMax > 0) out.push({ kind: 'max', i: candMax })
        mode = 'min'
        candMin = i
      } else if (x - v[candMin]! > thr) {
        if (candMin > 0) out.push({ kind: 'min', i: candMin })
        mode = 'max'
        candMax = i
      }
    } else if (mode === 'max') {
      if (v[candMax]! - x > thr) {
        out.push({ kind: 'max', i: candMax })
        mode = 'min'
        candMin = i
      }
    } else if (x - v[candMin]! > thr) {
      out.push({ kind: 'min', i: candMin })
      mode = 'max'
      candMax = i
    }
  }
  return out
}

/** Zoekt het extremum van `kind` in `s` binnen ±windowSec rond tijdstip t en verfijnt het. */
function localise(s: Sample[], t: number, kind: 'max' | 'min', windowSec: number): StrokeEvent {
  let best = -1
  for (let i = 0; i < s.length; i++) {
    if (Math.abs(s[i]!.t - t) > windowSec) continue
    if (best < 0 || (kind === 'max' ? s[i]!.v > s[best]!.v : s[i]!.v < s[best]!.v)) best = i
  }
  return best < 0 ? { timeSec: t, value: NaN } : refine(s, best)
}

/** Verfijnt het tijdstip van een extremum met een parabool door drie buurpunten. */
function refine(s: Sample[], i: number): StrokeEvent {
  const c = s[i]!
  if (i === 0 || i === s.length - 1) return { timeSec: c.t, value: c.v }
  const a = s[i - 1]!
  const b = s[i + 1]!
  // Lagrange-parabool; top bij t* = ...
  const denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
  if (denom === 0) return { timeSec: c.t, value: c.v }
  const A = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
  const B =
    (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
  if (A === 0) return { timeSec: c.t, value: c.v }
  const tStar = -B / (2 * A)
  if (!(tStar > a.t && tStar < b.t)) return { timeSec: c.t, value: c.v }
  return { timeSec: tStar, value: c.v }
}

/** Bouwt halen uit catches en finishes (catch tot volgende catch, finish ertussen) met SPM en voortschrijdende SPM. */
export function assembleStrokes(catches: StrokeEvent[], finishes: StrokeEvent[], params: StrokeParams): Stroke[] {
  const strokes: Stroke[] = []
  const chain: number[] = []
  for (let c = 0; c + 1 < catches.length; c++) {
    const c0 = catches[c]!
    const c1 = catches[c + 1]!
    const dur = c1.timeSec - c0.timeSec
    const fin = finishes.find((f) => f.timeSec > c0.timeSec && f.timeSec < c1.timeSec)
    if (!fin || dur > params.maxStrokeSec || dur < params.minStrokeSec) {
      chain.length = 0
      continue
    }
    chain.push(dur)
    const window = chain.slice(-params.rollingStrokes)
    const mean = window.reduce((a, b) => a + b, 0) / window.length
    strokes.push({
      index: strokes.length,
      catchTimeSec: c0.timeSec,
      finishTimeSec: fin.timeSec,
      nextCatchTimeSec: c1.timeSec,
      durationSec: dur,
      driveDurationSec: fin.timeSec - c0.timeSec,
      recoveryDurationSec: c1.timeSec - fin.timeSec,
      spm: 60 / dur,
      rollingSpm: 60 / mean,
      spmRobust: 60 / dur,
      tempoEstimated: false,
      rollingSpmRobust: 60 / mean,
    })
  }
  return strokes
}

/**
 * Detecteert catches (maxima van de handpositie), finishes (minima) en halen.
 * Zie docs/analyse-algoritmes.md voor de precieze beschrijving.
 */
export function detectStrokes(
  times: number[],
  handPosition: (number | null)[],
  params: StrokeParams,
): StrokeResult {
  const empty: StrokeResult = { catches: [], finishes: [], strokes: [] }
  const raw: Sample[] = []
  for (let i = 0; i < times.length; i++) {
    const v = handPosition[i]
    if (v !== null && v !== undefined && Number.isFinite(v)) raw.push({ t: times[i]!, v })
  }
  if (raw.length < 5) return empty

  const sm = gaussSmooth(raw, params.smoothingSigmaSec)
  const sorted = sm.map((s) => s.v).sort((a, b) => a - b)
  const range = percentile(sorted, 0.95) - percentile(sorted, 0.05)
  const thr = Math.max(params.minProminence, params.prominenceFraction * range)

  let ext = zigzag(
    sm.map((s) => s.v),
    thr,
  )

  // Minimale haalduur: van twee catches te dicht op elkaar blijft de hoogste staan,
  // samen met de finish ertussen verdwijnt de ander.
  let changed = true
  while (changed) {
    changed = false
    const maxIdx = ext.map((e, k) => (e.kind === 'max' ? k : -1)).filter((k) => k >= 0)
    for (let m = 0; m + 1 < maxIdx.length; m++) {
      const k1 = maxIdx[m]!
      const k2 = maxIdx[m + 1]!
      const e1 = ext[k1]!
      const e2 = ext[k2]!
      if (sm[e2.i]!.t - sm[e1.i]!.t < params.minStrokeSec) {
        const drop = sm[e1.i]!.v >= sm[e2.i]!.v ? k2 : k1
        const between = ext.findIndex((e, k) => e.kind === 'min' && k > k1 && k < k2)
        ext = ext.filter((_, k) => k !== drop && k !== between)
        changed = true
        break
      }
    }
  }

  const catches: StrokeEvent[] = []
  const finishes: StrokeEvent[] = []
  // Lokalisatie: een symmetrische Gauss verschuift een asymmetrische top (drive : recovery = 1 : 2)
  // richting de vlakkere kant. Daarom bepalen we het tijdstip op een lichter gladgestreken signaal.
  const loc = gaussSmooth(raw, params.smoothingSigmaSec / 2)
  for (const e of ext) {
    const ev = localise(loc, sm[e.i]!.t, e.kind, LOCALISE_WINDOW_SEC)
    ;(e.kind === 'max' ? catches : finishes).push(ev)
  }

  const strokes = assembleStrokes(catches, finishes, params)
  return { catches, finishes, strokes }
}
