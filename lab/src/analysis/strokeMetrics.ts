// Kentallen per haal, O-diagram, web en vergelijking (fase 4). Pure functies op de segmentsnelheden uit segments.ts.
// Definities en onderbouwing: docs/analyse-algoritmes.md hoofdstuk 16 en docs/fase-4-notities.md. Kotlin: android/core/.../StrokeMetrics.kt.
// Eenheden: lengtes in T (romplengte schouder-heup), snelheden in T/s, tijden in s, posities en aandelen in %.
import { cutLegs, legsExtension } from './legsExtension'
import type { Cycle, SegmentName, SegmentSeries } from './segments'

export const KPI_IDS = [
  'length', 'peakSpeed', 'peakPos', 'meanSpeed',
  'spm', 'driveSec', 'recoverSec', 'rhythm',
  'pressureBuild', 'catchAll', 'catchBefore', 'catchAfter',
  'pressureDecay', 'finishAll', 'finishBefore', 'finishAfter',
  'shareLegs', 'shareTrunk', 'shareArms',
  'legsLength', 'legsPeak', 'legsPeakPos', 'legsMean',
  'trunkLength', 'trunkPeak', 'trunkPeakPos', 'trunkMean',
  'armsLength', 'armsPeak', 'armsPeakPos', 'armsMean',
  'placementMs', 'extractionMs',
  'legsExtPct', 'restShare',
] as const
export type KpiId = (typeof KPI_IDS)[number]
export type Kpis = Record<KpiId, number | null>

export type Better = 'up' | 'down' | 'equal'
export type KpiUnit = 'T' | 'T/s' | '%' | 's' | 'spm' | 'ms'

/** Eenheid, richting van "beter" (richtlijn, zie docs) en of het kental indicatief is (gevoelig voor de catch/finish-tijden of de piekkeuze). */
export const KPI_META: Record<KpiId, { unit: KpiUnit; better: Better; indicative: boolean }> = {
  length: { unit: 'T', better: 'up', indicative: false },
  peakSpeed: { unit: 'T/s', better: 'up', indicative: false },
  peakPos: { unit: '%', better: 'up', indicative: true },
  meanSpeed: { unit: 'T/s', better: 'up', indicative: false },
  spm: { unit: 'spm', better: 'equal', indicative: false },
  driveSec: { unit: 's', better: 'down', indicative: false },
  recoverSec: { unit: 's', better: 'up', indicative: false },
  rhythm: { unit: '%', better: 'up', indicative: false },
  pressureBuild: { unit: '%', better: 'down', indicative: true },
  catchAll: { unit: '%', better: 'down', indicative: true },
  catchBefore: { unit: '%', better: 'down', indicative: true },
  catchAfter: { unit: '%', better: 'down', indicative: true },
  pressureDecay: { unit: '%', better: 'up', indicative: true },
  finishAll: { unit: '%', better: 'down', indicative: true },
  finishBefore: { unit: '%', better: 'down', indicative: true },
  finishAfter: { unit: '%', better: 'down', indicative: true },
  shareLegs: { unit: '%', better: 'equal', indicative: false },
  shareTrunk: { unit: '%', better: 'equal', indicative: false },
  shareArms: { unit: '%', better: 'equal', indicative: false },
  legsLength: { unit: 'T', better: 'up', indicative: false },
  legsPeak: { unit: 'T/s', better: 'up', indicative: false },
  legsPeakPos: { unit: '%', better: 'down', indicative: true },
  legsMean: { unit: 'T/s', better: 'up', indicative: false },
  trunkLength: { unit: 'T', better: 'up', indicative: false },
  trunkPeak: { unit: 'T/s', better: 'up', indicative: false },
  trunkPeakPos: { unit: '%', better: 'equal', indicative: true },
  trunkMean: { unit: 'T/s', better: 'up', indicative: false },
  armsLength: { unit: 'T', better: 'up', indicative: false },
  armsPeak: { unit: 'T/s', better: 'up', indicative: false },
  armsPeakPos: { unit: '%', better: 'up', indicative: true },
  armsMean: { unit: 'T/s', better: 'up', indicative: false },
  placementMs: { unit: 'ms', better: 'down', indicative: true },
  extractionMs: { unit: 'ms', better: 'down', indicative: false },
  legsExtPct: { unit: '%', better: 'equal', indicative: true },
  restShare: { unit: '%', better: 'down', indicative: true },
}

