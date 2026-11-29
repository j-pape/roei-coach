package nl.roeicoach.video

import nl.roeicoach.core.Landmark
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AutoPickTest {
    private fun c(x: Double, y: Double, t: Double) = AutoPick.Candidate(x, y, t)

    @Test
    fun oneLargePersonIsConfident() {
        val d = AutoPick.decide(listOf(c(0.6, 0.5, 0.08)))
        assertTrue(d is AutoPick.Decision.Confident)
        assertEquals(0.6, (d as AutoPick.Decision.Confident).x, 1e-9)
    }

    @Test
    fun askForTapWhenUnsure() {
        assertEquals(AutoPick.NeedsTapReason.NoPerson, (AutoPick.decide(emptyList()) as AutoPick.Decision.NeedsTap).reason)
        assertEquals(AutoPick.NeedsTapReason.Multiple, (AutoPick.decide(listOf(c(0.2, 0.5, 0.1), c(0.6, 0.5, 0.1))) as AutoPick.Decision.NeedsTap).reason)
        assertEquals(AutoPick.NeedsTapReason.Small, (AutoPick.decide(listOf(c(0.6, 0.5, 0.03))) as AutoPick.Decision.NeedsTap).reason)
    }

    private fun pose(cx: Double, cy: Double): List<Landmark> {
        // schouders boven, heupen onder het midden (cy), allemaal zichtbaar
        val l = MutableList(33) { Landmark(cx, cy, 0.0, 0.0) }
        l[11] = Landmark(cx, cy - 0.05, 0.0, 1.0); l[12] = Landmark(cx, cy - 0.05, 0.0, 1.0)
        l[23] = Landmark(cx, cy + 0.05, 0.0, 1.0); l[24] = Landmark(cx, cy + 0.05, 0.0, 1.0)
        return l
    }

    /** Ploeg: twee personen in de uitsnede; de persoon bij de vorige positie wint, ook al is de ander dichter bij het midden van het beeld of groter. */
    @Test
    fun nearestToPreviousPositionNotLargest() {
        val persons = listOf(pose(0.40, 0.5), pose(0.52, 0.5))
        assertEquals(1, PersonPick.nearest(persons, 0.53, 0.5, 1920.0, 1080.0))
        assertEquals(0, PersonPick.nearest(persons, 0.38, 0.5, 1920.0, 1080.0))
        assertEquals(-1, PersonPick.nearest(persons, 0.9, 0.5, 1920.0, 1080.0, maxDistPx = 100.0))
        assertEquals(-1, PersonPick.nearest(emptyList(), 0.5, 0.5, 1920.0, 1080.0))
    }

    @Test
    fun firstIndexAtOrAfter() {
        assertEquals(0, FrameRaster.firstIndexAtOrAfter(0.0, 30.0))
        assertEquals(30, FrameRaster.firstIndexAtOrAfter(1.0, 30.0))
        assertEquals(31, FrameRaster.firstIndexAtOrAfter(1.01, 30.0))
        val m = RasterMapper(30.0, 100, 30)
        assertEquals(30 until 31, m.indicesBefore(1.0 + 1 / 30.0))
    }
}
