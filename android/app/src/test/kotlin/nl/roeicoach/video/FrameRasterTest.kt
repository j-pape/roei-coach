package nl.roeicoach.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FrameRasterTest {
    @Test
    fun frameCount() {
        assertEquals(767, FrameRaster.frameCount(25.580311, 30.0))
        assertEquals(30, FrameRaster.frameCount(1.0, 30.0)) // 30.000000000004 mag niet naar 29 afronden
        assertEquals(0, FrameRaster.frameCount(0.0, 30.0))
    }

    @Test
    fun frameIndexAtIsLastFrameNotAfterT() {
        val pts = doubleArrayOf(0.0, 0.1, 0.2, 0.3)
        assertEquals(0, FrameRaster.frameIndexAt(pts, -1.0))
        assertEquals(0, FrameRaster.frameIndexAt(pts, 0.05))
        assertEquals(1, FrameRaster.frameIndexAt(pts, 0.1))
        assertEquals(2, FrameRaster.frameIndexAt(pts, 0.299))
        assertEquals(3, FrameRaster.frameIndexAt(pts, 99.0))
        assertEquals(-1, FrameRaster.frameIndexAt(doubleArrayOf(), 1.0))
    }

    /** Bronframes precies op het raster (30 fps): rasterframe i hoort bij bronframe i, geen duplicaten of gaten. */
    @Test
    fun mapperExactGrid() {
        val fps = 30.0
        val n = 10
        val m = RasterMapper(fps, n)
        val assigned = IntArray(n) { -1 }
        for (k in 0 until n) {
            if (k > 0) for (i in m.indicesBefore(k / fps)) assigned[i] = k - 1
        }
        for (i in m.remaining()) assigned[i] = n - 1
        assertEquals((0 until n).toList(), assigned.toList())
    }

    /** Variabele framerate (29,92 fps bron, 30 fps raster): af en toe hoort een bronframe bij twee rasterframes of wordt er een overgeslagen. */
    @Test
    fun mapperVariableFrameRate() {
        val fps = 30.0
        val srcFps = 29.0
        val n = 29
        val pts = DoubleArray(n) { it / srcFps }
        val count = FrameRaster.frameCount(n / srcFps, fps)
        val m = RasterMapper(fps, count)
        val assigned = IntArray(count) { -1 }
        for (k in 1 until n) for (i in m.indicesBefore(pts[k])) assigned[i] = k - 1
        for (i in m.remaining()) assigned[i] = n - 1
        // elk rasterframe een bronframe, niet aflopend, en het bronframe is nooit later dan het raster (+ marge)
        for (i in 0 until count) {
            assertEquals(true, assigned[i] >= 0)
            assertEquals(true, pts[assigned[i]] <= i / fps + FrameRaster.SEEK_EPSILON_SEC + 1e-9)
            if (i > 0) assertEquals(true, assigned[i] >= assigned[i - 1])
        }
        // 30 rasterframes op 29 bronframes: precies één bronframe wordt dubbel getoond
        assertEquals(1, assigned.toList().groupBy { it }.count { it.value.size == 2 })
    }

    /** Het eerste frame begint iets na 0 (pts 0,0117): rasterframes ervoor worden aan het eerste frame gekoppeld. */
    @Test
    fun mapperStartOffset() {
        val m = RasterMapper(30.0, 5)
        val pts = doubleArrayOf(0.0117, 0.045, 0.078, 0.111, 0.144)
        val assigned = IntArray(5) { -1 }
        for (k in 1 until 5) for (i in m.indicesBefore(pts[k])) assigned[i] = k - 1
        for (i in m.remaining()) assigned[i] = 4
        assertEquals(listOf(0, 0, 1, 2, 3), assigned.toList().let { listOf(it[0], it[1], it[2], it[3], it[4]) }.let { it })
    }
}