export interface KpiParams {
  /** Afstand (in T) voor de keersnelheid: de "laatste 10 cm voor en eerste 10 cm na het keerpunt". Standaard 0,2 T (10 cm bij T = 0,5 m); met de lengte van de roeier: 0,10 m / T in m. */
  turnDistanceT: number
  /** Drukopbouw: eerste punt in de drive waar de handvatsnelheid `buildFraction` van het maximum haalt; drukafbouw: laatste punt waar nog `decayFraction` aanwezig is. */
  buildFraction: number
  decayFraction: number
  /** Gaten in de segmentreeksen tot zoveel s worden lineair overbrugd; langere gaten maken de haal ongeldig. */
  maxGapSec: number
  /** Minimaal aandeel meetpunten (per segment) in de haal. */
  minCoverage: number
  /** Een haal korter dan dit (T) is geen haal. */
  minLengthT: number
  /** Een handvatbaan die na de recover meer dan dit aandeel van de haallengte van het beginpunt afligt, is onbetrouwbaar (drift van de bootreferentie). */
  driftMax: number
  /** Punten van het O-diagram (0..100% in `gridPoints - 1` stappen). */
  gridPoints: number
}
export const DEFAULT_KPI_PARAMS: KpiParams = {
  turnDistanceT: 0.2, buildFraction: 0.7, decayFraction: 0.9, maxGapSec: 0.3, minCoverage: 0.9, minLengthT: 0.3, driftMax: 0.25, gridPoints: 101,
}

export type KpiInvalidReason = 'coverage' | 'length' | 'drift' | 'duration' | 'turning'

type Curve = (number | null)[]
/** `rest` = "niet toegewezen": de beensnelheid na het strekmoment (legs + rest + trunk + arms = handle). */
export interface ByPosition { handle: Curve; legs: Curve; trunk: Curve; arms: Curve; rest: Curve }
/** Snelheden (T/s) als functie van de handvatpositie (0..100% van de haallengte); drive positief, recover negatief. */
export interface ODiagram { drive: ByPosition; recovery: ByPosition }

export interface StrokeKpiResult {
  valid: boolean
  reason: KpiInvalidReason | null
  kpis: Kpis
  odiagram: ODiagram | null
  /** Afwijking van het eindpunt van de handvatbaan t.o.v. het beginpunt na de recover, als aandeel van de haallengte (kwaliteit van de bootreferentie). */
  drift: number | null
}

const emptyKpis = (): Kpis => Object.fromEntries(KPI_IDS.map((k) => [k, null])) as Kpis

function lerpAt(times: number[], v: Curve, t: number): number | null {
  let lo = 0, hi = times.length - 1
  if (hi < 0 || t < times[0]! || t > times[hi]!) return null
  while (lo < hi) { const m = (lo + hi) >> 1; if (times[m]! < t) lo = m + 1; else hi = m }
  const b = lo, a = Math.max(0, lo - 1)
  const va = v[a], vb = v[b]
  if (va === null || va === undefined || vb === null || vb === undefined) return null
  if (times[b] === times[a]) return vb
  return va + ((vb - va) * (t - times[a]!)) / (times[b]! - times[a]!)
}

/** Vult null-waarden op de knooppunten: gaten tot `maxGap` lineair, randen door vast te houden; null als een gat te lang is. */
function fillGaps(t: number[], v: Curve, maxGap: number): number[] | null {
  const n = v.length
  const out: number[] = new Array(n)
  let k = 0
  while (k < n) {
    if (v[k] !== null) { out[k] = v[k]!; k++; continue }
    let j = k
    while (j < n && v[j] === null) j++
    const left = k > 0 ? k - 1 : -1
    const right = j < n ? j : -1
    if (left < 0 && right < 0) return null
    const gap = (right < 0 ? t[n - 1]! : t[right]!) - (left < 0 ? t[0]! : t[left]!)
    if (gap > maxGap + 1e-9) return null
    for (let q = k; q < j; q++) {
      if (left < 0) out[q] = v[right]!
      else if (right < 0) out[q] = v[left]!
      else out[q] = v[left]! + ((v[right]! - v[left]!) * (t[q]! - t[left]!)) / (t[right]! - t[left]!)
    }
    k = j
  }
  return out
}

/** Tijd waarop een (stuksgewijs lineaire) reeks `level` kruist tussen knoop a en b. */
/** Afstand (T) die het handvat vanaf het keerpunt moet afleggen: het keerpunt is voorbij ('de hand beweegt echt terug/vooruit'), en de langste tijd daarvoor. */
export const PLACE_DISTANCE_T = 0.05
export const PLACE_MAX_SEC = 0.6
const crossTime = (t0: number, t1: number, v0: number, v1: number, level: number) => (v1 === v0 ? t1 : t0 + ((level - v0) * (t1 - t0)) / (v1 - v0))

