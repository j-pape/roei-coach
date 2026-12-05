// Catch en finish uit de verticale handbeweging (optie `strokes.eventDefinition = 'blade'`), naast de handpositie-extrema van `detectStrokes`.
// Waarom: de handpositie (hand t.o.v. heup langs de boot) keert pas om als het blad al in het water is (catch) of al uit het water is (finish);
// gemeten tegen de events van de coach ligt dat 215 tot 250 ms (catch) en 270 tot 295 ms (finish) te laat, en niet voor elke roeier even veel
// (J07: catch 150 ms te vroeg, finish 270 ms te laat), waardoor haal : recover ver afwijkt. De hand stijgt het snelst als het blad erin gaat en zakt het snelst
// als het blad eruit gaat ("tap down"): daarom is catch = tijdstip van de grootste stijgsnelheid van de hand, finish = tijdstip van de grootste daalsnelheid,
// beide van de pols t.o.v. de heup (romplengtes, dus onafhankelijk van camerazoom en bootkanteling). Zie lab/eval/catch-finish-eval.mjs en docs/analyse-algoritmes.md.
// Alleen gevalideerd voor `method: 'hand'`: de extrema van de handpositie dienen als anker voor het zoekvenster.
import { dist, type Pt } from './geometry'
import { SIDE_INDICES } from './landmarks'
import { assembleStrokes, gaussSmooth } from './strokes'
import type { Direction, Frame, Side, StrokeEvent, StrokeParams, StrokeResult } from './types'

export interface BladeEventParams {
  /** Gauss-gladstrijking (s) van de handhoogte vóór het differentiëren. */
  smoothingSigmaSec: number
  /** Zoekvenster voor de catch rond het anker (maximum van de handpositie): van `catchBackSec` ervoor tot `catchFwdSec` erna. */
  catchBackSec: number
  catchFwdSec: number
  /** Idem voor de finish (minimum van de handpositie). */
  finishBackSec: number
  finishFwdSec: number
  /** Samples verder uit elkaar dan dit (s) worden niet gebruikt voor een afgeleide of parabool. */
  maxGapSec: number
}

export const DEFAULT_BLADE_EVENTS: BladeEventParams = {
  smoothingSigmaSec: 0.08,
  catchBackSec: 0.6,
  catchFwdSec: 0.45,
  finishBackSec: 0.6,
  finishFwdSec: 0.2,
  maxGapSec: 0.25,
}

/** Hoogte van de pols boven de heup in romplengtes (omhoog = positief), per frame; null bij onvoldoende zichtbaarheid. */
export function handHeightSeries(
  frames: Frame[],
  personIndex: number,
  side: Side,
  _direction: Direction,
  width: number,
  height: number,
  minVisibility: number,
): (number | null)[] {
  const idx = SIDE_INDICES[side]
  return frames.map((f) => {
    const p = f.persons[personIndex]?.smoothed
    if (!p) return null
    const get = (i: number): Pt | null => (p[i]![3] >= minVisibility ? { x: p[i]![0] * width, y: p[i]![1] * height } : null)
    const sh = get(idx.shoulder)
    const hp = get(idx.hip)
    const wr = get(idx.wrist)
    if (!sh || !hp || !wr) return null
    const torso = dist(sh, hp)
    return torso > 1e-6 ? -(wr.y - hp.y) / torso : null
  })
}

interface Sample {
  t: number
  v: number
}

/** Centrale differentie op de gladgestreken samples; NaN waar de buren verder dan `maxGapSec` liggen. */
function derivative(sm: Sample[], maxGapSec: number): Sample[] {
  return sm.map((s, i) => {
    const a = sm[Math.max(0, i - 1)]!
    const b = sm[Math.min(sm.length - 1, i + 1)]!
    const dt = b.t - a.t
    return { t: s.t, v: dt > 0 && dt < maxGapSec ? (b.v - a.v) / dt : NaN }
  })
}

