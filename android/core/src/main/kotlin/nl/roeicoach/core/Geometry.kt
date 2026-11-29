// Correspondeert met lab/src/analysis/geometry.ts
package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

data class Pt(val x: Double, val y: Double)

private const val RAD2DEG = 180.0 / PI

/** Hoek in graden (0..180) in punt b tussen de lijnen b→a en b→c. null bij nul-lengte. */
fun angleAt(a: Pt, b: Pt, c: Pt): Double? {
    val v1x = a.x - b.x
    val v1y = a.y - b.y
    val v2x = c.x - b.x
    val v2y = c.y - b.y
    val n1 = hypot(v1x, v1y)
    val n2 = hypot(v2x, v2y)
    if (n1 == 0.0 || n2 == 0.0) return null
    val cos = maxOf(-1.0, minOf(1.0, (v1x * v2x + v1y * v2y) / (n1 * n2)))
    return acos(cos) * RAD2DEG
}

/**
 * Romphelling in graden ten opzichte van verticaal: hoek van de vector heup→schouder met "recht omhoog" (beeld-y wijst naar
 * beneden). Positief = schouder ligt in `direction` (naar de voeten) ten opzichte van de heup, dus voorover.
 */
fun inclinationFromVertical(hip: Pt, shoulder: Pt, direction: Int): Double? {
    val dx = shoulder.x - hip.x
    val dy = hip.y - shoulder.y // omhoog positief
    if (dx == 0.0 && dy == 0.0) return null
    return atan2(direction * dx, dy) * RAD2DEG
}

fun dist(a: Pt, b: Pt): Double = hypot(a.x - b.x, a.y - b.y)