function resampleByPosition(xs: number[], series: number[][], grid: number, dir: 1 | -1): Curve[] {
  // xs is (bijna) monotoon: stijgend in de drive (dir 1), dalend in de recover (dir -1); een lopend maximum/minimum maakt het strikt monotoon
  const m = xs.length
  const mono = new Array<number>(m)
  for (let i = 0; i < m; i++) mono[i] = i === 0 ? xs[0]! : dir === 1 ? Math.max(mono[i - 1]!, xs[i]!) : Math.min(mono[i - 1]!, xs[i]!)
  const out: Curve[] = series.map(() => new Array(grid).fill(null))
  for (let g = 0; g < grid; g++) {
    const target = g / (grid - 1)
    let k = -1
    for (let i = 0; i < m; i++) if (dir === 1 ? mono[i]! >= target - 1e-12 : mono[i]! <= target + 1e-12) { k = i; break }
    if (k < 0) continue
    series.forEach((s, si) => {
      if (k === 0 || mono[k]! === mono[k - 1]!) out[si]![g] = s[k]!
      else {
        const w = (target - mono[k - 1]!) / (mono[k]! - mono[k - 1]!)
        out[si]![g] = s[k - 1]! + w * (s[k]! - s[k - 1]!)
      }
    })
  }
  return out
}

