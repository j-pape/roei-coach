// Ploeganalyse (fase 5a): timing van elke roeier t.o.v. de slag. "De slag is de waarheid": de halen worden één keer op de slagroeier bepaald;
// voor elke andere plaats wordt per haal de tijdsverschuiving (lag) van lichaam en handvat t.o.v. de slag geschat met kruiscorrelatie.
// Zie docs/analyse-algoritmes.md hoofdstuk 17. Pure TypeScript, geen DOM; Kotlin-tegenhanger: android/core/.../Crew.kt (zelfde formules).
//
// Waarom kruiscorrelatie: de detectievertraging (catch/finish liggen ca. 0,3 s later dan de coach-markering, hoofdstuk 16.1b) en de
// beeldfrequentie zijn voor beide plaatsen gelijk, want ze zitten in dezelfde beelden. In het verschil tussen twee plaatsen vallen die
// gemeenschappelijke fouten weg; wat overblijft is het echte tijdsverschil plus de ruis van beide skeletten. De kruiscorrelatie gebruikt het
// hele verloop van het signaal in een venster (niet één extreem) en is daardoor veel minder gevoelig voor ruis dan het verschil van twee
// onafhankelijk gedetecteerde catches.
import { wristTrack, DEFAULT_WRIST_GATE } from './gates'
import { SIDE_INDICES } from './landmarks'
import { frameSignals } from './signals'
import type { BoatFrame } from './boat'
import type { Cycle, SequenceTiming, SegmentName } from './segments'
import type { Direction, Frame, Side } from './types'

export type Sig = (number | null)[]

/** Signalen van één plaats in het gedeelde bootkader. Plaats in romplengtes T van de eigen roeier, hoek in graden. */
export interface SeatSignals {
  times: number[]
  /** Heuppositie langs de bootas in bootcoördinaten: groter = verder naar de voeten (maximum bij de catch, minimum bij de finish). */
  slide: Sig
  /** Polspositie (handvat) langs de bootas in bootcoördinaten, zelfde teken. */
  handle: Sig
  /** Rompinclinatie (graden t.o.v. verticaal, positief = voorover). */
  trunk: Sig
  torsoPx: number
}

/**
 * Signalen in bootcoördinaten: `x_boot = x_beeld - boot.offset.x`. `boat` is het bootkader van de SLAG (de boot is één stijf geheel, het
 * romp-volgen draait één keer per boot); bij een heupgemiddelde-kader (geen gemeten referentie) hoort het eigen kader van de plaats.
 */
export function seatSignals(
  frames: Frame[], personIndex: number, side: Side, direction: Direction, width: number, height: number, minVisibility: number, boat: BoatFrame | null,
): SeatSignals {
  const idx = SIDE_INDICES[side]
  const n = frames.length
  const times = frames.map((f) => f.timeSec)
  const wr = wristTrack(frames, personIndex, side, width, height, minVisibility, { ...DEFAULT_WRIST_GATE, forearmCheck: true })
  const slide: Sig = new Array(n).fill(null), handle: Sig = new Array(n).fill(null), trunk: Sig = new Array(n).fill(null)
  const torsos: number[] = []
  const hipPx: (number | null)[] = new Array(n).fill(null)
  frames.forEach((f, i) => {
    const pose = f.persons[personIndex]?.smoothed
    if (!pose) return
    const hp = pose[idx.hip]!, sh = pose[idx.shoulder]!
    if (hp[3] >= minVisibility) hipPx[i] = hp[0] * width
    if (hp[3] >= minVisibility && sh[3] >= minVisibility) torsos.push(Math.hypot((sh[0] - hp[0]) * width, (sh[1] - hp[1]) * height))
    trunk[i] = frameSignals(pose, side, direction, width, height, minVisibility).trunkInclinationDeg
  })
  const torsoPx = torsos.length ? [...torsos].sort((a, b) => a - b)[torsos.length >> 1]! : 1
  for (let i = 0; i < n; i++) {
    const off = boat ? boat.offset[i]!.x : 0
    if (hipPx[i] !== null) slide[i] = (direction * (hipPx[i]! - off)) / torsoPx
    const w = wr.pos[i]
    if (w) handle[i] = (direction * (w.x - off)) / torsoPx
  }
  return { times, slide, handle, trunk, torsoPx }
}

// ---- lag via kruiscorrelatie ----

