package nl.roeicoach.video

import nl.roeicoach.core.Roi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Speed checks of the crop (JVM only: measuring with the wall clock); the outcome itself is tested in commonTest (YuvCropTest). */
class YuvCropTimingTest {
    /** The fast path for 90/270 must not end up in the slow general path. */
    @Test
    fun rotatedFastPathIsFasterThanGeneral() {
        val big = IntArray(512 * 340)
        val fbig = YuvFrame(1920, 1080, 0, 0, ByteArray(1920 * 1080) { (it % 200 + 16).toByte() }, 1920, 1, ByteArray(1920 * 540), 1920, 2, ByteArray(1920 * 540), 1920, 2, false, true)
        fun time(rot: Int): Double {
            // a rower of ~280 x 330 source pixels, scaled up to the ~512 px crop (no downscaling: fast path); in the displayed image at rotation 90/270 he is upright
            val roi = if (rot == 90 || rot == 270) Roi(0.4, 0.4, 0.26, 0.17) else Roi(0.4, 0.4, 0.15, 0.3)
            repeat(20) { YuvCrop.cropToArgb(fbig, roi, rot, 512, 340, big) }
            val t0 = System.nanoTime()
            repeat(60) { YuvCrop.cropToArgb(fbig, roi, rot, 512, 340, big) }
            return (System.nanoTime() - t0) / 1e6 / 60
        }
        val t0 = time(0); val t90 = time(90); val t270 = time(270)
        val roiG = Roi(0.4, 0.4, 0.26, 0.17)
        repeat(5) { YuvCrop.cropToArgbGeneral(fbig, roiG, 90, 512, 340, big) }
        val g0 = System.nanoTime(); repeat(20) { YuvCrop.cropToArgbGeneral(fbig, roiG, 90, 512, 340, big) }
        val tGeneral = (System.nanoTime() - g0) / 1e6 / 20
        println("crop 512x340 from 1080p (JVM): rot0 %.2f ms, rot90 %.2f ms, rot270 %.2f ms, general path rot90 %.2f ms".format(t0, t90, t270, tGeneral))
        // the fast path for 90/270 must be clearly faster than the general path it used to end up in
        assertEquals(true, t90 < 0.6 * tGeneral && t270 < 0.6 * tGeneral, "rotation 90/270 not faster than the general path: $t90 / $t270 versus $tGeneral ms")
    }

    /**
     * Live: a crop that is larger than the output (source crop > 512 px, e.g. a rower of 93 px trunk = 558 px frame, or a frame that grows
     * because the rower is briefly lost) ended up in the slow general path (supersampling). With `allowAlias` it stays on the fast path up to 3 x downscaling.
     */
    @Test
    fun aliasFastPathForDownscaleIsMuchFasterThanGeneral() {
        val fbig = YuvFrame(1920, 1080, 0, 0, ByteArray(1920 * 1080) { (it % 200 + 16).toByte() }, 1920, 1, ByteArray(1920 * 540), 1920, 2, ByteArray(1920 * 540), 1920, 2, false, true)
        val big = IntArray(512 * 340)
        // 800 x 530 source pixels -> 512 x 340: 1.56 x downscaling
        val roi = Roi(0.3, 0.2, 800.0 / 1920, 530.0 / 1080)
        assertEquals(true, YuvCrop.usesGeneralPath(fbig, roi, 0, 512, 340, false))
        assertEquals(false, YuvCrop.usesGeneralPath(fbig, roi, 0, 512, 340, true))
        // too large (> 3 x): the general path even with allowAlias
        assertEquals(true, YuvCrop.usesGeneralPath(fbig, Roi(0.0, 0.0, 1.0, 1.0), 0, 512, 340, true))
        fun time(alias: Boolean): Double {
            repeat(10) { YuvCrop.cropToArgb(fbig, roi, 0, 512, 340, big, alias) }
            val t0 = System.nanoTime()
            repeat(30) { YuvCrop.cropToArgb(fbig, roi, 0, 512, 340, big, alias) }
            return (System.nanoTime() - t0) / 1e6 / 30
        }
        val general = time(false); val fast = time(true)
        println("crop 800x530 -> 512x340 (JVM): general path %.2f ms, fast path with alias %.2f ms".format(general, fast))
        assertEquals(true, fast < general / 3, "fast path not clearly faster: $fast versus $general ms")
        // the outcome stays close to the supersampled result (soft image): mean difference small
        val w = 128; val h = 96
        val yb = ByteArray(w * h) { i -> (16 + ((i % w) * 2 + (i / w) * 3) % 150).toByte() }
        val f = YuvFrame(w, h, 0, 0, yb, w, 1, ByteArray(w * h / 4) { 128.toByte() }, w / 2, 1, ByteArray(w * h / 4) { 128.toByte() }, w / 2, 1, false, true)
        val a = IntArray(48 * 36); val b = IntArray(48 * 36)
        val r = Roi(0.1, 0.1, 0.8, 0.8)
        YuvCrop.cropToArgb(f, r, 0, 48, 36, a, false); YuvCrop.cropToArgb(f, r, 0, 48, 36, b, true)
        var sum = 0L; for (i in a.indices) sum += Math.abs((a[i] and 0xFF) - (b[i] and 0xFF))
        assertEquals(true, sum.toDouble() / a.size < 6.0, "mean difference alias/supersampled too large: ${sum.toDouble() / a.size}")
    }
}