/** Kentallen en O-diagram van één haal (catch -> finish -> volgende catch). Zero-phase: de snelheden komen uit een symmetrische Gauss + centrale differentie. */
export function strokeKpis(series: SegmentSeries, cy: Cycle, p: KpiParams = DEFAULT_KPI_PARAMS): StrokeKpiResult {
  const kpis = emptyKpis()
  const fail = (reason: KpiInvalidReason, drift: number | null = null): StrokeKpiResult => ({ valid: false, reason, kpis, odiagram: null, drift })
  const c = cy.catchSec, f = cy.finishSec, n = cy.nextCatchSec
  const driveSec = f - c, recoverSec = n - f
  if (!(driveSec > 0.2 && recoverSec > 0.2)) return fail('duration')
  kpis.spm = 60 / (n - c)
  kpis.driveSec = driveSec
  kpis.recoverSec = recoverSec
  kpis.rhythm = (recoverSec / driveSec) * 100
  // knooppunten: catch, de beelden ertussen, finish en volgende catch
  const tn: number[] = [c]
  for (const t of series.times) if (t > c + 1e-9 && t < n - 1e-9) tn.push(t)
  tn.push(n)
  const nodes = [...tn]
  if (!nodes.some((t) => Math.abs(t - f) < 1e-9)) nodes.push(f)
  nodes.sort((a, b) => a - b)
  const N = nodes.length
  const iF = nodes.findIndex((t) => Math.abs(t - f) < 1e-9)
  const vals: Record<SegmentName, number[]> = { legs: [], trunk: [], arms: [] }
  for (const s of ['legs', 'trunk', 'arms'] as SegmentName[]) {
    const raw = nodes.map((t) => lerpAt(series.times, series[s], t))
    if (raw.filter((x) => x !== null).length / N < p.minCoverage) return fail('coverage')
    const filled = fillGaps(nodes, raw, p.maxGapSec)
    if (!filled) return fail('coverage')
    vals[s] = filled
  }
  // strekmoment van de benen (rechte afstand heup-enkel stopt met groeien): daarna de benen n.v.t., het weggevallen deel is "niet toegewezen" (rest)
  const ext = legsExtension(series, c, f)
  const cut = cutLegs(nodes, vals.legs, ext.sec, f, n)
  const vRest = cut.rest as number[]
  const vH = nodes.map((_, i) => vals.legs[i]! + vals.trunk[i]! + vals.arms[i]!)
  vals.legs = cut.legs as number[]
  const pos = new Array<number>(N)
  pos[0] = 0
  for (let i = 1; i < N; i++) pos[i] = pos[i - 1]! + ((vH[i]! + vH[i - 1]!) / 2) * (nodes[i]! - nodes[i - 1]!)
  const L = pos[iF]!
  if (!(L >= p.minLengthT)) return fail('length')
  // sluit de lus: de recover loopt terug naar het beginpunt; de rest (drift van de bootreferentie) wordt lineair weggehaald
  const endRaw = pos[N - 1]!
  const drift = Math.abs(endRaw) / L
  const posC = pos.map((x, i) => (i <= iF ? x : x - (endRaw * (nodes[i]! - f)) / (n - f)))
  if (drift > p.driftMax) return fail('drift', drift)
  const x = posC.map((q) => q / L) // 0..1 langs de haal
  kpis.length = L
  // plaatsingstijd (catch) en uitdraaitijd (finish), gemeten op het HANDVAT (geen blad): van het keerpunt tot het handvat PLACE_DISTANCE_T echt terug (catch) of vooruit (finish) is gegaan,
  // lineair geïnterpoleerd; geen waarde als dat niet binnen PLACE_MAX_SEC gebeurt (geen gok). Definitie en validatie: docs/fase-5-notities.md stap 5.
  const timeAt = (i0: number, i1: number, dir: 1 | -1): number | null => {
    const ref = posC[i0]!
    for (let i = i0 + 1; i <= i1; i++) {
      const a = dir * (posC[i - 1]! - ref), b = dir * (posC[i]! - ref)
      if (a < PLACE_DISTANCE_T && b >= PLACE_DISTANCE_T) { const t = crossTime(nodes[i - 1]!, nodes[i]!, a, b, PLACE_DISTANCE_T); return t - nodes[i0]! <= PLACE_MAX_SEC ? (t - nodes[i0]!) * 1000 : null }
    }
    return null
  }
  kpis.placementMs = timeAt(0, iF, 1)
  kpis.extractionMs = timeAt(iF, N - 1, -1)
  // handvatsnelheid
  let ip = 0
  for (let i = 1; i <= iF; i++) if (vH[i]! > vH[ip]!) ip = i
  const vmax = vH[ip]!
  kpis.peakSpeed = vmax
  kpis.peakPos = Math.min(100, Math.max(0, x[ip]! * 100))
  kpis.meanSpeed = L / driveSec
  // drukopbouw / drukafbouw
  if (vmax > 0) {
    const lvB = p.buildFraction * vmax
    for (let i = 0; i <= iF; i++) {
      if (vH[i]! >= lvB) {
        const xi = i === 0 ? x[0]! : x[i - 1]! + ((lvB - vH[i - 1]!) / (vH[i]! - vH[i - 1]!)) * (x[i]! - x[i - 1]!)
        kpis.pressureBuild = Math.min(100, Math.max(0, xi * 100))
        break
      }
    }
    const lvD = p.decayFraction * vmax
    for (let i = iF; i >= 0; i--) {
      if (vH[i]! >= lvD) {
        const xi = i === iF ? x[iF]! : x[i]! + ((lvD - vH[i]!) / (vH[i + 1]! - vH[i]!)) * (x[i + 1]! - x[i]!)
        kpis.pressureDecay = Math.min(100, Math.max(0, xi * 100))
        break
      }
    }
  }
  // segmenten
  const names: SegmentName[] = ['legs', 'trunk', 'arms']
  const lens: Record<SegmentName, number> = { legs: 0, trunk: 0, arms: 0 }
  for (const s of names) {
    let len = 0
    for (let i = 1; i <= iF; i++) len += ((vals[s][i]! + vals[s][i - 1]!) / 2) * (nodes[i]! - nodes[i - 1]!)
    lens[s] = len
    let im = 0
    for (let i = 1; i <= iF; i++) if (vals[s][i]! > vals[s][im]!) im = i
    kpis[`${s}Length` as KpiId] = len
    kpis[`${s}Peak` as KpiId] = vals[s][im]!
    kpis[`${s}PeakPos` as KpiId] = Math.min(100, Math.max(0, x[im]! * 100))
    kpis[`${s}Mean` as KpiId] = len / driveSec
  }
  let restLen = 0
  for (let i = 1; i <= iF; i++) restLen += ((vRest[i]! + vRest[i - 1]!) / 2) * (nodes[i]! - nodes[i - 1]!)
  kpis.legsExtPct = ext.sec === null ? null : Math.min(100, Math.max(0, ((ext.sec - c) / driveSec) * 100))
  kpis.restShare = (restLen / L) * 100
  const sum = lens.legs + lens.trunk + lens.arms
  if (sum > 0) { kpis.shareLegs = (lens.legs / sum) * 100; kpis.shareTrunk = (lens.trunk / sum) * 100; kpis.shareArms = (lens.arms / sum) * 100 }
  // keersnelheid: tijd voor de laatste d vóór en de eerste d na het keerpunt (inpik = catch, uitpik = finish)
  const d = p.turnDistanceT
  if (L >= 2 * d) {
    let tAfter: number | null = null
    for (let i = 1; i <= iF; i++) if (posC[i]! >= d) { tAfter = crossTime(nodes[i - 1]!, nodes[i]!, posC[i - 1]!, posC[i]!, d); break }
    let tBefore: number | null = null
    for (let i = N - 1; i > iF; i--) if (posC[i - 1]! > d && posC[i]! <= d) { tBefore = crossTime(nodes[i - 1]!, nodes[i]!, posC[i - 1]!, posC[i]!, d); break }
    if (tAfter !== null && tBefore !== null) {
      const before = n - tBefore, after = tAfter - c
      kpis.catchBefore = (before / recoverSec) * 100
      kpis.catchAfter = (after / driveSec) * 100
      kpis.catchAll = ((before + after) / (driveSec + recoverSec)) * 100
    }
    let fBefore: number | null = null
    for (let i = iF; i >= 1; i--) if (posC[i]! >= L - d && posC[i - 1]! < L - d) { fBefore = crossTime(nodes[i - 1]!, nodes[i]!, posC[i - 1]!, posC[i]!, L - d); break }
    let fAfter: number | null = null
    for (let i = iF + 1; i < N; i++) if (posC[i]! <= L - d && posC[i - 1]! > L - d) { fAfter = crossTime(nodes[i - 1]!, nodes[i]!, posC[i - 1]!, posC[i]!, L - d); break }
    if (fBefore !== null && fAfter !== null) {
      const before = f - fBefore, after = fAfter - f
      kpis.finishBefore = (before / driveSec) * 100
      kpis.finishAfter = (after / recoverSec) * 100
      kpis.finishAll = ((before + after) / (driveSec + recoverSec)) * 100
    }
  }
  // O-diagram: snelheden als functie van de handvatpositie
  const di = Array.from({ length: iF + 1 }, (_, i) => i)
  const ri = Array.from({ length: N - iF }, (_, i) => iF + i)
  const pick = (idx: number[]) => [idx.map((i) => vH[i]!), idx.map((i) => vals.legs[i]!), idx.map((i) => vals.trunk[i]!), idx.map((i) => vals.arms[i]!), idx.map((i) => vRest[i]!)]
  const [dH, dL, dT, dA, dR] = resampleByPosition(di.map((i) => x[i]!), pick(di), p.gridPoints, 1) as [Curve, Curve, Curve, Curve, Curve]
  const [rH, rL, rT, rA, rR] = resampleByPosition(ri.map((i) => x[i]!), pick(ri), p.gridPoints, -1) as [Curve, Curve, Curve, Curve, Curve]
  const odiagram: ODiagram = { drive: { handle: dH, legs: dL, trunk: dT, arms: dA, rest: dR }, recovery: { handle: rH, legs: rL, trunk: rT, arms: rA, rest: rR } }
  return { valid: true, reason: null, kpis, odiagram, drift }
}

