// Ergometer synchronisation (step A): device clock -> phone clock (linear lower-envelope fit), phone clock -> video (given offset), and the pairing of strokes
// to the video: EXACT (PM5: start of force curve <-> catch) and PER_STROKE (FTMS: stroke number <-> detected stroke). Kotlin only, pure and deterministic
// (no clock, no randomness). Maths: docs/analyse-algoritmes.md chapter 20.
package nl.roeicoach.core.erg

import nl.roeicoach.core.roundHalfUp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object ErgMath {
    fun median(xs: List<Double>): Double {
        if (xs.isEmpty()) return Double.NaN
        val s = xs.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }

    /** Percentile (q in 0..1) with linear interpolation. */
    fun percentile(xs: List<Double>, q: Double): Double {
        if (xs.isEmpty()) return Double.NaN
        val s = xs.sorted()
        val p = q.coerceIn(0.0, 1.0) * (s.size - 1)
        val lo = p.toInt()
        val hi = min(lo + 1, s.size - 1)
        return s[lo] + (s[hi] - s[lo]) * (p - lo)
    }

    /** Robust sigma: 1.4826 x median absolute deviation from the median. */
    fun madSigma(xs: List<Double>): Double {
        if (xs.isEmpty()) return Double.NaN
        val m = median(xs)
        return 1.4826 * median(xs.map { abs(it - m) })
    }

    /** Theil-Sen slope (median of all pairwise slopes); with more than `maxPoints` points evenly thinned out (deterministic). Null without usable pairs. */
    fun theilSen(x: List<Double>, y: List<Double>, maxPoints: Int = 400): Double? {
        val n = x.size
        val idx = if (n <= maxPoints) (0 until n).toList() else List(maxPoints) { it * (n - 1) / (maxPoints - 1) }
        val slopes = ArrayList<Double>()
        for (a in idx.indices) for (b in a + 1 until idx.size) {
            val dx = x[idx[b]] - x[idx[a]]
            if (abs(dx) > 1e-9) slopes += (y[idx[b]] - y[idx[a]]) / dx
        }
        return if (slopes.isEmpty()) null else median(slopes)
    }
}

enum class SyncQuality { GOOD, FAIR, POOR, NONE }

/** A (device time, phone time at reception) pair for the clock fit, both in seconds. */
class ClockPair(val deviceSec: Double, val phoneSec: Double)

/**
 * Device clock -> phone clock: `phone = phone0 + intercept + slope * (device - device0)`. Bluetooth latency is always positive, so the fit lies at the LOWER envelope
 * of the points (the fastest messages), not in the middle. `slope` - 1 is the drift (ppm = (slope-1)*1e6). `latencyMedianMs` = how far the typical reception lies above the lower envelope.
 */
class ClockFit(
    private val device0: Double, private val phone0: Double, val interceptSec: Double, val slope: Double,
    val points: Int, val latencyMedianMs: Double, val segmentsSkipped: Int,
) {
    val driftPpm: Double get() = (slope - 1.0) * 1e6
    fun phoneAt(deviceSec: Double): Double = phone0 + interceptSec + slope * (deviceSec - device0)
    fun deviceAt(phoneSec: Double): Double = device0 + (phoneSec - phone0 - interceptSec) / slope
}

/** Phone clock -> video time: `video = phone + videoMinusPhoneSec`. The app supplies this from the absolute camera clock in the recording metadata (still uncertain to a few hundred ms). */
class PhoneVideoMap(val videoMinusPhoneSec: Double)

class StrokePair(val ergIndex: Int, val videoIndex: Int, val residualMs: Double)

class ExactSyncConfig(
    /** Search range for the initial offset (s): smaller than half a stroke period (3.3 s at 18 spm). */
    val searchWindowSec: Double = 0.8,
    val scanStepSec: Double = 0.005,
    /** Width of the score kernel while searching (s). */
    val kernelSec: Double = 0.15,
    /** Maximum difference to pair a stroke with a catch (s), first round. */
    val matchTolSec: Double = 0.25,
    val minMatches: Int = 3,
    /** Drift is only estimated with at least this many pairings over at least this many seconds (otherwise 0). */
    val driftMinMatches: Int = 8,
    val driftMinSpanSec: Double = 60.0,
)

