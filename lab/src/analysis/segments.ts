// Bijdrage van benen, rug en armen aan de handvatsnelheid tijdens de drive (proxy, geen kracht).
// Zie docs/analyse-algoritmes.md hoofdstuk 11. Pure TypeScript, geen DOM.
import type { BoatFrame, StrokeQuality } from './boat'
import { DEFAULT_WRIST_GATE, wristTrack } from './gates'
import { dist, slidingMean } from './geometry'
import { SIDE_INDICES } from './landmarks'
import { gaussSmooth } from './strokes'
import { cutLegs, DEFAULT_LEGS_EXT, legsExtension } from './legsExtension'
import { turningCycle } from './strokeMetrics'
import type { Direction, Frame, Side } from './types'

export interface SegmentParams {
  /** Heupgemiddelde met naar binnen geschoven randvensters (opgenomen video), zie `slidingMean`. Standaard uit. */
  edgeShift?: boolean
  /** Gauss (s) op de relatieve posities voor het differentiëren. */
  smoothingSigmaSec: number
  /** Zware Gauss (s) op het voetpunt: de voetenplank staat vast in de boot, dus alleen de langzame beweging van boot en camera blijft over. */
  footSigmaSec: number
  /**
   * Referentie voor de boot (de voetenplank staat vast in de boot): 'foot' = zwaar gladgestreken voetpunt (enkel, hiel of voorvoet),
   * 'hipMean' = de heup gemiddeld over een haal (`boatWindowSec`); werkt als de voetpunten onbetrouwbaar zijn.
   */
  reference: 'foot' | 'hipMean'
  /** Venster (±s) voor het voetanker (mediaan van zekere enkels in bootcoördinaten) bij het hull-bootkader. */
  anchorWindowSec: number
  /** Venster (s) voor het gemiddelde bij 'hipMean': ongeveer een haalperiode. */
  boatWindowSec: number
  /** Pols-poort (zie gates.ts): sprong t.o.v. buurframes en pols onder de kniehoogte, in romplengtes. */
  wristJumpTorsos: number
  wristBelowKneeTorsos: number
  /** Pols via de onderarmtoets in plaats van de knieregel, en terugval op elleboog + onderarm (gates.ts, wristTrack). */
  wristForearm: boolean
  /** Gaten tot zoveel seconden worden lineair overbrugd. */
  maxGapSec: number
  /** Aantal punten per drive (0..100%). */
  points: number
  /** Minimaal aandeel geldige samples in een drive voor een geldige curve. */
  minCoverage: number
  /** Gemiddelde over de laatste zoveel halen (ghost). */
  averageStrokes: number
  /** Een piek telt pas mee boven dit aandeel van de maximale handvatsnelheid. */
  peakMinFraction: number
}

export const DEFAULT_SEGMENT_PARAMS: SegmentParams = {
  smoothingSigmaSec: 0.06,
  footSigmaSec: 0.5,
  reference: 'hipMean',
  boatWindowSec: 2.4,
  anchorWindowSec: 4,
  wristJumpTorsos: 0.5,
  wristBelowKneeTorsos: 0.15,
  wristForearm: true,
  maxGapSec: 0.3,
  points: 101,
  minCoverage: 0.7,
  averageStrokes: 5,
  peakMinFraction: 0.1,
}

export type SegmentName = 'legs' | 'trunk' | 'arms'
export const SEGMENTS: readonly SegmentName[] = ['legs', 'trunk', 'arms']

/** Snelheden in torso-lengtes per seconde; positief = langs de bootas in de richting van de drive (handen weg van de voeten, naar het lichaam). */
export interface SegmentSeries {
  times: number[]
  legs: (number | null)[]
  trunk: (number | null)[]
  arms: (number | null)[]
  /** legs + trunk + arms (handvat t.o.v. de voetenplank); null als een segment ontbreekt. */
  handle: (number | null)[]
  torsoPx: number
  /** Per frame: de pols is afgeleid uit elleboog + onderarm (niet gemeten). */
  armsDerived: boolean[]
  /** Per frame: rechte afstand heup-enkel in T (zichtbaarheid >= 0,5), null als een van beide ontbreekt. Voor het strekmoment van de benen (legsExtension.ts). Ontbreekt in handgemaakte reeksen. */
  reach?: (number | null)[]
}

interface S { t: number; v: number }