// ---- O-diagram op de keerpunten van het handvat ----

export interface TurnParams {
  /** Het keerpunt van het handvat wordt gezocht binnen zoveel s vóór en na de (gecalibreerde) catch, finish en volgende catch. */
  searchSec: number
  /** Gaten in de handvatsnelheid tot zoveel s worden lineair overbrugd bij het integreren; langere gaten = geen keerpunt. */
  maxGapSec: number
}
export const DEFAULT_TURN_PARAMS: TurnParams = { searchSec: 0.45, maxGapSec: 0.3 }

/**
 * Keerpunt van de handvatbaan binnen [centre - w, centre + w]: het minimum (`min`: meest voorwaarts, catch) of maximum (`max`: meest achterwaarts, finish) van de
 * handvatpositie `p = integraal van de handvatsnelheid`, verfijnd tot op een fractie van een beeld (parabool door de drie punten rond het extreem). Null als het
 * venster niet (bijna) in de data ligt, een gat te lang is of het extreem op de rand van het venster ligt (dan is het geen keerpunt maar een rand).
 */
function turningPoint(series: SegmentSeries, centre: number, w: number, kind: 'min' | 'max', maxGap: number): number | null {
  const idx: number[] = []
  for (let i = 0; i < series.times.length; i++) if (series.times[i]! >= centre - w && series.times[i]! <= centre + w) idx.push(i)
  if (idx.length < 5) return null
  const t = idx.map((i) => series.times[i]!)
  if (t[0]! > centre - w + 0.1 || t[t.length - 1]! < centre + w - 0.1) return null
  const v = fillGaps(t, idx.map((i) => series.handle[i]!), maxGap)
  if (!v) return null
  const p = new Array<number>(t.length)
  p[0] = 0
  for (let k = 1; k < t.length; k++) p[k] = p[k - 1]! + ((v[k]! + v[k - 1]!) / 2) * (t[k]! - t[k - 1]!)
  let best = 0
  for (let k = 1; k < t.length; k++) if (kind === 'min' ? p[k]! < p[best]! : p[k]! > p[best]!) best = k
  if (best === 0 || best === t.length - 1) return null
  const a = p[best - 1]!, b = p[best]!, c = p[best + 1]!
  const den = a - 2 * b + c
  const off = Math.abs(den) < 1e-12 ? 0 : Math.max(-1, Math.min(1, (0.5 * (a - c)) / den))
  return t[best]! + off * (off < 0 ? t[best]! - t[best - 1]! : t[best + 1]! - t[best]!)
}

/**
 * De haal van keerpunt tot keerpunt: catch = meest voorwaartse punt van het handvat, finish = meest achterwaartse, volgende catch = het volgende voorwaartse
 * punt, elk gezocht rond de gecalibreerde markering. Het handvat staat daar stil (snelheid ~0), dus het O-diagram begint en eindigt op nul en de lus sluit.
 */
export function turningCycle(series: SegmentSeries, cy: Cycle, p: TurnParams = DEFAULT_TURN_PARAMS): Cycle | null {
  const c = turningPoint(series, cy.catchSec, p.searchSec, 'min', p.maxGapSec)
  const f = turningPoint(series, cy.finishSec, p.searchSec, 'max', p.maxGapSec)
  const n = turningPoint(series, cy.nextCatchSec, p.searchSec, 'min', p.maxGapSec)
  if (c === null || f === null || n === null || !(c < f && f < n)) return null
  return { catchSec: c, finishSec: f, nextCatchSec: n }
}

