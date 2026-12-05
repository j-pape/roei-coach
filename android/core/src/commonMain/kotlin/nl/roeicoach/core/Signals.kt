// Correspondeert met lab/src/analysis/signals.ts
package nl.roeicoach.core

class FrameSignals(
    val kneeAngleDeg: Double?,
    val hipAngleDeg: Double?,
    val trunkInclinationDeg: Double?,
    val elbowAngleDeg: Double?,
    val handPosition: Double?,
)

private val EMPTY_FRAME_SIGNALS = FrameSignals(null, null, null, null, null)

/**
 * Berekent de afgeleide signalen voor één pose (gladgestreken landmarks). Alle berekeningen gebeuren in pixelruimte
 * (x*width, y*height) zodat hoeken niet door de beeldverhouding vervormen.
 */
fun frameSignals(pose: Pose, side: Side, direction: Direction, width: Double, height: Double, minVisibility: Double): FrameSignals {
    val idx = sideIndices(side)
    fun get(i: Int): Pt? {
        val lm = pose[i]
        return if (lm.v >= minVisibility) Pt(lm.x * width, lm.y * height) else null
    }
    val shoulder = get(idx.shoulder)
    val elbow = get(idx.elbow)
    val wrist = get(idx.wrist)
    val hip = get(idx.hip)
    val knee = get(idx.knee)
    val ankle = get(idx.ankle)

    var kneeAngle: Double? = null
    var hipAngle: Double? = null
    var trunk: Double? = null
    var elbowAngle: Double? = null
    var hand: Double? = null
    if (hip != null && knee != null && ankle != null) kneeAngle = angleAt(hip, knee, ankle)
    if (shoulder != null && hip != null && knee != null) hipAngle = angleAt(shoulder, hip, knee)
    if (shoulder != null && hip != null) trunk = inclinationFromVertical(hip, shoulder, direction)
    if (shoulder != null && elbow != null && wrist != null) elbowAngle = angleAt(shoulder, elbow, wrist)
    if (shoulder != null && hip != null && wrist != null) {
        val torso = dist(shoulder, hip)
        if (torso > 1e-6) hand = (direction * (wrist.x - hip.x)) / torso
    }
    return FrameSignals(kneeAngle, hipAngle, trunk, elbowAngle, hand)
}

fun computeSignals(frames: List<Frame>, personIndex: Int, side: Side, direction: Direction, width: Double, height: Double, minVisibility: Double): Signals {
    val knee = ArrayList<Double?>(frames.size)
    val hip = ArrayList<Double?>(frames.size)
    val trunk = ArrayList<Double?>(frames.size)
    val elbow = ArrayList<Double?>(frames.size)
    val hand = ArrayList<Double?>(frames.size)
    for (f in frames) {
        val p = f.persons.getOrNull(personIndex)
        val v = if (p != null) frameSignals(p.smoothed, side, direction, width, height, minVisibility) else EMPTY_FRAME_SIGNALS
        knee.add(v.kneeAngleDeg)
        hip.add(v.hipAngleDeg)
        trunk.add(v.trunkInclinationDeg)
        elbow.add(v.elbowAngleDeg)
        hand.add(v.handPosition)
    }
    return Signals(knee, hip, trunk, elbow, hand)
}
