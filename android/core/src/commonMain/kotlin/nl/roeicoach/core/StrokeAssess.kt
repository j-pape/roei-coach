// Corresponds to lab/src/analysis/strokeAssess.ts
// Plausibility of the boat frame per stroke: an independent source of trust next to the own ok flag of the hull tracking
// (which can be convincingly wrong). Per stroke the hull frame and the hip-average frame are both tested; the hull frame
// wins if it passes, the hip average if only that one passes, and otherwise the stroke is uncertain.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.PI
import kotlin.math.hypot

/** Codes of the checks; the texts live in the UI (strings.xml). */
enum class CheckCode(val id: String) {
    SlideShort("slideShort"), SlideLong("slideLong"), LegsNotExtended("legsNotExtended"), CatchTooOpen("catchTooOpen"),
    HipNotMonotonic("hipNotMonotonic"), AnchorMoves("anchorMoves"), FewMeasurements("fewMeasurements"), LegsUncertain("legsUncertain"),
}

class PlausibilityResult(val codes: MutableList<CheckCode>, val metrics: QualityMetrics)

/** Median taking the upper middle value (as in strokeAssess.ts); null for an empty list. */
private fun medianUpper(a: List<Double>): Double? = if (a.isEmpty()) null else a.sorted()[a.size shr 1]

private fun kneeAngle(hip: Pt, knee: Pt, foot: Pt): Double {
    val ax = hip.x - knee.x
    val ay = hip.y - knee.y
    val bx = foot.x - knee.x
    val by = foot.y - knee.y
    val denom = hypot(ax, ay) * hypot(bx, by)
    val c = (ax * bx + ay * by) / (if (denom == 0.0 || denom.isNaN()) 1.0 else denom)
    return (acos(maxOf(-1.0, minOf(1.0, c))) * 180) / PI
}

/**
 * Tests one stroke in one boat frame. Hip displacement and monotonicity in boat coordinates (hip - frame), knee angles from the leg IK model
 * with that frame, and the spread of the certain ankles in boat coordinates (the foot point must stand still).
 */
fun strokePlausibility(
    frames: List<Frame>, personIndex: Int, side: Side, direction: Direction, width: Double, height: Double,
    boat: BoatFrame, lm: LegModel, cy: Cycle, p: BoatParams = DEFAULT_BOAT_PARAMS,
): PlausibilityResult {
    val idx = sideIndices(side)
    val times = frames.map { it.timeSec }
    val T = lm.torsoPx
    fun inRange(t0: Double, t1: Double): List<Int> = times.indices.filter { times[it] >= t0 && times[it] < t1 }
    fun hipAt(i: Int): Pt? {
        val q = frames[i].persons.getOrNull(personIndex)?.smoothed
        return if (q != null && q[idx.hip].v >= 0.1) Pt(q[idx.hip].x * width, q[idx.hip].y * height) else null
    }
    val drive = inRange(cy.catchSec, cy.finishSec + 1e-9)
    val whole = inRange(cy.catchSec, cy.nextCatchSec)
    var slideT: Double? = null
    var finishKneeDeg: Double? = null
    var catchKneeDeg: Double? = null
    var monotonic: Double? = null
    var ankleSpreadT: Double? = null
    val codes = ArrayList<CheckCode>()
    // progress in the drive direction (boat x of the hip, positive = away from the feet)
    val prog = ArrayList<Sample>()
    for (i in drive) { val h = hipAt(i); if (h != null) prog.add(Sample(times[i], (-direction * (h.x - boat.offset[i].x)) / T)) }
    if (prog.size >= 5) {
        val sm = gaussSmooth(prog, 0.1)
        slideT = sm[sm.size - 1].v - sm[0].v
        var up = 0
        for (k in 1 until sm.size) if (sm[k].v - sm[k - 1].v >= -0.002) up++
        monotonic = up.toDouble() / (sm.size - 1)
        if (slideT < p.slideMinT) codes.add(CheckCode.SlideShort)
        else if (slideT > p.slideMaxT) codes.add(CheckCode.SlideLong)
        if (monotonic < p.monotonicMin) codes.add(CheckCode.HipNotMonotonic)
    }
    fun nearest(t: Double): Int {
        var b = 0
        for (i in times.indices) if (abs(times[i] - t) < abs(times[b] - t)) b = i
        return b
    }
    fun angAt(t: Double): Double? {
        val i = nearest(t)
        val h = hipAt(i)
        val k = lm.knee[i]
        val f = lm.foot[i]
        return if (h != null && k != null && f != null) kneeAngle(h, k, f) else null
    }
    finishKneeDeg = angAt(cy.finishSec)
    catchKneeDeg = angAt(cy.catchSec)
    if (finishKneeDeg != null && finishKneeDeg < p.finishKneeMinDeg) codes.add(CheckCode.LegsNotExtended)
    if (catchKneeDeg != null && catchKneeDeg > p.catchKneeMaxDeg) codes.add(CheckCode.CatchTooOpen)
    // foot stretcher: spread of the tracked boat point (tap measurement) relative to the hull in the boat; without a measured point (or without a hull frame) the ankle
    var pointDone = false
    if (p.footPointSpread && boat.source == BoatKind.Hull) {
        val dx = ArrayList<Double>()
        for (i in whole) { val f = frames[i]; val t = f.tap; val b = f.boat; if (t != null && b != null && t.ok && b.ok) dx.add(t.tx - b.tx) }
        if (dx.size >= p.minAnkleFrames) {
            val med = medianUpper(dx)!!
            val mad = medianUpper(dx.map { abs(it - med) })!!
            ankleSpreadT = (1.4826 * mad) / T
            if (ankleSpreadT > p.ankleSpreadMaxT) codes.add(CheckCode.AnchorMoves)
            pointDone = true
        }
    }
    // foot anchor: certain ankles in boat coordinates (only if the ankle is reliable)
    val ax = ArrayList<Double>()
    for (i in whole) {
        val q = frames[i].persons.getOrNull(personIndex)?.smoothed
        if (q != null && q[idx.ankle].v >= 0.5) ax.add(q[idx.ankle].x * width - boat.offset[i].x)
    }
    if (!pointDone && ax.size >= p.minAnkleFrames) {
        val med = medianUpper(ax)!!
        val mad = medianUpper(ax.map { abs(it - med) })!!
        ankleSpreadT = (1.4826 * mad) / T
        if (ankleSpreadT > p.ankleSpreadMaxT) codes.add(CheckCode.AnchorMoves)
    }
    return PlausibilityResult(codes, QualityMetrics(slideT, finishKneeDeg, catchKneeDeg, monotonic, ankleSpreadT))
}