function fillAndSmooth(samples: S[], times: number[], maxGap: number, sigma: number): (number | null)[] {
  // lineaire overbrugging van korte gaten op het frameraster, dan Gauss
  const out: (number | null)[] = new Array(times.length).fill(null)
  if (samples.length < 3) return out
  const filled: S[] = []
  let j = 0
  for (let i = 0; i < times.length; i++) {
    const t = times[i]!
    while (j + 1 < samples.length && samples[j + 1]!.t <= t + 1e-9) j++
    const a = samples[j]!
    const b = samples[Math.min(j + 1, samples.length - 1)]!
    if (Math.abs(a.t - t) < 1e-9) filled.push({ t, v: a.v })
    else if (a.t < t && b.t > t && b.t - a.t <= maxGap) filled.push({ t, v: a.v + ((b.v - a.v) * (t - a.t)) / (b.t - a.t) })
  }
  if (filled.length < 3) return out
  const sm = gaussSmooth(filled, sigma)
  const at = new Map(sm.map((s) => [s.t, s.v]))
  times.forEach((t, i) => { const v = at.get(t); if (v !== undefined) out[i] = v })
  return out
}

/** Centrale differentie op het frameraster; null als een buur ontbreekt of te ver weg ligt. */
function derivative(times: number[], v: (number | null)[], maxStep: number): (number | null)[] {
  return v.map((_, i) => {
    const a = v[i - 1], b = v[i + 1]
    if (a === null || a === undefined || b === null || b === undefined) return null
    const dt = times[i + 1]! - times[i - 1]!
    return dt > 0 && dt <= 2 * maxStep ? (b - a) / dt : null
  })
}

