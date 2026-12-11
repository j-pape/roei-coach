// Small multiplatform replacements for JVM-only APIs (java.util.Arrays, Math.round, String.format, System.nanoTime), so :core
// lives in commonMain without expect/actual and computes exactly the same on iOS as on the JVM.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.time.TimeSource

/** Like `java.lang.Math.round(double)` (and JS `Math.round`): half up, NaN -> 0, saturating. Exact, also for 0.49999999999999994. */
fun roundHalfUp(x: Double): Long {
    val f = floor(x)
    return (if (x - f >= 0.5) f + 1.0 else f).toLong()
}

/** Like `String.format(Locale.ROOT, "%.<decimals>f", x)`: rounds half up on the shortest decimal representation of the Double (like java.util.Formatter). */
fun formatFixed(x: Double, decimals: Int): String {
    if (x.isNaN()) return "NaN"
    if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
    val negative = x < 0 || (x == 0.0 && 1.0 / x < 0)
    // shortest representation ("123.45", "1.0E-5", "1.2345E10") -> digits + position of the decimal point
    val s = abs(x).toString()
    val e = s.indexOf('E')
    val mant = if (e >= 0) s.substring(0, e) else s
    val exp = if (e >= 0) s.substring(e + 1).toInt() else 0
    val dot = mant.indexOf('.')
    val digits = StringBuilder(if (dot >= 0) mant.removeRange(dot, dot + 1) else mant)
    var intLen = (if (dot >= 0) dot else mant.length) + exp
    // drop leading zeros (only for the 0.xxx form)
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

/** Monotonic clock in nanoseconds (replaces `System.nanoTime`); only for differences, the zero point is arbitrary. */
internal object MonoClock {
    private val origin = TimeSource.Monotonic.markNow()
    fun nanoTime(): Long = origin.elapsedNow().inWholeNanoseconds
}
