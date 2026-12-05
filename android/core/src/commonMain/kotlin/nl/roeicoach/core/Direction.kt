// Correspondeert met lab/src/analysis/direction.ts
package nl.roeicoach.core

import kotlin.math.abs

data class SideScores(val left: Double, val right: Double)

/** Gemiddelde zichtbaarheid (0..1) per zijde over alle frames met persoon `personIndex`: schouder, elleboog, pols, heup, knie, enkel. */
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
    /** 0..1: 1 = in alle frames wijzen knie en enkel dezelfde kant op. */
    val confidence: Double,
)

/**
 * Bepaalt naar welke kant van het beeld de voeten van de roeier wijzen (+1 = naar rechts / +x, -1 = naar links).
 * Per frame, per zijde, per punt (knie, enkel) met zichtbaarheid >= minVisibility tellen we (x_punt - x_heup) in pixels op.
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
