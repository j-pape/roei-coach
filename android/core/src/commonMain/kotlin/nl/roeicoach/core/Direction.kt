// Corresponds to lab/src/analysis/direction.ts
package nl.roeicoach.core

import kotlin.math.abs

data class SideScores(val left: Double, val right: Double)

/** Mean visibility (0..1) per side over all frames with person `personIndex`: shoulder, elbow, wrist, hip, knee, ankle. */
fun sideVisibilityScores(frames: List<Frame>, personIndex: Int = 0): SideScores {
    var l = 0.0
    var r = 0.0
    var n = 0
    for (f in frames) {
        val p = f.persons.getOrNull(personIndex) ?: continue
        n++
        for (side in Side.entries) {
            val idx = sideIndices(side)
            var s = 0.0
            for (k in intArrayOf(idx.shoulder, idx.elbow, idx.wrist, idx.hip, idx.knee, idx.ankle)) s += p.raw[k].v
            if (side == Side.Left) l += s / 6 else r += s / 6
        }
    }
    return if (n == 0) SideScores(0.0, 0.0) else SideScores(l / n, r / n)
}

fun pickSide(scores: SideScores): Side = if (scores.right > scores.left) Side.Right else Side.Left

data class DirectionResult(
    val direction: Direction,
    /** 0..1: 1 = in all frames knee and ankle point the same way. */
    val confidence: Double,
)

/**
 * Determines which side of the image the rower's feet point to (+1 = to the right / +x, -1 = to the left).
 * Per frame, per side, per point (knee, ankle) with visibility >= minVisibility we sum (x_point - x_hip) in pixels.
 */
fun detectDirection(frames: List<Frame>, width: Double, minVisibility: Double, personIndex: Int = 0): DirectionResult {
    var sum = 0.0
    var sumAbs = 0.0
    for (f in frames) {
        val p = f.persons.getOrNull(personIndex) ?: continue
        for (side in Side.entries) {
            val idx = sideIndices(side)
            val hip = p.smoothed[idx.hip]
            if (hip.v < minVisibility) continue
            for (k in intArrayOf(idx.knee, idx.ankle)) {
                val lm = p.smoothed[k]
                if (lm.v < minVisibility) continue
                val d = (lm.x - hip.x) * width
                sum += d
                sumAbs += abs(d)
            }
        }
    }
    if (sumAbs == 0.0) return DirectionResult(1, 0.0)
    return DirectionResult(if (sum >= 0) 1 else -1, abs(sum) / sumAbs)
}