export interface OdiagramStroke {
  result: StrokeKpiResult
  /** De haal op de keerpunten van het handvat (null als die niet te vinden waren). */
  turn: Cycle | null
}

/**
 * Kentallen en O-diagram van één haal op de keerpunten van het handvat. De handvat- en segmentkentallen (haallengte, snelheden, posities, aandelen, keersnelheden,
 * drukopbouw/-afbouw) horen bij het keerpuntvenster: de handvatbaan tussen de keerpunten is de echte haal. De tijdkentallen (tempo, stuwtijd, recovertijd, ritme)
 * blijven op de gecalibreerde catch/finish (`cy`): het zijn tijden tussen de markeringen, niet tussen de keerpunten.
 */
export function strokeOdiagram(series: SegmentSeries, cy: Cycle, p: KpiParams = DEFAULT_KPI_PARAMS, tp: TurnParams = DEFAULT_TURN_PARAMS): OdiagramStroke {
  const turn = turningCycle(series, cy, tp)
  if (!turn) return { result: { valid: false, reason: 'turning', kpis: emptyKpis(), odiagram: null, drift: null }, turn: null }
  const r = strokeKpis(series, turn, p)
  if (r.valid && cy.finishSec > cy.catchSec && cy.nextCatchSec > cy.finishSec) {
    const c = cy.catchSec, f = cy.finishSec, n = cy.nextCatchSec
    r.kpis = { ...r.kpis, spm: 60 / (n - c), driveSec: f - c, recoverSec: n - f, rhythm: ((n - f) / (f - c)) * 100 }
  }
  return { result: r, turn }
}

// ---- keuze van de beste halen voor het gemiddelde ----

/** Standaardaantal halen in het gemiddelde (wens van de coach: het gemiddelde van 5 goede halen). */
export const BEST_STROKE_COUNT = 5
/** Minder dan dit aantal halen in het gemiddelde is geen betrouwbaar gemiddelde: waarschuwing in het scherm en het rapport. */
export const MIN_GOOD_STROKES = 3

export interface StrokeCandidate {
  index: number
  /** Betrouwbare haal met een gemeten bootreferentie (romp of voetenbord, niet het heupgemiddelde) en een geldige handvatbaan (kentallen én O-diagram). */
  eligible: boolean
  /** Handvatsnelheid in de drive van het O-diagram (101 punten), stuwtijd (s) en haallengte (T) op het keerpuntvenster. */
  handle: Curve
  driveSec: number
  length: number
}

export interface StrokeSelection {
  /** De halen in het gemiddelde (oplopend). */
  indices: number[]
  /** true = automatische keuze, false = door de coach aangepast. */
  auto: boolean
  /** De automatische keuze en alle in aanmerking komende halen (voor de lijst). */
  autoIndices: number[]
  eligibleIndices: number[]
}

const median = (a: number[]) => { const s = [...a].sort((x, y) => x - y); const m = s.length >> 1; return s.length % 2 ? s[m]! : (s[m - 1]! + s[m]!) / 2 }

/**
 * Kiest de `n` meest representatieve goede halen. Alleen halen met `eligible`. Representatief = het meest in overeenstemming met de rest: per haal de afstand tot de
 * mediaan van (1) het handvatsnelheidsprofiel over de drive (RMS-verschil relatief aan de RMS van het mediaanprofiel), (2) de stuwtijd en (3) de haallengte (beide
 * relatief verschil met de mediaan); de som is de score, de `n` laagste scores winnen (gelijke score: de laagste index). Zijn er `n` of minder, dan zijn het er allemaal.
 * `manual` = een door de coach gekozen lijst (gefilterd op in aanmerking komende halen); null = automatisch.
 */
export function selectStrokes(cands: StrokeCandidate[], manual: number[] | null = null, n = BEST_STROKE_COUNT): StrokeSelection {
  const el = cands.filter((c) => c.eligible)
  const eligibleIndices = el.map((c) => c.index).sort((a, b) => a - b)
  let autoIndices = eligibleIndices
  if (el.length > n) {
    const len = el[0]!.handle.length
    const medProfile = Array.from({ length: len }, (_, i) => {
      const v = el.map((c) => c.handle[i]).filter((x): x is number => x !== null && x !== undefined)
      return v.length ? median(v) : 0
    })
    const rmsMed = Math.max(Math.sqrt(medProfile.reduce((s, x) => s + x * x, 0) / len), 1e-9)
    const medDur = median(el.map((c) => c.driveSec)), medLen = median(el.map((c) => c.length))
    const scored = el.map((c) => {
      let ss = 0, k = 0
      for (let i = 0; i < len; i++) { const h = c.handle[i]; if (h !== null && h !== undefined) { ss += (h - medProfile[i]!) ** 2; k++ } }
      const dProfile = k ? Math.sqrt(ss / k) / rmsMed : 1
      return { index: c.index, score: dProfile + Math.abs(c.driveSec - medDur) / medDur + Math.abs(c.length - medLen) / medLen }
    })
    scored.sort((a, b) => a.score - b.score || a.index - b.index)
    autoIndices = scored.slice(0, n).map((x) => x.index).sort((a, b) => a - b)
  }
  if (manual === null) return { indices: autoIndices, auto: true, autoIndices, eligibleIndices }
  const ok = new Set(eligibleIndices)
  return { indices: [...new Set(manual)].filter((i) => ok.has(i)).sort((a, b) => a - b), auto: false, autoIndices, eligibleIndices }
}

