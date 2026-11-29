package nl.roeicoach.video

/**
 * Knipt een rechthoek uit het Y-vlak (luma) van een gedecodeerd frame, 1:1 (zonder schalen), in het getoonde beeld (na rotatie).
 * De romp-volger (core/Hull.kt) werkt op grijswaarden: de luma is dat al, er is geen kleurconversie nodig.
 */
object LumaCrop {
    /**
     * `x0,y0,x1,y1` in pixels van het getoonde beeld (x1/y1 exclusief), begrensd op dat beeld. Schrijft rij voor rij naar `out`
     * (minstens (x1-x0)*(y1-y0) lang). `rotation` = de rotatie die bij het tonen wordt toegepast (0/90/180/270).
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
                if (yp == 1) System.arraycopy(src, row, out, dy * w, w) else for (dx in 0 until w) out[dy * w + dx] = src[row + dx * yp]
            }
            180 -> for (dy in 0 until h) for (dx in 0 until w) {
                out[dy * w + dx] = src[(f.cropTop + f.height - 1 - (y0 + dy)) * ys + (f.cropLeft + f.width - 1 - (x0 + dx)) * yp]
            }
            90 -> for (dy in 0 until h) for (dx in 0 until w) {
                // getoond (X, Y) = bron (Y, srcH - 1 - X)
                out[dy * w + dx] = src[(f.cropTop + f.height - 1 - (x0 + dx)) * ys + (f.cropLeft + (y0 + dy)) * yp]
            }
            else -> for (dy in 0 until h) for (dx in 0 until w) {
                // 270: getoond (X, Y) = bron (srcW - 1 - Y, X)
                out[dy * w + dx] = src[(f.cropTop + (x0 + dx)) * ys + (f.cropLeft + f.width - 1 - (y0 + dy)) * yp]
            }
        }
    }
}
