package nl.roeicoach.video

import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.poseBounds
import nl.roeicoach.core.torsoMeasure
import kotlin.math.hypot

/** Keeping identity: with several people in the crop, the person closest to the previous position, not the largest. */
object PersonPick {
    /** Centre of the trunk (normalised), or of the bounding box if shoulders or hips are missing; null without usable points. */
    fun centre(p: Pose, width: Double, height: Double): Pt? =
        torsoMeasure(p, 0.4, width, height)?.let { Pt(it.x, it.y) } ?: poseBounds(p, 0.4)?.let { Pt(it.x + it.w / 2, it.y + it.h / 2) }

    /** Index of the person closest to (refX, refY) (normalised, distance in pixels), or -1. `maxDistPx` limits (default unlimited). */
    fun nearest(persons: List<Pose>, refX: Double, refY: Double, width: Double, height: Double, maxDistPx: Double = Double.MAX_VALUE): Int {
        var best = -1
        var bestD = Double.MAX_VALUE
        persons.forEachIndexed { i, p ->
            val c = centre(p, width, height) ?: return@forEachIndexed
            val d = hypot((c.x - refX) * width, (c.y - refY) * height)
            if (d < bestD && d <= maxDistPx) { best = i; bestD = d }
        }
        return best
    }
}