export interface LagParams {
  /**
   * Het venster is symmetrisch rond het keerpunt van de slag (maximum van de heuppositie bij de catch, minimum bij de finish): ± halfWindowSec.
   * Het keerpunt wordt gezocht in [markering - catchSearchPre, markering + catchSearchPost] (catch) of [markering - finishSearchPre,
   * markering + finishSearchPost] (finish): de keerpunten liggen 0,15-0,3 s vóór de coach-catch en ca. 0,26 s ná de coach-finish (16.4).
   */
  halfWindowSec: number
  catchSearchPre: number
  catchSearchPost: number
  finishSearchPre: number
  finishSearchPost: number
  /** Gewicht van heup, handvat en romp in de gecombineerde correlatie (0 = signaal telt niet mee). */
  weights: [number, number, number]
  /** Zoekbereik van de lag (s) en de stap van het lag-raster (s). */
  maxLagSec: number
  stepSec: number
  /** Minimaal aandeel van de vensterpunten waar beide signalen bestaan. */
  minCoverage: number
  /** Minimale gecombineerde correlatie in de top. */
  minCorr: number
  /** Een gat groter dan dit (s) tussen twee samples wordt niet overbrugd bij het interpoleren. */
  maxGapSec: number
}

export const DEFAULT_LAG_PARAMS: LagParams = {
  halfWindowSec: 0.4, catchSearchPre: 0.45, catchSearchPost: 0.3, finishSearchPre: 0.2, finishSearchPost: 0.5, weights: [1, 2, 1],
  maxLagSec: 0.3, stepSec: 1 / 30, minCoverage: 0.8, minCorr: 0.6, maxGapSec: 0.15,
}

/** Lineair geïnterpoleerde waarde op tijdstip t (null als een buur ontbreekt of het gat te groot is). `hint` versnelt het zoeken. */
export function sampleAt(times: number[], sig: Sig, t: number, maxGap: number): number | null {
  const n = times.length
  if (n === 0 || t < times[0]! - 1e-9 || t > times[n - 1]! + 1e-9) return null
  let lo = 0, hi = n - 1
  while (hi - lo > 1) { const m = (lo + hi) >> 1; if (times[m]! <= t) lo = m; else hi = m }
  const a = sig[lo], b = sig[hi]
  if (Math.abs(times[lo]! - t) < 1e-9) return a ?? null
  if (Math.abs(times[hi]! - t) < 1e-9) return b ?? null
  if (a === null || a === undefined || b === null || b === undefined) return null
  if (times[hi]! - times[lo]! > maxGap) return null
  return a + ((b - a) * (t - times[lo]!)) / (times[hi]! - times[lo]!)
}

/** Pearson-correlatie van twee reeksen (null bij < 3 punten of nulvariantie). */
export function pearson(a: number[], b: number[]): number | null {
  const n = a.length
  if (n < 3) return null
  let ma = 0, mb = 0
  for (let i = 0; i < n; i++) { ma += a[i]!; mb += b[i]! }
  ma /= n; mb /= n
  let sab = 0, saa = 0, sbb = 0
  for (let i = 0; i < n; i++) { const x = a[i]! - ma, y = b[i]! - mb; sab += x * y; saa += x * x; sbb += y * y }
  if (saa < 1e-12 || sbb < 1e-12) return null
  return sab / Math.sqrt(saa * sbb)
}

/** Top van een parabool door drie punten met stap h: verschuiving t.o.v. het middelste punt (s); null als het geen top is. */
export function parabolicPeak(ym: number, y0: number, yp: number, h: number): number | null {
  const den = ym - 2 * y0 + yp
  if (!(den < 0)) return null
  const d = (0.5 * (ym - yp)) / den
  return Math.abs(d) <= 1 ? d * h : null
}

export interface LagResult {
  /** Seat loopt `lagSec` achter op de slag (positief = later); null = geen betrouwbare schatting. */
  lagSec: number | null
  /** Gecombineerde correlatie in de top. */
  peak: number | null
  /** Lag per signaal afzonderlijk (diagnose). */
  perSignal: (number | null)[]
}

const SIGNAL_COUNT = 3

/**
 * Lag van `oth` t.o.v. `ref` in het venster [t0, t1] (tijden van de slag): maximum over lags `tau` van de gemiddelde Pearson-correlatie van
 * `ref(t)` en `oth(t + tau)` over de signalen (heup, handvat, romp), met de top verfijnd door een parabool door de drie punten rond het
 * maximum. Positieve lag = `oth` is later. De top op de rand van het zoekbereik of een lage correlatie geeft null.
 */