export function segmentSeries(
  frames: Frame[],
  personIndex: number,
  side: Side,
  direction: Direction,
  width: number,
  height: number,
  minVisibility: number,
  p: SegmentParams = DEFAULT_SEGMENT_PARAMS,
  /** Bootkader; met een hull-kader wordt de benenterm `hip - boot - anker` in bootcoördinaten, anders de referentie uit `p.reference`. */
  boat: BoatFrame | null = null,
): SegmentSeries {
  const useBoat = !!boat && boat.source !== 'hipMean'
  const idx = SIDE_INDICES[side]
  const times = frames.map((f) => f.timeSec)
  const n = frames.length
  const footS: S[] = [], legsS: S[] = [], trunkS: S[] = [], armsS: S[] = []
  const torsos: number[] = []
  // polsspoor: gemeten (jump- en onderarmtoets) met terugval op elleboog + onderarmlengte, bron per frame
  const wrist = wristTrack(frames, personIndex, side, width, height, minVisibility, { ...DEFAULT_WRIST_GATE, wristJumpTorsos: p.wristJumpTorsos, wristBelowKneeTorsos: p.wristBelowKneeTorsos, forearmCheck: p.wristForearm })
  const ankleBX: (number | null)[] = new Array(n).fill(null)
  const hipX: (number | null)[] = new Array(n).fill(null)
  const shX: (number | null)[] = new Array(n).fill(null)
  const wrX: (number | null)[] = new Array(n).fill(null)
  const armsDerived: boolean[] = new Array(n).fill(false)
  const reachPx: (number | null)[] = new Array(n).fill(null)
  frames.forEach((f, i) => {
    const pose = f.persons[personIndex]?.smoothed
    if (!pose) return
    const pt = (k: number) => (pose[k]![3] >= minVisibility ? { x: pose[k]![0] * width, y: pose[k]![1] * height } : null)
    const sh = pt(idx.shoulder), hp = pt(idx.hip)
    const foot = pt(idx.ankle) ?? pt(idx.heel) ?? pt(idx.footIndex)
    const wr = wrist.pos[i] ?? null
    const torso = sh && hp ? dist(sh, hp) : 0
    if (torso > 1e-6) torsos.push(torso)
    if (foot) footS.push({ t: f.timeSec, v: foot.x })
    if (useBoat) { const an = pt(idx.ankle); if (an) ankleBX[i] = an.x - boat!.offset[i]!.x }
    if (hp) hipX[i] = hp.x
    if (sh) shX[i] = sh.x
    {
      const hv = pose[idx.hip]![3], av = pose[idx.ankle]![3]
      if (hv >= DEFAULT_LEGS_EXT.minVisibility && av >= DEFAULT_LEGS_EXT.minVisibility) reachPx[i] = Math.hypot((pose[idx.hip]![0] - pose[idx.ankle]![0]) * width, (pose[idx.hip]![1] - pose[idx.ankle]![1]) * height)
    }
    if (wr && torso > 1e-6) { wrX[i] = wr.x; if (wrist.source[i] === 'onderarm') armsDerived[i] = true }
  })
  const torsoPx = torsos.length ? [...torsos].sort((a, b) => a - b)[torsos.length >> 1]! : 1
  // bootreferentie: zware laagdoorlaat op het voetpunt (of heupgemiddelde over een haal), naar het frameraster geïnterpoleerd
  let refSamples: S[] = footS
  if (!useBoat && p.reference === 'hipMean') {
    const hs: S[] = []
    for (let i = 0; i < n; i++) if (hipX[i] !== null) hs.push({ t: times[i]!, v: hipX[i]! })
    // schuivend gemiddelde over `boatWindowSec` (boxcar): middelt de periodieke beenbeweging weg, de boot- en camerabeweging blijft
    const sm = slidingMean(hs.map((q) => q.t), hs.map((q) => q.v), p.boatWindowSec, p.edgeShift ?? false)
    refSamples = hs.map((q, k) => ({ t: q.t, v: sm[k]! }))
  }
  const footSm = refSamples.length >= 3 ? (p.reference === 'hipMean' ? refSamples : gaussSmooth(refSamples, p.footSigmaSec)) : []
  // hull-kader: voetanker = lokale mediaan van zekere enkels in bootcoördinaten (±anchorWindowSec), daarna zwaar gladgestreken
  let anchorBX: (number | null)[] = []
  if (useBoat) {
    const idxs = ankleBX.map((v, i) => (v !== null ? i : -1)).filter((i) => i >= 0)
    const gmed = idxs.length ? [...idxs.map((i) => ankleBX[i]!)].sort((a, b) => a - b)[idxs.length >> 1]! : 0
    const raw: S[] = []
    for (let i = 0; i < n; i++) {
      const w = idxs.filter((q) => Math.abs(times[q]! - times[i]!) <= p.anchorWindowSec).map((q) => ankleBX[q]!)
      raw.push({ t: times[i]!, v: w.length >= 5 ? [...w].sort((a, b) => a - b)[w.length >> 1]! : gmed })
    }
    anchorBX = gaussSmooth(raw, p.footSigmaSec).map((s) => s.v)
  }
  const footAt = fillAndSmooth(footSm.map((s) => ({ t: s.t, v: s.v })), times, p.maxGapSec * 4, 1e-9)
  for (let i = 0; i < n; i++) {
    if (useBoat) {
      if (hipX[i] !== null) legsS.push({ t: times[i]!, v: hipX[i]! - boat!.offset[i]!.x - (anchorBX[i] ?? 0) })
      if (shX[i] !== null && hipX[i] !== null) trunkS.push({ t: times[i]!, v: shX[i]! - hipX[i]! })
      if (wrX[i] !== null && shX[i] !== null) armsS.push({ t: times[i]!, v: wrX[i]! - shX[i]! })
      continue
    }
    const fx = footAt[i]
    if (fx === null || fx === undefined) continue
    if (hipX[i] !== null) legsS.push({ t: times[i]!, v: hipX[i]! - fx })
    if (shX[i] !== null && hipX[i] !== null) trunkS.push({ t: times[i]!, v: shX[i]! - hipX[i]! })
    if (wrX[i] !== null && shX[i] !== null) armsS.push({ t: times[i]!, v: wrX[i]! - shX[i]! })
  }
  const step = n > 1 ? (times[n - 1]! - times[0]!) / (n - 1) : 1 / 30
  const sign = -direction / torsoPx
  const vel = (samples: S[]) =>
    derivative(times, fillAndSmooth(samples, times, p.maxGapSec, p.smoothingSigmaSec), Math.max(step * 3, p.maxGapSec)).map((v) => (v === null ? null : v * sign))
  const legs = vel(legsS), trunk = vel(trunkS), arms = vel(armsS)
  const handle = times.map((_, i) => (legs[i] !== null && trunk[i] !== null && arms[i] !== null ? legs[i]! + trunk[i]! + arms[i]! : null))
  const reach = reachPx.map((r) => (r === null ? null : r / torsoPx))
  return { times, legs, trunk, arms, handle, torsoPx, armsDerived, reach }
}

export interface Drive {
  catchSec: number
  finishSec: number
}

