package nl.roeicoach.video

import nl.roeicoach.core.Roi
import kotlin.test.assertEquals
import kotlin.test.Test

class CropTransformTest {
    private fun close(a: Pair<Double, Double>, x: Double, y: Double) {
        assertEquals(x, a.first, 1e-12)
        assertEquals(y, a.second, 1e-12)
    }

    @Test
    fun displaySizeSwapsForQuarterTurns() {
        assertEquals(1920, CropTransform.displayWidth(1920, 1080, 0))
        assertEquals(1080, CropTransform.displayWidth(1920, 1080, 90))
        assertEquals(1920, CropTransform.displayHeight(1920, 1080, 270))
        assertEquals(1080, CropTransform.displayHeight(1920, 1080, 180))
    }

    /** Corner points: at 90 degrees clockwise the top left of the source ends up top right in the displayed image. */
    @Test
    fun cornersRoundTrip() {
        close(CropTransform.displayToSource(1.0, 0.0, 90), 0.0, 0.0)
        close(CropTransform.displayToSource(1.0, 1.0, 90), 1.0, 0.0)
        close(CropTransform.displayToSource(0.0, 1.0, 270), 0.0, 0.0)
        close(CropTransform.displayToSource(0.0, 0.0, 180), 1.0, 1.0)
        close(CropTransform.displayToSource(0.25, 0.75, 0), 0.25, 0.75)
    }

    @Test
    fun sourceRectUnrotatedIsPixels() {
        val r = CropTransform.sourceRect(Roi(0.5, 0.25, 0.1, 0.2), 1920, 1080, 0)
        assertArrayClose(doubleArrayOf(960.0, 270.0, 1152.0, 486.0), r, 1e-9)
    }

    /** A frame top right in a portrait image (source 1920x1080 landscape, 90 degrees) lies top left in the source. */
    @Test
    fun sourceRectRotated90() {
        val r = CropTransform.sourceRect(Roi(0.8, 0.0, 0.2, 0.1), 1920, 1080, 90)
        // displayed 1080 x 1920; the source is (x, y) = (v, 1-u): x 0..0.1, y 0..0.2
        assertArrayClose(doubleArrayOf(0.0, 0.0, 0.1 * 1920, 0.2 * 1080), r, 1e-9)
    }
}

private fun assertArrayClose(expected: DoubleArray, actual: DoubleArray, tol: Double) {
    assertEquals(expected.size, actual.size)
    for (i in expected.indices) assertEquals(expected[i], actual[i], tol)
}
