// Correspondeert met lab/src/analysis/tempo.ts
// Robuuste SPM per haal (§3b): catch-interval-SPM met terugval op de lokale periode uit de autocorrelatie van het cyclussignaal.
package nl.roeicoach.core

import kotlin.math.abs

const val TEMPO_TOLERANCE = 0.08

/**
 * Vult `spmRobust`, `tempoEstimated` en `rollingSpmRobust`. De lokale periode wordt op het midden van de haal genomen; zonder
 * periodeschatting blijft `spmRobust = spm`. De voortschrijdende SPM middelt over de duur (harmonisch) over maximaal `rollingStrokes`
 * aaneensluitende halen.
 */
fun applyRobustTempo(strokes: List<Stroke>, periods: List<PeriodEstimate>, rollingStrokes: Int, tolerance: Double = TEMPO_TOLERANCE): List<Stroke> {
    val out = ArrayList<Stroke>()
    val chain = ArrayList<Double>()
    for (s in strokes) {
        val t = periodAt(periods, s.catchTimeSec + s.durationSec / 2)
        val periodSpm = if (t != null && t > 0) 60 / t else null
        val estimated = periodSpm != null && abs(s.spm - periodSpm) / periodSpm > tolerance
        val spmRobust = if (estimated) periodSpm else s.spm
        val prev = out.lastOrNull()
        if (prev == null || abs(prev.nextCatchTimeSec - s.catchTimeSec) > 1e-9) chain.clear()
        chain.add(60 / spmRobust)
        val window = chain.takeLast(rollingStrokes)
        val mean = window.fold(0.0) { a, b -> a + b } / window.size
        out.add(s.copy(spmRobust = spmRobust, tempoEstimated = estimated, rollingSpmRobust = 60 / mean))
    }
    return out
}