// ---- samenvattingen over meerdere halen ----

const mean = (a: number[]) => a.reduce((s, x) => s + x, 0) / a.length

/** Gemiddelde per kental over de halen waar het kental bestaat (null als geen enkele haal het heeft). */
export function meanKpis(list: Kpis[]): Kpis {
  const out = emptyKpis()
  for (const id of KPI_IDS) {
    const v = list.map((k) => k[id]).filter((x): x is number => x !== null)
    out[id] = v.length ? mean(v) : null
  }
  return out
}

/** Standaarddeviatie (n-1) per kental; null bij minder dan 2 waarden. */
export function spreadKpis(list: Kpis[]): Kpis {
  const out = emptyKpis()
  for (const id of KPI_IDS) {
    const v = list.map((k) => k[id]).filter((x): x is number => x !== null)
    if (v.length >= 2) { const m = mean(v); out[id] = Math.sqrt(v.reduce((s, x) => s + (x - m) * (x - m), 0) / (v.length - 1)) }
  }
  return out
}

function meanCurve(list: Curve[]): Curve {
  const len = list[0]?.length ?? 0
  return Array.from({ length: len }, (_, i) => {
    const v = list.map((c) => c[i]).filter((x): x is number => x !== null && x !== undefined)
    return v.length ? mean(v) : null
  })
}

/** Gemiddeld O-diagram (punt voor punt over de halen die dat punt hebben). */
export function meanODiagram(list: ODiagram[]): ODiagram | null {
  if (!list.length) return null
  const part = (side: 'drive' | 'recovery'): ByPosition => ({
    handle: meanCurve(list.map((o) => o[side].handle)), legs: meanCurve(list.map((o) => o[side].legs)),
    trunk: meanCurve(list.map((o) => o[side].trunk)), arms: meanCurve(list.map((o) => o[side].arms)), rest: meanCurve(list.map((o) => o[side].rest)),
  })
  return { drive: part('drive'), recovery: part('recovery') }
}

// ---- web (radar) en vergelijking ----

/** De assen van het web, met de richting waarin "beter" ligt (↑ hoger, ↓ lager, = gelijk aan de referentie). */
export const WEB_AXES: readonly { id: KpiId; better: Better }[] = [
  { id: 'length', better: 'up' },
  { id: 'catchAll', better: 'down' },
  { id: 'pressureBuild', better: 'down' },
  { id: 'legsPeakPos', better: 'down' },
  { id: 'trunkPeakPos', better: 'equal' },
  { id: 'armsPeakPos', better: 'up' },
  { id: 'pressureDecay', better: 'up' },
  { id: 'finishAll', better: 'down' },
  { id: 'recoverSec', better: 'up' },
  { id: 'peakPos', better: 'up' },
]

/** Waarde van elke as als % van de referentie (100 = gelijk); null als een van beide ontbreekt of de referentie 0 is. */
export function webValues(you: Kpis, ref: Kpis): (number | null)[] {
  return WEB_AXES.map((a) => {
    const v = you[a.id], r = ref[a.id]
    return v === null || r === null || r === 0 ? null : (v / r) * 100
  })
}

export type Verdict = 'good' | 'bad' | 'neutral' | 'unknown'
export interface CompareRow { id: KpiId; value: number | null; ref: number | null; diffPct: number | null; verdict: Verdict }

/**
 * Vergelijking jij t.o.v. referentie per kental: verschil in % van de referentie en een oordeel. Binnen `threshold` (10%) is het neutraal;
 * daarbuiten is het goed als het de kant van "beter" op gaat, slecht als het de andere kant op gaat, en bij "gelijk" altijd slecht.
 */
export function compareKpis(you: Kpis, ref: Kpis, threshold = 0.1): CompareRow[] {
  return KPI_IDS.map((id) => {
    const v = you[id], r = ref[id]
    if (v === null || r === null || r === 0) return { id, value: v, ref: r, diffPct: null, verdict: 'unknown' as Verdict }
    const diff = v / r - 1
    const better = KPI_META[id].better
    let verdict: Verdict = 'neutral'
    if (Math.abs(diff) > threshold) verdict = better === 'equal' ? 'bad' : (better === 'up') === diff > 0 ? 'good' : 'bad'
    return { id, value: v, ref: r, diffPct: diff * 100, verdict }
  })
}