export interface DriveProfile {
  strokeIndex: number
  catchSec: number
  finishSec: number
  /** Curven op `points` fasepunten (0..100% van de drive); null-waarden ontbreken. */
  legs: (number | null)[]
  trunk: (number | null)[]
  arms: (number | null)[]
  handle: (number | null)[]
  /** Tijdstip van de piek per segment als % van de drive; null als er geen duidelijke piek is of de curve ontbreekt. */
  peakPct: Record<SegmentName, number | null>
  valid: boolean
}

function sampleAt(times: number[], v: (number | null)[], t: number): number | null {
  let lo = 0, hi = times.length - 1
  if (hi < 0 || t < times[0]! || t > times[hi]!) return null
  while (lo < hi) { const m = (lo + hi) >> 1; if (times[m]! < t) lo = m + 1; else hi = m }
  const b = lo, a = Math.max(0, lo - 1)
  const va = v[a], vb = v[b]
  if (va === null || va === undefined || vb === null || vb === undefined) return null
  if (times[b] === times[a]) return vb
  return va + ((vb - va) * (t - times[a]!)) / (times[b]! - times[a]!)
}

function smoothCurve(c: (number | null)[], half = 2): (number | null)[] {
  return c.map((_, i) => {
    let s = 0, k = 0
    for (let j = Math.max(0, i - half); j <= Math.min(c.length - 1, i + half); j++) if (c[j] !== null) { s += c[j]!; k++ }
    return k >= half + 1 ? s / k : null
  })
}

/** Zet de segmentreeksen om naar profielen per drive. */
export function driveProfiles(series: SegmentSeries, drives: Drive[], p: SegmentParams = DEFAULT_SEGMENT_PARAMS): DriveProfile[] {
  return drives.map((d, strokeIndex) => {
    const pts = p.points
    const curve = (v: (number | null)[]) => {
      const c: (number | null)[] = []
      let ok = 0
      for (let k = 0; k < pts; k++) {
        const x = sampleAt(series.times, v, d.catchSec + ((d.finishSec - d.catchSec) * k) / (pts - 1))
        c.push(x)
        if (x !== null) ok++
      }
      return ok / pts >= p.minCoverage ? smoothCurve(c) : (new Array(pts).fill(null) as (number | null)[])
    }
    const legs = curve(series.legs), trunk = curve(series.trunk), arms = curve(series.arms)
    const handle = legs.map((_, i) => (legs[i] !== null && trunk[i] !== null && arms[i] !== null ? legs[i]! + trunk[i]! + arms[i]! : null))
    const maxHandle = Math.max(0, ...handle.filter((x): x is number => x !== null), ...legs.filter((x): x is number => x !== null), ...trunk.filter((x): x is number => x !== null))
    const peak = (c: (number | null)[]): number | null => {
      let best = -1
      c.forEach((v, i) => { if (v !== null && (best < 0 || v > c[best]!)) best = i })
      return best >= 0 && c[best]! > p.peakMinFraction * maxHandle && maxHandle > 0 ? (100 * best) / (pts - 1) : null
    }
    // benen en rug zijn nodig; ontbreken de armen (pols verworpen of onzichtbaar), dan blijft het profiel geldig zonder armcurve
    const valid = legs.some((x) => x !== null) && trunk.some((x) => x !== null)
    return { strokeIndex, catchSec: d.catchSec, finishSec: d.finishSec, legs, trunk, arms, handle, peakPct: { legs: peak(legs), trunk: peak(trunk), arms: peak(arms) }, valid }
  })
}

/** Gemiddelde profiel (per fasepunt) van de laatste `n` geldige profielen vóór en inclusief index `upTo`. */
export function averageProfile(profiles: DriveProfile[], upTo: number, n: number): { legs: (number | null)[]; trunk: (number | null)[]; arms: (number | null)[] } | null {
  const use = profiles.slice(0, upTo + 1).filter((q) => q.valid).slice(-n)
  if (use.length === 0) return null
  const avg = (key: SegmentName) =>
    use[0]![key].map((_, i) => {
      const v = use.map((q) => q[key][i]).filter((x): x is number => x !== null)
      return v.length ? v.reduce((a, b) => a + b, 0) / v.length : null
    })
  return { legs: avg('legs'), trunk: avg('trunk'), arms: avg('arms') }
}

