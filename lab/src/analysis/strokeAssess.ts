// Plausibiliteit van het bootkader per slag: een onafhankelijke vertrouwensbron naast de eigen ok-vlag van het romp-volgen
// (dat kan met overtuiging fout zitten, zoals J07). Past in het patroon "meerdere schatters + fusie" (estimate.ts, hoofdstuk 15):
// per slag worden het hull-kader en het heupgemiddelde-kader beide getoetst; het hull-kader wint als het slaagt, het heupgemiddelde
// als alleen dat slaagt, en anders is de slag onzeker. Zie docs/analyse-algoritmes.md hoofdstuk 14.
import { buildBoatFrame, buildHipMeanBoat, strokeQuality, type BoatFrame, type StrokeQuality } from './boat'
import type { Pt } from './geometry'
import { DEFAULT_LEG_PARAMS, legModel, type LegModel, type LegModelParams } from './legs'
import { SIDE_INDICES } from './landmarks'
import { cycleProfiles, segmentSeries, type Cycle, type CycleProfile } from './segments'
import { gaussSmooth } from './strokes'
import type { BoatParams, Direction, Frame, Side } from './types'
import { DEFAULT_BOAT_PARAMS } from './types'

/** Codes van de controles; de teksten staan in i18n (nl.ts, segments.check*). */
export type CheckCode = 'slideShort' | 'slideLong' | 'legsNotExtended' | 'catchTooOpen' | 'hipNotMonotonic' | 'anchorMoves' | 'fewMeasurements' | 'legsUncertain'

export interface PlausibilityResult {
  codes: CheckCode[]
  metrics: NonNullable<StrokeQuality['metrics']>
}

const median = (a: number[]) => { const s = [...a].sort((x, y) => x - y); return s.length ? s[s.length >> 1]! : null }

const kneeAngle = (hip: Pt, knee: Pt, foot: Pt): number => {
  const a = { x: hip.x - knee.x, y: hip.y - knee.y }, b = { x: foot.x - knee.x, y: foot.y - knee.y }
  const c = (a.x * b.x + a.y * b.y) / (Math.hypot(a.x, a.y) * Math.hypot(b.x, b.y) || 1)
  return (Math.acos(Math.max(-1, Math.min(1, c))) * 180) / Math.PI
}

/**
 * Toetst één slag in één bootkader. Heupverplaatsing en -monotonie in bootcoördinaten (heup - kader), kniehoeken uit het been-IK-model
 * met dat kader, en de spreiding van de zekere enkels in bootcoördinaten (het voetpunt moet stilstaan). Redenen voor de drempels: zie docs.
 */
export function strokePlausibility(
  frames: Frame[], personIndex: number, side: Side, direction: Direction, width: number, height: number,
  boat: BoatFrame, lm: LegModel, cy: Cycle, p: BoatParams = DEFAULT_BOAT_PARAMS,
): PlausibilityResult {
  const idx = SIDE_INDICES[side]
  const times = frames.map((f) => f.timeSec)
  const T = lm.torsoPx
  const inRange = (t0: number, t1: number) => { const r: number[] = []; for (let i = 0; i < times.length; i++) if (times[i]! >= t0 && times[i]! < t1) r.push(i); return r }
  const hipAt = (i: number): Pt | null => { const q = frames[i]!.persons[personIndex]?.smoothed; return q && q[idx.hip]![3] >= 0.1 ? { x: q[idx.hip]![0] * width, y: q[idx.hip]![1] * height } : null }
  const drive = inRange(cy.catchSec, cy.finishSec + 1e-9)
  const whole = inRange(cy.catchSec, cy.nextCatchSec)
  const m: PlausibilityResult['metrics'] = { slideT: null, finishKneeDeg: null, catchKneeDeg: null, monotonic: null, ankleSpreadT: null }
  const codes: CheckCode[] = []
  // voortgang in de driverichting (boot-x van de heup, positief = van de voeten af)
  const prog: { t: number; v: number }[] = []
  for (const i of drive) { const h = hipAt(i); if (h) prog.push({ t: times[i]!, v: (-direction * (h.x - boat.offset[i]!.x)) / T }) }
  if (prog.length >= 5) {
    const sm = gaussSmooth(prog, 0.1)
    m.slideT = sm[sm.length - 1]!.v - sm[0]!.v
    let up = 0
    for (let k = 1; k < sm.length; k++) if (sm[k]!.v - sm[k - 1]!.v >= -0.002) up++
    m.monotonic = up / (sm.length - 1)
    if (m.slideT < p.slideMinT) codes.push('slideShort')
    else if (m.slideT > p.slideMaxT) codes.push('slideLong')
    if (m.monotonic < p.monotonicMin) codes.push('hipNotMonotonic')
  }
  const nearest = (t: number) => { let b = 0; for (let i = 0; i < times.length; i++) if (Math.abs(times[i]! - t) < Math.abs(times[b]! - t)) b = i; return b }
  const angAt = (t: number): number | null => { const i = nearest(t); const h = hipAt(i); return h && lm.knee[i] && lm.foot[i] ? kneeAngle(h, lm.knee[i]!, lm.foot[i]!) : null }
  m.finishKneeDeg = angAt(cy.finishSec)
  m.catchKneeDeg = angAt(cy.catchSec)
  if (m.finishKneeDeg !== null && m.finishKneeDeg < p.finishKneeMinDeg) codes.push('legsNotExtended')
  if (m.catchKneeDeg !== null && m.catchKneeDeg > p.catchKneeMaxDeg) codes.push('catchTooOpen')
  // voetanker: zekere enkels in bootcoördinaten (alleen als de enkel betrouwbaar is)
  const ax: number[] = []
  for (const i of whole) { const q = frames[i]!.persons[personIndex]?.smoothed; if (q && q[idx.ankle]![3] >= 0.5) ax.push(q[idx.ankle]![0] * width - boat.offset[i]!.x) }
  if (ax.length >= p.minAnkleFrames) {
    const med = median(ax)!
    const mad = median(ax.map((v) => Math.abs(v - med)))!
    m.ankleSpreadT = (1.4826 * mad) / T
    if (m.ankleSpreadT > p.ankleSpreadMaxT) codes.push('anchorMoves')
  }
  return { codes, metrics: m }
}

