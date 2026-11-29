// Robuuste SPM per haal (§3b: meerdere technieken met terugval).
// Techniek 1: catch tot catch (`Stroke.spm`), nauwkeurig als beide catches goed liggen maar gevoelig voor één verschoven catch.
// Techniek 2: de lokale periode uit de autocorrelatie van het cyclussignaal (`estimatePeriods`), rustig maar zonder haal-voor-haal-verschillen.
// Regel: techniek 1 geldt alleen als hij binnen `TEMPO_TOLERANCE` (8%) van techniek 2 ligt; anders de periode-SPM en `tempoEstimated = true`.
import { periodAt, type PeriodEstimate } from './cycle'
import type { Stroke } from './types'

export const TEMPO_TOLERANCE = 0.08

/**
 * Vult `spmRobust`, `tempoEstimated` en `rollingSpmRobust` van de halen. De lokale periode wordt op het midden van de haal genomen.
 * Zonder periodeschatting blijft `spmRobust = spm`. De voortschrijdende SPM middelt (harmonisch, dus over de duur) over maximaal
 * `rollingStrokes` aaneensluitende halen (een haal sluit aan als zijn catch de volgende catch van de vorige is).
 */
export function applyRobustTempo(strokes: Stroke[], periods: PeriodEstimate[], rollingStrokes: number, tolerance = TEMPO_TOLERANCE): Stroke[] {
  const out: Stroke[] = []
  const chain: number[] = []
  for (const s of strokes) {
    const T = periodAt(periods, s.catchTimeSec + s.durationSec / 2)
    const periodSpm = T !== null && T > 0 ? 60 / T : null
    const estimated = periodSpm !== null && Math.abs(s.spm - periodSpm) / periodSpm > tolerance
    const spmRobust = estimated ? periodSpm! : s.spm
    const prev = out[out.length - 1]
    if (!prev || Math.abs(prev.nextCatchTimeSec - s.catchTimeSec) > 1e-9) chain.length = 0
    chain.push(60 / spmRobust)
    const window = chain.slice(-rollingStrokes)
    const mean = window.reduce((a, b) => a + b, 0) / window.length
    out.push({ ...s, spmRobust, tempoEstimated: estimated, rollingSpmRobust: 60 / mean })
  }
  return out
}
