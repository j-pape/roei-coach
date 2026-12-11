// Corresponds to lab/src/analysis/legs.ts
// Restricted leg model: one fixed foot point in the boat and constant segment lengths, knee via 2-link inverse kinematics.
// Only hip-knee-foot counts; heel and forefoot are not used.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class LegModelParams(
    /** Window (s) for the hip average as boat reference: about one stroke. */
    val boatWindowSec: Double = 2.4,
    /** Window (±s) over which the foot anchor is median-filtered, for the hip-mean frame. */
    val anchorWindowSec: Double = 8.0,
    /** Same for the hull boat frame (the chain can drift slowly, so shorter). */
    val anchorWindowHullSec: Double = 4.0,
    /** Maximum weight of the measured knee in the mix with the IK knee (0 = IK only). */
    val maxKneeBlend: Double = 0.5,
    /** Distance (in trunk lengths) between measured and IK knee at which the weight of the measured knee is e^-1. */
    val blendScaleTorsos: Double = 0.4,
    /** Minimum number of reliable samples for an anchor or length. */
    val minSamples: Int = 10,
    /** More than this (trunk lengths) difference between the anchor from the ankle median and from the catch geometry: the catch geometry wins. */
    val anchorDisagreeTorsos: Double = 0.3,
    /** Quantile of the measured segment lengths that counts as the constant length: 0.5 = median. */
    val lengthQuantile: Double = 0.5,
    /** Lower bound of hip-foot distance as a fraction of the leg length (thigh + shank). */
    val minReachFrac: Double = 0.25,
    /** Upper bound of hip-foot distance as a factor of the leg length. */
    val maxReachFactor: Double = 1.3,
    /** Maximum speed (trunk lengths per second) at which the anchor may shift in the boat frame. */
    val anchorRateTPerSec: Double = 0.3,
    /** A stroke is implausible for a boat reference if more than this share of the frames lies outside the range. */
    val strokeMaxViolation: Double = 0.15,
    /** Upper bound (factor of the leg length) for the stroke check. */
    val strokeMaxReachFactor: Double = 1.5,
    /** Transition duration (s) over which two boat references blend into each other at a switch between strokes. */
    val switchBlendSec: Double = 0.5,
    /** Hip average with inward-shifted edge windows (recorded video), see `slidingMean`. */
    val edgeShift: Boolean = false,
)

val DEFAULT_LEG_PARAMS = LegModelParams()

/** Lower bound for the hip: as long as the person is found, the leg (with the fixed foot point) keeps its place. */
const val HIP_MIN_VISIBILITY = 0.1

/** Median, with the mean of the two middle values for an even count. */
internal fun median(a: List<Double>): Double {
    val s = a.sorted()
    val m = s.size shr 1
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}

/** Robust median per coordinate: first median, then discard samples further than 3 MAD (per axis) and repeat. */
fun robustAnchor(samples: List<Pt>): Pt? {
    if (samples.isEmpty()) return null
    var cur = samples
    for (it in 0 until 2) {
        val mx = median(cur.map { p -> p.x })
        val my = median(cur.map { p -> p.y })
        val madx = (median(cur.map { p -> abs(p.x - mx) }) * 1.4826).let { if (it == 0.0 || it.isNaN()) 1e-9 else it }
        val mady = (median(cur.map { p -> abs(p.y - my) }) * 1.4826).let { if (it == 0.0 || it.isNaN()) 1e-9 else it }
        val keep = cur.filter { p -> abs(p.x - mx) <= 3 * madx && abs(p.y - my) <= 3 * mady }
        if (keep.isEmpty() || keep.size == cur.size) break
        cur = keep
    }
    return Pt(median(cur.map { it.x }), median(cur.map { it.y }))
}

class KneeSolution(val knee: Pt, val reachable: Boolean)

/**
 * Knee from hip and fixed foot point for constant thigh length `thigh` and shank length `shank` (same unit as the points).
 * Unreachably far: leg straight (knee on the hip-foot line); too close: the distance is clamped to |thigh - shank|.
 * Of the two solutions the knee that is higher in the image (smaller y) is chosen: knee up.
 */
