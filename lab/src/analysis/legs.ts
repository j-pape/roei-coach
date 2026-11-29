// Beperkt beenmodel: één vast voetpunt in de boot en constante segmentlengtes, knie via 2-link inverse kinematica.
// Alleen heup-knie-voet telt; hiel en voorvoet worden niet gebruikt. Zie docs/analyse-algoritmes.md hoofdstuk 13.
import type { BoatFrame, BoatKind, MeasuredKind } from './boat'
import { hipMeanReference } from './boat'
import { fuse, pointFuse, type Estimate } from './estimate'
import { dist, type Pt } from './geometry'
import { SIDE_INDICES } from './landmarks'
import type { Frame, Side } from './types'

export interface LegModelParams {
  /** Heupgemiddelde met naar binnen geschoven randvensters (opgenomen video), zie `slidingMean`. Standaard uit. */
  edgeShift?: boolean
  /** Venster (s) voor het gemiddelde van de heup als bootreferentie: ongeveer een haal. */
  boatWindowSec: number
  /** Venster (±s) waarover het voetanker wordt gemedianeerd (langzaam bijstellen bij zoom of afstand), bij het heupgemiddelde-kader. */
  anchorWindowSec: number
  /** Idem bij het hull-bootkader (de keten kan langzaam afdrijven, dus korter). */
  anchorWindowHullSec: number
  /** Maximaal gewicht van de gemeten knie in de mix met de IK-knie (0 = alleen IK). */
  maxKneeBlend: number
  /** Afstand (in romplengtes) tussen gemeten en IK-knie waarbij het gewicht van de gemeten knie op e^-1 staat. */
  blendScaleTorsos: number
  /** Minimaal aantal betrouwbare samples voor een anker of lengte. */
  minSamples: number
  /** Meer dan dit (romplengtes) verschil tussen het anker uit de enkelmediaan en uit de catch-geometrie: de catch-geometrie wint. */
  anchorDisagreeTorsos: number
  /** Kwantiel van de gemeten segmentlengtes (dij, onderbeen) dat als constante lengte geldt: 0,5 = mediaan; hoger corrigeert de verkorting door detectie en perspectief. */
  lengthQuantile: number
  /** Ondergrens heup-voet-afstand als fractie van de beenlengte (dij + onderbeen): de voet komt nooit dicht bij de heup. */
  minReachFrac: number
  /** Bovengrens heup-voet-afstand als factor van de beenlengte: de voet ligt nooit verder weg dan het been reikt. */
  maxReachFactor: number
  /** Maximale snelheid (romplengtes per seconde) waarmee het anker in het bootkader mag verschuiven; grotere sprongen worden vastgehouden. */
  anchorRateTPerSec: number
  /** Een slag is voor een bootreferentie onplausibel als meer dan dit aandeel van de frames buiten [minReachFrac, strokeMaxReachFactor] ligt. */
  strokeMaxViolation: number
  /** Bovengrens (factor van de beenlengte) voor de slagtoets; ruimer dan maxReachFactor omdat een kader de slide met enkele tienden overschat. */
  strokeMaxReachFactor: number
  /** Overgangsduur (s) waarover twee bootreferenties in elkaar overvloeien bij een wissel tussen slagen. */
  switchBlendSec: number
}

export const DEFAULT_LEG_PARAMS: LegModelParams = {
  boatWindowSec: 2.4,
  anchorWindowSec: 8,
  anchorWindowHullSec: 4,
  maxKneeBlend: 0.5,
  blendScaleTorsos: 0.4,
  minSamples: 10,
  anchorDisagreeTorsos: 0.3,
  lengthQuantile: 0.5,
  minReachFrac: 0.25,
  maxReachFactor: 1.3,
  anchorRateTPerSec: 0.3,
  strokeMaxViolation: 0.15,
  strokeMaxReachFactor: 1.5,
  switchBlendSec: 0.5,
}

/** Ondergrens voor de heup: zolang de persoon gevonden is, houdt het been (met het vaste voetpunt) zijn plek. */
export const HIP_MIN_VISIBILITY = 0.1

const median = (a: number[]): number => {
  const s = [...a].sort((x, y) => x - y)
  const m = s.length >> 1
  return s.length % 2 ? s[m]! : (s[m - 1]! + s[m]!) / 2
}

