package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Spiegel van lab/tests/odiagram.test.ts: keerpunten van het handvat, benen uit de kniehoek en de keuze van de beste halen. */
class OdiagramTurnTest {
    private val fps = 30
    private val dr = 1.0
    private val rc = 1.5
    private val per = dr + rc

    private fun synth(cycles: Int): Pair<SegmentSeries, List<Cycle>> {
        val n = Math.round(per * cycles * fps).toInt()
        val times = List(n) { it.toDouble() / fps }
        fun v(t: Double): Double { val u = t % per; return if (u < dr) sin(PI * u / dr) else -dr / rc * sin(PI * (u - dr) / rc) }
        val handle = times.map { v(it) }
        fun part(f: Double) = handle.map { it * f }
        val cs = (0 until cycles - 1).map { Cycle(it * per, it * per + dr, (it + 1) * per) }
        return SegmentSeries(times, part(0.5), part(0.3), part(0.2), handle, 60.0, times.map { false }) to cs
    }

    private fun shifted(c: Cycle, s: Double) = Cycle(c.catchSec + s, c.finishSec + s, c.nextCatchSec + s)

    @Test
    fun turningPointsFoundForShiftedWindows() {
        val (series, cycles) = synth(5)
        val cy = cycles[2]
        for (shift in listOf(-0.3, -0.15, 0.0, 0.2, 0.35)) {
            val t = turningCycle(series, shifted(cy, shift))
            assertNotNull(t)
            assertTrue(abs(t!!.catchSec - cy.catchSec) < 0.04)
            assertTrue(abs(t.finishSec - cy.finishSec) < 0.04)
            assertTrue(abs(t.nextCatchSec - cy.nextCatchSec) < 0.04)
        }
    }

    @Test
    fun odiagramClosesAtZeroEvenWithShiftedWindow() {
        val (series, cycles) = synth(5)
        val late = shifted(cycles[2], 0.3)
        assertTrue(strokeKpis(series, late).odiagram!!.drive.handle[0]!! > 0.5)
        val turn = strokeOdiagram(series, late)
        assertTrue(turn.result.valid)
        val h = turn.result.odiagram!!.drive.handle
        assertTrue(abs(h[0]!!) < 0.1)
        assertTrue(abs(h[100]!!) < 0.1)
    }

    @Test
    fun noTurningPointAtWindowEdgeOrOutsideData() {
        val (series, cycles) = synth(5)
        assertNull(turningCycle(series, shifted(cycles[2], 0.6)))
        assertNull(turningCycle(series, cycles[0]))
        assertEquals(KpiInvalidReason.Turning, strokeOdiagram(series, cycles[0]).result.reason)
    }

    @Test
    fun timeKpisOnCalibratedWindowHandleKpisOnTurningPoints() {
        val (series, cycles) = synth(5)
        val cy = cycles[2]
        val cal = Cycle(cy.catchSec + 0.2, cy.finishSec + 0.1, cy.nextCatchSec + 0.2)
        val r = strokeOdiagram(series, cal).result
        assertTrue(r.valid)
        assertEquals(0.9, r.kpis["driveSec"]!!, 1e-9)
        assertEquals(1.6, r.kpis["recoverSec"]!!, 1e-9)
        assertEquals(24.0, r.kpis["spm"]!!, 1e-9)
        assertEquals(1.6 / 0.9 * 100, r.kpis["rhythm"]!!, 1e-9)
        assertEquals(2 * dr / PI, r.kpis["length"]!!, 0.1)
    }

    // ---- selectie ----
    private fun prof(scale: Double) = List(101) { scale * sin(PI * it / 100) }
    private fun cand(i: Int, scale: Double = 1.0, dur: Double = 0.9, len: Double = 2.5, el: Boolean = true) = StrokeCandidate(i, el, prof(scale), dur, len)

    @Test
    fun picksFiveMostConsistent() {
        val list = listOf(cand(0, 1.6), cand(1), cand(2, 1.02), cand(3, dur = 1.5), cand(4, 0.98), cand(5, len = 1.2), cand(6, 1.01), cand(7, 0.99))
        val s = selectStrokes(list)
        assertEquals(listOf(1, 2, 4, 6, 7), s.indices)
        assertTrue(s.auto)
        assertEquals(8, s.eligibleIndices.size)
    }

    @Test
    fun skipsIneligibleAndTakesFewerWhenFewer() {
        assertEquals(listOf(1, 2), selectStrokes(listOf(cand(0, el = false), cand(1), cand(2), cand(3, el = false))).indices)
        assertTrue(selectStrokes(emptyList()).indices.isEmpty())
    }

    @Test
    fun manualSelectionOnlyEligible() {
        val list = List(7) { cand(it, 1 + 0.01 * it) } + cand(7, el = false)
        val s = selectStrokes(list, listOf(6, 5, 7, 99, 6))
        assertEquals(listOf(5, 6), s.indices)
        assertFalse(s.auto)
        assertEquals(5, s.autoIndices.size)
        assertTrue(selectStrokes(list, emptyList()).indices.isEmpty())
    }

    @Test
    fun tieGoesToLowestIndex() {
        assertEquals(listOf(0, 1, 2, 3, 4), selectStrokes(List(8) { cand(it) }).indices)
    }
}