/** Drives uit een lijst catches en finishes (bijv. coach-events): elke catch met de eerstvolgende finish erna vóór de volgende catch. */
export function drivesFromEvents(catches: number[], finishes: number[], maxDriveSec = 3): Drive[] {
  const cs = [...catches].sort((a, b) => a - b)
  const fs = [...finishes].sort((a, b) => a - b)
  const out: Drive[] = []
  cs.forEach((c, i) => {
    const next = cs[i + 1] ?? Infinity
    const f = fs.find((x) => x > c && x < next)
    if (f !== undefined && f - c <= maxDriveSec) out.push({ catchSec: c, finishSec: f })
  })
  return out
}

// ---- volledige slagcyclus: drive (catch -> finish) en recover (finish -> volgende catch) ----

export interface Cycle {
  catchSec: number
  finishSec: number
  nextCatchSec: number
}

/** Cycli uit catches en finishes: elke catch met de finish erna en de volgende catch; samen hoogstens `maxCycleSec`. */
export function cyclesFromEvents(catches: number[], finishes: number[], maxCycleSec = 6): Cycle[] {
  const cs = [...catches].sort((a, b) => a - b)
  const fs = [...finishes].sort((a, b) => a - b)
  const out: Cycle[] = []
  for (let i = 0; i + 1 < cs.length; i++) {
    const c = cs[i]!, n = cs[i + 1]!
    const f = fs.find((x) => x > c && x < n)
    if (f !== undefined && n - c <= maxCycleSec) out.push({ catchSec: c, finishSec: f, nextCatchSec: n })
  }
  return out
}

export interface CycleProfile {
  strokeIndex: number
  catchSec: number
  finishSec: number
  nextCatchSec: number
  /** Aandeel van de cyclus (0..1) waar de finish ligt: de drive-fractie (echte tijdsverhoudingen). */
  finishFrac: number
  /** Curven op `cyclePoints` punten over de hele cyclus (0..100%, echte tijd); null = ontbreekt. De benen zijn 0 vanaf het strekmoment (`legsExtSec`). */
  legs: (number | null)[]
  trunk: (number | null)[]
  arms: (number | null)[]
  /** "Niet toegewezen": de beensnelheid die na het strekmoment is weggevallen (legs + rest + trunk + arms = handvat). 0 zonder strekmoment. */
  rest: (number | null)[]
  /** Strekmoment van de benen (s, op de tijdas van de video) volgens het keerpuntvenster van de drive; null = niet vast te stellen (dan ongewijzigd, ≈). */
  legsExtSec: number | null
  legsExtUncertain: boolean
  /** Piektijd in de drive: % van de drive waar de snelheid (positief) het hoogst is. */
  peakDrivePct: Record<SegmentName, number | null>
  /** Piektijd in de recover: % van de recover waar de snelheid het meest negatief is (het segment beweegt dan het snelst terug). */
  peakRecoveryPct: Record<SegmentName, number | null>
  valid: boolean
  /** Aandeel van de armsamples in deze slag dat uit elleboog + onderarm is afgeleid (pols niet gemeten of verworpen). */
  armsDerivedFraction: number
  /** Betrouwbaarheid van het bootkader over deze slag (bootreferentie onzeker = niet als waarheid tonen). */
  quality: StrokeQuality | null
}

export const CYCLE_POINTS = 201

