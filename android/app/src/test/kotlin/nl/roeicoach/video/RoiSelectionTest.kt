package nl.roeicoach.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RoiSelectionTest {
    @Test
    fun startRoiHasLabSizeOn1080p() {
        val r = RoiSelection.initialRoiAt(0.5, 0.5, 1920, 1080)
        assertEquals(0.15, r.w, 1e-9) // 288 px
        assertEquals(0.2, r.h, 1e-9) // 216 px
        assertEquals(0.425, r.x, 1e-9)
        assertEquals(0.4, r.y, 1e-9)
    }

    @Test
    fun startRoiStaysInsideImage() {
        val r = RoiSelection.initialRoiAt(0.99, 0.01, 1920, 1080)
        assertEquals(1.0, r.x + r.w, 1e-9)
        assertEquals(0.0, r.y, 1e-9)
    }

    @Test
    fun startRoiPortrait() {
        val r = RoiSelection.initialRoiAt(0.5, 0.5, 1080, 1920)
        assertEquals(0.15 * 1920 / 1080, r.w, 1e-9)
        assertEquals(0.15 * 1920 * 0.75 / 1920, r.h, 1e-9)
    }

    @Test
    fun tapMapsThroughFitLetterbox() {
        // beeld 200x100 in vak 400x400: schaal 2, beeld 400x200 gecentreerd (top = 100)
        val c = RoiSelection.tapToImage(200f, 200f, 400f, 400f, 200, 100)
        assertNotNull(c)
        assertEquals(0.5, c!!.first, 1e-6); assertEquals(0.5, c.second, 1e-6)
        assertNull(RoiSelection.tapToImage(200f, 50f, 400f, 400f, 200, 100)) // in de balk boven het beeld
        val corner = RoiSelection.tapToImage(0f, 100f, 400f, 400f, 200, 100)!!
        assertEquals(0.0, corner.first, 1e-6); assertEquals(0.0, corner.second, 1e-6)
    }
}
