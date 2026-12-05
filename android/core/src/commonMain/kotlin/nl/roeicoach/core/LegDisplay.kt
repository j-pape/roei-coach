// Weergave van het beenmodel: het been dat de overlay tekent. Uitvoer van `legModel` is voor de weergave niet direct geschikt:
// de knie is een mix van IK en gemeten knie (dij en scheen zijn dan niet constant), de heup-voet-afstand mag tot 1,3 x het been (het been
// is dan te kort) en bij een onzekere slag is het voetpunt een noodoplossing. Hier wordt een been getekend dat altijd mogelijk is.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** Het getekende been in beeldpixels. `model` = uit het beenmodel; anders is het een terugval (zie `displayLeg`). */
class DisplayLeg(val knee: Pt, val foot: Pt, val model: Boolean)

/**
 * Bepaalt het te tekenen been voor frame `i` uit heup (pixels) en het beenmodel:
 * - voetpunt = modelvoet, maar de heup-voet-afstand begrensd op [minReachFrac, 1,0] x (dij + scheen), langs de richting heup-voet;
 * - knie = zuivere 2-link IK (vaste dij en scheen), knie omhoog (kleinste y).
 * Geeft null (dan de gemeten knie en enkel tekenen, als onzeker) wanneer het model niet bruikbaar of niet geloofwaardig is:
 * geen modelvoet of -lengtes, een slag die onzeker is (voetpunt is een noodoplossing), of een voet aan de verkeerde kant van de heup
 * (tegen de rijrichting in).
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
    // de voet moet aan de voetenkant van de heup liggen (direction = +1: voeten naar rechts)
    if (direction * dx < -0.1 * leg) return null
    val d = d0.coerceIn(p.minReachFrac * leg, min(leg, p.maxReachFactor * leg))
    val foot = Pt(hip.x + dx / d0 * d, hip.y + dy / d0 * d)
    val knee = solveKneeUp(hip, foot, thigh, shank, direction)
    // geen geloofwaardige knie (achter de heup, tegen de rijrichting in): niet tekenen
    if (direction * (knee.x - hip.x) < -0.05 * leg) return null
    return DisplayLeg(knee, foot, true)
}

/** Overtredingen van de anatomische invarianten van een getekend been (leeg = geloofwaardig). Voor tests en instrumentatie. */
fun legViolations(hip: Pt, leg: DisplayLeg, thigh: Double, shank: Double, direction: Direction): List<String> {
    val out = ArrayList<String>()
    val total = thigh + shank
    val reach = hypot(leg.foot.x - hip.x, leg.foot.y - hip.y)
    if (reach < 0.25 * total - 1e-6) out.add("reach<0.25")
    if (reach > 1.3 * total + 1e-6) out.add("reach>1.3")
    if (reach < 1e-6 || (leg.foot.x == 0.0 && leg.foot.y == 0.0) || (hip.x == 0.0 && hip.y == 0.0)) out.add("foot=hip/(0,0)")
    if (abs(hypot(leg.knee.x - hip.x, leg.knee.y - hip.y) / thigh - 1) > 0.02) out.add("thigh")
    if (abs(hypot(leg.foot.x - leg.knee.x, leg.foot.y - leg.knee.y) / shank - 1) > 0.02) out.add("shank")
    // knie omhoog: boven de lijn heup-voet (y omlaag); bij een (bijna) verticale lijn (|dx| < 0,15 x afstand) is dat niet te bepalen en geldt alleen 'niet achter de heup'
    val dx = leg.foot.x - hip.x
    if (abs(dx) >= 0.15 * reach) {
        val yLine = hip.y + (leg.foot.y - hip.y) * (leg.knee.x - hip.x) / dx
        if (leg.knee.y > yLine + 1e-6) out.add("knee-down")
    }
    // de knie ligt niet achter de heup (tegen de rijrichting in)
    if (direction * (leg.knee.x - hip.x) < -0.05 * total) out.add("knee-behind")
    return out
}

/**
 * Twee-cirkel-snijpunt voor de knie (afstanden dij en scheen vast); van de twee oplossingen de knie boven de lijn heup-voet (kleinste y).
 * Bij een (bijna) verticale lijn is "boven" niet te bepalen: dan de knie aan de voetenkant van de heup (richting). Vereist
 * `|thigh - shank| <= |foot - hip| <= thigh + shank` (de aanroeper begrenst de afstand).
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
    // een bijna verticale lijn (|dx| klein t.o.v. de afstand): kies de kant van de rijrichting
    return if (abs(dx) < 0.15 * d) (if (direction * (p1.x - hip.x) >= direction * (p2.x - hip.x)) p1 else p2)
    else if (p1.y <= p2.y) p1 else p2
}

/**
 * Hybride beenweergave: de gemeten knie en enkel zijn bruikbaar als ze beide zichtbaar zijn (aan de aanroeper) en anatomisch mogelijk:
 * dij en scheen binnen [0,6; 1,4] x de modellengte en de knie niet achter de heup. Anders valt de weergave terug op het beenmodel
 * (`displayLeg`) voor dat beeld: zo overbrugt het model alleen uitgevallen of onmogelijke frames.
 */
fun measuredLegPlausible(hip: Pt, knee: Pt, ankle: Pt, thigh: Double, shank: Double, direction: Direction): Boolean {
    val t = hypot(knee.x - hip.x, knee.y - hip.y)
    val s = hypot(ankle.x - knee.x, ankle.y - knee.y)
    if (t < 0.6 * thigh || t > 1.4 * thigh || s < 0.6 * shank || s > 1.4 * shank) return false
    return direction * (knee.x - hip.x) >= -0.05 * (thigh + shank)
}
