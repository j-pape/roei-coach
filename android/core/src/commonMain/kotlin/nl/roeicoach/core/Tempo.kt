// Corresponds to lab/src/analysis/tempo.ts
// Robust SPM per stroke (§3b): catch-interval SPM with fallback to the local period from the autocorrelation of the cycle signal.
package nl.roeicoach.core

import kotlin.math.abs

const val TEMPO_TOLERANCE = 0.08

/**
 * Fills `spmRobust`, `tempoEstimated` and `rollingSpmRobust`. The local period is taken at the middle of the stroke; without a
 * period estimate `spmRobust = spm` remains. The rolling SPM averages over the duration (harmonically) over at most `rollingStrokes`
 * consecutive strokes.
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
