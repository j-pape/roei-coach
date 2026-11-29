package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TempoTest {
    private fun strokes(vararg catches: Double): List<Stroke> {
        val c = catches.map { StrokeEvent(it, 1.0) }
        val f = catches.dropLast(1).mapIndexed { i, t -> StrokeEvent((t + catches[i + 1]) / 2 - 0.3, 0.0) }
        return assembleStrokes(c, f, DEFAULT_PARAMS.strokes)
    }
    private val periods = listOf(PeriodEstimate(0.0, 2.5, 0.9), PeriodEstimate(30.0, 2.5, 0.9))

    @Test
    fun replacesDeviatingStrokesOnly() {
        val r = applyRobustTempo(strokes(0.0, 2.9, 5.4, 7.7, 10.3), periods, 3)
        assertEquals(listOf(true, false, true, false), r.map { it.tempoEstimated })
        assertEquals(24.0, r[0].spmRobust, 1e-9)
        assertEquals(60 / 2.6, r[3].spmRobust, 1e-9)
        assertEquals(60 / 2.9, r[0].spm, 1e-9)
    }

    @Test
    fun toleranceBoundary() {
        assertEquals(false, applyRobustTempo(strokes(0.0, 60 / (24 * 1.079)), periods, 3)[0].tempoEstimated)
        assertEquals(true, applyRobustTempo(strokes(0.0, 60 / (24 * 1.09)), periods, 3)[0].tempoEstimated)
    }

    @Test
    fun withoutPeriodsUnchangedAndRollingChainBreaks() {
        val s = strokes(0.0, 2.9, 5.4)
        assertTrue(applyRobustTempo(s, emptyList(), 3).all { !it.tempoEstimated && it.spmRobust == it.spm && it.rollingSpmRobust == it.rollingSpm })
        val gap = strokes(0.0, 2.5) + strokes(20.0, 22.5)
        assertEquals(24.0, applyRobustTempo(gap, periods, 3)[1].rollingSpmRobust, 1e-9)
    }
}
