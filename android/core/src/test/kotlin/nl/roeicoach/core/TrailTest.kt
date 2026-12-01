package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TrailTest {
    private val times = DoubleArray(300) { it / 30.0 }

    @Test
    fun alphaIsOneAtAgeZeroAndZeroAtOneStroke() {
        val w = TrailMath.window(times, 5.0, 2.0)
        val last = w.last()
        assertEquals(150, last.index)
        assertEquals(0.0, last.ageSec, 1e-12)
        assertEquals(1.0, last.alpha, 1e-12)
        // het oudste beeld is net jonger dan de haalduur: dekking klein maar > 0
        assertTrue(w.first().alpha > 0 && w.first().alpha < 0.02)
        for (s in w) assertEquals(1.0 - s.ageSec / 2.0, s.alpha, 1e-12)
    }

    @Test
    fun framesOlderThanOneStrokeAreDropped() {
        val w = TrailMath.window(times, 5.0, 2.0)
        assertTrue(w.all { it.ageSec < 2.0 })
        // 2,0 s = 60 beelden: leeftijd 2,0 (index 90) valt af, index 91 blijft
        assertEquals(91, w.first().index)
        assertEquals(60, w.size)
    }

    @Test
    fun windowIsRebuiltFromTimeSoSeekingGivesTheSameTrail() {
        val a = TrailMath.window(times, 4.0, 1.5).map { it.index }
        TrailMath.window(times, 8.0, 1.5)
        assertEquals(a, TrailMath.window(times, 4.0, 1.5).map { it.index })
    }

    @Test
    fun edgesGiveShortOrEmptyTrails() {
        assertTrue(TrailMath.window(times, -1.0, 2.0).isEmpty())
        assertEquals(1, TrailMath.window(times, 0.0, 2.0).size)
        assertTrue(TrailMath.window(times, 3.0, 0.0).isEmpty())
        assertEquals(300, TrailMath.window(times, 100.0, 1000.0).size.coerceAtMost(300).let { if (it == 300) 300 else it })
    }

    @Test
    fun durationIsTheCurrentStrokeElseSixtyOverSpm() {
        val cycles = listOf(Cycle(1.0, 1.8, 3.2), Cycle(3.2, 4.0, 5.2))
        assertEquals(2.2, TrailMath.durationAt(cycles, 2.0, 27.0), 1e-12)
        assertEquals(2.0, TrailMath.durationAt(cycles, 4.0, 27.0), 1e-12)
        assertEquals(60.0 / 27.0, TrailMath.durationAt(cycles, 9.0, 27.0), 1e-12)
        assertEquals(2.1, TrailMath.durationAt(cycles, 9.0, null), 1e-12)
        assertEquals(2.2, TrailMath.durationAt(emptyList(), 1.0, null), 1e-12)
    }
}
