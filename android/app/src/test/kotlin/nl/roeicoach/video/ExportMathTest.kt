package nl.roeicoach.video

import nl.roeicoach.core.Roi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer

class ExportMathTest {
    @Test
    fun coverRoiHasFixedAspectContainsWindowAndStaysInsideTheFrame() {
        val vw = 1920.0; val vh = 1080.0
        for (win in listOf(Roi(0.4, 0.4, 0.3, 0.3), Roi(0.0, 0.0, 0.2, 0.2), Roi(0.85, 0.8, 0.15, 0.2), Roi(0.1, 0.1, 0.8, 0.2))) {
            val r = FollowWindow.coverRoi(win, vw, vh, 16.0 / 9.0)
            assertEquals(16.0 / 9.0, (r.w * vw) / (r.h * vh), 1e-9)
            assertTrue(r.x >= -1e-12 && r.y >= -1e-12 && r.x + r.w <= 1 + 1e-9 && r.y + r.h <= 1 + 1e-9, "within the frame: $r")
            // contains the window (unless the window itself is larger than the frame allows)
            if (win.w * vw <= vw && win.h * vh <= vh) {
                assertTrue(r.x <= win.x + 1e-9 && r.y <= win.y + 1e-9 && r.x + r.w >= win.x + win.w - 1e-9 && r.y + r.h >= win.y + win.h - 1e-9, "contains $win: $r")
            }
        }
    }

    @Test
    fun argbToYuvPureColours() {
        val w = 4; val h = 2
        fun yuv(argb: Int): Triple<Int, Int, Int> {
            val y = ByteBuffer.allocate(w * h); val u = ByteBuffer.allocate(2); val v = ByteBuffer.allocate(2)
            ArgbToYuv.fill(IntArray(w * h) { argb }, w, h, y, w, 1, u, 2, 1, v, 2, 1)
            return Triple(y.get(0).toInt() and 0xFF, u.get(0).toInt() and 0xFF, v.get(0).toInt() and 0xFF)
        }
        val white = yuv(0xFFFFFFFF.toInt()); assertEquals(235.0, white.first.toDouble(), 1.0); assertEquals(128.0, white.second.toDouble(), 1.0); assertEquals(128.0, white.third.toDouble(), 1.0)
        val black = yuv(0xFF000000.toInt()); assertEquals(16.0, black.first.toDouble(), 1.0); assertEquals(128.0, black.second.toDouble(), 1.0)
        val red = yuv(0xFFFF0000.toInt()); assertEquals(63.0, red.first.toDouble(), 2.0); assertEquals(102.0, red.second.toDouble(), 2.0); assertEquals(240.0, red.third.toDouble(), 2.0)
    }
}
