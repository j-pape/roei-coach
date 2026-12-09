package nl.roeicoach.json

import kotlin.math.floor

/** `Math.round` van Java: naar boven afgerond bij een half (niet naar even, zoals `kotlin.math.round`); NaN geeft 0. Voor de afronding van wat op schijf komt. */
fun javaRound(v: Double): Long {
    if (v.isNaN()) return 0
    val f = floor(v)
    return (if (v - f >= 0.5) f + 1.0 else f).toLong()
}

private val POW10 = doubleArrayOf(1.0, 10.0, 100.0, 1_000.0, 10_000.0, 100_000.0, 1_000_000.0)

/** Rondt `x` af op `d` decimalen (0..6), zoals `Math.round(x * 10^d) / 10^d` in de oude code. */
fun roundTo(x: Double, d: Int): Double { val m = POW10[d]; return javaRound(x * m) / m }
