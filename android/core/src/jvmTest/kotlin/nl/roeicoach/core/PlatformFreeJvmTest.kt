package nl.roeicoach.core

import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** Vergelijkt de multiplatform-vervangers met de JVM-originelen (Math.round, String.format) op veel waarden. */
class PlatformFreeJvmTest {
    @Test fun roundHalfUpGelijkAanMathRound() {
        val r = Random(7)
        val vals = List(20000) { (r.nextDouble() - 0.5) * 2000 } + List(2000) { (r.nextInt(-4000, 4000)) / 2.0 } + listOf(0.49999999999999994, -0.5, 1e300, -1e300, Double.NaN)
        for (v in vals) assertEquals(Math.round(v), roundHalfUp(v), "round($v)")
    }

    @Test fun formatFixedGelijkAanStringFormat() {
        val r = Random(11)
        val vals = List(20000) { (r.nextDouble() - 0.5) * 300 } + List(5000) { r.nextInt(-3000, 3000) / 20.0 } + List(2000) { r.nextInt(0, 1000) / 1000.0 } +
            listOf(0.0, -0.0, 0.05, 0.15, 0.25, 9.95, 99.95, 1e-5, 1.5e-7, 123456789.125, 1e21, -1e-3)
        for (v in vals) for (d in 0..2) assertEquals(String.format(Locale.ROOT, "%.${d}f", v), formatFixed(v, d), "format($v, $d)")
    }
}
