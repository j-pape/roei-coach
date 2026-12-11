// Corresponds to lab/src/drone/cycles.ts: strokes from an oar angle series, SPM, timing relative to the stroke, symmetry, heading.
// Series are DoubleArray; NaN = not measured (in the lab: null).
package nl.roeicoach.core.drone

import nl.roeicoach.core.roundHalfUp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class CycleParams(val minSwingDeg: Double = 25.0, val smoothSec: Double = 0.1, val minPeriodSec: Double = 0.9) {
    companion object { val DEFAULT = CycleParams() }
}

object DroneCycles {
    /** Fill gaps (NaN) linearly up to `maxGapSec`. */
    fun fillGaps(times: DoubleArray, sig: DoubleArray, maxGapSec: Double): DoubleArray {
        val out = sig.copyOf()
        var i = 0
        while (i < sig.size) {
            if (!sig[i].isNaN()) { i++; continue }
            var j = i
            while (j < sig.size && sig[j].isNaN()) j++
            if (i > 0 && j < sig.size && times[j] - times[i - 1] <= maxGapSec) {
                val a = sig[i - 1]; val b = sig[j]; val ta = times[i - 1]; val tb = times[j]
                for (k in i until j) out[k] = a + ((b - a) * (times[k] - ta)) / (tb - ta)
            }
            i = j
        }
        return out
    }

    fun smoothSig(times: DoubleArray, sig: DoubleArray, windowSec: Double): DoubleArray {
        val out = DoubleArray(sig.size) { Double.NaN }
        val half = windowSec / 2
        var lo = 0
        var hi = 0
        for (i in sig.indices) {
            if (sig[i].isNaN()) continue
            while (times[lo] < times[i] - half) lo++
            while (hi < sig.size && times[hi] <= times[i] + half) hi++
            var s = 0.0
            var n = 0
            for (k in lo until hi) if (!sig[k].isNaN()) { s += sig[k]; n++ }
            out[i] = s / n
        }
        return out
    }

    private fun refine(times: DoubleArray, v: DoubleArray, i: Int): Double {
        if (i <= 0 || i >= v.size - 1) return times[i]
        val ym = v[i - 1]; val y0 = v[i]; val yp = v[i + 1]
        val den = ym - 2 * y0 + yp
        if (abs(den) < 1e-9) return times[i]
        val d = (0.5 * (ym - yp)) / den
        if (abs(d) > 1) return times[i]
        val h = if (d >= 0) times[i + 1] - times[i] else times[i] - times[i - 1]
        return times[i] + d * h
    }

    fun median(a: List<Double>): Double? {
        if (a.isEmpty()) return null
        val s = a.sorted()
        val m = s.size shr 1
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }

    /** Zigzag extrema with hysteresis, then merging of catches closer together than `minPeriodSec`. Adaptive: second round with half the median arc. */
    fun detectStrokes(times: DoubleArray, angle: DoubleArray, p: CycleParams = CycleParams.DEFAULT): List<OarStroke> {
        val first = detectStrokesOnce(times, angle, p)
        val med = median(first.map { it.arcDeg })
        if (med != null && 0.5 * med > p.minSwingDeg) return detectStrokesOnce(times, angle, p.copy(minSwingDeg = 0.5 * med))
        return first
    }

    private fun detectStrokesOnce(times: DoubleArray, angle: DoubleArray, p: CycleParams): List<OarStroke> {
        val n = times.size
        val filled = fillGaps(times, angle, 0.5)
        val sm = smoothSig(times, filled, p.smoothSec)
        val idx = ArrayList<Int>()
        val vl = ArrayList<Double>()
        for (i in 0 until n) if (!sm[i].isNaN()) { idx.add(i); vl.add(sm[i]) }
        if (vl.size < 3) return emptyList()
        val v = vl.toDoubleArray()
        val ts = DoubleArray(idx.size) { times[idx[it]] }
        // kind: 0 = min, 1 = max
        val extK = ArrayList<Int>()
        val extKind = ArrayList<Int>()
        var mode = 0 // 0 unknown, 1 look for max (after min), 2 look for min (after max)
        var kMin = 0
        var kMax = 0
        for (k in 1 until v.size) {
            if (v[k] < v[kMin]) kMin = k
            if (v[k] > v[kMax]) kMax = k
            when (mode) {
                0 -> {
                    if (v[k] - v[kMin] >= p.minSwingDeg && kMin <= kMax) { extK.add(kMin); extKind.add(0); mode = 1; kMax = k }
                    else if (v[kMax] - v[k] >= p.minSwingDeg && kMax <= kMin) { extK.add(kMax); extKind.add(1); mode = 2; kMin = k }
                }
                1 -> if (v[kMax] - v[k] >= p.minSwingDeg) { extK.add(kMax); extKind.add(1); mode = 2; kMin = k }
                else -> if (v[k] - v[kMin] >= p.minSwingDeg) { extK.add(kMin); extKind.add(0); mode = 1; kMax = k }
            }
        }
        val strokes = ArrayList<OarStroke>()
        for (e in 0 until extK.size - 1) {
            if (extKind[e] != 0 || extKind[e + 1] != 1) continue
            val a = extK[e]; val b = extK[e + 1]
            strokes.add(OarStroke(refine(ts, v, a), refine(ts, v, b), v[a], v[b], v[b] - v[a], null))
        }
        val out = ArrayList<OarStroke>()
        for (s in strokes) {
            val last = out.lastOrNull()
            if (last != null && s.tCatch - last.tCatch < p.minPeriodSec) { if (s.catchDeg < last.catchDeg) out[out.size - 1] = s; continue }
            out.add(s)
        }
        for (i in 0 until out.size - 1) out[i] = out[i].copy(periodSec = out[i + 1].tCatch - out[i].tCatch)
        return out
    }

