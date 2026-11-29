package nl.roeicoach.video

import nl.roeicoach.core.Roi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class YuvCropTest {
    /** Frame 8x4 met neutrale chroma en luma = 16 + 10 * x (beperkt bereik). */
    private fun frame(w: Int = 8, h: Int = 4, rowStride: Int = 8, bt709: Boolean = false): YuvFrame {
        val y = ByteArray(rowStride * h)
        for (r in 0 until h) for (c in 0 until w) y[r * rowStride + c] = (16 + 10 * c).toByte()
        val cw = (w + 1) / 2
        val ch = (h + 1) / 2
        val u = ByteArray(cw * ch) { 128.toByte() }
        val v = ByteArray(cw * ch) { 128.toByte() }
        return YuvFrame(w, h, 0, 0, y, rowStride, 1, u, cw, 1, v, cw, 1, bt709, false)
    }

    @Test
    fun greyRampKeepsLumaOrdering() {
        val out = IntArray(8 * 4)
        YuvCrop.cropToArgb(frame(), Roi(0.0, 0.0, 1.0, 1.0), 0, 8, 4, out)
        val px = IntArray(8) { out[it] and 0xFF }
        for (i in 1 until 8) assertEquals(true, px[i] > px[i - 1], "luma moet oplopen: ${px.toList()}")
        // neutrale chroma = grijs: r == g == b
        for (p in out) {
            assertEquals((p shr 16) and 0xFF, (p shr 8) and 0xFF)
            assertEquals((p shr 8) and 0xFF, p and 0xFF)
        }
    }

    @Test
    fun cropSelectsRegion() {
        val out = IntArray(2 * 2)
        // rechterhelft: luma 56..86; linkerhelft: 16..46
        YuvCrop.cropToArgb(frame(), Roi(0.5, 0.0, 0.5, 1.0), 0, 2, 2, out)
        val left = IntArray(4)
        YuvCrop.cropToArgb(frame(), Roi(0.0, 0.0, 0.5, 1.0), 0, 2, 2, left)
        assertEquals(true, (out[0] and 0xFF) > (left[1] and 0xFF))
    }

    @Test
    fun rowStrideLargerThanWidthIsRespected() {
        val a = IntArray(8 * 4)
        val b = IntArray(8 * 4)
        YuvCrop.cropToArgb(frame(rowStride = 8), Roi(0.0, 0.0, 1.0, 1.0), 0, 8, 4, a)
        YuvCrop.cropToArgb(frame(rowStride = 16), Roi(0.0, 0.0, 1.0, 1.0), 0, 8, 4, b)
        assertEquals(a.toList(), b.toList())
    }

    @Test
    fun rotation90MapsRampToVertical() {
        // bron 8x4 met oplopende luma naar rechts; 90 graden kloksgewijs: links in de bron wordt bovenin het getoonde beeld
        // (bron links = x 0 -> getoond y = 0 ... klopt met displayToSource: sx = v, dus getoonde v loopt mee met de luma)
        val out = IntArray(4 * 8)
        YuvCrop.cropToArgb(frame(), Roi(0.0, 0.0, 1.0, 1.0), 90, 4, 8, out)
        val col = IntArray(8) { out[it * 4] and 0xFF }
        for (i in 1 until 8) assertEquals(true, col[i] > col[i - 1], "luma moet naar beneden oplopen: ${col.toList()}")
    }

    /** Pariteit van de snelle crop met het referentie-algoritme op een gestructureerd frame, voor alle rotaties, op-/neerschalen en beide kleurmatrices. */
    @Test
    fun fastCropMatchesReference() {
        val w = 64; val h = 48
        val rnd = java.util.Random(7)
        val yb = ByteArray(w * h) { (16 + rnd.nextInt(220)).toByte() }
        // zachte structuur i.p.v. ruis, zodat bilineair zinvol is
        for (r in 0 until h) for (c in 0 until w) yb[r * w + c] = (16 + ((c * 3 + r * 2) % 200)).toByte()
        val cwid = w / 2; val chei = h / 2
        // zachte chroma (zoals echte beelden): de snelle versie gebruikt de dichtstbijzijnde chroma-sample
        val ub = ByteArray(cwid * chei) { (100 + (it % cwid) + (it / cwid)).toByte() }
        val vb = ByteArray(cwid * chei) { (120 + (it % cwid) / 2 - (it / cwid) / 2).toByte() }
        for (bt709 in listOf(false, true)) for (full in listOf(false, true)) {
            val f = YuvFrame(w, h, 0, 0, yb, w, 1, ub, cwid, 1, vb, cwid, 1, bt709, full)
            for (rot in listOf(0, 90, 180, 270)) for ((roi, ow, oh) in listOf(
                Triple(Roi(0.2, 0.3, 0.4, 0.3), 80, 60), Triple(Roi(0.0, 0.0, 1.0, 1.0), 20, 15), Triple(Roi(0.1, 0.1, 0.7, 0.8), 48, 64),
            )) {
                val a = IntArray(ow * oh); val b = IntArray(ow * oh)
                YuvCrop.cropToArgbReference(f, roi, rot, ow, oh, a)
                YuvCrop.cropToArgb(f, roi, rot, ow, oh, b)
                var maxd = 0
                for (i in a.indices) for (sh in intArrayOf(0, 8, 16)) maxd = maxOf(maxd, Math.abs(((a[i] shr sh) and 0xFF) - ((b[i] shr sh) and 0xFF)))
                assertEquals(true, maxd <= 12, "rot $rot bt709=$bt709 full=$full roi=$roi: max verschil $maxd")
            }
        }
    }

    @Test
    fun colourConversion() {
        val o = DoubleArray(3)
        YuvCrop.yuvToRgb(235.0, 128.0, 128.0, false, false, o)
        assertEquals(255.0, o[0], 0.01); assertEquals(255.0, o[1], 0.01); assertEquals(255.0, o[2], 0.01)
        YuvCrop.yuvToRgb(16.0, 128.0, 128.0, true, false, o)
        assertEquals(0.0, o[0], 0.01)
        // BT.601 rood: Y 81, U 90, V 240 (beperkt bereik)
        YuvCrop.yuvToRgb(81.0, 90.0, 240.0, false, false, o)
        assertEquals(255.0, o[0], 3.0); assertEquals(0.0, o[1], 3.0); assertEquals(0.0, o[2], 3.0)
    }
}