export function windowLag(ref: SeatSignals, oth: SeatSignals, t0: number, t1: number, p: LagParams = DEFAULT_LAG_PARAMS): LagResult {
  const rs = [ref.slide, ref.handle, ref.trunk], os = [oth.slide, oth.handle, oth.trunk]
  const times = ref.times
  const idx: number[] = []
  // het venster moet geheel binnen de opname liggen (anders zou een afgekapt venster de dekking kunstmatig hoog laten lijken)
  if (times.length < 5 || t0 < times[0]! || t1 > times[times.length - 1]!) return { lagSec: null, peak: null, perSignal: new Array(SIGNAL_COUNT).fill(null) }
  for (let i = 0; i < times.length; i++) if (times[i]! >= t0 && times[i]! <= t1) idx.push(i)
  const empty: LagResult = { lagSec: null, peak: null, perSignal: new Array(SIGNAL_COUNT).fill(null) }
  if (idx.length < 5) return empty
  const L = Math.round(p.maxLagSec / p.stepSec)
  const lags: number[] = []
  for (let k = -L; k <= L; k++) lags.push(k * p.stepSec)
  const r: (number | null)[][] = [] // [signaal][lag]
  for (let s = 0; s < SIGNAL_COUNT; s++) {
    r.push(lags.map((tau) => {
      if (!(p.weights[s]! > 0)) return null
      const a: number[] = [], b: number[] = []
      for (const i of idx) {
        const x = rs[s]![i]
        if (x === null || x === undefined) continue
        const y = sampleAt(oth.times, os[s]!, times[i]! + tau, p.maxGapSec)
        if (y === null) continue
        a.push(x); b.push(y)
      }
      return a.length >= p.minCoverage * idx.length ? pearson(a, b) : null
    }))
  }
  const peakOf = (c: (number | null)[]): { lag: number; peak: number } | null => {
    let best = -1
    for (let k = 0; k < c.length; k++) if (c[k] !== null && (best < 0 || c[k]! > c[best]!)) best = k
    if (best <= 0 || best >= c.length - 1) return null
    const ym = c[best - 1], y0 = c[best]!, yp = c[best + 1]
    if (ym === null || yp === null || ym === undefined || yp === undefined) return null
    const d = parabolicPeak(ym, y0, yp, p.stepSec)
    return d === null ? null : { lag: lags[best]! + d, peak: y0 }
  }
  const comb = lags.map((_, k) => {
    let sw = 0, sr = 0
    r.forEach((c, s) => { const v = c[k]; if (v !== null && v !== undefined) { sw += p.weights[s]!; sr += p.weights[s]! * v } })
    return sw > 0 ? sr / sw : null
  })
  const pk = peakOf(comb)
  const perSignal = r.map((c) => peakOf(c)?.lag ?? null)
  if (!pk || pk.peak < p.minCorr) return { lagSec: null, peak: pk?.peak ?? null, perSignal }
  return { lagSec: pk.lag, peak: pk.peak, perSignal }
}

// ---- keerpunt ----

export interface TurnParams5 {
  /** Handvat (pols) meenemen in het keerpuntverschil. Uit voor een zitplaats waar de arm de pols vertekent (boordroeien, 5c). */
  useHandle: boolean
  /** Kleinste-kwadraten-parabool op de punten binnen ± fitSec van het extreem. */
  fitSec: number
  /** Zoekbereik rond het keerpunt van de slag voor de andere plaats. */
  searchSec: number
}
export const DEFAULT_TURN5: TurnParams5 = { useHandle: true, fitSec: 0.15, searchSec: 0.3 }

/**
 * Tijd van het extreem (maximum bij `kind` 'max', anders minimum) van `sig` in [t0, t1]: het hoogste sample, verfijnd met een
 * kleinste-kwadraten-parabool door de samples binnen ± fitSec. Een extreem op de rand van het venster telt niet (geen keerpunt).
 */
export function turningTime(times: number[], sig: Sig, t0: number, t1: number, kind: 'max' | 'min', fitSec = DEFAULT_TURN5.fitSec): number | null {
  let best = -1
  for (let i = 0; i < times.length; i++) {
    const v = sig[i]
    if (times[i]! < t0 || times[i]! > t1 || v === null || v === undefined) continue
    if (best < 0 || (kind === 'max' ? v > sig[best]! : v < sig[best]!)) best = i
  }
  if (best < 0) return null
  const tb = times[best]!
  if (tb - t0 < 1e-9 || t1 - tb < 1e-9) return null
  // parabool y = a (t-tb)^2 + b (t-tb) + c, normaalvergelijkingen
  let n = 0, s1 = 0, s2 = 0, s3 = 0, s4 = 0, y0 = 0, y1 = 0, y2 = 0
  for (let i = 0; i < times.length; i++) {
    const v = sig[i]
    if (v === null || v === undefined || Math.abs(times[i]! - tb) > fitSec) continue
    const x = times[i]! - tb
    n++; s1 += x; s2 += x * x; s3 += x ** 3; s4 += x ** 4; y0 += v; y1 += x * v; y2 += x * x * v
  }
  if (n < 5) return tb
  // [n s1 s2; s1 s2 s3; s2 s3 s4] [c b a]^T = [y0 y1 y2]
  const det3 = (m: number[][]) => m[0]![0]! * (m[1]![1]! * m[2]![2]! - m[1]![2]! * m[2]![1]!) - m[0]![1]! * (m[1]![0]! * m[2]![2]! - m[1]![2]! * m[2]![0]!) + m[0]![2]! * (m[1]![0]! * m[2]![1]! - m[1]![1]! * m[2]![0]!)
  const M = [[n, s1, s2], [s1, s2, s3], [s2, s3, s4]]
  const D = det3(M)
  if (Math.abs(D) < 1e-12) return tb
  const col = (k: number) => M.map((row, i) => row.map((v, j) => (j === k ? [y0, y1, y2][i]! : v)))
  const b = det3(col(1)) / D, a = det3(col(2)) / D
  if (kind === 'max' ? !(a < 0) : !(a > 0)) return tb
  const x = -b / (2 * a)
  return Math.abs(x) <= fitSec ? tb + x : tb
}