export function cycleProfiles(
  series: SegmentSeries,
  cycles: Cycle[],
  p: SegmentParams = DEFAULT_SEGMENT_PARAMS,
  points = CYCLE_POINTS,
  quality: ((c: Cycle) => StrokeQuality) | null = null,
): CycleProfile[] {
  return cycles.map((cy, strokeIndex) => {
    const dur = cy.nextCatchSec - cy.catchSec
    const finishFrac = (cy.finishSec - cy.catchSec) / dur
    const curve = (v: (number | null)[]) => {
      const c: (number | null)[] = []
      let ok = 0
      for (let k = 0; k < points; k++) {
        const x = sampleAt(series.times, v, cy.catchSec + (dur * k) / (points - 1))
        c.push(x)
        if (x !== null) ok++
      }
      return ok / points >= p.minCoverage ? smoothCurve(c, 3) : (new Array(points).fill(null) as (number | null)[])
    }
    // strekmoment op het keerpuntvenster van de drive (zelfde moment als de kentallen), daarna de benen n.v.t.
    const turn = turningCycle(series, cy)
    const ext = legsExtension(series, turn ? turn.catchSec : cy.catchSec, turn ? turn.finishSec : cy.finishSec)
    const cut = cutLegs(series.times, series.legs, ext.sec, cy.finishSec, cy.nextCatchSec)
    const legs = curve(cut.legs), trunk = curve(series.trunk), arms = curve(series.arms), rest = curve(cut.rest)
    const iF = Math.round(finishFrac * (points - 1))
    const all = [legs, trunk, arms]
    const maxDrive = Math.max(0, ...all.flatMap((c) => c.slice(0, iF + 1).filter((x): x is number => x !== null)))
    const peakD = (c: (number | null)[]): number | null => {
      let best = -1
      for (let i = 0; i <= iF; i++) if (c[i] !== null && (best < 0 || c[i]! > c[best]!)) best = i
      return best >= 0 && iF > 0 && c[best]! > p.peakMinFraction * maxDrive && maxDrive > 0 ? (100 * best) / iF : null
    }
    const peakR = (c: (number | null)[]): number | null => {
      let best = -1
      for (let i = iF; i < points; i++) if (c[i] !== null && (best < 0 || c[i]! < c[best]!)) best = i
      return best >= 0 && points - 1 - iF > 0 && c[best]! < -p.peakMinFraction * maxDrive && maxDrive > 0 ? (100 * (best - iF)) / (points - 1 - iF) : null
    }
    const valid = legs.some((x) => x !== null) && trunk.some((x) => x !== null)
    return {
      strokeIndex, catchSec: cy.catchSec, finishSec: cy.finishSec, nextCatchSec: cy.nextCatchSec, finishFrac,
      legs, trunk, arms, rest, legsExtSec: ext.sec, legsExtUncertain: ext.uncertain,
      peakDrivePct: { legs: peakD(legs), trunk: peakD(trunk), arms: peakD(arms) },
      peakRecoveryPct: { legs: peakR(legs), trunk: peakR(trunk), arms: peakR(arms) },
      valid,
      armsDerivedFraction: (() => {
        let d = 0, a = 0
        for (let i = 0; i < series.times.length; i++) if (series.times[i]! >= cy.catchSec && series.times[i]! < cy.nextCatchSec && series.arms[i] !== null) { a++; if (series.armsDerived[i]) d++ }
        return a ? d / a : 0
      })(),
      quality: quality ? quality(cy) : null,
    }
  })
}

/** Gemiddelde (per punt) van de laatste `n` geldige cycli vóór en inclusief `upTo`. */
export function averageCycle(profiles: CycleProfile[], upTo: number, n: number): { legs: (number | null)[]; trunk: (number | null)[]; arms: (number | null)[]; rest: (number | null)[]; finishFrac: number; legsExtFrac: number | null } | null {
  const use = profiles.slice(0, upTo + 1).filter((q) => q.valid).slice(-n)
  if (use.length === 0) return null
  const avg = (key: SegmentName | 'rest') =>
    use[0]![key].map((_, i) => {
      const v = use.map((q) => q[key][i]).filter((x): x is number => x !== null)
      return v.length ? v.reduce((a, b) => a + b, 0) / v.length : null
    })
  const ef = use.filter((q) => q.legsExtSec !== null).map((q) => (q.legsExtSec! - q.catchSec) / (q.nextCatchSec - q.catchSec))
  return { legs: avg('legs'), trunk: avg('trunk'), arms: avg('arms'), rest: avg('rest'), finishFrac: use.reduce((a, q) => a + q.finishFrac, 0) / use.length, legsExtFrac: ef.length ? ef.reduce((a, b) => a + b, 0) / ef.length : null }
}

/**
 * Volgordecontrole volgens de coach.
 * Drive (benen -> rug -> armen): "armen buigen te vroeg" als de armpiek vóór de benenpiek valt, "rug opent te vroeg" als de rugpiek vóór de benenpiek valt.
 * Recover: armen en rug mogen door elkaar lopen (hun onderlinge volgorde wordt niet beoordeeld), de benen (slide) komen laatst:
 * "slide te vroeg" als de benenpiek vóór de armenpiek of de rugpiek valt.
 */
