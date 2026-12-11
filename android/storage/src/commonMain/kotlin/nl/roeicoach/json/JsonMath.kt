package nl.roeicoach.json

import kotlin.math.floor

/** Java's `Math.round`: rounds half up (not to even, like `kotlin.math.round`); NaN gives 0. For the rounding of what goes to disk. */
fun javaRound(v: Double): Long {
    if (v.isNaN()) return 0
    val f = floor(v)
    return (if (v - f >= 0.5) f + 1.0 else f).toLong()
}

private val POW10 = doubleArrayOf(1.0, 10.0, 100.0, 1_000.0, 10_000.0, 100_000.0, 1_000_000.0)

/** Rounds `x` to `d` decimals (0..6), like `Math.round(x * 10^d) / 10^d` in the old code. */
fun roundTo(x: Double, d: Int): Double { val m = POW10[d]; return javaRound(x * m) / m }
