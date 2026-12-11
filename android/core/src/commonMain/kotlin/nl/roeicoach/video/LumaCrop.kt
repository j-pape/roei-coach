package nl.roeicoach.video

/**
 * Cuts a rectangle out of the Y plane (luma) of a decoded frame, 1:1 (no scaling), in the displayed image (after rotation).
 * The hull tracker (core/Hull.kt) works on grayscale: the luma already is that, no colour conversion is needed.
 */
object LumaCrop {
    /**
     * `x0,y0,x1,y1` in pixels of the displayed image (x1/y1 exclusive), clamped to that image. Writes row by row to `out`
     * (at least (x1-x0)*(y1-y0) long). `rotation` = the rotation applied when displaying (0/90/180/270).
     */
    fun crop(f: YuvFrame, rotation: Int, x0: Int, y0: Int, x1: Int, y1: Int, out: ByteArray) {
        val w = x1 - x0
        val h = y1 - y0
        val ys = f.yRowStride
        val yp = f.yPixelStride
        val rot = ((rotation % 360) + 360) % 360
        val src = f.y
        when (rot) {
            0 -> for (dy in 0 until h) {
                val row = (f.cropTop + y0 + dy) * ys + (f.cropLeft + x0) * yp
                if (yp == 1) src.copyInto(out, dy * w, row, row + w) else for (dx in 0 until w) out[dy * w + dx] = src[row + dx * yp]
            }
            180 -> for (dy in 0 until h) for (dx in 0 until w) {
                out[dy * w + dx] = src[(f.cropTop + f.height - 1 - (y0 + dy)) * ys + (f.cropLeft + f.width - 1 - (x0 + dx)) * yp]
            }
            90 -> for (dy in 0 until h) for (dx in 0 until w) {
                // displayed (X, Y) = source (Y, srcH - 1 - X)
                out[dy * w + dx] = src[(f.cropTop + f.height - 1 - (x0 + dx)) * ys + (f.cropLeft + (y0 + dy)) * yp]
            }
            else -> for (dy in 0 until h) for (dx in 0 until w) {
                // 270: displayed (X, Y) = source (srcW - 1 - Y, X)
                out[dy * w + dx] = src[(f.cropTop + (x0 + dx)) * ys + (f.cropLeft + f.width - 1 - (y0 + dy)) * yp]
            }
        }
    }
}