class AssessedStrokes(
    val profiles: List<CycleProfile>,
    /** Hull frame (or its fallback) for the whole clip, the frame from the tapped point (null without a tap) and the hip-average frame. */
    val boat: BoatFrame,
    val tapBoat: BoatFrame?,
    val hipBoat: BoatFrame,
    /** The leg model as shown: per stroke hull anchor, tapped point or fallback to the hip average (see Legs.kt). */
    val legs: LegModel,
    /** The segment series from which the profile of each stroke comes (chosen source per stroke); for the metrics (StrokeMetrics.kt). */
    val series: List<SegmentSeries> = emptyList(),
)

private class MeasuredBoat(val kind: BoatKind, val boat: BoatFrame, val ser: SegmentSeries, val lm: LegModel) {
    var profiles: List<CycleProfile> = emptyList()
}

/**
 * Profiles per stroke with quality and chosen source. Per stroke the measured frames are tested in priority order (hull, then the tapped
 * point: ok share + plausibility); the first that passes wins (source 'hull' or 'tap'). If every measured frame fails but the
 * hip-average frame passes all checks, the profile is taken from the hip average (source 'hipMean'); otherwise the profile of the
 * first measured frame stays and the stroke is uncertain (`reliable = false`) with the failed checks in `checks`.
 * `tapPoint` = the tapped foot point (full-frame pixels on the first frame), only for the foot anchor of the leg model.
 */