/** Robuuste mediaan per coördinaat: eerst mediaan, daarna samples verder dan 3 MAD (per as) weggooien en opnieuw. */
export function robustAnchor(samples: Pt[]): Pt | null {
  if (samples.length === 0) return null
  let cur = samples
  for (let it = 0; it < 2; it++) {
    const mx = median(cur.map((p) => p.x)), my = median(cur.map((p) => p.y))
    const madx = median(cur.map((p) => Math.abs(p.x - mx))) * 1.4826 || 1e-9
    const mady = median(cur.map((p) => Math.abs(p.y - my))) * 1.4826 || 1e-9
    const keep = cur.filter((p) => Math.abs(p.x - mx) <= 3 * madx && Math.abs(p.y - my) <= 3 * mady)
    if (keep.length === 0 || keep.length === cur.length) break
    cur = keep
  }
  return { x: median(cur.map((p) => p.x)), y: median(cur.map((p) => p.y)) }
}

/**
 * Knie uit heup en vast voetpunt bij constante dijlengte `thigh` en onderbeenlengte `shank` (zelfde eenheid als de punten).
 * Onbereikbaar ver: been gestrekt (knie op de lijn heup-voet); te dichtbij: de afstand wordt begrensd op |thigh - shank|.
 * Van de twee oplossingen wordt de knie die hoger in beeld ligt (kleinere y) gekozen: knie omhoog.
 */
export function solveKnee(hip: Pt, foot: Pt, thigh: number, shank: number): { knee: Pt; reachable: boolean } {
  const dx = foot.x - hip.x
  const dy = foot.y - hip.y
  let d = Math.hypot(dx, dy)
  if (d < 1e-9) return { knee: { x: hip.x, y: hip.y - thigh }, reachable: false }
  const ux = dx / d, uy = dy / d
  let reachable = true
  if (d > thigh + shank) { d = thigh + shank; reachable = false }
  const dMin = Math.abs(thigh - shank)
  if (d < dMin) { d = dMin; reachable = false }
  const a = (thigh * thigh - shank * shank + d * d) / (2 * d)
  const h = Math.sqrt(Math.max(0, thigh * thigh - a * a))
  const bx = hip.x + ux * a, by = hip.y + uy * a
  const p1 = { x: bx - uy * h, y: by + ux * h }
  const p2 = { x: bx + uy * h, y: by - ux * h }
  return { knee: p1.y <= p2.y ? p1 : p2, reachable }
}

/** Bron van de bootreferentie waarmee het voetpunt van een frame is bepaald. */
export type LegRef = BoatKind

/** Beoordeling van één slag (catch tot volgende catch) voor een bootreferentie. */
export interface LegRefCheck {
  /** Aandeel frames met heup-voet-afstand buiten [minReachFrac, strokeMaxReachFactor] x beenlengte. */
  violation: number
  /** Verschil tussen grootste en kleinste heup-voet-afstand, in beenlengtes (de slide mag het been niet meer dan zijn bereik laten rekken). */
  swing: number
  plausible: boolean
}

/** Per slag: gekozen referentie, en of die zelf plausibel was (zo niet: onzeker). */
export interface LegStrokeInfo {
  startSec: number
  endSec: number
  source: LegRef
  /** Geen enkele referentie gaf een plausibel been: het voetpunt is een noodoplossing (begrensd op het bereik van het been). */
  uncertain: boolean
  /** Toets van de romp-referentie en van het getikte punt; null als die referentie er niet is. */
  hull: LegRefCheck | null
  tap: LegRefCheck | null
  hipMean: LegRefCheck
}

/** Extra invoer voor het beenmodel: het getikte bootkader en het getikte punt (volledig-frame-pixels in het eerste frame). */
export interface LegExtra {
  /** Bootkader van het getikte punt (`buildBoatFrame(..., 'tap')`); alleen gebruikt als het zelf een gemeten kader is. */
  tapBoat?: BoatFrame | null
  /** Getikt voetpunt (voetenbord): extra schatter voor het voetanker, alleen als enkels en catch-regel niets opleveren. */
  tapPoint?: Pt | null
}

