// Correspondeert met lab/src/analysis/gates.ts
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.hypot

data class WristGateParams(
    /** Pols wijkt per frame meer dan dit (in romplengtes) af van de mediaan van de buurframes: sprong, dus verworpen. */
    val wristJumpTorsos: Double = 0.5,
    /** Buurframes aan elke kant voor de sprongtoets. */
    val wristJumpNeighbours: Int = 2,
    /** Pols meer dan dit (romplengtes) onder de kniehoogte: verworpen. */
    val wristBelowKneeTorsos: Double = 0.15,
    /** Identiteitstoets via de onderarm; vervangt de "onder de knie"-regel zodra de elleboog zichtbaar is. */
    val forearmCheck: Boolean = false,
    /** Toegestane onderarmlengte als factor van de mediane onderarmlengte. */
    val forearmMin: Double = 0.6,
    val forearmMax: Double = 1.5,
    /** Een weggevallen pols wordt tot zoveel seconden vanaf een geldig frame afgeleid uit elleboog + onderarm. */
    val fallbackMaxGapSec: Double = 0.4,
)

val DEFAULT_WRIST_GATE = WristGateParams()

/** Mediaan met de bovenste middelste waarde bij een even aantal (zoals `sorted[len >> 1]` in het lab). */
internal fun upperMedian(a: List<Double>): Double = a.sorted()[a.size shr 1]

/**
 * Per frame of de pols plausibel is. Verworpen alleen bij (a) een sprong t.o.v. de buurframes of (b) een pols onder de kniehoogte.
 * Frames zonder pols (visibility te laag) of zonder persoon geven false.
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
 * Polsspoor met terugval: (1) de gemeten pols als die de poort haalt; (2) anders elleboog + onderarmlengte langs de laatste bekende
 * onderarmrichting (hoogstens `fallbackMaxGapSec` van een geldig frame; als de elleboog zichtbaar is).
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
        // dichtstbijzijnde geldige gemeten frame met elleboog binnen het venster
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