fun solveKnee(hip: Pt, foot: Pt, thigh: Double, shank: Double): KneeSolution {
    val dx = foot.x - hip.x
    val dy = foot.y - hip.y
    var d = hypot(dx, dy)
    if (d < 1e-9) return KneeSolution(Pt(hip.x, hip.y - thigh), false)
    val ux = dx / d
    val uy = dy / d
    var reachable = true
    if (d > thigh + shank) { d = thigh + shank; reachable = false }
    val dMin = abs(thigh - shank)
    if (d < dMin) { d = dMin; reachable = false }
    val a = (thigh * thigh - shank * shank + d * d) / (2 * d)
    val h = sqrt(max(0.0, thigh * thigh - a * a))
    val bx = hip.x + ux * a
    val by = hip.y + uy * a
    val p1 = Pt(bx - uy * h, by + ux * h)
    val p2 = Pt(bx + uy * h, by - ux * h)
    return KneeSolution(if (p1.y <= p2.y) p1 else p2, reachable)
}

/** Assessment of one stroke (catch to next catch) for a boat reference. */
class LegRefCheck(
    /** Share of frames with hip-foot distance outside [minReachFrac, strokeMaxReachFactor] x leg length. */
    val violation: Double,
    /** Difference between largest and smallest hip-foot distance, in leg lengths. */
    val swing: Double,
    val plausible: Boolean,
)

/** Per stroke: chosen reference, and whether it was itself plausible (if not: uncertain). */
class LegStrokeInfo(
    val startSec: Double,
    val endSec: Double,
    var source: BoatKind,
    /** No reference gave a plausible leg: the foot point is a fallback. */
    var uncertain: Boolean,
    /** Check of the hull reference and of the tapped point; null if that reference is not there. */
    val hull: LegRefCheck?,
    val tap: LegRefCheck?,
    val hipMean: LegRefCheck,
)

/** Extra input for the leg model: the tapped boat frame and the tapped point (full-frame pixels in the first frame). */
class LegExtra(
    /** Boat frame of the tapped point (`buildBoatFrame(..., BoatKind.Tap)`); only used if it is itself a measured frame. */
    val tapBoat: BoatFrame? = null,
    /** Tapped foot point (foot stretcher): extra estimator for the foot anchor, only if ankles and catch rule yield nothing. */
    val tapPoint: Pt? = null,
)

class AnchorInfo(
    val fromAnkle: Pt?,
    val fromCatch: Pt?,
    val disagreementT: Double?,
    val used: String,
    val estimate: Estimate<Pt>?,
    val boatSource: BoatKind,
)

class LegModel(
    /** Per frame (pixels) or null if the hip or the model is missing. */
    val knee: Array<Pt?>,
    val foot: Array<Pt?>,
    /** How the anchor was established (trunk lengths relative to the boat reference, global estimate of the primary reference). */
    var anchorInfo: AnchorInfo,
    /** Lengths in trunk lengths and the trunk length in pixels; null if not estimable. */
    var thighT: Double?,
    var shankT: Double?,
    var torsoPx: Double,
    /** Per frame: boat reference with which the foot point was determined (at a transition the largest contribution). */
    val ref: Array<BoatKind?>,
    /** Per frame confidence in the foot point (0..1). */
    val footConfidence: DoubleArray,
    /** Per stroke the chosen reference and plausibility; empty without segment lengths. */
    var strokes: List<LegStrokeInfo>,
    /** Per frame the shift of the foot point relative to the global anchor in the boat reference used, in trunk lengths. */
    val footRel: Array<Pt?>,
    /** Share of frames in which the foot point was adjusted by the hard limits on the hip-foot distance. */
    var clampedFraction: Double,
)

/** Quantile (0..1) with linear interpolation. */
private fun quantile(a: List<Double>, f: Double): Double {
    val s = a.sorted()
    val pos = (s.size - 1) * min(1.0, max(0.0, f))
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return s[lo] + (s[hi] - s[lo]) * (pos - lo)
}

/** Keeps a series of points within a maximum speed per second; starts at `start`. null values stay null. */
fun slewLimit(times: List<Double>, values: List<Pt?>, start: Pt, maxRate: Double): List<Pt?> {
    val out = arrayOfNulls<Pt>(values.size)
    var cur = start
    var tPrev: Double? = null
    for (i in values.indices) {
        val v = values[i] ?: continue
        if (tPrev != null) {
            val maxStep = maxRate * max(0.0, times[i] - tPrev)
            val dx = v.x - cur.x
            val dy = v.y - cur.y
            val d = hypot(dx, dy)
            cur = if (d <= maxStep) v else Pt(cur.x + (dx / d) * maxStep, cur.y + (dy / d) * maxStep)
        } else {
            // first measurement: the local anchor is already a median over a window, so no limit
            cur = v
        }
        tPrev = times[i]
        out[i] = cur
    }
    return out.toList()
}