class ExactSyncResult(
    /** Extra offset (s) on top of clock fit and phone->video, at `refVideoSec`. */
    val offsetSec: Double,
    val driftPpm: Double,
    val refVideoSec: Double,
    val manualOffsetMs: Double,
    val pairs: List<StrokePair>,
    val ergStrokesUsed: Int,
    val videoStrokes: Int,
    val residualSpreadMs: Double,
    val residualRmsMs: Double,
    val quality: SyncQuality,
    val clock: ClockFit,
    val phoneToVideo: PhoneVideoMap,
) {
    val matched: Int get() = pairs.size
    val autoOffsetMs: Double get() = offsetSec * 1000.0
    val totalOffsetMs: Double get() = autoOffsetMs + manualOffsetMs

    /** Video time (s) of a PM5 time (s) on the device: clock fit + phone->video + found offset and drift + manual shift. */
    fun videoTimeOfPm(pmSec: Double): Double {
        val pred = clock.phoneAt(pmSec) + phoneToVideo.videoMinusPhoneSec
        return pred + offsetSec + driftPpm * 1e-6 * (pred - refVideoSec) + manualOffsetMs / 1000.0
    }
}

class PerStrokeSyncConfig(
    /** Typical report interval of the device (s): the stated precision. */
    val updateIntervalSec: Double = 1.0,
    /** Maximum number of stroke periods over which the offset may lie. */
    val maxShift: Int = 8,
    val minMatches: Int = 3,
    /** Penalty (in pairings) per stroke period that the offset deviates from the expected one. */
    val priorWeight: Double = 0.5,
    /**
     * Expected correction (s) on the phone->video shift: the ergometer reports a stroke later than the catch, so negative. Default -(half report interval + 0.5 s)
     * (average report delay + estimated delay of the catch -> counter goes up; UNCERTAIN, to be measured with a real WaterRower).
     */
    val priorOffsetSec: Double? = null,
) {
    companion object {
        /** Setting for a device that sends `rateHz` messages per second (e.g. `ErgCapabilities.updateRateHz`). */
        fun forRateHz(rateHz: Double) = PerStrokeSyncConfig(updateIntervalSec = 1.0 / rateHz)
    }
}

class PerStrokeSyncResult(
    /** Extra offset (s): video time of stroke i = phone time + phone->video + offsetSec (+ manual). Contains the average report delay (negative). */
    val offsetSec: Double,
    val manualOffsetMs: Double,
    /** Median of (video stroke - ergometer stroke) in indices; 2 = the video started two strokes earlier. */
    val shift: Int,
    val pairs: List<StrokePair>,
    val ergStrokes: Int,
    val videoStrokes: Int,
    val residualSpreadMs: Double,
    /** Stated precision (s): max(report interval, 2 x spread). Show as "synchronisatie per haal (± ca. x s)". */
    val precisionSec: Double,
    /** Difference in rate between ergometer and video strokes (Theil-Sen slope over the pairings, deviation from 1 in %); null with too few pairings or too short a time span. */
    val rateMismatchPct: Double?,
    /** A second offset fits the times equally well: the choice then rests only on the expected clock offset. */
    val shiftIdentifiedByPriorOnly: Boolean,
    val quality: SyncQuality,
    val phoneToVideo: PhoneVideoMap,
) {
    val matched: Int get() = pairs.size
    val totalOffsetMs: Double get() = offsetSec * 1000.0 + manualOffsetMs
    fun videoTimeOfPhone(phoneSec: Double): Double = phoneSec + phoneToVideo.videoMinusPhoneSec + offsetSec + manualOffsetMs / 1000.0
}

object ErgSync {
    // ---- a) clock fit ----

    fun clockPairs(samples: List<ErgSample>): List<ClockPair> =
        samples.mapNotNull { s -> s.deviceElapsedSec?.let { ClockPair(it, s.phoneNanos / 1e9) } }