    /** SPM from the median catch-to-catch period. */
    fun spmFromStrokes(strokes: List<OarStroke>): Double? {
        val per = strokes.mapNotNull { it.periodSec }.filter { it > 0 }
        val m = median(per) ?: return null
        return 60 / m
    }

    /** Timing of a seat relative to the stroke rower (ms, positive = later). */
    fun timingVsStroke(stroke: List<OarStroke>, seat: List<OarStroke>): List<SeatTiming> {
        val res = ArrayList<SeatTiming>()
        stroke.forEachIndexed { i, s ->
            val half = (s.periodSec ?: 2.0) / 2
            var bc: Double? = null
            var bf: Double? = null
            for (q in seat) {
                val dc = q.tCatch - s.tCatch
                if (abs(dc) <= half && (bc == null || abs(dc) < abs(bc))) bc = dc
                val df = q.tFinish - s.tFinish
                if (abs(df) <= half && (bf == null || abs(df) < abs(bf))) bf = df
            }
            res.add(SeatTiming(i, bc?.let { it * 1000 }, bf?.let { it * 1000 }))
        }
        return res
    }

    fun meanSd(a: List<Double>): MeanSd? {
        if (a.isEmpty()) return null
        val m = a.sum() / a.size
        val sd = sqrt(a.sumOf { (it - m) * (it - m) } / a.size)
        return MeanSd(m, sd)
    }

    fun headingStats(times: DoubleArray, headingDeg: DoubleArray): HeadingStats? {
        val v = ArrayList<Double>()
        val t = ArrayList<Double>()
        for (i in headingDeg.indices) if (!headingDeg[i].isNaN()) { v.add(headingDeg[i]); t.add(times[i]) }
        if (v.size < 3) return null
        val ms = meanSd(v)!!
        var maxRate = 0.0
        val sm = smoothSig(t.toDoubleArray(), v.toDoubleArray(), 0.5)
        for (i in 1 until sm.size) maxRate = max(maxRate, abs((sm[i] - sm[i - 1]) / (t[i] - t[i - 1])))
        return HeadingStats(ms.mean, ms.sd, (v.maxOrNull()!! - v.minOrNull()!!), maxRate)
    }

    /** RMS difference between left and right at equal times (only where both are measured). */
    fun symmetryRmsDeg(a: DoubleArray, b: DoubleArray): Symmetry? {
        val d = ArrayList<Double>()
        for (i in a.indices) if (!a[i].isNaN() && !b[i].isNaN()) d.add(a[i] - b[i])
        if (d.size < 5) return null
        val m = d.sum() / d.size
        return Symmetry(sqrt(d.sumOf { it * it } / d.size), m, d.size)
    }

    /** Independent SPM from the autocorrelation of the angle series (1.2 to 6 s); null if there is too little data. */
    fun spmAutocorr(angle: DoubleArray, fps: Double, minSec: Double = 1.2, maxSec: Double = 6.0): Double? {
        val n = angle.size
        val vals = angle.filter { !it.isNaN() }
        if (vals.size < fps * 6) return null
        val mu = vals.sum() / vals.size
        val l0 = roundHalfUp(minSec * fps).toInt()
        val l1 = roundHalfUp(maxSec * fps).toInt()
        val r = ArrayList<Double>()
        var best = 0.0
        for (lag in l0..l1) {
            var s = 0.0
            var c = 0
            var i = 0
            while (i + lag < n) {
                if (!angle[i].isNaN() && !angle[i + lag].isNaN()) { s += (angle[i] - mu) * (angle[i + lag] - mu); c++ }
                i += 2
            }
            val v = if (c > 50) s / c else 0.0
            r.add(v)
            if (v > best) best = v
        }
        // first local peak that reaches at least 90% of the maximum (otherwise a multiple of the period sometimes wins on a clean series)
        var bestL = 0
        for (k in 1 until r.size - 1) if (best > 0 && r[k] >= 0.9 * best && r[k] >= r[k - 1] && r[k] >= r[k + 1]) { bestL = l0 + k; break }
        return if (bestL != 0) 60.0 / (bestL / fps) else null
    }

}