/** Verschil in keerpunt (seat - slag) uit heup en handvat (gemiddelde van wat beschikbaar is); null als geen van beide een keerpunt heeft. */
export function turningLag(ref: SeatSignals, oth: SeatSignals, t0: number, t1: number, kind: 'max' | 'min', p: TurnParams5 = DEFAULT_TURN5): number | null {
  const diffs: number[] = []
  const pairs: [Sig, Sig][] = [[ref.slide, oth.slide]]
  if (p.useHandle) pairs.push([ref.handle, oth.handle])
  for (const [rs, os] of pairs) {
    const a = turningTime(ref.times, rs, t0, t1, kind, p.fitSec)
    if (a === null) continue
    const b = turningTime(oth.times, os, a - p.searchSec, a + p.searchSec, kind, p.fitSec)
    if (b !== null) diffs.push(b - a)
  }
  return diffs.length ? diffs.reduce((x, y) => x + y, 0) / diffs.length : null
}

// ---- per haal ----

export interface EventTiming {
  /** Keerpunt van de slag waaromheen het venster ligt (s); null = niet gevonden. */
  centreSec: number | null
  /** Kruiscorrelatie-lag (s), positief = seat later dan de slag. */
  lagSec: number | null
  peak: number | null
  /** Keerpunt-verschil (s) als controle. */
  turnSec: number | null
  /** Beide schatters bestaan en liggen binnen `agreeMs` (in de richting en in grootte). */
  agree: boolean
}

export interface StrokeTiming {
  catch: EventTiming
  finish: EventTiming
  /** Catch van de volgende haal (voor het recoveryverschil). */
  nextCatch: EventTiming
}

export const AGREE_MS = 40

function eventTiming(ref: SeatSignals, oth: SeatSignals, mark: number, kind: 'catch' | 'finish', p: LagParams, tp: TurnParams5): EventTiming {
  const [a, b] = kind === 'catch' ? [mark - p.catchSearchPre, mark + p.catchSearchPost] : [mark - p.finishSearchPre, mark + p.finishSearchPost]
  const ext = kind === 'catch' ? 'max' : 'min'
  // keerpunt van de slag: heup, anders handvat; daaromheen het venster
  const centre = turningTime(ref.times, ref.slide, a, b, ext, tp.fitSec) ?? (tp.useHandle ? turningTime(ref.times, ref.handle, a, b, ext, tp.fitSec) : null)
  if (centre === null) return { centreSec: null, lagSec: null, peak: null, turnSec: null, agree: false }
  const lag = windowLag(ref, oth, centre - p.halfWindowSec, centre + p.halfWindowSec, p)
  const turn = turningLag(ref, oth, a, b, ext, tp)
  const agree = lag.lagSec !== null && turn !== null && Math.abs(lag.lagSec - turn) <= AGREE_MS / 1000
  return { centreSec: centre, lagSec: lag.lagSec, peak: lag.peak, turnSec: turn, agree }
}

/**
 * Timing van één haal van de slag (catch, finish en volgende catch) t.o.v. de slag. `useHandle` = false (boordroeien, zitplaats met een vertekende
 * pols, 5c): de pols telt niet mee in de kruiscorrelatie en het keerpuntverschil; heup en romp blijven.
 */
export function strokeTiming(ref: SeatSignals, oth: SeatSignals, cy: Cycle, p: LagParams = DEFAULT_LAG_PARAMS, tp: TurnParams5 = DEFAULT_TURN5, useHandle = true): StrokeTiming {
  if (!useHandle) { p = { ...p, weights: [p.weights[0], 0, p.weights[2]] }; tp = { ...tp, useHandle: false } }
  return {
    catch: eventTiming(ref, oth, cy.catchSec, 'catch', p, tp),
    finish: eventTiming(ref, oth, cy.finishSec, 'finish', p, tp),
    nextCatch: eventTiming(ref, oth, cy.nextCatchSec, 'catch', p, tp),
  }
}

// ---- kentallen per haal en plaats t.o.v. de slag ----