    /**
     * Lower-envelope fit of phone time against device time. Steps: (1) segments where the device time jumps back (> 0.5 s; new workout) are split and the longest
     * segment used; (2) slope = Theil-Sen over the 30% points with the lowest latency (first a Theil-Sen over everything for the initial estimate); without 10 points
     * over 10 s the slope is 1 (no drift estimated); (3) offset = 5th percentile of the residuals (robust against outliers below the envelope). Minimum 2 points.
     */
    fun fitClock(pairs: List<ClockPair>): ClockFit? {
        if (pairs.size < 2) return null
        val segs = ArrayList<MutableList<ClockPair>>()
        var cur = mutableListOf(pairs[0])
        for (i in 1 until pairs.size) {
            if (pairs[i].deviceSec < pairs[i - 1].deviceSec - 0.5) { segs += cur; cur = mutableListOf() }
            cur += pairs[i]
        }
        segs += cur
        val seg = segs.maxByOrNull { it.size }!!
        if (seg.size < 2) return null
        val d0 = seg[0].deviceSec
        val p0 = seg[0].phoneSec
        val xs = seg.map { it.deviceSec - d0 }
        val ys = seg.map { it.phoneSec - p0 }
        var slope = 1.0
        if (seg.size >= 10 && xs.max() - xs.min() >= 10.0) {
            val b0 = ErgMath.theilSen(xs, ys) ?: 1.0
            val r0 = xs.indices.map { ys[it] - b0 * xs[it] }
            val thr = ErgMath.percentile(r0, 0.3)
            val low = r0.indices.filter { r0[it] <= thr }
            val b = if (low.size >= 6) ErgMath.theilSen(low.map { xs[it] }, low.map { ys[it] }) ?: b0 else b0
            slope = if (abs(b - 1.0) <= 0.01) b else 1.0
        }
        val r = xs.indices.map { ys[it] - slope * xs[it] }
        val a = ErgMath.percentile(r, 0.05)
        return ClockFit(d0, p0, a, slope, seg.size, (ErgMath.median(r) - a) * 1000.0, segs.size - 1)
    }

    // ---- shared: pairing ----

    /** Pairs each prediction with the nearest (sorted) catch within `tol`; a catch belongs to at most one stroke (the nearest wins). Returns indices or -1. */
    internal fun match(pred: DoubleArray, sortedCatches: DoubleArray, tol: Double): IntArray {
        val res = IntArray(pred.size) { -1 }
        val dist = DoubleArray(pred.size)
        for (i in pred.indices) {
            val j = nearest(sortedCatches, pred[i])
            if (j < 0) continue
            val d = abs(sortedCatches[j] - pred[i])
            if (d <= tol) { res[i] = j; dist[i] = d }
        }
        val best = HashMap<Int, Int>()
        for (i in pred.indices) {
            val j = res[i]
            if (j < 0) continue
            val k = best[j]
            if (k == null || dist[i] < dist[k]) best[j] = i
        }
        for (i in pred.indices) if (res[i] >= 0 && best[res[i]] != i) res[i] = -1
        return res
    }

    private fun nearest(a: DoubleArray, t: Double): Int {
        if (a.isEmpty()) return -1
        var lo = 0
        var hi = a.size - 1
        while (lo < hi) { val m = (lo + hi) shr 1; if (a[m] < t) lo = m + 1 else hi = m }
        return if (lo > 0 && abs(a[lo - 1] - t) <= abs(a[lo] - t)) lo - 1 else lo
    }

    private fun nearestDist(a: DoubleArray, t: Double): Double = if (a.isEmpty()) Double.POSITIVE_INFINITY else abs(a[nearest(a, t)] - t)

    // ---- c) EXACT ----