fun assessedProfiles(
    frames: List<Frame>, personIndex: Int, side: Side, direction: Direction, width: Double, height: Double, minVisibility: Double,
    cycles: List<Cycle>, bp: BoatParams = DEFAULT_BOAT_PARAMS, segP: SegmentParams = DEFAULT_SEGMENT_PARAMS, legP: LegModelParams = DEFAULT_LEG_PARAMS,
    tapPoint: Pt? = null,
    /** Source name and confidence scale of the tapped-point frame (automatically seeded boat point: "tap-auto", lower trust). */
    tapSourceLabel: String? = null,
    tapConfidenceScale: Double = 1.0,
): AssessedStrokes {
    val boat = buildBoatFrame(frames, personIndex, side, width, height, bp)
    val tapBoat = if (frames.any { it.tap != null }) buildBoatFrame(frames, personIndex, side, width, height, bp, 2.4, BoatKind.Tap, tapSourceLabel, tapConfidenceScale) else null
    val hipBoat = buildHipMeanBoat(frames, personIndex, side, width, height, 2.4, bp.edgeShift)
    val times = frames.map { it.timeSec }
    val catches = cycles.map { it.catchSec }
    val extra = LegExtra(tapBoat, tapPoint)
    // measured frames in priority order, each with its own pure leg model (without fallback: otherwise the fallback masks the check itself)
    val measured = listOf(BoatKind.Hull to boat, BoatKind.Tap to tapBoat)
        .filter { (kind, b) -> b != null && b.source == kind }
        .map { (kind, b) ->
            MeasuredBoat(
                kind, b!!,
                segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, b),
                legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, b, false, LegExtra(null, tapPoint)),
            )
        }
    val serHull0 = measured.firstOrNull()?.ser ?: segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, boat)
    val serHip = segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, null)
    val lmShow = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, boat, true, extra)
    val lmHip = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, null)
    for (m in measured) {
        val qual: (Cycle) -> StrokeQuality = { c -> strokeQuality(m.boat, times, c.catchSec, c.finishSec, c.nextCatchSec, bp) }
        m.profiles = cycleProfiles(m.ser, cycles, segP, CYCLE_POINTS, qual)
    }
    val pDefault = measured.firstOrNull()?.profiles
        ?: cycleProfiles(serHull0, cycles, segP, CYCLE_POINTS) { c -> strokeQuality(boat, times, c.catchSec, c.finishSec, c.nextCatchSec, bp) }
    val pHip = cycleProfiles(serHip, cycles, segP, CYCLE_POINTS, null)
    // anchor per stroke (the feet): chosen reference and uncertainty, independent of the source choice for the segment profiles
    fun legsOf(cy: Cycle): LegsQuality? {
        val st = lmShow.strokes.firstOrNull { abs(it.startSec - cy.catchSec) < 1e-6 }
        return if (st != null) LegsQuality(st.source, st.uncertain) else null
    }
    val chosen = ArrayList<SegmentSeries>()
    val profiles = pDefault.mapIndexed { k, ph ->
        val cy = cycles[k]
        chosen.add(measured.firstOrNull()?.ser ?: serHull0)
        val legs = legsOf(cy)
        val q = ph.quality!!.copy(legs = legs)
        // no measured boat frame gives a possible leg (hip-foot distance outside the range of the leg): the stroke is uncertain
        fun finish(r: CycleProfile): CycleProfile {
            if (legs?.uncertain != true || r.quality == null) return r
            return r.copy(quality = r.quality.copy(reliable = false, checks = (r.quality.checks ?: emptyList()) + CheckCode.LegsUncertain.id))
        }
        if (measured.isEmpty()) {
            return@mapIndexed finish(ph.copy(quality = q.copy(source = BoatKind.HipMean, reliable = false)))
        }
        var firstCodes: List<String> = emptyList()
        var firstMetrics = ph.quality.metrics
        for ((j, m) in measured.withIndex()) {
            val pj = m.profiles[k]
            val qj = pj.quality!!.copy(legs = legs)
            val r = strokePlausibility(frames, personIndex, side, direction, width, height, m.boat, m.lm, cy, bp)
            if (!qj.reliable) r.codes.add(CheckCode.FewMeasurements)
            val codes = r.codes.map { it.id }
            if (j == 0) { firstCodes = codes; firstMetrics = r.metrics }
            if (r.codes.isEmpty()) { chosen[k] = m.ser; return@mapIndexed finish(pj.copy(quality = qj.copy(checks = emptyList(), hullChecks = if (j == 0) emptyList() else firstCodes, metrics = r.metrics))) }
        }
        val rHip = strokePlausibility(frames, personIndex, side, direction, width, height, hipBoat, lmHip, cy, bp)
        if (rHip.codes.isEmpty() && k < pHip.size) {
            chosen[k] = serHip
            return@mapIndexed finish(
                pHip[k].copy(
                    quality = StrokeQuality(
                        okFraction = q.okFraction, nearEvents = q.nearEvents, reliable = true, source = BoatKind.HipMean,
                        checks = emptyList(), hullChecks = firstCodes, metrics = rHip.metrics, legs = legs,
                    ),
                ),
            )
        }
        finish(ph.copy(quality = q.copy(reliable = false, checks = firstCodes, hullChecks = firstCodes, metrics = firstMetrics)))
    }
    return AssessedStrokes(profiles, boat, tapBoat, hipBoat, lmShow, chosen)
}
