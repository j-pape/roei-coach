// Corresponds to lab/src/analysis/boat.ts
// Boat frame: the boat's own displacement per frame, with fallbacks (multiple estimators + fusion, see Estimate.kt).
// Priority: (1) hull tracking (hull KLT, result comes from the input: `Frame.boat`), (2) tapped boat point (foot stretcher or bow, also KLT,
// `Frame.tap`), (last resort) hip mean.
package nl.roeicoach.core

import kotlin.math.abs

/** Source of a boat reference / a boat frame: 'hull' (hull tracking), 'tap' (tapped boat point) or 'hipMean' (fallback to the hip mean). */
enum class BoatKind(val id: String) { Hull("hull"), Tap("tap"), HipMean("hipMean") }

/** Boat frame per frame: offset (px, relative to the first frame) = image - boat, so boat = image - offset. */
class BoatFrame(
    /** Main source for the whole clip: 'hull' (hull tracking), 'tap' (tapped boat point) or 'hipMean' (fallback). */
    val source: BoatKind,
    /** Smoothed displacement per frame (pixels). */
    val offset: List<Pt>,
    /** Per frame: measured by the hull tracking (not interpolated or bridged). */
    val measured: List<Boolean>,
    /** Per frame the estimator used ('hull', 'hull-interp', 'hipMean-bridge', 'hipMean') and the confidence. */
    val estimate: List<Estimate<Pt>>,
    /** Share of measured frames (only meaningful with source 'hull'). */
    val coverage: Double,
)

/** Hip mean (boxcar over `windowSec`, centred) in pixels, null where the hip is missing. Fallback reference. */
fun hipMeanReference(
    frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, windowSec: Double, minVisibility: Double = 0.1, edgeShift: Boolean = false,
): List<Pt?> {
    val idx = sideIndices(side)
    val n = frames.size
    val hip: List<Pt?> = frames.map { f ->
        val p = f.persons.getOrNull(personIndex)?.smoothed
        if (p != null && p[idx.hip].v >= minVisibility) Pt(p[idx.hip].x * width, p[idx.hip].y * height) else null
    }
    val out = arrayOfNulls<Pt>(n)
    val hs = (0 until n).filter { hip[it] != null }
    val times = hs.map { frames[it].timeSec }
    val mx = slidingMean(times, hs.map { hip[it]!!.x }, windowSec, edgeShift)
    val my = slidingMean(times, hs.map { hip[it]!!.y }, windowSec, edgeShift)
    hs.forEachIndexed { k, i -> out[i] = Pt(mx[k], my[k]) }
    return out.toList()
}

private fun hullConfidence(inliers: Int): Double = minOf(1.0, 0.5 + inliers / 40.0)

private fun smoothPoints(times: List<Double>, pts: List<Pt>, sigma: Double): List<Pt> {
    if (sigma <= 0 || pts.size < 3) return pts
    val sx = gaussSmooth(times.mapIndexed { i, t -> Sample(t, pts[i].x) }, sigma)
    val sy = gaussSmooth(times.mapIndexed { i, t -> Sample(t, pts[i].y) }, sigma)
    return pts.indices.map { Pt(sx[it].v, sy[it].v) }
}

/**
 * Builds the boat frame. With enough measured hull frames (>= minCoverage) the hull frame is the primary estimator: measured frames
 * are 'hull'; gaps up to maxBridgeSec are bridged linearly ('hull-interp', lower confidence); longer gaps follow the movement
 * of the hip mean, anchored to the last measurement ('hipMean-bridge', low confidence). If there is too little coverage, the
 * whole frame is the hip mean ('hipMean'). The displacement is then smoothed (Gauss, smoothingSigmaSec).
 */