    /**
     * Pairs the PM5 strokes with the video catches. Per stroke: start of curve (PM5 time) = end of drive - drive time -> phone time via the clock fit -> video time via `phoneToVideo`.
     * Then: (1) coarse search of a constant offset in +-`searchWindowSec` (score = sum of kernel(distance to the nearest catch)); (2) rounds of
     * pairing (one-to-one, narrow gate), median of the differences = offset, Theil-Sen over time = drift (only with enough pairings and time span),
     * outliers (> max(3 sigma, 30 ms)) removed. Returns spread (robust sigma, ms) and quality. `manualOffsetMs` always comes on top and does not influence the fit.
     * `catchesVideoSec`: catch times in video seconds, ascending.
     */
    fun syncExact(
        strokes: List<ErgStroke>, clock: ClockFit, phoneToVideo: PhoneVideoMap, catchesVideoSec: List<Double>, manualOffsetMs: Double = 0.0,
        cfg: ExactSyncConfig = ExactSyncConfig(),
    ): ExactSyncResult {
        val used = strokes.indices.filter { strokes[it].curveStartPmSec != null }
        val pred = DoubleArray(used.size) { clock.phoneAt(strokes[used[it]].curveStartPmSec!!) + phoneToVideo.videoMinusPhoneSec }
        val order = catchesVideoSec.indices.sortedBy { catchesVideoSec[it] }
        val cs = DoubleArray(order.size) { catchesVideoSec[order[it]] }
        fun none() = ExactSyncResult(0.0, 0.0, if (pred.isEmpty()) 0.0 else pred.average(), manualOffsetMs, emptyList(), used.size, cs.size, Double.NaN, Double.NaN, SyncQuality.NONE, clock, phoneToVideo)
        if (pred.size < cfg.minMatches || cs.size < cfg.minMatches) return none()

        // (1) coarse search, smallest |offset| at equal score
        val steps = (cfg.searchWindowSec / cfg.scanStepSec).toInt()
        var off = 0.0
        var bestScore = -1.0
        for (k in 0..2 * steps) {
            val o = ((k + 1) / 2) * cfg.scanStepSec * (if (k % 2 == 1) 1 else -1)
            var s = 0.0
            for (p in pred) s += max(0.0, 1.0 - nearestDist(cs, p + o) / cfg.kernelSec)
            if (s > bestScore + 1e-9) { bestScore = s; off = o }
        }

        // (2) refine
        var slope = 0.0
        var tRef = pred.average()
        var tol = cfg.matchTolSec
        repeat(5) {
            val corrected = DoubleArray(pred.size) { pred[it] + off + slope * (pred[it] - tRef) }
            val m = match(corrected, cs, tol)
            val idx = pred.indices.filter { m[it] >= 0 }
            if (idx.size < cfg.minMatches) return@repeat
            var t = idx.map { pred[it] }
            var r = idx.map { cs[m[it]] - pred[it] }
            for (pass in 0..1) {
                val tr = t.average()
                val span = t.max() - t.min()
                val sl = if (t.size >= cfg.driftMinMatches && span >= cfg.driftMinSpanSec) (ErgMath.theilSen(t, r) ?: 0.0).coerceIn(-2e-3, 2e-3) else 0.0
                val ic = ErgMath.median(r.indices.map { r[it] - sl * (t[it] - tr) })
                val res = r.indices.map { r[it] - (ic + sl * (t[it] - tr)) }
                tRef = tr; slope = sl; off = ic
                val sigma = ErgMath.madSigma(res)
                tol = (4 * sigma).coerceIn(0.06, cfg.matchTolSec)
                if (pass == 0) {
                    val keep = res.indices.filter { abs(res[it]) <= max(3 * sigma, 0.03) }
                    if (keep.size == t.size || keep.size < cfg.minMatches) return@repeat
                    t = keep.map { t[it] }
                    r = keep.map { r[it] }
                }
            }
        }

        // final result with the found parameters
        val corrected = DoubleArray(pred.size) { pred[it] + off + slope * (pred[it] - tRef) }
        val m = match(corrected, cs, tol)
        val idx = pred.indices.filter { m[it] >= 0 }
        if (idx.size < cfg.minMatches) return none()
        val resMs = idx.map { (cs[m[it]] - corrected[it]) * 1000.0 }
        val spread = ErgMath.madSigma(resMs)
        val rms = kotlin.math.sqrt(resMs.sumOf { it * it } / resMs.size)
        val pairs = idx.mapIndexed { n, i -> StrokePair(used[i], order[m[i]], resMs[n]) }
        val frac = idx.size.toDouble() / min(pred.size, cs.size)
        val q = when {
            idx.size >= 8 && frac >= 0.7 && spread <= 40.0 -> SyncQuality.GOOD
            idx.size >= 5 && frac >= 0.5 && spread <= 100.0 -> SyncQuality.FAIR
            else -> SyncQuality.POOR
        }
        return ExactSyncResult(off, slope * 1e6, tRef, manualOffsetMs, pairs, pred.size, cs.size, spread, rms, q, clock, phoneToVideo)
    }

    // ---- d) PER_STROKE ----

    fun syncPerStroke(
        strokes: List<ErgStroke>, phoneToVideo: PhoneVideoMap, catchesVideoSec: List<Double>, manualOffsetMs: Double = 0.0, cfg: PerStrokeSyncConfig = PerStrokeSyncConfig(),
    ): PerStrokeSyncResult = syncPerStrokeTimes(strokes.map { it.phoneSec }, phoneToVideo, catchesVideoSec, manualOffsetMs, cfg)

    private class Cand(val off: Double, val m: IntArray, val matched: Int, val spread: Double, val score: Double)

