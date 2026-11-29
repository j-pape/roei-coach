package nl.roeicoach.video

import nl.roeicoach.core.Stroke
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LoopLogicTest {
    private fun stroke(i: Int, c: Double, f: Double, n: Double) = Stroke(i, c, f, n, n - c, f - c, n - f, 60 / (n - c), 60 / (n - c))
    private val strokes = listOf(stroke(0, 1.0, 1.8, 3.0), stroke(1, 3.0, 3.9, 5.2), stroke(2, 5.2, 6.0, 7.5))

    @Test
    fun repeatStatesCycleOffAllStroke() {
        assertEquals(RepeatKind.All, RepeatKind.Off.next())
        assertEquals(RepeatKind.Stroke, RepeatKind.All.next())
        assertEquals(RepeatKind.Off, RepeatKind.Stroke.next())
    }

    @Test
    fun intervalIsCatchToNextCatchAndLastStrokeRunsToTheEnd() {
        assertEquals(1.0 to 3.0, LoopLogic.strokeInterval(strokes, 0, 10.0))
        assertEquals(3.0 to 5.2, LoopLogic.strokeInterval(strokes, 1, 10.0))
        assertEquals(5.2 to 10.0, LoopLogic.strokeInterval(strokes, 2, 10.0)) // laatste haal: tot het einde van de video
        assertNull(LoopLogic.strokeInterval(strokes, 3, 10.0))
        assertNull(LoopLogic.strokeInterval(emptyList(), 0, 10.0))
    }

    @Test
    fun jumpsBackToCatchAfterTheNextCatch() {
        assertNull(LoopLogic.loopTarget(RepeatKind.Stroke, 2.0, strokes, 0, 10.0))
        assertEquals(1.0, LoopLogic.loopTarget(RepeatKind.Stroke, 3.0, strokes, 0, 10.0)!!, 1e-9)
        assertEquals(1.0, LoopLogic.loopTarget(RepeatKind.Stroke, 2.98, strokes, 0, 10.0)!!, 1e-9) // binnen de marge van de grens
        assertEquals(5.2, LoopLogic.loopTarget(RepeatKind.Stroke, 10.0, strokes, 2, 10.0)!!, 1e-9)
    }

    @Test
    fun onlyInStrokeModeAndNotWhenTheCoachSeeksFarBefore() {
        assertNull(LoopLogic.loopTarget(RepeatKind.Off, 3.5, strokes, 0, 10.0))
        assertNull(LoopLogic.loopTarget(RepeatKind.All, 3.5, strokes, 0, 10.0))
        assertNull(LoopLogic.loopTarget(RepeatKind.Stroke, 3.5, strokes, null, 10.0))
        assertNull(LoopLogic.loopTarget(RepeatKind.Stroke, 0.2, strokes, 1, 10.0)) // ver vóór het begin van haal 2
    }

    @Test
    fun defaultStrokeIsPlayingThenNextThenLast() {
        assertEquals(1, LoopLogic.defaultStroke(strokes, 3.5))
        assertEquals(0, LoopLogic.defaultStroke(strokes, 0.2)) // vóór de eerste haal: de eerste
        assertEquals(2, LoopLogic.defaultStroke(strokes, 9.0)) // na de laatste: de laatste
        assertNull(LoopLogic.defaultStroke(emptyList(), 1.0))
    }
}
