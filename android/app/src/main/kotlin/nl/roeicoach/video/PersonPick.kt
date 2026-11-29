package nl.roeicoach.video

import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.poseBounds
import nl.roeicoach.core.torsoMeasure
import kotlin.math.hypot

/** Identiteit vasthouden: bij meerdere personen in de uitsnede de persoon het dichtst bij de vorige positie, niet de grootste. */
object PersonPick {
    /** Midden van de romp (genormaliseerd), of van de omlijning als schouders of heupen ontbreken; null zonder bruikbare punten. */
    fun centre(p: Pose, width: Double, height: Double): Pt? =
        torsoMeasure(p, 0.4, width, height)?.let { Pt(it.x, it.y) } ?: poseBounds(p, 0.4)?.let { Pt(it.x + it.w / 2, it.y + it.h / 2) }

    /** Index van de persoon het dichtst bij (refX, refY) (genormaliseerd, afstand in pixels), of -1. `maxDistPx` begrenst (standaard onbegrensd). */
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
