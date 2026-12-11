// Corresponds to lab/src/analysis/legsExtension.ts
// Moment at which the legs are extended (coach decision, option C, worked out as B assignment): after that we no longer report the legs.
// Rule and rationale: docs/analyse-algoritmes.md 16.4b and docs/uitleg-benen-einde-haal.md.
package nl.roeicoach.core

data class LegsExtParams(
    /** Visibility (hip and ankle) for a measurement point of the straight hip-ankle distance. */
    val minVisibility: Double = 0.5,
    /** Window (frames, centred) of the moving average on the hip-ankle distance. */
    val smoothFrames: Int = 5,
    /** Minimum number of valid (smoothed) points in the drive; fewer = fallback to the current behaviour (≈). */
    val minValid: Int = 5,
    /** Extended = first moment at which the smoothed distance >= (maximum in the drive) - tolT (in T). */
    val tolT: Double = 0.05,
    /** The distance must have grown by at least this many T before the maximum; otherwise no plateau can be identified (fallback, ≈). */
    val minRiseT: Double = 0.15,
    /** A smoothed hip-ankle distance above this maximum (T) is not a leg: the ankle is unreliable, fallback (≈). */
    val maxReachT: Double = 1.8,
)
val DEFAULT_LEGS_EXT = LegsExtParams()

class LegsExtension(
    /** Time at which the legs are extended; null = cannot be determined (fallback to the current behaviour). */
    val sec: Double?,
    /** true = fallback: the end of the leg phase is uncertain (≈). */
    val uncertain: Boolean,
)

private val LEGS_EXT_FALLBACK = LegsExtension(null, true)

/** Detection in [catchSec, finishSec]. Without `reach` in the series (hand-made series) no statement is possible: fallback. */
fun legsExtension(series: SegmentSeries, catchSec: Double, finishSec: Double, p: LegsExtParams = DEFAULT_LEGS_EXT): LegsExtension {
    val reach = series.reach
    if (reach.size != series.times.size) return LEGS_EXT_FALLBACK
    val idx = series.times.indices.filter { series.times[it] >= catchSec - 1e-9 && series.times[it] <= finishSec + 1e-9 }
    val half = p.smoothFrames shr 1
    val sm: List<Double?> = idx.indices.map { j ->
        var s = 0.0
        var n = 0
        for (q in maxOf(0, j - half)..minOf(idx.size - 1, j + half)) { val r = reach[idx[q]]; if (r != null) { s += r; n++ } }
        if (n >= 3) s / n else null
    }
    if (sm.count { it != null } < p.minValid) return LEGS_EXT_FALLBACK
    var iMax = -1
    sm.forEachIndexed { j, v -> if (v != null && (iMax < 0 || v > sm[iMax]!!)) iMax = j }
    val max = sm[iMax]!!
    var min = Double.POSITIVE_INFINITY
    for (j in 0..iMax) { val v = sm[j]; if (v != null && v < min) min = v }
    if (max - min < p.minRiseT || max > p.maxReachT) return LEGS_EXT_FALLBACK
    val j = sm.indexOfFirst { it != null && it >= max - p.tolT }
    return LegsExtension(series.times[idx[j]], false)
}

class CutLegs(val legs: List<Double?>, val rest: List<Double?>)

/**
 * Leg velocity after the extension moment is not applicable: from `extSec` to the finish (and afterwards as long as the legs still move positively) the leg velocity becomes 0.
 * `rest` = original - new ("not assigned"): legs + rest = the measured leg velocity. `untilSec` = end of the stroke (next catch).
 * Without `extSec` (null) `legs` is unchanged and `rest` is 0.
 */
fun cutLegs(times: List<Double>, legs: List<Double?>, extSec: Double?, finishSec: Double, untilSec: Double = Double.POSITIVE_INFINITY): CutLegs {
    if (extSec == null) return CutLegs(legs.toList(), legs.map { if (it == null) null else 0.0 })
    var done = false
    val out = ArrayList<Double?>(times.size)
    val rest = ArrayList<Double?>(times.size)
    for (i in times.indices) {
        val v = legs[i]
        val t = times[i]
        var cut = false
        if (!done && t >= extSec - 1e-9 && t < untilSec) {
            if (t <= finishSec + 1e-9) cut = true
            else if (v != null && v > 0) cut = true
            else if (v != null) done = true
        }
        out.add(if (v == null) null else if (cut) 0.0 else v)
        rest.add(if (v == null) null else if (cut) v else 0.0)
    }
    return CutLegs(out, rest)
}
