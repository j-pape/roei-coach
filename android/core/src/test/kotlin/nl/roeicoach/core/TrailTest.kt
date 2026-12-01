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

    @Test
    fun cropRoundTripIsExact() {
        val c = Roi(0.2, 0.3, 0.4, 0.25)
        val p = TrailMath.recordInCrop(0.35, 0.4, c)
        assertEquals(0.375, p.u, 1e-12)
        assertEquals(0.4, p.v, 1e-12)
        val q = TrailMath.renderViaCrop(p, c)
        assertEquals(0.35, q.x(), 1e-12); assertEquals(0.4, q.y(), 1e-12)
    }

    private fun TrailMath.CropPoint.x() = u
    private fun TrailMath.CropPoint.y() = v

    @Test
    fun syntheticPanAndZoomGivesStationaryTrailInCropSpace() {
        // roeier vast in kaderruimte (0.6, 0.5); het kader pant en zoomt (schaal 0.4 -> 0.3), dus de roeier beweegt door het beeld
        val u0 = 0.6; val v0 = 0.5
        fun crop(k: Int) = Roi(0.10 + 0.01 * k, 0.20 + 0.002 * k, 0.40 - 0.002 * k, 0.30 - 0.0015 * k)
        val now = crop(40)
        for (k in 0..39) {
            val rec = crop(k)
            // positie van de roeier in het beeld van frame k
            val ix = rec.x + u0 * rec.w; val iy = rec.y + v0 * rec.h
            val a = TrailMath.anchor(ix, iy, rec, now)
            // op het huidige kader staat het punt op dezelfde plek in kaderruimte
            assertEquals(u0, (a.u - now.x) / now.w, 1e-12)
            assertEquals(v0, (a.v - now.y) / now.h, 1e-12)
            // zonder verankering zou het spoor wegsmeren
            if (k < 39) assertTrue(kotlin.math.abs(ix - (now.x + u0 * now.w)) > 1e-3)
        }
    }

    @Test
    fun anchorWithoutCropIsIdentity() {
        val a = TrailMath.anchor(0.3, 0.7, null, Roi(0.0, 0.0, 1.0, 1.0))
        assertEquals(0.3, a.u, 0.0); assertEquals(0.7, a.v, 0.0)
        val b = TrailMath.anchor(0.3, 0.7, Roi(0.0, 0.0, 0.5, 0.5), null)
        assertEquals(0.3, b.u, 0.0); assertEquals(0.7, b.v, 0.0)
    }
}
