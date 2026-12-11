package nl.roeicoach.video

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Automatic rower selection for Ergometer mode (phone on a tripod, the rower sits on the ergometer and cannot tap). Pure logic, without Android: the engine feeds in
 * the found persons about every 3 s^-1, the selector follows them as tracks and chooses as soon as there is a clear, stable winner. Unlike [AutoPick] (gallery: only with exactly one person) this
 * one picks the best of several persons, but only with a clear lead; when in doubt it keeps searching (the coach can always tap).
 *
 * A person counts with a trunk length of at least [minTorso] (fraction of the image height) and visibility of at least [minVisibility]. A track is stable after [stableSec] consecutive seconds
 * (gaps up to [gapSec]). Score = trunk length x centrality x (1 + motion) x (1 + coincidence with the ergometer's strokes). Motion (0..1) is the distance moved by the trunk centre in the last
 * [motionWindowSec] relative to the trunk length; coincidence (0..1) is the share of strokes (from the ergometer, same time base) at which the track has a turning point in its horizontal
 * motion within [alignWindowSec]. The heuristic is simple and may be refined later (uncertain, not yet tested on real recordings).
 */
class AutoSelector(
    private val stableSec: Double = 1.0,
    private val minTorso: Double = AutoPick.MIN_TORSO_FRACTION,
    private val minVisibility: Double = 0.5,
    private val gate: Double = 0.12,
    private val gapSec: Double = 0.8,
    private val winnerRatio: Double = 1.3,
    private val motionWindowSec: Double = 4.0,
    private val alignWindowSec: Double = 0.5,
) {
    /** A found person: centre of the trunk (normalised), trunk length as a fraction of the image height and mean visibility of the main points (0..1). */
    class Candidate(val x: Double, val y: Double, val torsoFrac: Double, val visibility: Double = 1.0)

    sealed interface Status {
        data object NoPerson : Status

        /** There is a person (or more) but not yet stable enough: `progress` 0..1 of the best one. */
        class Stabilizing(val progress: Double, val count: Int) : Status

        /** Several equivalent persons: no clear winner yet. */
        class Ambiguous(val count: Int) : Status
        class Chosen(val x: Double, val y: Double, val count: Int) : Status
    }

    private class Track(var x: Double, var y: Double, val firstT: Double, var lastT: Double, var torso: Double) {
        val hist = ArrayList<Triple<Double, Double, Double>>()
    }

    private val tracks = ArrayList<Track>()

    fun reset() { tracks.clear() }

    /** `strokeTimes`: times of the ergometer's strokes in the same time base as `t` (empty if unknown). */
    fun update(t: Double, candidates: List<Candidate>, strokeTimes: List<Double> = emptyList()): Status {
        tracks.removeAll { t - it.lastT > gapSec }
        val valid = candidates.filter { it.torsoFrac >= minTorso && it.visibility >= minVisibility }
        val used = HashSet<Track>()
        val now = ArrayList<Track>()
        for (c in valid) {
            var best: Track? = null
            var bd = Double.MAX_VALUE
            for (tr in tracks) {
                if (tr in used) continue
                val d = hypot(tr.x - c.x, tr.y - c.y)
                if (d < bd && d <= gate) { bd = d; best = tr }
            }
            val tr = best ?: Track(c.x, c.y, t, t, c.torsoFrac).also { tracks.add(it) }
            used.add(tr)
            tr.x = c.x; tr.y = c.y; tr.lastT = t; tr.torso = c.torsoFrac
            tr.hist.add(Triple(t, c.x, c.y))
            while (tr.hist.size > 2 && t - tr.hist.first().first > max(motionWindowSec, 10.0)) tr.hist.removeAt(0)
            now.add(tr)
        }
        if (now.isEmpty()) return Status.NoPerson
        val stable = now.filter { t - it.firstT >= stableSec }
        if (stable.isEmpty()) return Status.Stabilizing(min(1.0, now.maxOf { (t - it.firstT) / stableSec }), now.size)
        val scored = now.map { it to score(it, t, strokeTimes) }.sortedByDescending { it.second }
        val (best, bs) = scored[0]
        if (best !in stable) return Status.Stabilizing(min(1.0, (t - best.firstT) / stableSec), now.size)
        if (scored.size > 1 && bs < winnerRatio * scored[1].second) return Status.Ambiguous(now.size)
        return Status.Chosen(best.x, best.y, now.size)
    }

    private fun score(tr: Track, t: Double, strokeTimes: List<Double>): Double {
        val central = 1.0 - min(abs(tr.x - 0.5), 0.5)
        val recent = tr.hist.filter { t - it.first <= motionWindowSec }
        val range = if (recent.size < 2) 0.0 else (recent.maxOf { it.second } - recent.minOf { it.second }) + (recent.maxOf { it.third } - recent.minOf { it.third })
        val motion = min(1.0, range / (0.5 * max(tr.torso, 1e-6)))
        return tr.torso * central * (1.0 + motion) * (1.0 + alignment(tr, strokeTimes))
    }

    /** Share of the strokes (within the range of the track) with a turning point of the track's x motion within [alignWindowSec]. */
    private fun alignment(tr: Track, strokeTimes: List<Double>): Double {
        val h = tr.hist
        if (h.size < 5) return 0.0
        val turns = ArrayList<Double>()
        for (i in 1 until h.size - 1) {
            val a = h[i - 1].second; val b = h[i].second; val c = h[i + 1].second
            if ((b > a && b >= c || b < a && b <= c) && max(abs(b - a), abs(b - c)) > 0.004) turns.add(h[i].first)
        }
        val inRange = strokeTimes.filter { it >= h.first().first && it <= h.last().first }
        if (inRange.size < 3) return 0.0
        return inRange.count { s -> turns.any { abs(it - s) <= alignWindowSec } }.toDouble() / inRange.size
    }
}
