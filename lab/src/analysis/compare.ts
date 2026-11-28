import type { Annotation, StrokeResult } from './types'

export interface EventMatch {
  type: 'catch' | 'finish'
  referenceTimeSec: number
  detectedTimeSec: number
  /** gedetecteerd min referentie, in ms */
  diffMs: number
}

export interface SpmComparison {
  /** Tijd van de referentie-catch waar de haal begint. */
  referenceCatchTimeSec: number
  referenceSpm: number
  detectedSpm: number
  error: number
}

export interface Comparison {
  matches: EventMatch[]
  missedReference: Annotation[]
  extraDetectedCount: number
  meanAbsDiffMs: { catch: number | null; finish: number | null }
  spm: SpmComparison[]
  meanAbsSpmError: number | null
}

const mean = (xs: number[]): number | null =>
  xs.length === 0 ? null : xs.reduce((a, b) => a + b, 0) / xs.length

/**
 * Vergelijkt gedetecteerde events met referentie-annotaties. Per type wordt elke
 * referentie gekoppeld aan de dichtstbijzijnde nog vrije detectie binnen `maxMatchSec`.
 * SPM-fout: voor opeenvolgende referentie-catches (verschil <= maxStrokeSec) wordt de
 * referentie-SPM (60 / verschil) vergeleken met de gedetecteerde SPM van de haal
 * waarvan de catch gekoppeld is.
 */
export function compareWithReference(
  detected: StrokeResult,
  reference: Annotation[],
  maxMatchSec = 0.4,
  maxStrokeSec = 6,
): Comparison {
  const matches: EventMatch[] = []
  const missed: Annotation[] = []
  let extra = 0
  for (const type of ['catch', 'finish'] as const) {
    const det = (type === 'catch' ? detected.catches : detected.finishes).map((e) => e.timeSec)
    const used = new Set<number>()
    const refs = reference
      .filter((a) => a.type === type)
      .sort((a, b) => a.timeSec - b.timeSec)
    for (const r of refs) {
      let best = -1
      let bestD = Infinity
      det.forEach((t, i) => {
        const d = Math.abs(t - r.timeSec)
        if (!used.has(i) && d < bestD) {
          best = i
          bestD = d
        }
      })
      if (best >= 0 && bestD <= maxMatchSec) {
        used.add(best)
        matches.push({
          type,
          referenceTimeSec: r.timeSec,
          detectedTimeSec: det[best]!,
          diffMs: (det[best]! - r.timeSec) * 1000,
        })
      } else {
        missed.push(r)
      }
    }
    extra += det.length - used.size
  }

  const catchRefs = reference
    .filter((a) => a.type === 'catch')
    .sort((a, b) => a.timeSec - b.timeSec)
  const spm: SpmComparison[] = []
  for (let i = 0; i + 1 < catchRefs.length; i++) {
    const dt = catchRefs[i + 1]!.timeSec - catchRefs[i]!.timeSec
    if (dt <= 0 || dt > maxStrokeSec) continue
    const m = matches.find((x) => x.type === 'catch' && x.referenceTimeSec === catchRefs[i]!.timeSec)
    if (!m) continue
    const stroke = detected.strokes.find((s) => s.catchTimeSec === m.detectedTimeSec)
    if (!stroke) continue
    const referenceSpm = 60 / dt
    spm.push({
      referenceCatchTimeSec: catchRefs[i]!.timeSec,
      referenceSpm,
      detectedSpm: stroke.spm,
      error: stroke.spm - referenceSpm,
    })
  }
  const abs = (type: 'catch' | 'finish') =>
    mean(matches.filter((m) => m.type === type).map((m) => Math.abs(m.diffMs)))
  return {
    matches,
    missedReference: missed,
    extraDetectedCount: extra,
    meanAbsDiffMs: { catch: abs('catch'), finish: abs('finish') },
    spm,
    meanAbsSpmError: mean(spm.map((s) => Math.abs(s.error))),
  }
}