export type DriveCheck = 'ok' | 'armsEarly' | 'trunkEarly' | 'armsAndTrunkEarly'
export type RecoveryCheck = 'ok' | 'slideEarly'
export function sequenceChecks(c: CycleProfile): { drive: DriveCheck | null; recovery: RecoveryCheck | null } {
  const d = c.peakDrivePct, r = c.peakRecoveryPct
  let drive: DriveCheck | null = null
  if (d.legs !== null && d.trunk !== null && d.arms !== null) {
    const armsEarly = d.arms < d.legs
    const trunkEarly = d.trunk < d.legs
    drive = armsEarly && trunkEarly ? 'armsAndTrunkEarly' : armsEarly ? 'armsEarly' : trunkEarly ? 'trunkEarly' : 'ok'
  }
  const recovery: RecoveryCheck | null = r.legs === null || r.trunk === null || r.arms === null ? null : r.legs < r.arms || r.legs < r.trunk ? 'slideEarly' : 'ok'
  return { drive, recovery }
}

// ---- volgorde en timing in ms (fase 4): welke uitspraken de data betrouwbaar toont ----

export interface SequenceParams {
  /** Een afwijking in de volgorde wordt alleen gemeld als het verschil tussen de pieken minstens zoveel ms is (≈ 1,5 beeld bij 30 fps; kleiner is meetruis van de piekkeuze). */
  marginMs: number
  /** Start van een segment = het moment waarop zijn curve voor het eerst `onsetFraction` van de eigen piek (drive) of dal (recover) haalt. */
  onsetFraction: number
  /** Is meer dan dit aandeel van de armsamples afgeleid (geen gemeten pols), dan worden geen uitspraken over de armen gedaan. */
  armsDerivedMax: number
  /** Een afwijking van minstens zoveel ms mag stellig worden gemeld (`firm`); tussen `marginMs` en `firmMs` alleen als "mogelijk". Onderbouwing: zie docs, hoofdstuk 16.1. */
  firmMs: number
}
export const DEFAULT_SEQUENCE_PARAMS: SequenceParams = { marginMs: 50, onsetFraction: 0.2, armsDerivedMax: 0.5, firmMs: 100 }

/**
 * Soort afwijking. Drive (benen -> rug -> armen): `trunkBeforeLegs` (rug opent te vroeg), `armsBeforeLegs` (armen buigen te vroeg).
 * Recover (armen en rug door elkaar, benen laatst): `legsBeforeArms`, `legsBeforeTrunk` (slide te vroeg).
 */
export type SequenceFindingKind = 'trunkBeforeLegs' | 'armsBeforeLegs' | 'legsBeforeArms' | 'legsBeforeTrunk'
export interface SequenceFinding { kind: SequenceFindingKind; leadMs: number; /** true = stellig te melden (>= firmMs); false = alleen "mogelijk" (tussen marginMs en firmMs). */ firm: boolean }
export type SegmentMs = Record<SegmentName, number | null>

export interface SequenceTiming {
  /** Duur van de drive en de recover op het profielraster (ms). */
  driveMs: number
  recoveryMs: number
  /** Piektijd per segment in ms: drive vanaf de catch, recover vanaf de finish (null = geen duidelijke piek). */
  drivePeakMs: SegmentMs
  recoveryPeakMs: SegmentMs
  /** Starttijd per segment in ms (zelfde referentie als de piek). */
  driveOnsetMs: SegmentMs
  recoveryOnsetMs: SegmentMs
  /** 'ok' = volgorde klopt (binnen de marge), 'early' = afwijking(en) in de lijst, 'unknown' = te weinig pieken om iets te zeggen. */
  drive: 'ok' | 'early' | 'unknown'
  recovery: 'ok' | 'early' | 'unknown'
  driveFindings: SequenceFinding[]
  recoveryFindings: SequenceFinding[]
  /** 'firm' = slag betrouwbaar, armen gemeten en een gemeten bootreferentie (romp of voetenbord; het heupgemiddelde is een benadering); 'tentative' = slag onzeker of armen afgeleid (alleen met voorbehoud tonen); 'none' = geen uitspraak. */
  statement: 'firm' | 'tentative' | 'none'
}

/**
 * Volgorde en timing van één slag in ms. Pure functie van het cyclusprofiel (piektijden, curves, kwaliteit).
 * Regels: zie docs/analyse-algoritmes.md hoofdstuk 16. Het oordeel (ok/early) volgt de regels van `sequenceChecks`, maar een afwijking telt pas
 * vanaf `marginMs`; de ms-verschillen komen uit de piekfasen op het profielraster (drive: % van de drive, recover: % van de recover).
 */
