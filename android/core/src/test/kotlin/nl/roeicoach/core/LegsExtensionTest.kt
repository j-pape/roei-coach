package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Gelijk aan lab/tests/legsExtension.test.ts: plateau-detectie, terugval, het afkappen van de benen en de aandelen. */
class LegsExtensionTest {
    private val fps = 30.0
    private val per = 2.5
    private val drive = 1.0
    private val amp = mapOf("legs" to 0.5, "trunk" to 0.3, "arms" to 0.2)

    private fun make(cycles: Int, reachOf: ((Double) -> Double?)?): Pair<SegmentSeries, List<Cycle>> {
        val n = Math.round(per * cycles * fps).toInt()
        val times = List(n) { it / fps }
        fun v(s: String, t: Double): Double {
            val u = t % per
            val a = amp.getValue(s)
            return if (u < drive) a * sin(PI * u / drive) else (-a * drive / (per - drive)) * sin(PI * (u - drive) / (per - drive))
        }
        val legs = times.map { v("legs", it) }; val trunk = times.map { v("trunk", it) }; val arms = times.map { v("arms", it) }
        val handle = times.indices.map { legs[it] + trunk[it] + arms[it] }
        val reach = if (reachOf == null) emptyList() else times.map { reachOf(it % per) }
        val cs = (0 until cycles - 1).map { Cycle(it * per, it * per + drive, (it + 1) * per) }
        return SegmentSeries(times, legs, trunk, arms, handle, 60.0, times.map { false }, reach) to cs
    }

    private val ramp: (Double) -> Double? = { u -> if (u <= 0.6) 1.0 + u else 1.6 + 0.005 * sin(40 * u) }

    @Test
    fun findsTheStartOfThePlateau() {
        val (s, _) = make(3, ramp)
        val e = legsExtension(s, per, per + drive)
        assertTrue(!e.uncertain)
        assertTrue(e.sec!! - per > 0.5 && e.sec!! - per < 0.62)
        val (late, _) = make(3) { u -> if (u <= 0.8) 1.0 + 0.75 * u else 1.6 }
        assertTrue(legsExtension(late, per, per + drive).sec!! - per > 0.7)
    }

    @Test
    fun fallsBackWithoutReliableAnkle() {
        for (f in listOf<((Double) -> Double?)?>(null, { u -> if (u < 0.1) 1.2 else null }, { _ -> 1.4 }, { u -> if (u <= 0.6) 1.4 + u else 2.0 })) {
            val e = legsExtension(make(3, f).first, per, per + drive)
            assertNull(e.sec); assertTrue(e.uncertain)
        }
    }

    @Test
    fun cutLegsZeroesFromExtensionAndKeepsTheRest() {
        val times = List(10) { it.toDouble() }
        val legs = listOf(0.0, 1.0, 2.0, 2.0, 2.0, 1.0, 0.5, -0.5, -1.0, -1.0)
        val none = cutLegs(times, legs, null, 4.0)
        assertEquals(legs, none.legs); assertTrue(none.rest.all { it == 0.0 })
        val c = cutLegs(times, legs, 2.0, 4.0)
        assertEquals(listOf(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, -0.5, -1.0, -1.0), c.legs)
        for (i in legs.indices) assertEquals(legs[i], c.legs[i]!! + c.rest[i]!!, 1e-12)
        assertEquals(legs.drop(6), cutLegs(times, legs, 2.0, 4.0, 6.0).legs.drop(6))
    }

    @Test
    fun kpisWithExtension() {
        val (s, cs) = make(4, ramp)
        val r = strokeKpis(s, cs[1])
        assertTrue(r.valid)
        val o = r.odiagram!!
        for (side in listOf(o.drive, o.recovery)) side.handle.indices.forEach { i ->
            val h = side.handle[i]
            if (h != null) assertEquals(h, side.legs[i]!! + side.trunk[i]!! + side.arms[i]!! + side.rest[i]!!, 1e-9)
        }
        assertTrue(o.drive.legs.drop(90).all { abs(it!!) < 1e-9 })
        val k = r.kpis
        assertEquals(100.0, k["shareLegs"]!! + k["shareTrunk"]!! + k["shareArms"]!!, 1e-9)
        assertTrue(k["shareLegs"]!! < 50 && k["restShare"]!! > 5 && k["legsExtPct"]!! in 50.0..65.0)
        val fb = strokeKpis(make(4, null).first, make(4, null).second[1]).kpis
        assertEquals(50.0, fb["shareLegs"]!!, 0.1)
        assertNull(fb["legsExtPct"]); assertEquals(0.0, fb["restShare"]!!, 1e-9)
    }
}