export interface CrewStrokeMetrics {
  /** Verschil in stuwtijd (s) = finish-offset - catch-offset; positief = de stuwtijd van de plaats is langer dan die van de slag. */
  driveDiffSec: number | null
  /** Verschil in recovertijd (s) = volgende-catch-offset - finish-offset. */
  recoveryDiffSec: number | null
  /** Rompinclinatie (graden, positief = voorover) van de plaats op zijn eigen catch- en finishmoment (keerpunt van de slag + lag). */
  trunkCatchDeg: number | null
  trunkFinishDeg: number | null
  /** Idem, verschil met de slag op diens keerpunt (plaats - slag). */
  trunkCatchDiffDeg: number | null
  trunkFinishDiffDeg: number | null
  /** Slaglengte (heupverplaatsing van catch- naar finishkeerpunt, in eigen romplengtes) van de plaats als % van die van de slag. Indicatief. */
  slidePct: number | null
}

const nz = (v: number | null | undefined): v is number => v !== null && v !== undefined

/** Kentallen van één haal van een plaats t.o.v. de slag (zie `CrewStrokeMetrics`). */
export function crewStrokeMetrics(ref: SeatSignals, oth: SeatSignals, t: StrokeTiming, maxGapSec = DEFAULT_LAG_PARAMS.maxGapSec): CrewStrokeMetrics {
  const c = t.catch.lagSec, f = t.finish.lagSec, n = t.nextCatch.lagSec
  const at = (s: SeatSignals, sig: Sig, time: number | null) => (time === null ? null : sampleAt(s.times, sig, time, maxGapSec))
  const c0 = t.catch.centreSec, f0 = t.finish.centreSec
  const rc = at(ref, ref.trunk, c0), rf = at(ref, ref.trunk, f0)
  const oc = c !== null && c0 !== null ? at(oth, oth.trunk, c0 + c) : null
  const of = f !== null && f0 !== null ? at(oth, oth.trunk, f0 + f) : null
  const sc = c !== null && c0 !== null ? at(oth, oth.slide, c0 + c) : null
  const sf = f !== null && f0 !== null ? at(oth, oth.slide, f0 + f) : null
  const rsc = at(ref, ref.slide, c0), rsf = at(ref, ref.slide, f0)
  const refLen = nz(rsc) && nz(rsf) ? rsc - rsf : null
  const seatLen = nz(sc) && nz(sf) ? sc - sf : null
  return {
    driveDiffSec: c !== null && f !== null ? f - c : null,
    recoveryDiffSec: f !== null && n !== null ? n - f : null,
    trunkCatchDeg: oc, trunkFinishDeg: of,
    trunkCatchDiffDeg: nz(oc) && nz(rc) ? oc - rc : null,
    trunkFinishDiffDeg: nz(of) && nz(rf) ? of - rf : null,
    slidePct: nz(refLen) && nz(seatLen) && refLen > 1e-6 ? (100 * seatLen) / refLen : null,
  }
}

// ---- koppeling van halen ----

export interface PairResult {
  /** Per haal van de slag: index van de haal van de plaats, of null. */
  pair: (number | null)[]
}

/**
 * Koppelt de halen van de plaats aan die van de slag: de catch en de finish van de plaats moeten binnen ± tolSec van die van de slag
 * liggen (dichtstbijzijnde; elke haal van de plaats hoogstens één keer).
 */
export function pairStrokes(ref: Cycle[], seat: Cycle[], tolSec = 0.4): PairResult {
  const used = new Set<number>()
  const pair = ref.map((r) => {
    let best: number | null = null, bd = Infinity
    seat.forEach((s, j) => {
      if (used.has(j)) return
      const dc = Math.abs(s.catchSec - r.catchSec), df = Math.abs(s.finishSec - r.finishSec)
      if (dc <= tolSec && df <= tolSec && dc + df < bd) { bd = dc + df; best = j }
    })
    if (best !== null) used.add(best)
    return best
  })
  return { pair }
}

// ---- uitspraken ----

/**
 * Constanten van het uitsprakenbeleid (voorlopig: één clip, J06). Op J06 verschilt de lichaam/handvat-timing van de boeg systematisch zo'n
 * 55 ms van de bladmarkeringen van de coach en het teken kan zelfs omslaan (gemeten -35 ms, coach +20 ms). Een constante afwijking onder
 * ca. 0,1 s is met lichaamssignalen dus niet van een bladverschil te scheiden. Daarom: per haal nooit stellig; per sessie "binnen de
 * meetmarge" onder 60 ms, "mogelijk" van 60 tot 100 ms, stellig pas vanaf 100 ms.
 */
export const CREW_STROKE_MARGIN_MS = 50
export const CREW_SESSION_WITHIN_MS = 60
export const CREW_SESSION_FIRM_MS = 100
export const CREW_MIN_STROKES = 5
/** Herhaalbaarheid ("consistentie"): spreiding (sd) van de offsets per haal rond de eigen mediaan; stabiel bij <= zoveel ms. */
export const CREW_STABLE_SD_MS = { catch: 40, finish: 50 }