export function sequenceTiming(c: CycleProfile, p: SequenceParams = DEFAULT_SEQUENCE_PARAMS): SequenceTiming {
  const points = c.legs.length
  const dur = (c.nextCatchSec - c.catchSec) * 1000
  const iF = Math.round(c.finishFrac * (points - 1))
  const driveMs = (dur * iF) / (points - 1)
  const recoveryMs = (dur * (points - 1 - iF)) / (points - 1)
  const curve = (s: SegmentName) => c[s]
  const mk = (f: (s: SegmentName) => number | null): SegmentMs => ({ legs: f('legs'), trunk: f('trunk'), arms: f('arms') })
  const drivePeakMs = mk((s) => (c.peakDrivePct[s] === null ? null : (c.peakDrivePct[s]! / 100) * driveMs))
  const recoveryPeakMs = mk((s) => (c.peakRecoveryPct[s] === null ? null : (c.peakRecoveryPct[s]! / 100) * recoveryMs))
  const gridMs = dur / (points - 1)
  const driveOnsetMs = mk((s) => {
    if (drivePeakMs[s] === null) return null
    const cv = curve(s)
    let peak = -Infinity
    for (let i = 0; i <= iF; i++) if (cv[i] !== null && cv[i]! > peak) peak = cv[i]!
    const thr = p.onsetFraction * peak
    for (let i = 0; i <= iF; i++) {
      const v = cv[i]
      if (v === null || v! < thr) continue
      const prev = i > 0 ? cv[i - 1] : null
      const frac = prev !== null && prev !== undefined && v! > prev ? (thr - prev) / (v! - prev) : 1
      return (i - 1 + frac) * gridMs < 0 ? 0 : (i - 1 + frac) * gridMs
    }
    return null
  })
  const recoveryOnsetMs = mk((s) => {
    if (recoveryPeakMs[s] === null) return null
    const cv = curve(s)
    let low = Infinity
    for (let i = iF; i < points; i++) if (cv[i] !== null && cv[i]! < low) low = cv[i]!
    const thr = p.onsetFraction * low
    for (let i = iF; i < points; i++) {
      const v = cv[i]
      if (v === null || v! > thr) continue
      const prev = i > iF ? cv[i - 1] : null
      const frac = prev !== null && prev !== undefined && v! < prev ? (thr - prev) / (v! - prev) : 1
      const t = (i - 1 + frac) * gridMs - iF * gridMs
      return t < 0 ? 0 : t
    }
    return null
  })
  const dl = drivePeakMs.legs, dt = drivePeakMs.trunk, da = drivePeakMs.arms
  const rl = recoveryPeakMs.legs, rt = recoveryPeakMs.trunk, ra = recoveryPeakMs.arms
  const armsOk = c.armsDerivedFraction <= p.armsDerivedMax
  const driveFindings: SequenceFinding[] = []
  const recoveryFindings: SequenceFinding[] = []
  let drive: SequenceTiming['drive'] = 'unknown'
  if (dl !== null && dt !== null && da !== null) {
    if (dl - dt >= p.marginMs) driveFindings.push({ kind: 'trunkBeforeLegs', leadMs: dl - dt, firm: dl - dt >= p.firmMs })
    if (dl - da >= p.marginMs && armsOk) driveFindings.push({ kind: 'armsBeforeLegs', leadMs: dl - da, firm: dl - da >= p.firmMs })
    drive = driveFindings.length ? 'early' : 'ok'
  }
  let recovery: SequenceTiming['recovery'] = 'unknown'
  if (rl !== null && rt !== null && ra !== null) {
    if (ra - rl >= p.marginMs && armsOk) recoveryFindings.push({ kind: 'legsBeforeArms', leadMs: ra - rl, firm: ra - rl >= p.firmMs })
    if (rt - rl >= p.marginMs) recoveryFindings.push({ kind: 'legsBeforeTrunk', leadMs: rt - rl, firm: rt - rl >= p.firmMs })
    recovery = recoveryFindings.length ? 'early' : 'ok'
  }
  // armen afgeleid: de armen-uitspraken (en hun afwezigheid) zijn dan niet te onderbouwen
  const have = drive !== 'unknown' || recovery !== 'unknown'
  const statement: SequenceTiming['statement'] = !have || !c.valid ? 'none' : c.quality?.reliable === true && armsOk && c.quality.source !== 'hipMean' ? 'firm' : 'tentative'
  return { driveMs, recoveryMs, drivePeakMs, recoveryPeakMs, driveOnsetMs, recoveryOnsetMs, drive, recovery, driveFindings, recoveryFindings, statement }
}