class ClampResult(val foot: Pt, val clamped: Boolean, val dir: Pt)

/** Clamps the hip-foot distance to [min, max] (pixels), along the hip-foot line. At (almost) zero distance `fallbackDir` applies. */
fun clampReach(hip: Pt, foot: Pt, min: Double, max: Double, fallbackDir: Pt): ClampResult {
    val dx = foot.x - hip.x
    val dy = foot.y - hip.y
    val d = hypot(dx, dy)
    val dir = if (d > 1e-6) Pt(dx / d, dy / d) else fallbackDir
    if (d > max) return ClampResult(Pt(hip.x + dir.x * max, hip.y + dir.y * max), true, dir)
    if (d < min) return ClampResult(Pt(hip.x + dir.x * min, hip.y + dir.y * min), true, dir)
    return ClampResult(foot, false, dir)
}

private class TimedRel(val t: Double, val rel: Pt)

private class LegCand(val ref: BoatKind, val foot: Array<Pt?>, val R: Map<Int, Pt>, val info: AnchorInfo)

fun legModel(
    frames: List<Frame>,
    personIndex: Int,
    side: Side,
    width: Double,
    height: Double,
    minVisibility: Double,
    p: LegModelParams = DEFAULT_LEG_PARAMS,
    /** Catch times (coach or detected): at the catch the knee is almost above the feet and the shank is roughly vertical. */
    catches: List<Double> = emptyList(),
    /** Boat frame (hull tracking with fallbacks); without: hip average. */
    boat: BoatFrame? = null,
    /** Allow fallback to the hip average per stroke if the hull frame gives an impossible leg (on by default). */
    allowFallback: Boolean = true,
    extra: LegExtra = LegExtra(),
): LegModel {
    val idx = sideIndices(side)
    val n = frames.size
    val times = frames.map { it.timeSec }
    val hip = arrayOfNulls<Pt>(n)
    val knee = arrayOfNulls<Pt>(n)
    val ankle = arrayOfNulls<Pt>(n)
    val kneeVis = DoubleArray(n)
    val torsos = ArrayList<Double>()
    frames.forEachIndexed { i, f ->
        val pose = f.persons.getOrNull(personIndex)?.smoothed ?: return@forEachIndexed
        fun pt(k: Int): Pt? = if (pose[k].v >= minVisibility) Pt(pose[k].x * width, pose[k].y * height) else null
        // use the hip even at low certainty as long as the person is there: missed detections do not remove the leg
        hip[i] = if (pose[idx.hip].v >= HIP_MIN_VISIBILITY) Pt(pose[idx.hip].x * width, pose[idx.hip].y * height) else null
        knee[i] = pt(idx.knee)
        ankle[i] = pt(idx.ankle)
        kneeVis[i] = pose[idx.knee].v
        val sh = pt(idx.shoulder)
        val h = hip[i]
        if (sh != null && h != null) torsos.add(dist(sh, h))
    }
    // measured boat frames in priority order: the given frame (hull, or for a pure tap model the tapped point), then the tapped point
    val measured = ArrayList<Pair<BoatKind, BoatFrame>>()
    if (boat != null && boat.source != BoatKind.HipMean) measured.add(boat.source to boat)
    if (extra.tapBoat != null && extra.tapBoat.source == BoatKind.Tap && measured.none { it.first == BoatKind.Tap }) measured.add(BoatKind.Tap to extra.tapBoat)
    val out = LegModel(
        knee = arrayOfNulls(n), foot = arrayOfNulls(n),
        anchorInfo = AnchorInfo(null, null, null, "none", null, measured.firstOrNull()?.first ?: BoatKind.HipMean),
        thighT = null, shankT = null, torsoPx = 1.0,
        ref = arrayOfNulls(n), footConfidence = DoubleArray(n), strokes = emptyList(), footRel = arrayOfNulls(n), clampedFraction = 0.0,
    )
    if (torsos.size < p.minSamples) return out
    val T = median(torsos)
    out.torsoPx = T

    val hs = (0 until n).filter { hip[it] != null }

    // segment lengths (trunk lengths) from frames with reliable points. Constant in the model; a higher quantile than the median
    // corrects for detection and perspective only making a segment look shorter than it is.
    val thighs = ArrayList<Double>()
    val shanks = ArrayList<Double>()
    for (i in 0 until n) {
        val h = hip[i]; val k = knee[i]; val a = ankle[i]
        if (h != null && k != null) thighs.add(dist(h, k) / T)
        if (k != null && a != null) shanks.add(dist(k, a) / T)
    }
    if (thighs.size < p.minSamples || shanks.size < p.minSamples) return out
    val thighT = quantile(thighs, p.lengthQuantile)
    val shankT = quantile(shanks, p.lengthQuantile)
    out.thighT = thighT
    out.shankT = shankT
    val legPx = (thighT + shankT) * T
    val minReach = max(p.minReachFrac * legPx, abs(thighT - shankT) * T)
    val maxReach = p.maxReachFactor * legPx

    // ---- candidate per boat reference: anchor (boat coordinates) and foot point per frame ----
    fun buildCand(kind: BoatKind): LegCand? {
        // boat reference R(i): the hull boat frame (displacement of the boat) or the hip average over a stroke
        val R = HashMap<Int, Pt>()
        if (kind != BoatKind.HipMean) {
            val mb = measured.first { it.first == kind }.second
            for (i in hs) R[i] = mb.offset[i]
        } else {
            val hm = hipMeanReference(frames, personIndex, side, width, height, p.boatWindowSec, HIP_MIN_VISIBILITY, p.edgeShift)
            for (i in hs) hm[i]?.let { R[i] = it }
        }
        val anchorWindow = if (kind != BoatKind.HipMean) p.anchorWindowHullSec else p.anchorWindowSec
        // foot anchor relative to the boat reference in trunk lengths. Two estimates:
        // (1) robust median of the ankle; (2) catch geometry: at the catch the knee is above the feet, so foot = knee + shank length downward.
        val samples = ArrayList<TimedRel>()
        for (i in 0 until n) {
            val a = ankle[i]; val r = R[i]
            if (a != null && r != null) samples.add(TimedRel(times[i], Pt((a.x - r.x) / T, (a.y - r.y) / T)))
        }
        val catchSamples = ArrayList<TimedRel>()
        for (c in catches) {
            var bi = -1
            for (i in hs) if (knee[i] != null && R[i] != null && (bi < 0 || abs(times[i] - c) < abs(times[bi] - c))) bi = i
            if (bi >= 0 && abs(times[bi] - c) < 0.2) {
                val r = R[bi]!!
                catchSamples.add(TimedRel(c, Pt((knee[bi]!!.x - r.x) / T, (knee[bi]!!.y + shankT * T - r.y) / T)))
            }
        }
        // tapped foot point in boat coordinates (trunk lengths): only for a measured frame; a fallback estimate if ankles and catch rule are missing
        val tapA: Pt? = if (kind != BoatKind.HipMean && extra.tapPoint != null) Pt(extra.tapPoint.x / T, extra.tapPoint.y / T) else null
        fun mkEst(a: Pt?, nA: Int, c: Pt?, nC: Int): Estimate<Pt>? = (fuse(
            listOf(
                Candidate(a, min(0.9, nA / 50.0), "enkels"),
                Candidate(c, min(0.9, 0.3 + 0.15 * nC), "catchregel"),
            ),
            pointFuse(
                p.anchorDisagreeTorsos,
                disagreementPenalty = 0.4,
                // coach: on disagreement the catch geometry wins (at the catch the feet are under the knee)
                onDisagree = { primary, others -> others.firstOrNull { it.source == "catchregel" } ?: primary },
            ),
        ) ?: (if (tapA != null) Estimate(tapA, 0.35, "tik") else null))
        val gAnkle = if (samples.size >= p.minSamples) robustAnchor(samples.map { it.rel }) else null
        val gCatch = if (catchSamples.size >= 2) robustAnchor(catchSamples.map { it.rel }) else null
        val gEst = mkEst(gAnkle, samples.size, gCatch, catchSamples.size) ?: return null
        val info = AnchorInfo(
            fromAnkle = gAnkle,
            fromCatch = gCatch,
            disagreementT = if (gAnkle != null && gCatch != null) hypot(gAnkle.x - gCatch.x, gAnkle.y - gCatch.y) else null,
            used = gEst.source,
            estimate = gEst,
            boatSource = kind,
        )
        val local = arrayOfNulls<Pt>(n)
        for (i in hs) {
            val t = times[i]
            val nearA = samples.filter { abs(it.t - t) <= anchorWindow }.map { it.rel }
            val nearC = catchSamples.filter { abs(it.t - t) <= anchorWindow }.map { it.rel }
            val a = if (nearA.size >= p.minSamples) robustAnchor(nearA) else gAnkle
            val c = if (nearC.size >= 2) robustAnchor(nearC) else gCatch
            val est = mkEst(a, if (nearA.size >= p.minSamples) nearA.size else samples.size, c, if (nearC.size >= 2) nearC.size else catchSamples.size)
            local[i] = est?.value ?: gEst.value
        }
        // anchor motion limit: the anchor is (almost) still in the boat frame; large jumps are held
        val anchor = slewLimit(times, local.toList(), gEst.value, p.anchorRateTPerSec)
        val foot = arrayOfNulls<Pt>(n)
        for (i in hs) { val r = R[i]!!; val a = anchor[i]!!; foot[i] = Pt(r.x + a.x * T, r.y + a.y * T) }
        return LegCand(kind, foot, R, info)
    }
    val candMeasured = measured.mapNotNull { buildCand(it.first) }
    val candMean = buildCand(BoatKind.HipMean)
    val primary = candMeasured.firstOrNull() ?: candMean
    if (primary == null) return out
    out.anchorInfo = primary.info
    val hasMeasured = candMeasured.isNotEmpty()

    // ---- plausibility per stroke and choice of the reference ----
    val bounds = catches.distinct().sorted()
    fun segOf(t: Double): Int { var k = 0; while (k < bounds.size && t >= bounds[k]) k++; return k }
    val nSeg = bounds.size + 1
    val segIdx = List(nSeg) { ArrayList<Int>() }
    for (i in hs) segIdx[segOf(times[i])].add(i)
    fun check(c: LegCand?, ids: List<Int>): LegRefCheck? {
        if (c == null || ids.isEmpty()) return null
        var bad = 0
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (i in ids) {
            val d = hypot(c.foot[i]!!.x - hip[i]!!.x, c.foot[i]!!.y - hip[i]!!.y)
            if (d < minReach || d > p.strokeMaxReachFactor * legPx) bad++
            lo = min(lo, d); hi = max(hi, d)
        }
        val violation = bad.toDouble() / ids.size
        val swing = (hi - lo) / legPx
        return LegRefCheck(violation, swing, violation <= p.strokeMaxViolation)
    }
    val strokes = ArrayList<LegStrokeInfo>()
    val segSource = ArrayList<BoatKind>()
    for (k in 0 until nSeg) {
        val ids = segIdx[k]
        val chk = candMeasured.map { check(it, ids) }
        val m = check(candMean, ids) ?: LegRefCheck(0.0, 0.0, true)
        var source = BoatKind.HipMean
        var uncertain = false
        if (hasMeasured) {
            // priority: the first measured frame that gives a possible leg, then the hip average; none: the least impossible
            val first = chk[0]
            val firstOk = chk.indexOfFirst { it?.plausible == true }
            if (!allowFallback || first == null || first.plausible) source = candMeasured[0].ref
            else if (firstOk >= 0) source = candMeasured[firstOk].ref
            else if (!m.plausible) {
                uncertain = true
                var best = -1
                chk.forEachIndexed { j, h -> if (h != null && h.violation < m.violation && (best < 0 || h.violation < chk[best]!!.violation)) best = j }
                if (best >= 0) source = candMeasured[best].ref
            }
        } else if (!m.plausible) uncertain = true
        segSource.add(source)
        fun refCheck(kind: BoatKind): LegRefCheck? { val j = candMeasured.indexOfFirst { it.ref == kind }; return if (j >= 0) chk[j] else null }
        // too short a stroke (edges of the clip): no own judgement, the neighbouring stroke decides (below)
        strokes.add(
            LegStrokeInfo(
                startSec = if (k == 0) (times.firstOrNull() ?: 0.0) else bounds[k - 1],
                endSec = if (k == nSeg - 1) (times.lastOrNull() ?: 0.0) else bounds[k],
                source = source, uncertain = uncertain, hull = refCheck(BoatKind.Hull), tap = refCheck(BoatKind.Tap), hipMean = m,
            ),
        )
    }
    for (k in 0 until nSeg) {
        if (segIdx[k].size >= 8 || !hasMeasured) continue
        val nb = if (k > 0) k - 1 else k + 1
        if (nb >= 0 && nb < nSeg) {
            segSource[k] = segSource[nb]
            strokes[k].source = segSource[k]
            strokes[k].uncertain = strokes[nb].uncertain
        }
    }
    out.strokes = strokes
    // weight per source and frame, then transitions (boxcar over switchBlendSec) so the foot point does not jump at a switch;
    // the hip average gets the remaining weight
    val cands = candMeasured + listOfNotNull(candMean)
    val wOf = candMeasured.mapIndexed { _, c ->
        val raw = DoubleArray(n)
        for (k in 0 until nSeg) for (i in segIdx[k]) raw[i] = if (segSource[k] == c.ref) 1.0 else 0.0
        val half = p.switchBlendSec / 2
        val wv = DoubleArray(n)
        var a = 0
        var b = 0
        var run = 0.0
        for (q in hs.indices) {
            val i = hs[q]
            val t = times[i]
            while (a < hs.size && times[hs[a]] < t - half) { run -= raw[hs[a]]; a++ }
            while (b < hs.size && times[hs[b]] <= t + half) { run += raw[hs[b]]; b++ }
            wv[i] = if (b > a) run / (b - a) else raw[i]
        }
        wv
    }

    // ---- foot point, hard limits and knee ----
    var lastDir = Pt(0.0, 1.0)
    var clamped = 0
    for (i in hs) {
        // weights per candidate (measured frames in priority, then the hip average with the remainder)
        val ws = DoubleArray(cands.size) { j -> if (j < candMeasured.size) wOf[j][i] else 1 - wOf.sumOf { it[i] } }
        val feet = cands.map { it.foot[i] }
        var foot: Pt? = if (feet.all { it != null }) {
            var fx = 0.0
            var fy = 0.0
            feet.forEachIndexed { j, f -> fx += ws[j] * f!!.x; fy += ws[j] * f.y }
            Pt(fx, fy)
        } else feet.firstOrNull { it != null }
        if (foot == null) continue
        val cl = clampReach(hip[i]!!, foot, minReach, maxReach, lastDir)
        lastDir = cl.dir
        if (cl.clamped) clamped++
        foot = cl.foot
        val ik = solveKnee(hip[i]!!, foot, thighT * T, shankT * T).knee
        var kn = ik
        val det = knee[i]
        if (det != null) {
            val conf = min(1.0, max(0.0, (kneeVis[i] - minVisibility) / max(1e-6, 1 - minVisibility)))
            val q = dist(det, ik) / (p.blendScaleTorsos * T)
            val wk = p.maxKneeBlend * conf * exp(-(q * q))
            kn = Pt(ik.x + wk * (det.x - ik.x), ik.y + wk * (det.y - ik.y))
        }
        out.knee[i] = kn
        out.foot[i] = foot
        val rs = cands.map { it.R[i] }
        val gs = cands.map { it.info.estimate?.value }
        // relative to the global anchor of the own reference, so the frames are comparable (weighted at a transition)
        if (rs.all { it != null } && gs.all { it != null }) {
            var ax = 0.0
            var ay = 0.0
            cands.indices.forEach { j -> ax += ws[j] * (foot.x - rs[j]!!.x) / T - ws[j] * gs[j]!!.x; ay += ws[j] * (foot.y - rs[j]!!.y) / T - ws[j] * gs[j]!!.y }
            out.footRel[i] = Pt(ax, ay)
        } else {
            val j = rs.indexOfFirst { it != null }
            if (j >= 0) {
                val g = gs[j] ?: Pt(0.0, 0.0)
                out.footRel[i] = Pt((foot.x - rs[j]!!.x) / T - g.x, (foot.y - rs[j]!!.y) / T - g.y)
            }
        }
        val seg = strokes[segOf(times[i])]
        var jb = 0
        ws.forEachIndexed { j, w -> if (w > ws[jb]) jb = j }
        // tie: the first in priority (hull before hip average)
        out.ref[i] = cands[jb].ref
        val wMain = ws[jb]
        out.footConfidence[i] = if (seg.uncertain) 0.2 else if (seg.source != BoatKind.HipMean && cands[jb].ref == seg.source && wMain >= 0.5) (if (seg.source == BoatKind.Hull) 0.9 else 0.8) else 0.5
    }
    out.clampedFraction = if (hs.isNotEmpty()) clamped.toDouble() / hs.size else 0.0
    return out
}