export type CrewKind = 'none' | 'within' | 'possible'

export interface CrewStatementInput {
  /** Offset (ms, positief = plaats later dan slag); null = niet gemeten. */
  offsetMs: number | null
  strokeReliable: boolean
}

export interface CrewStatement { kind: CrewKind; offsetMs: number | null }

/**
 * Uitspraak per haal en gebeurtenis, nooit stellig. Geen uitspraak zonder betrouwbare slag-haal of zonder meting; onder 50 ms "binnen de
 * meetmarge"; daarboven "mogelijk".
 */
export function crewStatement(i: CrewStatementInput, marginMs = CREW_STROKE_MARGIN_MS): CrewStatement {
  if (i.offsetMs === null || !i.strokeReliable) return { kind: 'none', offsetMs: i.offsetMs }
  return { kind: Math.abs(i.offsetMs) < marginMs ? 'within' : 'possible', offsetMs: i.offsetMs }
}

// ---- statistiek ----

export const median = (a: number[]): number | null => {
  if (!a.length) return null
  const s = [...a].sort((x, y) => x - y)
  const m = s.length >> 1
  return s.length % 2 ? s[m]! : (s[m - 1]! + s[m]!) / 2
}

/** Percentiel (lineair geïnterpoleerd) van een lijst. */
export const quantile = (a: number[], q: number): number | null => {
  if (!a.length) return null
  const s = [...a].sort((x, y) => x - y)
  const pos = q * (s.length - 1)
  const lo = Math.floor(pos), hi = Math.ceil(pos)
  return s[lo]! + (s[hi]! - s[lo]!) * (pos - lo)
}

export const stdev = (a: number[]): number | null => {
  if (a.length < 2) return null
  const m = a.reduce((x, y) => x + y, 0) / a.length
  return Math.sqrt(a.reduce((x, y) => x + (y - m) ** 2, 0) / (a.length - 1))
}

/** Deterministische pseudo-toevalsgenerator (mulberry32) zodat lab en Kotlin dezelfde bootstrap geven. Geeft waarden in [0, 1). */
export function mulberry32(seed: number): () => number {
  let a = seed >>> 0
  return () => {
    a = (a + 0x6d2b79f5) >>> 0
    let t = a
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return (((t ^ (t >>> 14)) >>> 0) / 4294967296)
  }
}

/** Bootstrap-interval (percentielen) van de mediaan; vast zaad. */
export function bootstrapMedian(values: number[], resamples = 1000, lo = 0.05, hi = 0.95, seed = 12345): { lo: number; hi: number } | null {
  if (values.length < 2) return null
  const rnd = mulberry32(seed)
  const meds: number[] = []
  for (let b = 0; b < resamples; b++) {
    const s: number[] = []
    for (let i = 0; i < values.length; i++) s.push(values[Math.min(values.length - 1, Math.floor(rnd() * values.length))]!)
    meds.push(median(s)!)
  }
  return { lo: quantile(meds, lo)!, hi: quantile(meds, hi)! }
}

export type CrewSessionKind = 'none' | 'within' | 'possible' | 'statement'

export interface CrewSessionSummary {
  n: number
  medianMs: number | null
  /** 90%-interval van de mediaan (bootstrap). */
  ci: { lo: number; hi: number } | null
  /** 'statement' = "zit gemiddeld ca. N ms achter/voor"; 'possible' = "mogelijk ca. N ms"; 'within' = binnen de meetmarge; 'none' = te weinig halen. */
  kind: CrewSessionKind
  /** Consistentie: spreiding van de offsets per haal rond de eigen mediaan (sd en p90 van |x - mediaan|, ms). */
  sdMs: number | null
  p90Ms: number | null
}

/**
 * Sessie-niveau voor één plaats en één gebeurtenis. Minstens 5 betrouwbare halen, anders 'none'. |mediaan| < 60 ms: 'within'. 60-100 ms:
 * 'possible'. Vanaf 100 ms stellig ('statement') alleen als het 90%-interval 0 uitsluit en de keerpunt-mediaan (`turnOffsetsMs`) in dezelfde
 * richting ligt en binnen 40 ms van de mediaan; anders 'possible'. `capPossible` (6.1: een groep roeiers aan de van de camera afgekeerde kant,
 * alleen heup en romp): nooit stellig, hoogstens 'possible'.
 */
