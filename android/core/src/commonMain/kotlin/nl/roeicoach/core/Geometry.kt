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

/**
 * Schuivend gemiddelde (boxcar, tijdvenster `windowSec` gecentreerd) op ongelijk verdeelde samples. Met `edgeShift` (opgenomen video) schuift
 * het venster aan de randen naar binnen in plaats van korter te worden, zodat het altijd over een volledige haal middelt (zie lab/src/analysis/geometry.ts).
 */
fun slidingMean(times: List<Double>, values: List<Double>, windowSec: Double, edgeShift: Boolean): List<Double> {
    val n = times.size
    if (n == 0) return emptyList()
    val half = windowSec / 2
    val t0 = times[0]
    val t1 = times[n - 1]
    val pre = DoubleArray(n + 1)
    for (i in 0 until n) pre[i + 1] = pre[i] + values[i]
    val out = ArrayList<Double>(n)
    var a = 0
    var b = 0
    for (k in 0 until n) {
        var lo = times[k] - half
        var hi = times[k] + half
        if (edgeShift) {
            if (lo < t0) { lo = t0; hi = t0 + windowSec }
            if (hi > t1) { hi = t1; lo = maxOf(t0, t1 - windowSec) }
        }
        while (a < n - 1 && times[a] < lo) a++
        if (b < k) b = k
        while (b + 1 < n && times[b + 1] <= hi) b++
        val aa = minOf(a, k)
        out.add((pre[b + 1] - pre[aa]) / (b - aa + 1))
    }
    return out
}
