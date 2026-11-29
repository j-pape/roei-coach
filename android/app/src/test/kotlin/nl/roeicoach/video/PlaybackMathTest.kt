package nl.roeicoach.video

import nl.roeicoach.core.Stroke
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlaybackMathTest {
    private fun stroke(i: Int, c: Double, f: Double, n: Double) = Stroke(i, c, f, n, n - c, f - c, n - f, 60 / (n - c), 60 / (n - c))
    private val strokes = listOf(stroke(0, 1.0, 1.8, 3.0), stroke(1, 3.0, 3.9, 5.2))

    @Test
    fun strokeAtIsHalfOpen() {
        assertNull(PlaybackMath.strokeAt(strokes, 0.5))
        assertEquals(0, PlaybackMath.strokeAt(strokes, 1.0)!!.index)
        assertEquals(0, PlaybackMath.strokeAt(strokes, 2.999)!!.index)
        assertEquals(1, PlaybackMath.strokeAt(strokes, 3.0)!!.index)
        assertNull(PlaybackMath.strokeAt(strokes, 5.2))
    }

    @Test
    fun flashFadesAndPicksLatestEvent() {
        val catches = listOf(1.0, 3.0)
        val finishes = listOf(1.8, 3.9)
        val f0 = PlaybackMath.flashAt(catches, finishes, 1.0)!!
        assertEquals(PlaybackMath.EventKind.Catch, f0.kind)
        assertEquals(1f, f0.strength, 1e-6f)
        val f1 = PlaybackMath.flashAt(catches, finishes, 1.15)!!
        assertEquals(0.5f, f1.strength, 1e-5f)
        assertNull(PlaybackMath.flashAt(catches, finishes, 1.5))
        val f2 = PlaybackMath.flashAt(catches, finishes, 1.85)!!
        assertEquals(PlaybackMath.EventKind.Finish, f2.kind)
        assertNotNull(PlaybackMath.flashAt(catches, finishes, 3.1))
        assertNull(PlaybackMath.flashAt(emptyList(), emptyList(), 2.0))
        assertNull(PlaybackMath.flashAt(catches, finishes, 0.5))
    }
}
