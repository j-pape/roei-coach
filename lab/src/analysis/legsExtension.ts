// Moment waarop de benen gestrekt zijn (besluit coach, optie C, uitgewerkt als B-toewijzing): daarna rapporteren we de benen niet meer.
// Regel en onderbouwing: docs/analyse-algoritmes.md 16.4b en docs/uitleg-benen-einde-haal.md. Pure TypeScript. Kotlin: LegsExtension.kt.
import type { SegmentSeries } from './segments'

export interface LegsExtParams {
  /** Zichtbaarheid (heup en enkel) voor een meetpunt van de rechte afstand heup-enkel. */
  minVisibility: number
  /** Venster (beelden, gecentreerd) van het voortschrijdend gemiddelde op de afstand heup-enkel. */
  smoothFrames: number
  /** Minimaal aantal geldige (gladgestreken) punten in de drive; minder = enkel onbetrouwbaar, terugval op het huidige gedrag (≈). */
  minValid: number
  /** Gestrekt = eerste moment waarop de gladgestreken afstand >= (maximum in de drive) - tolT (in T). */
  tolT: number
  /** De afstand moet vóór het maximum minstens zoveel T gegroeid zijn; anders is er geen plateau aan te wijzen (terugval, ≈). */
  minRiseT: number
  /** Een gladgestreken afstand heup-enkel boven dit maximum (T) is geen been (een been is ca. 1,6-1,7 T): de enkel is onbetrouwbaar, terugval (≈). */
  maxReachT: number
}
export const DEFAULT_LEGS_EXT: LegsExtParams = { minVisibility: 0.5, smoothFrames: 5, minValid: 5, tolT: 0.05, minRiseT: 0.15, maxReachT: 1.8 }

export interface LegsExtension {
  /** Tijdstip waarop de benen gestrekt zijn; null = niet vast te stellen (terugval op het huidige gedrag). */
  sec: number | null
  /** true = terugval (enkel onbetrouwbaar of geen plateau): het einde van de beenfase is onzeker (≈). */
  uncertain: boolean
}

/** Detectie in [catchSec, finishSec]. Zonder `reach` in de reeks (handgemaakte reeksen) is er geen uitspraak mogelijk: terugval. */
export function legsExtension(series: Pick<SegmentSeries, 'times' | 'reach'>, catchSec: number, finishSec: number, p: LegsExtParams = DEFAULT_LEGS_EXT): LegsExtension {
  const fallback: LegsExtension = { sec: null, uncertain: true }
  const reach = series.reach
  if (!reach || reach.length !== series.times.length) return fallback
  const idx: number[] = []
  for (let i = 0; i < series.times.length; i++) if (series.times[i]! >= catchSec - 1e-9 && series.times[i]! <= finishSec + 1e-9) idx.push(i)
  const half = p.smoothFrames >> 1
  const sm: (number | null)[] = idx.map((_, j) => {
    let s = 0, n = 0
    for (let q = Math.max(0, j - half); q <= Math.min(idx.length - 1, j + half); q++) { const r = reach[idx[q]!]; if (r !== null && r !== undefined) { s += r; n++ } }
    return n >= 3 ? s / n : null
  })
  const valid = sm.filter((x): x is number => x !== null)
  if (valid.length < p.minValid) return fallback
  let iMax = -1
  sm.forEach((v, j) => { if (v !== null && (iMax < 0 || v > sm[iMax]!)) iMax = j })
  const max = sm[iMax]!
  let min = Infinity
  for (let j = 0; j <= iMax; j++) if (sm[j] !== null && sm[j]! < min) min = sm[j]!
  if (max - min < p.minRiseT || max > p.maxReachT) return fallback
  const j = sm.findIndex((x) => x !== null && x >= max - p.tolT)
  return { sec: series.times[idx[j]!]!, uncertain: false }
}

/**
 * Benensnelheid na het strekmoment is n.v.t.: vanaf `extSec` tot de finish (en daarna zolang de benen nog positief bewegen, het uitlopen van dezelfde
 * heupverschuiving) wordt de beensnelheid 0. Wat daarbij wegvalt is `rest` = origineel - nieuw ("niet toegewezen"): legs + rest = de gemeten beensnelheid,
 * dus legs + rest + rug + armen = handvat. Zonder `extSec` (null) is `legs` ongewijzigd en `rest` 0.
 */
export function cutLegs(times: number[], legs: (number | null)[], extSec: number | null, finishSec: number, untilSec = Infinity): { legs: (number | null)[]; rest: (number | null)[] } {
  if (extSec === null) return { legs: legs.slice(), rest: legs.map((v) => (v === null ? null : 0)) }
  let done = false
  const out: (number | null)[] = [], rest: (number | null)[] = []
  for (let i = 0; i < times.length; i++) {
    const v = legs[i] ?? null, t = times[i]!
    let cut = false
    if (!done && t >= extSec - 1e-9 && t < untilSec) {
      if (t <= finishSec + 1e-9) cut = true
      else { if (v !== null && v > 0) cut = true; else if (v !== null) done = true }
    }
    out.push(v === null ? null : cut ? 0 : v)
    rest.push(v === null ? null : cut ? v : 0)
  }
  return { legs: out, rest }
}