// ---- eenheden en kwaliteit ----

/** Verhouding schouder-heup (romplengte T) tot lichaamslengte: schouder 0,818 en heup 0,530 van de lengte (Drillis & Contini), dus ca. 0,29; individuele spreiding ca. +-7%. */
export const TORSO_PER_BODY_LENGTH = 0.29
export const DEFAULT_TORSO_M = 0.5

export const torsoMetersFromHeight = (heightM: number) => TORSO_PER_BODY_LENGTH * heightM

/** Zet een kental van T (T/s) naar m (m/s); % en s blijven. */
export function kpiInMeters(id: KpiId, v: number | null, torsoM: number): number | null {
  if (v === null) return null
  const u = KPI_META[id].unit
  return u === 'T' || u === 'T/s' ? v * torsoM : v
}

export interface SessionQuality {
  /** Romplengte in beeldpixels (mediaan), het aantal beelden per seconde en de geschatte fout in de positie. */
  torsoPx: number
  fps: number
  /** Geschatte standaardfout van een gemeten positie in T: aangenomen `LANDMARK_NOISE_PX` pixels. */
  positionErrorT: number
}
/** Aangenomen ruis (1 sigma) van een MediaPipe-landmark in beeldpixels na de One-Euro-filter; schatting, niet gemeten tegen een referentie. */
export const LANDMARK_NOISE_PX = 2
export const sessionQuality = (torsoPx: number, fps: number): SessionQuality => ({ torsoPx, fps, positionErrorT: LANDMARK_NOISE_PX / torsoPx })

// ---- hoeken in de tijd, genormaliseerd op haalfase ----

export const percentile = (sorted: number[], q: number): number => {
  const pos = (sorted.length - 1) * q
  const lo = Math.floor(pos), hi = Math.ceil(pos)
  return sorted[lo]! + (sorted[hi]! - sorted[lo]!) * (pos - lo)
}

/** Een hoeksignaal per haal op `points` punten van catch tot volgende catch (0..100% van de cyclus, echte tijd); null waar het signaal ontbreekt. */
export function phaseCurve(times: number[], signal: Curve, cy: Cycle, points = 101): Curve {
  return Array.from({ length: points }, (_, k) => lerpAt(times, signal, cy.catchSec + ((cy.nextCatchSec - cy.catchSec) * k) / (points - 1)))
}

export interface PhaseBand { p25: Curve; p50: Curve; p75: Curve }
/** Band (p25, mediaan, p75) per fasepunt over een lijst curves; een punt heeft minstens 3 waarden nodig. */
export function phaseBand(curves: Curve[], minCount = 3): PhaseBand {
  const len = curves[0]?.length ?? 0
  const at = (q: number) => Array.from({ length: len }, (_, i) => {
    const v = curves.map((c) => c[i]).filter((x): x is number => x !== null && x !== undefined).sort((a, b) => a - b)
    return v.length >= minCount ? percentile(v, q) : null
  })
  return { p25: at(0.25), p50: at(0.5), p75: at(0.75) }
}

// ---- fasecalibratie van de haalmarkeringen ----

/**
 * De gedetecteerde catch/finish liggen systematisch later dan de markeringen van de coach (blad in/uit het water): gemeten tegen de
 * coach-markeringen op J03, J06 en J07 (mediaan van gedetecteerd min coach). Handmethode: catch +0,29 s (J03 +0,29, J06 +0,29, J07 -0,12),
 * finish +0,29 s (0,31 / 0,28 / 0,29); cyclusmethode: catch +0,06 s (0,06 / 0,08 / -0,16), finish +0,26 s (0,28 / 0,26 / 0,24). In-sample (dezelfde
 * clips), de catch verschilt per clip tot 0,4 s (handmethode). De O-diagram-, kentallen- en volgorde-analyse gebruikt daarom de gecorrigeerde venster:
 * `calibrateCycle` schuift de haal die waarden vroeger. Een venster dat te vroeg begint kost niets (het begin van de drive zit er dan nog in); een venster
 * dat te laat begint verliest de beenpiek (gemeten op J06 met coach-halen: 15 ms verschil bij 0,15 s te vroeg, tot 550 ms bij 0,15 s te laat).
 */
export interface PhaseCalibration { catchShiftSec: number; finishShiftSec: number }
export const PHASE_CALIBRATION: Record<'hand' | 'cycle', PhaseCalibration> = {
  hand: { catchShiftSec: 0.29, finishShiftSec: 0.29 },
  cycle: { catchShiftSec: 0.06, finishShiftSec: 0.26 },
}
export const calibrateCycle = (c: Cycle, cal: PhaseCalibration): Cycle => ({
  catchSec: c.catchSec - cal.catchShiftSec, finishSec: c.finishSec - cal.finishShiftSec, nextCatchSec: c.nextCatchSec - cal.catchShiftSec,
})