export function crewSessionSummary(offsetsMs: number[], turnOffsetsMs: number[] = [], capPossible = false): CrewSessionSummary {
  const n = offsetsMs.length
  const med = median(offsetsMs)
  const sd = stdev(offsetsMs)
  const p90 = med === null ? null : quantile(offsetsMs.map((x) => Math.abs(x - med)), 0.9)
  if (n < CREW_MIN_STROKES || med === null) return { n, medianMs: med, ci: null, kind: 'none', sdMs: sd, p90Ms: p90 }
  const ci = bootstrapMedian(offsetsMs)
  const a = Math.abs(med)
  if (a < CREW_SESSION_WITHIN_MS) return { n, medianMs: med, ci, kind: 'within', sdMs: sd, p90Ms: p90 }
  const excludesZero = !!ci && (ci.lo > 0 || ci.hi < 0)
  const tm = median(turnOffsetsMs)
  const turnAgrees = tm !== null && Math.sign(tm) === Math.sign(med) && Math.abs(tm - med) <= AGREE_MS
  const firm = a >= CREW_SESSION_FIRM_MS && excludesZero && turnAgrees && !capPossible
  return { n, medianMs: med, ci, kind: firm ? 'statement' : 'possible', sdMs: sd, p90Ms: p90 }
}

/** Consistentie in woorden: 'stable' als de sd onder de grens van de gebeurtenis ligt, anders 'varies'; null bij te weinig halen. */
export function crewConsistency(sdMs: number | null, event: 'catch' | 'finish'): 'stable' | 'varies' | null {
  return sdMs === null ? null : sdMs <= CREW_STABLE_SD_MS[event] ? 'stable' : 'varies'
}


// ---- verschillen per segment t.o.v. de slag (5c) ----

export const CREW_SEGMENTS: SegmentName[] = ['legs', 'trunk', 'arms']
export type SegDiff = Record<SegmentName, number | null>

/** Start en piek van benen, rug en armen in drive en recover: verschil (ms) plaats - slag; positief = de plaats is later. */
export interface CrewSegmentDiff {
  driveOnset: SegDiff
  drivePeak: SegDiff
  recoveryOnset: SegDiff
  recoveryPeak: SegDiff
}

/**
 * Tijden van de segmentgebeurtenissen op de gemeenschappelijke tijdas: drive-tijden vanaf de (gecalibreerde) catch van de haal, recover-tijden vanaf
 * de finish (catch + stuwtijd). Beide plaatsen staan in dezelfde beelden, dus de detectievertraging valt in het verschil weg. De benen van elke plaats zijn
 * de heup t.o.v. de eigen bootreferentie (`sequenceTiming` van het eigen cyclusprofiel).
 */
export function crewSegmentDiff(ref: SequenceTiming, refCatchSec: number, oth: SequenceTiming, othCatchSec: number): CrewSegmentDiff {
  const abs = (t: SequenceTiming, catchSec: number, rec: boolean, onset: boolean, s: SegmentName): number | null => {
    const v = rec ? (onset ? t.recoveryOnsetMs : t.recoveryPeakMs)[s] : (onset ? t.driveOnsetMs : t.drivePeakMs)[s]
    if (v === null || v === undefined) return null
    return catchSec * 1000 + (rec ? t.driveMs : 0) + v
  }
  const mk = (rec: boolean, onset: boolean): SegDiff => {
    const out = {} as SegDiff
    for (const s of CREW_SEGMENTS) {
      const a = abs(ref, refCatchSec, rec, onset, s), b = abs(oth, othCatchSec, rec, onset, s)
      out[s] = a === null || b === null ? null : b - a
    }
    return out
  }
  return { driveOnset: mk(false, true), drivePeak: mk(false, false), recoveryOnset: mk(true, true), recoveryPeak: mk(true, false) }
}

/**
 * Sessie-niveau van een segmentverschil (ms): dezelfde marges als de timing (< 60 ms "binnen de meetmarge", daarboven "mogelijk"), minstens 5 halen,
 * en nooit stellig: er is geen tweede schatter (keerpunt) voor een segmentpiek, dus `statement` komt hier niet voor.
 */
export function crewSegmentSummary(valuesMs: number[]): CrewSessionSummary {
  return crewSessionSummary(valuesMs, [], true)
}

// ---- referentie: ploegmediaan (5c) ----

/**
 * Offsets (ms) per plaats en haal t.o.v. de MEDIAAN van alle plaatsen in die haal (de slag telt mee met 0): "slag wijkt af van de rest".
 * `offsets[plaats][haal]`, null = niet gemeten of niet betrouwbaar. Een haal met minder dan 3 waarden geeft overal null (een mediaan van twee is geen "rest").
 */
export function crewMedianReference(offsets: (number | null)[][]): (number | null)[][] {
  const seats = offsets.length
  const strokes = seats ? offsets[0]!.length : 0
  const out: (number | null)[][] = offsets.map(() => new Array(strokes).fill(null))
  for (let i = 0; i < strokes; i++) {
    const v = offsets.map((o) => o[i] ?? null).filter((x): x is number => x !== null)
    if (v.length < 3) continue
    const m = median(v)!
    for (let k = 0; k < seats; k++) { const x = offsets[k]![i]; out[k]![i] = x === null || x === undefined ? null : x - m }
  }
  return out
}

// ---- boordroeien (5c) ----