fun buildBoatFrame(
    frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, p: BoatParams = DEFAULT_BOAT_PARAMS, hipWindowSec: Double = 2.4,
    /** Which measurements: Hull = `Frame.boat` (hull), Tap = `Frame.tap` (tapped boat point). */
    kind: BoatKind = BoatKind.Hull,
    /** Name of the source in the estimate (default `kind.id`), e.g. "tap-auto" for an automatically seeded boat point. */
    sourceLabel: String? = null,
    /** Multiplier on the confidence of measured frames (< 1: lower a-priori confidence, e.g. automatic boat point). */
    confidenceScale: Double = 1.0,
): BoatFrame {
    val n = frames.size
    val times = frames.map { it.timeSec }
    fun sample(f: Frame): BoatSample? = if (kind == BoatKind.Tap) f.tap else f.boat
    val meas = frames.map { sample(it)?.ok == true }
    val have = frames.count { sample(it) != null }
    val coverage = if (n > 0) meas.count { it }.toDouble() / n else 0.0
    val R = hipMeanReference(frames, personIndex, side, width, height, hipWindowSec, 0.1, p.edgeShift)
    // hip-mean offset relative to the first available value (continued across missing hips)
    val hipOff = ArrayList<Pt>()
    var first: Pt? = null
    var lastR = Pt(0.0, 0.0)
    for (i in 0 until n) {
        val r = R[i]
        if (r != null) {
            if (first == null) first = r
            lastR = Pt(r.x - first.x, r.y - first.y)
        }
        hipOff.add(lastR)
    }
    if (have == 0 || coverage < p.minCoverage || meas.count { it } < 2) {
        return BoatFrame(
            source = BoatKind.HipMean,
            offset = hipOff,
            measured = List(n) { false },
            estimate = hipOff.map { Estimate(it, 0.2, "hipMean") },
            coverage = coverage,
        )
    }
    val raw = arrayOfNulls<Pt>(n)
    val est = arrayOfNulls<Estimate<Pt>>(n)
    val okIdx = (0 until n).filter { meas[it] }
    fun v(i: Int): Pt = Pt(sample(frames[i])!!.tx, sample(frames[i])!!.ty)
    var k = 0
    for (i in 0 until n) {
        if (meas[i]) {
            raw[i] = v(i)
            est[i] = Estimate(raw[i]!!, hullConfidence(sample(frames[i])!!.inliers) * confidenceScale, sourceLabel ?: kind.id)
            continue
        }
        while (k + 1 < okIdx.size && okIdx[k + 1] < i) k++
        val prevI = if (okIdx[k] < i) okIdx[k] else -1
        val nextI = okIdx.firstOrNull { it > i } ?: -1
        if (prevI >= 0 && nextI >= 0 && times[nextI] - times[prevI] <= p.maxBridgeSec) {
            val f = (times[i] - times[prevI]) / (times[nextI] - times[prevI])
            val a = v(prevI)
            val b = v(nextI)
            raw[i] = Pt(a.x + f * (b.x - a.x), a.y + f * (b.y - a.y))
            est[i] = Estimate(raw[i]!!, 0.5, if (kind == BoatKind.Tap) "tap-interp" else "hull-interp")
        } else {
            val anchor = if (prevI >= 0) prevI else nextI
            val a = v(anchor)
            raw[i] = Pt(a.x + (hipOff[i].x - hipOff[anchor].x), a.y + (hipOff[i].y - hipOff[anchor].y))
            est[i] = Estimate(raw[i]!!, 0.2, "hipMean-bridge")
        }
    }
    val offset = smoothPoints(times, raw.map { it!! }, p.smoothingSigmaSec)
    return BoatFrame(kind, offset, meas, est.mapIndexed { i, e -> Estimate(offset[i], e!!.confidence, e.source) }, coverage)
}

/** Boat frame entirely from the hip mean (the fallback), independent of any hull measurements. */
fun buildHipMeanBoat(frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, hipWindowSec: Double = 2.4, edgeShift: Boolean = false): BoatFrame =
    buildBoatFrame(frames.map { Frame(it.index, it.timeSec, it.persons, it.rois, null, null) }, personIndex, side, width, height, DEFAULT_BOAT_PARAMS.copy(edgeShift = edgeShift), hipWindowSec)

/** Measured values behind the plausibility checks (see StrokeAssess.kt). */
data class QualityMetrics(
    val slideT: Double?,
    val finishKneeDeg: Double?,
    val catchKneeDeg: Double?,
    val monotonic: Double?,
    val ankleSpreadT: Double?,
)

/** Foot anchor (leg model) of a stroke: chosen boat reference ('hipMean' = fallback) and whether no reference gave a possible leg. */
data class LegsQuality(val source: BoatKind, val uncertain: Boolean)

data class StrokeQuality(
    /** Share of measured (not bridged) frames in the stroke. */
    val okFraction: Double,
    /** Measured frames close to catch and finish. */
    val nearEvents: Boolean,
    /** Reliable: measured frame (hull or tapped point), enough measured frames and a measurement around catch and finish. */
    val reliable: Boolean,
    val source: BoatKind,
    /** Plausibility checks of the frame used (empty = everything plausible); null = not assessed. */
    val checks: List<String>? = null,
    /** Checks that the primary measured frame (hull, otherwise the tapped point) failed (also if another source was chosen). */
    val hullChecks: List<String>? = null,
    val legs: LegsQuality? = null,
    val metrics: QualityMetrics? = null,
)

/** Reliability of the boat frame over one stroke (catch, finish, next catch). */
fun strokeQuality(boat: BoatFrame, times: List<Double>, c0: Double, f0: Double, c1: Double, p: BoatParams = DEFAULT_BOAT_PARAMS): StrokeQuality {
    fun at(t: Double): Int {
        var b = 0
        for (i in times.indices) if (abs(times[i] - t) < abs(times[b] - t)) b = i
        return b
    }
    val i0 = at(c0)
    val i1 = at(f0)
    val i2 = at(c1)
    if (boat.source == BoatKind.HipMean || i2 <= i0) return StrokeQuality(0.0, false, false, boat.source)
    var ok = 0
    for (i in i0..i2) if (boat.measured[i]) ok++
    val okFraction = ok.toDouble() / (i2 - i0 + 1)
    fun near(i: Int): Boolean {
        for (q in maxOf(0, i - p.nearEventFrames)..minOf(times.size - 1, i + p.nearEventFrames)) if (boat.measured[q]) return true
        return false
    }
    val nearEvents = near(i0) && near(i1)
    return StrokeQuality(okFraction, nearEvents, okFraction >= p.minStrokeOkFraction && nearEvents, boat.source)
}
