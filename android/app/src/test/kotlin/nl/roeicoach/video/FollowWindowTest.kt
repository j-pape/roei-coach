package nl.roeicoach.video

import nl.roeicoach.core.Roi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FollowWindowTest {
    @Test
    fun windowCentreMapsToContainerCentre() {
        // venster 0,4 x 0,3 van een 1920x1080-beeld (768 x 324 px = 16:6,75), midden (0,5, 0,5); container 800 x 450
        val win = Roi(0.3, 0.35, 0.4, 0.3)
        val xf = CoverTransform.of(win, 1920.0, 1080.0, 800.0, 450.0)
        assertEquals(400.0, xf.x(0.5), 1e-9)
        assertEquals(225.0, xf.y(0.5), 1e-9)
        // dekkend: het venster vult de container minstens in beide richtingen
        assertTrue((win.w * xf.fullW) >= 800.0 - 1e-9)
        assertTrue((win.h * xf.fullH) >= 450.0 - 1e-9)
        // geen vervorming: dezelfde schaal in x en y
        assertEquals(xf.fullW / 1920.0, xf.fullH / 1080.0, 1e-12)
    }

    @Test
    fun videoNeverShiftedBeyondItsEdges() {
        // een venster dat deels buiten het beeld valt (x < 0): het beeld wordt niet verder dan de rand verschoven
        val xf = CoverTransform.of(Roi(-0.1, -0.1, 0.4, 0.3), 1920.0, 1080.0, 800.0, 450.0)
        assertEquals(0.0, xf.offX, 1e-9)
        assertEquals(0.0, xf.offY, 1e-9)
        val x2 = CoverTransform.of(Roi(0.8, 0.9, 0.4, 0.3), 1920.0, 1080.0, 800.0, 450.0)
        assertEquals(800.0 - x2.fullW, x2.offX, 1e-9) // rechteronderrand van het beeld sluit aan op de container
        assertEquals(450.0 - x2.fullH, x2.offY, 1e-9)
        // vensters binnen het beeld: het beeld bedekt de container altijd
        for (w in listOf(Roi(0.0, 0.0, 0.4, 0.3), Roi(0.6, 0.7, 0.4, 0.3), Roi(0.3, 0.3, 0.2, 0.2))) {
            val t = CoverTransform.of(w, 1920.0, 1080.0, 800.0, 450.0)
            assertTrue(t.offX <= 1e-9 && t.offX + t.fullW >= 800.0 - 1e-9)
            assertTrue(t.offY <= 1e-9 && t.offY + t.fullH >= 450.0 - 1e-9)
        }
    }

    @Test
    fun lerpAndFraction() {
        val a = Roi(0.2, 0.2, 0.4, 0.3)
        val b = Roi(0.4, 0.3, 0.4, 0.3)
        val m = FollowWindow.lerp(a, b, 0.5)
        assertEquals(0.3, m.x, 1e-12); assertEquals(0.25, m.y, 1e-12)
        assertEquals(0.25, FollowWindow.fraction(1.025, 1.0, 1.1), 1e-9)
        assertEquals(0.0, FollowWindow.fraction(0.9, 1.0, 1.1), 1e-12)
        assertEquals(0.0, FollowWindow.fraction(1.0, 1.0, 1.0), 1e-12)
    }
}
