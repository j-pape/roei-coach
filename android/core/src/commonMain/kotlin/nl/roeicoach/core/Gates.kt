// Corresponds to lab/src/analysis/gates.ts
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.hypot

data class WristGateParams(
    /** Wrist deviates per frame by more than this (in trunk lengths) from the median of the neighbouring frames: jump, so rejected. */
    val wristJumpTorsos: Double = 0.5,
    /** Neighbouring frames on each side for the jump test. */
    val wristJumpNeighbours: Int = 2,
    /** Wrist more than this (trunk lengths) below knee height: rejected. */
    val wristBelowKneeTorsos: Double = 0.15,
    /** Identity test via the forearm; replaces the "below the knee" rule as soon as the elbow is visible. */
    val forearmCheck: Boolean = false,
    /** Allowed forearm length as a factor of the median forearm length. */
    val forearmMin: Double = 0.6,
    val forearmMax: Double = 1.5,
    /** A dropped wrist is derived from elbow + forearm up to this many seconds from a valid frame. */
    val fallbackMaxGapSec: Double = 0.4,
)

val DEFAULT_WRIST_GATE = WristGateParams()

/** Median taking the upper middle value for an even count (like `sorted[len >> 1]` in the lab). */
internal fun upperMedian(a: List<Double>): Double = a.sorted()[a.size shr 1]

/**
 * Per frame whether the wrist is plausible. Rejected only on (a) a jump relative to the neighbouring frames or (b) a wrist below knee height.
 * Frames without a wrist (visibility too low) or without a person give false.
 */
fun wristPlausible(
    frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, minVisibility: Double,
    g: WristGateParams = DEFAULT_WRIST_GATE,
): List<Boolean> {
    val idx = sideIndices(side)
    val n = frames.size
    val wr = arrayOfNulls<Pt>(n)
    val kneeY = arrayOfNulls<Double>(n)
    val el = arrayOfNulls<Pt>(n)
    val torsos = ArrayList<Double>()
    frames.forEachIndexed { i, f ->
        val pose = f.persons.getOrNull(personIndex)?.smoothed ?: return@forEachIndexed
        if (pose[idx.wrist].v >= minVisibility) wr[i] = Pt(pose[idx.wrist].x * width, pose[idx.wrist].y * height)
        if (pose[idx.elbow].v >= minVisibility) el[i] = Pt(pose[idx.elbow].x * width, pose[idx.elbow].y * height)
        if (pose[idx.knee].v >= minVisibility) kneeY[i] = pose[idx.knee].y * height
        if (pose[idx.shoulder].v >= minVisibility && pose[idx.hip].v >= minVisibility) {
            torsos.add(hypot((pose[idx.shoulder].x - pose[idx.hip].x) * width, (pose[idx.shoulder].y - pose[idx.hip].y) * height))
        }
    }
    val T = if (torsos.isNotEmpty()) upperMedian(torsos) else 1.0
    val fa = ArrayList<Double>()
    for (i in 0 until n) { val w = wr[i]; val e = el[i]; if (w != null && e != null) fa.add(hypot(w.x - e.x, w.y - e.y)) }
    val forearm = if (fa.size >= 5) upperMedian(fa) else null
    return List(n) { i ->
        val w = wr[i] ?: return@List false
        run {
            val e = el[i]
            if (g.forearmCheck && forearm != null && e != null) {
                val len = hypot(w.x - e.x, w.y - e.y)
                if (len < g.forearmMin * forearm || len > g.forearmMax * forearm) return@List false
            } else {
                val ky = kneeY[i]
                if (ky != null && w.y > ky + g.wristBelowKneeTorsos * T) return@List false
            }
        }
        val nb = ArrayList<Pt>()
        for (d in -g.wristJumpNeighbours..g.wristJumpNeighbours) {
            val q = i + d
            if (d != 0 && q >= 0 && q < n) wr[q]?.let { nb.add(it) }
        }
        if (nb.size >= 2) {
            val mx = upperMedian(nb.map { it.x })
            val my = upperMedian(nb.map { it.y })
            if (hypot(w.x - mx, w.y - my) > g.wristJumpTorsos * T) return@List false
        }
        true
    }
}

enum class WristSource(val id: String) { Measured("gemeten"), Forearm("onderarm") }

class WristTrack(val pos: List<Pt?>, val source: List<WristSource?>)

/**
 * Wrist track with fallback: (1) the measured wrist if it passes the gate; (2) otherwise elbow + forearm length along the last known
 * forearm direction (at most `fallbackMaxGapSec` from a valid frame; if the elbow is visible).
 */
fun wristTrack(
    frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, minVisibility: Double,
    g: WristGateParams = DEFAULT_WRIST_GATE,
): WristTrack {
    val idx = sideIndices(side)
    val n = frames.size
    val ok = wristPlausible(frames, personIndex, side, width, height, minVisibility, g)
    val pos = arrayOfNulls<Pt>(n)
    val source = arrayOfNulls<WristSource>(n)
    val el = arrayOfNulls<Pt>(n)
    val meas = arrayOfNulls<Pt>(n)
    frames.forEachIndexed { i, f ->
        val pose = f.persons.getOrNull(personIndex)?.smoothed ?: return@forEachIndexed
        if (pose[idx.elbow].v >= minVisibility) el[i] = Pt(pose[idx.elbow].x * width, pose[idx.elbow].y * height)
        if (pose[idx.wrist].v >= minVisibility) meas[i] = Pt(pose[idx.wrist].x * width, pose[idx.wrist].y * height)
    }
    val lens = ArrayList<Double>()
    for (i in 0 until n) {
        val e = el[i]; val m = meas[i]
        if (ok[i] && e != null && m != null) lens.add(hypot(m.x - e.x, m.y - e.y))
    }
    val L = if (lens.size >= 5) upperMedian(lens) else null
    for (i in 0 until n) if (ok[i]) { pos[i] = meas[i]; source[i] = WristSource.Measured }
    if (L == null) return WristTrack(pos.toList(), source.toList())
    val times = frames.map { it.timeSec }
    for (i in 0 until n) {
        if (pos[i] != null || el[i] == null) continue
        // nearest valid measured frame with an elbow within the window
        var best = -1
        var d = 1
        while (d < n) {
            for (q in intArrayOf(i - d, i + d)) {
                if (q >= 0 && q < n && ok[q] && el[q] != null && meas[q] != null && abs(times[q] - times[i]) <= g.fallbackMaxGapSec &&
                    (best < 0 || abs(times[q] - times[i]) < abs(times[best] - times[i]))
                ) best = q
            }
            if (best >= 0 || (i - d < 0 && i + d >= n)) break
            d++
        }
        if (best < 0) continue
        val vx = meas[best]!!.x - el[best]!!.x
        val vy = meas[best]!!.y - el[best]!!.y
        val hyp = hypot(vx, vy)
        val len = if (hyp == 0.0 || hyp.isNaN()) 1.0 else hyp
        pos[i] = Pt(el[i]!!.x + (vx / len) * L, el[i]!!.y + (vy / len) * L)
        source[i] = WristSource.Forearm
    }
    return WristTrack(pos.toList(), source.toList())
}
