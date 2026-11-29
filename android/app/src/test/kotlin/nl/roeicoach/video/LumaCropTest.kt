package nl.roeicoach.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.math.roundToInt

class LumaCropTest {
    private val sw = 40
    private val sh = 24
    private fun frame(rowStride: Int = sw, pixelStride: Int = 1, cropLeft: Int = 0, cropTop: Int = 0): YuvFrame {
        val y = ByteArray((sh + cropTop) * rowStride + (sw + cropLeft) * pixelStride)
        for (j in 0 until sh) for (i in 0 until sw) y[(cropTop + j) * rowStride + (cropLeft + i) * pixelStride] = ((i + 7 * j) % 251).toByte()
        return YuvFrame(sw, sh, cropLeft, cropTop, y, rowStride, pixelStride, ByteArray(0), 0, 1, ByteArray(0), 0, 1, true, false)
    }

    private fun src(i: Int, j: Int) = ((i + 7 * j) % 251)

    @Test
    fun matchesTheDisplayTransformForAllRotations() {
        for (rot in listOf(0, 90, 180, 270)) {
            val dw = CropTransform.displayWidth(sw, sh, rot)
            val dh = CropTransform.displayHeight(sw, sh, rot)
            val x0 = 3; val y0 = 2; val x1 = dw - 4; val y1 = dh - 3
            val out = ByteArray((x1 - x0) * (y1 - y0))
            LumaCrop.crop(frame(), rot, x0, y0, x1, y1, out)
            for (dy in 0 until y1 - y0) for (dx in 0 until x1 - x0) {
                val (nx, ny) = CropTransform.displayToSource((x0 + dx + 0.5) / dw, (y0 + dy + 0.5) / dh, rot)
                val ex = (nx * sw - 0.5).roundToInt()
                val ey = (ny * sh - 0.5).roundToInt()
                assertEquals(src(ex, ey), out[dy * (x1 - x0) + dx].toInt() and 0xFF, "rot $rot ($dx,$dy)")
            }
        }
    }

    @Test
    fun honoursStridesAndCropOffsets() {
        val out = ByteArray(10 * 6)
        LumaCrop.crop(frame(rowStride = sw + 16, pixelStride = 2, cropLeft = 4, cropTop = 2), 0, 5, 3, 15, 9, out)
        for (dy in 0 until 6) for (dx in 0 until 10) assertEquals(src(5 + dx, 3 + dy), out[dy * 10 + dx].toInt() and 0xFF)
    }
}