export interface AssessedStrokes {
  profiles: CycleProfile[]
  /** Hull-kader (of de terugval daarvan) voor de hele clip en het heupgemiddelde-kader. */
  boat: BoatFrame
  hipBoat: BoatFrame
  /** Het beenmodel zoals getoond: per slag hull-anker of terugval op het heupgemiddelde (zie legs.ts). */
  legs: LegModel
}

/**
 * Profielen per slag met kwaliteit en gekozen bron. Per slag: hull-kader getoetst (ok-aandeel + plausibiliteit); faalt het maar
 * slaagt het heupgemiddelde-kader op alle controles, dan wordt het profiel uit het heupgemiddelde genomen (bron 'hipMean');
 * anders blijft het hull-profiel staan en is de slag onzeker (`reliable = false`) met de gefaalde controles in `checks`.
 */
export function assessedProfiles(
  frames: Frame[], personIndex: number, side: Side, direction: Direction, width: number, height: number, minVisibility: number,
  cycles: Cycle[], bp: BoatParams = DEFAULT_BOAT_PARAMS, segP?: Parameters<typeof segmentSeries>[7], legP: LegModelParams = DEFAULT_LEG_PARAMS,
): AssessedStrokes {
  const boat = buildBoatFrame(frames, personIndex, side, width, height, bp)
  const hipBoat = buildHipMeanBoat(frames, personIndex, side, width, height, 2.4, bp.edgeShift ?? false)
  const times = frames.map((f) => f.timeSec)
  const catches = cycles.map((c) => c.catchSec)
  const serHull = segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, boat)
  const serHip = segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, null)
  // de hull-toets gebruikt het zuivere hull-anker (zonder terugval), anders zou de terugval de controle zelf maskeren
  const lmHull = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, boat, false)
  const lmShow = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, boat)
  const lmHip = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, null)
  const qual = (c: Cycle) => strokeQuality(boat, times, c.catchSec, c.finishSec, c.nextCatchSec, bp)
  const pHull = cycleProfiles(serHull, cycles, segP, undefined, qual)
  const pHip = cycleProfiles(serHip, cycles, segP, undefined, null)
  // anker per slag (de voeten): gekozen referentie en onzekerheid, los van de bronkeuze voor de segmentprofielen
  const legsOf = (cy: Cycle): StrokeQuality['legs'] => {
    const st = lmShow.strokes.find((x) => Math.abs(x.startSec - cy.catchSec) < 1e-6)
    return st ? { source: st.source, uncertain: st.uncertain } : undefined
  }
  const profiles = pHull.map((ph, k) => {
    const cy = cycles[k]!
    const legs = legsOf(cy)
    const q = { ...ph.quality!, legs }
    // geen enkel bootkader geeft een mogelijk been (heup-voet-afstand buiten het bereik van het been): de slag is onzeker
    const finish = (r: CycleProfile): CycleProfile => {
      if (!legs?.uncertain || !r.quality) return r
      return { ...r, quality: { ...r.quality, reliable: false, checks: [...(r.quality.checks ?? []), 'legsUncertain'] } }
    }
    if (boat.source !== 'hull') {
      return finish({ ...ph, quality: { ...q, source: 'hipMean' as const, reliable: false } })
    }
    const rHull = strokePlausibility(frames, personIndex, side, direction, width, height, boat, lmHull, cy, bp)
    if (!q.reliable) rHull.codes.push('fewMeasurements')
    const hullBad = rHull.codes.length > 0
    if (!hullBad) return finish({ ...ph, quality: { ...q, checks: [], hullChecks: [], metrics: rHull.metrics } })
    const rHip = strokePlausibility(frames, personIndex, side, direction, width, height, hipBoat, lmHip, cy, bp)
    if (rHip.codes.length === 0 && pHip[k]) {
      return finish({ ...pHip[k]!, quality: { okFraction: q.okFraction, nearEvents: q.nearEvents, reliable: true, source: 'hipMean' as const, checks: [], hullChecks: rHull.codes, metrics: rHip.metrics, legs } })
    }
    return finish({ ...ph, quality: { ...q, reliable: false, checks: rHull.codes, hullChecks: rHull.codes, metrics: rHull.metrics } })
  })
  return { profiles, boat, hipBoat, legs: lmShow }
}