/** Extremum van `kind` binnen [t0, t1], met parabool door de drie buurpunten verfijnd; NaN als er niets geldigs ligt. */
function extremumTime(s: Sample[], t0: number, t1: number, kind: 'max' | 'min', maxGapSec: number): number {
  let best = -1
  for (let i = 0; i < s.length; i++) {
    const x = s[i]!
    if (x.t < t0 || x.t > t1 || !Number.isFinite(x.v)) continue
    if (best < 0 || (kind === 'max' ? x.v > s[best]!.v : x.v < s[best]!.v)) best = i
  }
  if (best < 0) return NaN
  const c = s[best]!
  const a = s[best - 1]
  const b = s[best + 1]
  if (!a || !b || !Number.isFinite(a.v) || !Number.isFinite(b.v) || c.t - a.t > maxGapSec || b.t - c.t > maxGapSec) return c.t
  const denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
  if (denom === 0) return c.t
  const A = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
  const B = (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
  if (A === 0) return c.t
  const tStar = -B / (2 * A)
  return tStar > a.t && tStar < b.t ? tStar : c.t
}

/**
 * Verplaatst elke catch naar de grootste stijgsnelheid en elke finish naar de grootste daalsnelheid van de handhoogte, binnen een venster rond het
 * oorspronkelijke event. Vindt een event niets, of zou de volgorde catch < finish < catch breken, dan blijft het oorspronkelijke tijdstip staan.
 * De halen worden daarna opnieuw samengesteld (SPM en voortschrijdende SPM uit de nieuwe catches).
 */
export function refineStrokeEvents(
  times: number[],
  handHeight: (number | null)[],
  res: StrokeResult,
  strokeParams: StrokeParams,
  p: BladeEventParams = DEFAULT_BLADE_EVENTS,
): StrokeResult {
  const raw: Sample[] = []
  for (let i = 0; i < times.length; i++) {
    const v = handHeight[i]
    if (v !== null && v !== undefined && Number.isFinite(v)) raw.push({ t: times[i]!, v })
  }
  if (raw.length < 5 || (res.catches.length === 0 && res.finishes.length === 0)) return res
  const d = derivative(gaussSmooth(raw, p.smoothingSigmaSec), p.maxGapSec)

  // anker-volgorde: alle events op tijd, met het verfijnde tijdstip ernaast
  const all = [
    ...res.catches.map((e, k) => ({ kind: 'catch' as const, k, e })),
    ...res.finishes.map((e, k) => ({ kind: 'finish' as const, k, e })),
  ].sort((a, b) => a.e.timeSec - b.e.timeSec)
  const refined = all.map(({ kind, e }) =>
    kind === 'catch'
      ? extremumTime(d, e.timeSec - p.catchBackSec, e.timeSec + p.catchFwdSec, 'max', p.maxGapSec)
      : extremumTime(d, e.timeSec - p.finishBackSec, e.timeSec + p.finishFwdSec, 'min', p.maxGapSec),
  )
  const t = all.map((a, i) => (Number.isFinite(refined[i]!) ? refined[i]! : a.e.timeSec))
  // volgorde bewaken: wie zijn voorganger niet passeert (strikt later) blijft, anders terug naar het anker (eerst zichzelf, dan de voorganger)
  for (let i = 1; i < t.length; i++) {
    if (t[i]! > t[i - 1]!) continue
    t[i] = all[i]!.e.timeSec
    if (t[i]! <= t[i - 1]!) t[i - 1] = all[i - 1]!.e.timeSec
  }
  const catches: StrokeEvent[] = []
  const finishes: StrokeEvent[] = []
  all.forEach((a, i) => (a.kind === 'catch' ? catches : finishes).push({ timeSec: t[i]!, value: a.e.value }))
  return { catches, finishes, strokes: assembleStrokes(catches, finishes, strokeParams) }
}