/** Kant van de riem. 'none' = skullen (twee riemen). */
export type OarSide = 'port' | 'starboard' | 'none'

/**
 * Kant van de boot die naar de camera kijkt. De roeiers kijken naar de spiegel; `direction` = richting naar de spiegel in beeld (+1 = naar rechts). Is de spiegel
 * rechts (de boeg links), dan ziet de camera altijd de bakboordzijde, anders de stuurboordzijde: een kwestie van spiegelbeeld, onafhankelijk van waar de camera staat.
 */
export function cameraSide(direction: Direction): 'port' | 'starboard' { return direction > 0 ? 'port' : 'starboard' }

/**
 * Een zitplaats waarvan de riem aan de kant van de boot hangt die van de camera af kijkt: de zichtbare arm is de arm die over het lichaam naar het handvat reikt;
 * de pols (en daarmee alles wat op de arm gebaseerd is) kan dan vertekend zijn (hypothese, niet gevalideerd: geen opname met bekende bladtiming van een boordboot).
 * Skullen: nooit.
 */
export function armsBiased(oar: OarSide, direction: Direction): boolean { return oar !== 'none' && oar !== cameraSide(direction) }

/** Standaardverdeling: afwisselend, de slag (plaats 0) op bakboord. */
export function defaultOarSides(seats: number): OarSide[] { return Array.from({ length: seats }, (_, k) => (k % 2 === 0 ? 'port' : 'starboard')) }

// ---- groepen per kant van de riem (6.1) ----

/**
 * Boordroeien: de gelijkheid (timing en consistentie) wordt alleen binnen een groep roeiers met de riem aan dezelfde kant bepaald, nooit tussen de groepen.
 * `seats` zijn plaatsindices (0 = slag, daarna richting de boeg); `refSeat` = de achterste plaats van de groep (de laagste index): de "slag" van die groep.
 * `far` = de groep hangt aan de van de camera afgekeerde kant: alleen heup en romp (geen pols/handvat) en uitspraken hoogstens "mogelijk".
 */
export interface CrewGroup {
  oar: OarSide
  seats: number[]
  refSeat: number
  far: boolean
}

/** Kleinste groep waarvoor de mediaan ("ploeggemiddelde") een "rest" heeft: de mediaan van twee is dat niet. */
export const CREW_MEDIAN_MIN_SEATS = 3

/**
 * Verdeelt de plaatsen in groepen per kant van de riem. Skullen (geen kant, of alle plaatsen 'none') is één groep met de slag als referentie. Volgorde van de
 * groepen: de groep met de achterste referentieplaats eerst (normaal die van de slag).
 */
export function crewGroups(oar: OarSide[], seats: number, direction: Direction): CrewGroup[] {
  const by = new Map<OarSide, number[]>()
  for (let k = 0; k < seats; k++) {
    const o = oar[k] ?? 'none'
    if (!by.has(o)) by.set(o, [])
    by.get(o)!.push(k)
  }
  return [...by.entries()]
    .map(([o, ks]) => ({ oar: o, seats: ks, refSeat: ks[0]!, far: armsBiased(o, direction) }))
    .sort((a, b) => a.refSeat - b.refSeat)
}

/** Ploeggemiddelde (mediaan) alleen vanaf drie roeiers in de groep. */
export const crewGroupHasMedian = (g: CrewGroup): boolean => g.seats.length >= CREW_MEDIAN_MIN_SEATS
/** Een groep van één roeier heeft niets om mee te vergelijken. */
export const crewGroupComparable = (g: CrewGroup): boolean => g.seats.length >= 2

/** Timing van één haal van een plaats t.o.v. de referentie van de eigen groep: een groep aan de afgekeerde kant gebruikt alleen heup en romp (gewicht 1 en 1, pols 0). */
export function crewGroupTiming(ref: SeatSignals, oth: SeatSignals, cy: Cycle, far: boolean, p: LagParams = DEFAULT_LAG_PARAMS, tp: TurnParams5 = DEFAULT_TURN5): StrokeTiming {
  return strokeTiming(ref, oth, cy, p, tp, !far)
}

/** Sessie-niveau van een plaats in een groep: aan de afgekeerde kant begrensd op "mogelijk". */
export function crewGroupSummary(offsetsMs: number[], turnOffsetsMs: number[], far: boolean): CrewSessionSummary {
  return crewSessionSummary(offsetsMs, turnOffsetsMs, far)
}

/**
 * Offsets per plaats van een groep t.o.v. de mediaan van die groep (`offsets[plaats in de groep][haal]`); alleen vanaf drie plaatsen, anders overal null.
 */
export function crewGroupMedianReference(offsets: (number | null)[][]): (number | null)[][] {
  if (offsets.length < CREW_MEDIAN_MIN_SEATS) return offsets.map((o) => o.map(() => null))
  return crewMedianReference(offsets)
}