export interface LegModel {
  /** Per frame (pixels) of null als de heup of het model ontbreekt. */
  knee: (Pt | null)[]
  foot: (Pt | null)[]
  /** Hoe het anker tot stand kwam (romplengtes t.o.v. de bootreferentie, globale schatting van de primaire referentie). */
  anchorInfo: { fromAnkle: Pt | null; fromCatch: Pt | null; disagreementT: number | null; used: string; estimate: Estimate<Pt> | null; boatSource: BoatKind }
  /** Lengtes in romplengtes en de romplengte in pixels; null als niet te schatten. */
  thighT: number | null
  shankT: number | null
  torsoPx: number
  /** Per frame: bootreferentie waarmee het voetpunt is bepaald (bij een overgang de grootste bijdrage). */
  ref: (LegRef | null)[]
  /** Per frame vertrouwen in het voetpunt (0..1): hull-kader plausibel hoog, terugval op het heupgemiddelde lager, noodoplossing laag. */
  footConfidence: number[]
  /** Per slag de gekozen referentie en plausibiliteit; leeg zonder segmentlengtes. */
  strokes: LegStrokeInfo[]
  /** Per frame de verschuiving van het voetpunt t.o.v. het globale anker in de gebruikte bootreferentie (gewogen bij een overgang), in romplengtes: dit moet (vrijwel) stilstaan. */
  footRel: (Pt | null)[]
  /** Aandeel frames waarin het voetpunt is bijgesteld door de harde grenzen voor de heup-voet-afstand. */
  clampedFraction: number
}

/** Kwantiel (0..1) met lineaire interpolatie. */
const quantile = (a: number[], f: number): number => {
  const s = [...a].sort((x, y) => x - y)
  const pos = (s.length - 1) * Math.min(1, Math.max(0, f))
  const lo = Math.floor(pos), hi = Math.ceil(pos)
  return s[lo]! + (s[hi]! - s[lo]!) * (pos - lo)
}

/** Houdt een reeks punten binnen een maximale snelheid per seconde; begint bij `start`. null-waarden blijven null. */
export function slewLimit(times: number[], values: (Pt | null)[], start: Pt, maxRate: number): (Pt | null)[] {
  const out: (Pt | null)[] = new Array(values.length).fill(null)
  let cur = start, tPrev: number | null = null
  for (let i = 0; i < values.length; i++) {
    const v = values[i]
    if (!v) continue
    if (tPrev !== null) {
      const maxStep = maxRate * Math.max(0, times[i]! - tPrev)
      const dx = v.x - cur.x, dy = v.y - cur.y
      const d = Math.hypot(dx, dy)
      cur = d <= maxStep ? v : { x: cur.x + (dx / d) * maxStep, y: cur.y + (dy / d) * maxStep }
    } else {
      // eerste meting: het lokale anker is al een mediaan over een venster, dus geen limiet
      cur = v
    }
    tPrev = times[i]!
    out[i] = cur
  }
  return out
}

/**
 * Begrenst de heup-voet-afstand tot [min, max] (pixels), langs de lijn heup-voet. Is de afstand (bijna) nul dan wordt de richting
 * `fallbackDir` gebruikt (laatste bekende richting).
 */
export function clampReach(hip: Pt, foot: Pt, min: number, max: number, fallbackDir: Pt): { foot: Pt; clamped: boolean; dir: Pt } {
  const dx = foot.x - hip.x, dy = foot.y - hip.y
  const d = Math.hypot(dx, dy)
  const dir = d > 1e-6 ? { x: dx / d, y: dy / d } : fallbackDir
  if (d > max) return { foot: { x: hip.x + dir.x * max, y: hip.y + dir.y * max }, clamped: true, dir }
  if (d < min) return { foot: { x: hip.x + dir.x * min, y: hip.y + dir.y * min }, clamped: true, dir }
  return { foot, clamped: false, dir }
}

