// Display of the leg model: the leg that the overlay draws. The output of `legModel` is not directly suitable for display:
// the knee is a mix of IK and measured knee (thigh and shank are then not constant), the hip-foot distance may be up to 1.3 x the leg (the leg
// is then too short) and with an uncertain stroke the foot point is a makeshift solution. Here a leg is drawn that is always possible.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** The drawn leg in image pixels. `model` = from the leg model; otherwise it is a fallback (see `displayLeg`). */
class DisplayLeg(val knee: Pt, val foot: Pt, val model: Boolean)

/**
 * Determines the leg to draw for frame `i` from hip (pixels) and the leg model:
 * - foot point = model foot, but with the hip-foot distance limited to [minReachFrac, 1.0] x (thigh + shank), along the hip-foot direction;
 * - knee = pure 2-link IK (fixed thigh and shank), knee up (smallest y).
 * Returns null (then draw the measured knee and ankle, as uncertain) when the model is not usable or not credible:
 * no model foot or lengths, a stroke that is uncertain (foot point is a makeshift solution), or a foot on the wrong side of the hip
 * (against the travel direction).
 */
fun displayLeg(model: LegModel, i: Int, hip: Pt, direction: Direction, timeSec: Double, p: LegModelParams = DEFAULT_LEG_PARAMS): DisplayLeg? {
    val foot0 = model.foot.getOrNull(i) ?: return null
    val thighT = model.thighT ?: return null
    val shankT = model.shankT ?: return null
    if (model.strokes.any { timeSec >= it.startSec && timeSec < it.endSec && it.uncertain }) return null
    val thigh = thighT * model.torsoPx
    val shank = shankT * model.torsoPx
    val leg = thigh + shank
    val dx = foot0.x - hip.x
    val dy = foot0.y - hip.y
    val d0 = hypot(dx, dy)
    if (d0 < 1e-6 || leg <= 0) return null
    // the foot must lie on the foot side of the hip (direction = +1: feet to the right)
    if (direction * dx < -0.1 * leg) return null
    val d = d0.coerceIn(p.minReachFrac * leg, min(leg, p.maxReachFactor * leg))
    val foot = Pt(hip.x + dx / d0 * d, hip.y + dy / d0 * d)
    val knee = solveKneeUp(hip, foot, thigh, shank, direction)
    // no credible knee (behind the hip, against the travel direction): do not draw
    if (direction * (knee.x - hip.x) < -0.05 * leg) return null
    return DisplayLeg(knee, foot, true)
}

/** Violations of the anatomical invariants of a drawn leg (empty = credible). For tests and instrumentation. */
fun legViolations(hip: Pt, leg: DisplayLeg, thigh: Double, shank: Double, direction: Direction): List<String> {
    val out = ArrayList<String>()
    val total = thigh + shank
    val reach = hypot(leg.foot.x - hip.x, leg.foot.y - hip.y)
    if (reach < 0.25 * total - 1e-6) out.add("reach<0.25")
    if (reach > 1.3 * total + 1e-6) out.add("reach>1.3")
    if (reach < 1e-6 || (leg.foot.x == 0.0 && leg.foot.y == 0.0) || (hip.x == 0.0 && hip.y == 0.0)) out.add("foot=hip/(0,0)")
    if (abs(hypot(leg.knee.x - hip.x, leg.knee.y - hip.y) / thigh - 1) > 0.02) out.add("thigh")
    if (abs(hypot(leg.foot.x - leg.knee.x, leg.foot.y - leg.knee.y) / shank - 1) > 0.02) out.add("shank")
    // knee up: above the hip-foot line (y downward); with a (nearly) vertical line (|dx| < 0.15 x distance) that cannot be determined and only 'not behind the hip' applies
    val dx = leg.foot.x - hip.x
    if (abs(dx) >= 0.15 * reach) {
        val yLine = hip.y + (leg.foot.y - hip.y) * (leg.knee.x - hip.x) / dx
        if (leg.knee.y > yLine + 1e-6) out.add("knee-down")
    }
    // the knee is not behind the hip (against the travel direction)
    if (direction * (leg.knee.x - hip.x) < -0.05 * total) out.add("knee-behind")
    return out
}

/**
 * Two-circle intersection for the knee (thigh and shank distances fixed); of the two solutions the knee above the hip-foot line (smallest y).
 * With a (nearly) vertical line "above" cannot be determined: then the knee on the foot side of the hip (direction). Requires
 * `|thigh - shank| <= |foot - hip| <= thigh + shank` (the caller limits the distance).
 */
internal fun solveKneeUp(hip: Pt, foot: Pt, thigh: Double, shank: Double, direction: Direction): Pt {
    val dx = foot.x - hip.x
    val dy = foot.y - hip.y
    val d = hypot(dx, dy)
    val ux = dx / d
    val uy = dy / d
    val a = (thigh * thigh - shank * shank + d * d) / (2 * d)
    val h = kotlin.math.sqrt(kotlin.math.max(0.0, thigh * thigh - a * a))
    val bx = hip.x + ux * a
    val by = hip.y + uy * a
    val p1 = Pt(bx - uy * h, by + ux * h)
    val p2 = Pt(bx + uy * h, by - ux * h)
    // a nearly vertical line (|dx| small relative to the distance): pick the side of the travel direction
    return if (abs(dx) < 0.15 * d) (if (direction * (p1.x - hip.x) >= direction * (p2.x - hip.x)) p1 else p2)
    else if (p1.y <= p2.y) p1 else p2
}

/**
 * Hybrid leg display: the measured knee and ankle are usable if both are visible (up to the caller) and anatomically possible:
 * thigh and shank within [0.6; 1.4] x the model length and the knee not behind the hip. Otherwise the display falls back to the leg model
 * (`displayLeg`) for that frame: so the model only bridges dropped-out or impossible frames.
 */
fun measuredLegPlausible(hip: Pt, knee: Pt, ankle: Pt, thigh: Double, shank: Double, direction: Direction): Boolean {
    val t = hypot(knee.x - hip.x, knee.y - hip.y)
    val s = hypot(ankle.x - knee.x, ankle.y - knee.y)
    if (t < 0.6 * thigh || t > 1.4 * thigh || s < 0.6 * shank || s > 1.4 * shank) return false
    return direction * (knee.x - hip.x) >= -0.05 * (thigh + shank)
}
