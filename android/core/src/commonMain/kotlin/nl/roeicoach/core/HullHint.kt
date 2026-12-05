// Correspondeert met lab/src/analysis/hullHint.ts
// Hint voor het romp-volgen uit de pose van hetzelfde frame (heup, romplengte, lichaamsomlijning), in volledig-frame-pixels.
package nl.roeicoach.core

private const val HINT_VIS = 0.3

/** Hint uit de ruwe pose (genormaliseerd 0..1); gebruikt het gemiddelde van de zichtbare heupen/schouders. */
fun hintFromPose(pose: Pose?, w: Double, h: Double, timeSec: Double): HullHint {
    if (pose == null) return HullHint(timeSec, null, null, null)
    fun mean(ids: IntArray): Pt? {
        val v = ids.map { pose[it] }.filter { it.v >= HINT_VIS }
        return if (v.isNotEmpty()) Pt(v.sumOf { it.x } / v.size * w, v.sumOf { it.y } / v.size * h) else null
    }
    val hip = mean(intArrayOf(LM.leftHip, LM.rightHip))
    val sh = mean(intArrayOf(LM.leftShoulder, LM.rightShoulder))
    val vis = pose.filter { it.v >= HINT_VIS }
    val body = if (vis.isNotEmpty()) BodyBox(vis.minOf { it.x } * w, vis.minOf { it.y } * h, vis.maxOf { it.x } * w, vis.maxOf { it.y } * h) else null
    return HullHint(timeSec, hip, if (hip != null && sh != null) kotlin.math.hypot(hip.x - sh.x, hip.y - sh.y) else null, body)
}