    /**
     * Pairs the times at which the stroke counter went up (phone time, ascending) with the video strokes. Searches the offset (candidates = differences between the first
     * ergometer strokes and all video strokes, bounded to `maxShift` periods around the expected correction `priorOffsetSec`), refines with the median, and chooses on:
     * number of pairings - spread/gate - penalty for distance to the expected offset. If a second offset (>= half a period further away) is equally good, the
     * choice rests only on the clock (`shiftIdentifiedByPriorOnly`). The stroke rate (interval ratio) is a check.
     */
    fun syncPerStrokeTimes(
        ergPhoneSec: List<Double>, phoneToVideo: PhoneVideoMap, catchesVideoSec: List<Double>, manualOffsetMs: Double = 0.0, cfg: PerStrokeSyncConfig = PerStrokeSyncConfig(),
    ): PerStrokeSyncResult {
        val e = DoubleArray(ergPhoneSec.size) { ergPhoneSec[it] + phoneToVideo.videoMinusPhoneSec }
        val order = catchesVideoSec.indices.sortedBy { catchesVideoSec[it] }
        val v = DoubleArray(order.size) { catchesVideoSec[order[it]] }
        fun none() = PerStrokeSyncResult(0.0, manualOffsetMs, 0, emptyList(), e.size, v.size, Double.NaN, cfg.updateIntervalSec, null, false, SyncQuality.NONE, phoneToVideo)
        if (e.size < cfg.minMatches || v.size < cfg.minMatches) return none()
        val period = ErgMath.median((1 until v.size).map { v[it] - v[it - 1] }).takeIf { it > 0.2 } ?: ErgMath.median((1 until e.size).map { e[it] - e[it - 1] })
        if (!(period > 0.2)) return none()
        val tol = max(0.25, min(1.5 * cfg.updateIntervalSec, 0.4 * period))
        val center = cfg.priorOffsetSec ?: -(0.5 * cfg.updateIntervalSec + 0.5)
        val maxOff = (cfg.maxShift + 0.5) * period

        val cands = ArrayList<Cand>()
        for (i in 0 until min(e.size, 5)) for (j in v.indices) {
            val o0 = v[j] - e[i]
            if (abs(o0 - center) > maxOff) continue
            var off = o0
            var m = IntArray(0)
            repeat(3) {
                m = match(DoubleArray(e.size) { e[it] + off }, v, tol)
                val r = e.indices.filter { m[it] >= 0 }.map { v[m[it]] - e[it] }
                if (r.size >= 2) off = ErgMath.median(r)
            }
            m = match(DoubleArray(e.size) { e[it] + off }, v, tol)
            val res = e.indices.filter { m[it] >= 0 }.map { v[m[it]] - e[it] - off }
            if (res.size < cfg.minMatches) continue
            val spread = ErgMath.madSigma(res)
            cands += Cand(off, m, res.size, spread, res.size - spread / tol - cfg.priorWeight * abs(off - center) / period)
        }
        if (cands.isEmpty()) return none()
        val sorted = cands.sortedWith(compareByDescending<Cand> { it.score }.thenBy { abs(it.off - center) })
        val best = sorted[0]
        val runner = sorted.firstOrNull { abs(it.off - best.off) >= 0.5 * period }
        val priorOnly = runner != null && runner.matched >= best.matched - 1 && runner.spread <= best.spread * 1.25 + 0.05

        val idx = e.indices.filter { best.m[it] >= 0 }
        val pairs = idx.map { StrokePair(it, order[best.m[it]], (v[best.m[it]] - e[it] - best.off) * 1000.0) }
        val shift = roundHalfUp(ErgMath.median(idx.map { (best.m[it] - it).toDouble() })).toInt()
        // rate check: slope of video time against ergometer time over the paired strokes (Theil-Sen averages out the report quantisation); 1 = same rate
        val mismatch = if (pairs.size >= 6 && e[idx.last()] - e[idx.first()] >= 20.0) ErgMath.theilSen(idx.map { e[it] }, idx.map { v[best.m[it]] })?.let { abs(it - 1.0) * 100.0 } else null
        val consistent = abs(best.off - center) <= 0.45 * period
        val frac = idx.size.toDouble() / min(e.size, v.size)
        val rateOk = mismatch == null || mismatch <= 10.0
        val q = when {
            idx.size >= 8 && frac >= 0.7 && (!priorOnly || consistent) && rateOk -> SyncQuality.GOOD
            idx.size >= 5 && frac >= 0.5 && (!priorOnly || consistent) -> SyncQuality.FAIR
            else -> SyncQuality.POOR
        }
        val spreadMs = best.spread * 1000.0
        return PerStrokeSyncResult(best.off, manualOffsetMs, shift, pairs, e.size, v.size, spreadMs, max(cfg.updateIntervalSec, 2 * best.spread), mismatch, priorOnly, q, phoneToVideo)
    }
}