export function legModel(
  frames: Frame[],
  personIndex: number,
  side: Side,
  width: number,
  height: number,
  minVisibility: number,
  p: LegModelParams = DEFAULT_LEG_PARAMS,
  /** Catch-tijden (coach of gedetecteerd): bij de catch staat de knie vrijwel boven de voeten en is het onderbeen ongeveer verticaal. */
  catches: number[] = [],
  /** Bootkader (romp-volgen met terugvallen); zonder: heupgemiddelde. */
  boat: BoatFrame | null = null,
  /** Terugval op het heupgemiddelde per slag toestaan als het hull-kader een onmogelijk been geeft (standaard aan). */
  allowFallback = true,
  extra: LegExtra = {},
): LegModel {
  const idx = SIDE_INDICES[side]
  const n = frames.length
  const times = frames.map((f) => f.timeSec)
  const hip: (Pt | null)[] = new Array(n).fill(null)
  const knee: (Pt | null)[] = new Array(n).fill(null)
  const ankle: (Pt | null)[] = new Array(n).fill(null)
  const kneeVis: number[] = new Array(n).fill(0)
  const torsos: number[] = []
  frames.forEach((f, i) => {
    const pose = f.persons[personIndex]?.smoothed
    if (!pose) return
    const pt = (k: number): Pt | null => (pose[k]![3] >= minVisibility ? { x: pose[k]![0] * width, y: pose[k]![1] * height } : null)
    // heup ook bij lage zekerheid gebruiken zolang de persoon er is: gemiste detecties halen het been niet weg (alleen een verloren roeier doet dat)
    hip[i] = pose[idx.hip]![3] >= HIP_MIN_VISIBILITY ? { x: pose[idx.hip]![0] * width, y: pose[idx.hip]![1] * height } : null
    knee[i] = pt(idx.knee)
    ankle[i] = pt(idx.ankle)
    kneeVis[i] = pose[idx.knee]![3]
    const sh = pt(idx.shoulder)
    if (sh && hip[i]) torsos.push(dist(sh, hip[i]!))
  })
  // gemeten bootkaders in prioriteitsvolgorde: het opgegeven kader (romp, of bij een zuiver tap-model het getikte punt), dan het getikte punt
  const measured: { kind: MeasuredKind; boat: BoatFrame }[] = []
  if (boat && boat.source !== 'hipMean') measured.push({ kind: boat.source, boat })
  if (extra.tapBoat && extra.tapBoat.source === 'tap' && !measured.some((m) => m.kind === 'tap')) measured.push({ kind: 'tap', boat: extra.tapBoat })
  const out: LegModel = {
    knee: new Array(n).fill(null), foot: new Array(n).fill(null), thighT: null, shankT: null, torsoPx: 1,
    anchorInfo: { fromAnkle: null, fromCatch: null, disagreementT: null, used: 'none', estimate: null, boatSource: measured[0]?.kind ?? 'hipMean' },
    ref: new Array(n).fill(null), footRel: new Array(n).fill(null), footConfidence: new Array(n).fill(0), strokes: [], clampedFraction: 0,
  }
  if (torsos.length < p.minSamples) return out
  const T = median(torsos)
  out.torsoPx = T

  const hs: number[] = []
  for (let i = 0; i < n; i++) if (hip[i]) hs.push(i)

  // segmentlengtes (romplengtes) uit frames met betrouwbare punten. Constant in het model; een hoger kwantiel dan de mediaan
  // corrigeert dat detectie en perspectief een segment alleen korter doen lijken dan het is.
  const thighs: number[] = [], shanks: number[] = []
  for (let i = 0; i < n; i++) {
    if (hip[i] && knee[i]) thighs.push(dist(hip[i]!, knee[i]!) / T)
    if (knee[i] && ankle[i]) shanks.push(dist(knee[i]!, ankle[i]!) / T)
  }
  if (thighs.length < p.minSamples || shanks.length < p.minSamples) return out
  const thighT = quantile(thighs, p.lengthQuantile), shankT = quantile(shanks, p.lengthQuantile)
  out.thighT = thighT
  out.shankT = shankT
  const legPx = (thighT + shankT) * T
  const minReach = Math.max(p.minReachFrac * legPx, Math.abs(thighT - shankT) * T)
  const maxReach = p.maxReachFactor * legPx

  // ---- kandidaat per bootreferentie: anker (bootcoördinaten) en voetpunt per frame ----
  interface Cand { ref: LegRef; foot: (Pt | null)[]; R: Map<number, Pt>; info: LegModel['anchorInfo'] }
  const buildCand = (kind: BoatKind): Cand | null => {
    // bootreferentie R(i): het hull-bootkader (verplaatsing van de boot) of het heupgemiddelde over een haal
    const R = new Map<number, Pt>()
    if (kind !== 'hipMean') {
      const mb = measured.find((m) => m.kind === kind)!.boat
      for (const i of hs) R.set(i, mb.offset[i]!)
    } else {
      const hm = hipMeanReference(frames, personIndex, side, width, height, p.boatWindowSec, HIP_MIN_VISIBILITY, p.edgeShift ?? false)
      for (const i of hs) if (hm[i]) R.set(i, hm[i]!)
    }
    const anchorWindow = kind !== 'hipMean' ? p.anchorWindowHullSec : p.anchorWindowSec
    // voetanker t.o.v. de bootreferentie in romplengtes. Twee schattingen:
    // (1) robuuste mediaan van de enkel; (2) catch-geometrie: bij de catch staat de knie boven de voeten, dus voet = knie + onderbeenlengte omlaag.
    const samples: { t: number; rel: Pt }[] = []
    for (let i = 0; i < n; i++) if (ankle[i] && R.get(i)) samples.push({ t: times[i]!, rel: { x: (ankle[i]!.x - R.get(i)!.x) / T, y: (ankle[i]!.y - R.get(i)!.y) / T } })
    const catchSamples: { t: number; rel: Pt }[] = []
    for (const c of catches) {
      let bi = -1
      for (const i of hs) if (knee[i] && R.get(i) && (bi < 0 || Math.abs(times[i]! - c) < Math.abs(times[bi]! - c))) bi = i
      if (bi >= 0 && Math.abs(times[bi]! - c) < 0.2) {
        const r = R.get(bi)!
        catchSamples.push({ t: c, rel: { x: (knee[bi]!.x - r.x) / T, y: (knee[bi]!.y + shankT * T - r.y) / T } })
      }
    }
    // getikt voetpunt in boot-coördinaten (romplengtes): alleen bij een gemeten kader; een noodschatting als enkels en catch-regel ontbreken
    const tapA: Pt | null = kind !== 'hipMean' && extra.tapPoint ? { x: extra.tapPoint.x / T, y: extra.tapPoint.y / T } : null
    const mkEst = (a: Pt | null, nA: number, c: Pt | null, nC: number): Estimate<Pt> | null =>
      fuse<Pt>(
        [
          { value: a, confidence: Math.min(0.9, nA / 50), source: 'enkels' },
          { value: c, confidence: Math.min(0.9, 0.3 + 0.15 * nC), source: 'catchregel' },
        ],
        {
          ...pointFuse(p.anchorDisagreeTorsos),
          disagreementPenalty: 0.4,
          // coach: bij onenigheid wint de catch-geometrie (de voeten staan bij de catch onder de knie)
          onDisagree: (primary, others) => others.find((o) => o.source === 'catchregel') ?? primary,
        },
      ) ?? (tapA ? { value: tapA, confidence: 0.35, source: 'tik' } : null)
    const gAnkle = samples.length >= p.minSamples ? robustAnchor(samples.map((s) => s.rel)) : null
    const gCatch = catchSamples.length >= 2 ? robustAnchor(catchSamples.map((s) => s.rel)) : null
    const gEst = mkEst(gAnkle, samples.length, gCatch, catchSamples.length)
    if (!gEst) return null
    const info: LegModel['anchorInfo'] = {
      fromAnkle: gAnkle,
      fromCatch: gCatch,
      disagreementT: gAnkle && gCatch ? Math.hypot(gAnkle.x - gCatch.x, gAnkle.y - gCatch.y) : null,
      used: gEst.source,
      estimate: gEst,
      boatSource: kind,
    }
    const local: (Pt | null)[] = new Array(n).fill(null)
    for (const i of hs) {
      const t = times[i]!
      const nearA = samples.filter((s) => Math.abs(s.t - t) <= anchorWindow).map((s) => s.rel)
      const nearC = catchSamples.filter((s) => Math.abs(s.t - t) <= anchorWindow).map((s) => s.rel)
      const a = nearA.length >= p.minSamples ? robustAnchor(nearA) : gAnkle
      const c = nearC.length >= 2 ? robustAnchor(nearC) : gCatch
      const est = mkEst(a, nearA.length >= p.minSamples ? nearA.length : samples.length, c, nearC.length >= 2 ? nearC.length : catchSamples.length)
      local[i] = est ? est.value : gEst.value
    }
    // ankerbewegingslimiet: het anker ligt in het bootkader (vrijwel) stil; grote sprongen worden vastgehouden
    const anchor = slewLimit(times, local, gEst.value, p.anchorRateTPerSec)
    const foot: (Pt | null)[] = new Array(n).fill(null)
    for (const i of hs) { const r = R.get(i)!, a = anchor[i]!; foot[i] = { x: r.x + a.x * T, y: r.y + a.y * T } }
    return { ref: kind, foot, R, info }
  }
  const candMeasured = measured.map((m) => buildCand(m.kind)).filter((c): c is Cand => c !== null)
  const candMean = buildCand('hipMean')
  const primary = candMeasured[0] ?? candMean
  if (!primary) return out
  out.anchorInfo = primary.info
  const hasMeasured = candMeasured.length > 0

  // ---- plausibiliteit per slag en keuze van de referentie ----
  const bounds = [...new Set(catches)].sort((a, b) => a - b)
  const segOf = (t: number): number => { let k = 0; while (k < bounds.length && t >= bounds[k]!) k++; return k }
  const nSeg = bounds.length + 1
  const segIdx: number[][] = Array.from({ length: nSeg }, () => [])
  for (const i of hs) segIdx[segOf(times[i]!)]!.push(i)
  const check = (c: Cand | null, ids: number[]): LegRefCheck | null => {
    if (!c || ids.length === 0) return null
    let bad = 0, lo = Infinity, hi = -Infinity
    for (const i of ids) {
      const d = Math.hypot(c.foot[i]!.x - hip[i]!.x, c.foot[i]!.y - hip[i]!.y)
      if (d < minReach || d > p.strokeMaxReachFactor * legPx) bad++
      lo = Math.min(lo, d); hi = Math.max(hi, d)
    }
    const violation = bad / ids.length
    const swing = (hi - lo) / legPx
    return { violation, swing, plausible: violation <= p.strokeMaxViolation }
  }
  const strokes: LegStrokeInfo[] = []
  const segSource: LegRef[] = []
  for (let k = 0; k < nSeg; k++) {
    const ids = segIdx[k]!
    const chk = candMeasured.map((c) => check(c, ids))
    const m = check(candMean, ids) ?? { violation: 0, swing: 0, plausible: true }
    let source: LegRef = 'hipMean'
    let uncertain = false
    if (hasMeasured) {
      // prioriteit: het eerste gemeten kader dat een mogelijk been geeft, dan het heupgemiddelde; geen enkel: het minst onmogelijke
      const first = chk[0]
      const firstOk = candMeasured.findIndex((_, j) => chk[j]?.plausible)
      if (!allowFallback || !first || first.plausible) source = candMeasured[0]!.ref
      else if (firstOk >= 0) source = candMeasured[firstOk]!.ref
      else if (!m.plausible) {
        uncertain = true
        let best = -1
        chk.forEach((h, j) => { if (h && h.violation < m.violation && (best < 0 || h.violation < chk[best]!.violation)) best = j })
        if (best >= 0) source = candMeasured[best]!.ref
      }
    } else if (!m.plausible) uncertain = true
    segSource.push(source)
    const refCheck = (kind: MeasuredKind): LegRefCheck | null => {
      const j = candMeasured.findIndex((c) => c.ref === kind)
      return j >= 0 ? chk[j]! : null
    }
    // te korte slag (randen van de clip): geen eigen oordeel, de buurslag bepaalt (hieronder)
    strokes.push({ startSec: k === 0 ? (times[0] ?? 0) : bounds[k - 1]!, endSec: k === nSeg - 1 ? (times[n - 1] ?? 0) : bounds[k]!, source, uncertain, hull: refCheck('hull'), tap: refCheck('tap'), hipMean: m })
  }
  for (let k = 0; k < nSeg; k++) {
    if (segIdx[k]!.length >= 8 || !hasMeasured) continue
    const nb = k > 0 ? k - 1 : k + 1
    if (nb >= 0 && nb < nSeg) { segSource[k] = segSource[nb]!; strokes[k]!.source = segSource[k]!; strokes[k]!.uncertain = strokes[nb]!.uncertain }
  }
  out.strokes = strokes
  // gewicht per bron en frame, daarna overgangen (boxcar over switchBlendSec) zodat het voetpunt niet springt bij een wissel;
  // het heupgemiddelde krijgt het resterende gewicht
  const cands: Cand[] = [...candMeasured, ...(candMean ? [candMean] : [])]
  const wOf: number[][] = candMeasured.map(() => new Array(n).fill(0))
  candMeasured.forEach((c, j) => {
    const raw = new Array(n).fill(0)
    for (let k = 0; k < nSeg; k++) for (const i of segIdx[k]!) raw[i] = segSource[k] === c.ref ? 1 : 0
    const half = p.switchBlendSec / 2
    let a = 0, b = 0, run = 0
    for (let q = 0; q < hs.length; q++) {
      const i = hs[q]!, t = times[i]!
      while (a < hs.length && times[hs[a]!]! < t - half) { run -= raw[hs[a]!]; a++ }
      while (b < hs.length && times[hs[b]!]! <= t + half) { run += raw[hs[b]!]; b++ }
      wOf[j]![i] = b > a ? run / (b - a) : raw[i]
    }
  })

  // ---- voetpunt, harde grenzen en knie ----
  let lastDir: Pt = { x: 0, y: 1 }
  let clamped = 0
  for (const i of hs) {
    // gewichten per kandidaat (gemeten kaders in prioriteit, daarna het heupgemiddelde met het restant)
    const ws = cands.map((_, j) => (j < candMeasured.length ? wOf[j]![i]! : 1 - candMeasured.reduce((a, _c, q) => a + wOf[q]![i]!, 0)))
    const feet = cands.map((c) => c.foot[i] ?? null)
    let foot: Pt | null
    if (feet.every((f) => f)) foot = feet.reduce<Pt>((a, f, j) => ({ x: a.x + ws[j]! * f!.x, y: a.y + ws[j]! * f!.y }), { x: 0, y: 0 })
    else foot = feet.find((f) => f) ?? null
    if (!foot) continue
    const cl = clampReach(hip[i]!, foot, minReach, maxReach, lastDir)
    lastDir = cl.dir
    if (cl.clamped) clamped++
    foot = cl.foot
    const ik = solveKnee(hip[i]!, foot, thighT * T, shankT * T).knee
    let kn = ik
    const det = knee[i]
    if (det) {
      const conf = Math.min(1, Math.max(0, (kneeVis[i]! - minVisibility) / Math.max(1e-6, 1 - minVisibility)))
      const wk = p.maxKneeBlend * conf * Math.exp(-((dist(det, ik) / (p.blendScaleTorsos * T)) ** 2))
      kn = { x: ik.x + wk * (det.x - ik.x), y: ik.y + wk * (det.y - ik.y) }
    }
    out.knee[i] = kn
    out.foot[i] = foot
    const rs = cands.map((c) => c.R.get(i) ?? null)
    const gs = cands.map((c) => c.info.estimate?.value ?? null)
    // t.o.v. het globale anker van de eigen referentie, zodat de kaders vergelijkbaar zijn (bij een overgang gewogen)
    if (rs.every((r) => r) && gs.every((g) => g)) {
      let ax = 0, ay = 0
      cands.forEach((_, j) => { ax += ws[j]! * (foot!.x - rs[j]!.x) / T - ws[j]! * gs[j]!.x; ay += ws[j]! * (foot!.y - rs[j]!.y) / T - ws[j]! * gs[j]!.y })
      out.footRel[i] = { x: ax, y: ay }
    } else {
      const j = rs.findIndex((r) => r)
      if (j >= 0) {
        const g = gs[j] ?? { x: 0, y: 0 }
        out.footRel[i] = { x: (foot.x - rs[j]!.x) / T - g.x, y: (foot.y - rs[j]!.y) / T - g.y }
      }
    }
    const seg = strokes[segOf(times[i]!)]!
    let jb = 0
    ws.forEach((w, j) => { if (w > ws[jb]!) jb = j })
    // gelijkspel: de eerste in prioriteit (romp vóór heupgemiddelde)
    out.ref[i] = cands[jb]!.ref
    const wMain = ws[jb]!
    out.footConfidence[i] = seg.uncertain ? 0.2 : seg.source !== 'hipMean' && cands[jb]!.ref === seg.source && wMain >= 0.5 ? (seg.source === 'hull' ? 0.9 : 0.8) : 0.5
  }
  out.clampedFraction = hs.length ? clamped / hs.length : 0
  return out
}
