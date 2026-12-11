package nl.roeicoach.analysis

import nl.roeicoach.core.BoatKind

/** Share of frames (0..1) in which the foot point of the leg model comes from the hull, the tapped boat point or the hip average (`LegModel.ref`). */
class RefShares(val hull: Double, val tap: Double, val hipMean: Double)

fun AnalysisResult.refShares(): RefShares {
    val lm = legs ?: return RefShares(0.0, 0.0, 0.0)
    var h = 0; var t = 0; var m = 0
    for (r in lm.ref) when (r) { BoatKind.Hull -> h++; BoatKind.Tap -> t++; BoatKind.HipMean -> m++; null -> {} }
    val n = (h + t + m).coerceAtLeast(1).toDouble()
    return RefShares(h / n, t / n, m / n)
}

