// Kleine multiplatform-vervangers voor JVM-only API's (java.util.Arrays, Math.round, String.format, System.nanoTime), zodat :core
// zonder expect/actual in commonMain staat en op iOS exact hetzelfde rekent als op de JVM.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.time.TimeSource

/** Zoals `java.lang.Math.round(double)` (en JS `Math.round`): half omhoog, NaN -> 0, verzadigend. Exact, ook voor 0.49999999999999994. */
internal fun roundHalfUp(x: Double): Long {
    val f = floor(x)
    return (if (x - f >= 0.5) f + 1.0 else f).toLong()
}

/** Zoals `String.format(Locale.ROOT, "%.<decimals>f", x)`: afronden half omhoog op de kortste decimale weergave van de Double (zoals java.util.Formatter). */
internal fun formatFixed(x: Double, decimals: Int): String {
    if (x.isNaN()) return "NaN"
    if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
    val negative = x < 0 || (x == 0.0 && 1.0 / x < 0)
    // kortste weergave ("123.45", "1.0E-5", "1.2345E10") -> cijfers + positie van de komma
    val s = abs(x).toString()
    val e = s.indexOf('E')
    val mant = if (e >= 0) s.substring(0, e) else s
    val exp = if (e >= 0) s.substring(e + 1).toInt() else 0
    val dot = mant.indexOf('.')
    val digits = StringBuilder(if (dot >= 0) mant.removeRange(dot, dot + 1) else mant)
    var intLen = (if (dot >= 0) dot else mant.length) + exp
    // voorloopnullen weg (alleen bij 0.xxx-vorm)
    while (digits.length > 1 && digits[0] == '0') { digits.deleteAt(0); intLen-- }
    if (intLen < 0) { repeat(-intLen) { digits.insert(0, '0') }; intLen = 0 }
    while (digits.length < intLen + decimals + 1) digits.append('0')
    val keep = intLen + decimals
    val up = digits[keep] >= '5'
    var kept = digits.substring(0, keep).toCharArray()
    if (up) {
        var i = kept.size - 1
        while (i >= 0) { if (kept[i] == '9') { kept[i] = '0'; i-- } else { kept[i] = kept[i] + 1; break } }
        if (i < 0) { kept = charArrayOf('1') + kept; intLen++ }
    }
    val all = kept.concatToString()
    val intPart = if (intLen == 0) "0" else all.substring(0, intLen)
    val body = if (decimals > 0) intPart + "." + all.substring(intLen) else intPart
    return if (negative) "-$body" else body
}

/** Monotone klok in nanoseconden (vervangt `System.nanoTime`); alleen voor verschillen, de nulstand is willekeurig. */
internal object MonoClock {
    private val origin = TimeSource.Monotonic.markNow()
    fun nanoTime(): Long = origin.elapsedNow().inWholeNanoseconds
}
