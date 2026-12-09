package nl.roeicoach.video

import nl.roeicoach.core.Roi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Snelheidscontroles van de crop (alleen JVM: meten met de wandklok); de uitkomst zelf wordt in commonTest (YuvCropTest) getoetst. */
class YuvCropTimingTest {
    /** Het snelle pad voor 90/270 mag niet in het trage algemene pad belanden. */
    @Test
    fun rotatedFastPathIsFasterThanGeneral() {
        val big = IntArray(512 * 340)
        val fbig = YuvFrame(1920, 1080, 0, 0, ByteArray(1920 * 1080) { (it % 200 + 16).toByte() }, 1920, 1, ByteArray(1920 * 540), 1920, 2, ByteArray(1920 * 540), 1920, 2, false, true)
        fun time(rot: Int): Double {
            // een roeier van ~280 x 330 bronpixels, opgeschaald naar de ~512 px uitsnede (geen verkleining: snelle pad); in het getoonde beeld bij rotatie 90/270 staat hij rechtop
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
        println("crop 512x340 uit 1080p (JVM): rot0 %.2f ms, rot90 %.2f ms, rot270 %.2f ms, algemeen pad rot90 %.2f ms".format(t0, t90, t270, tGeneral))
        // het snelle pad voor 90/270 moet duidelijk sneller zijn dan het algemene pad waar het eerder in belandde
        assertEquals(true, t90 < 0.6 * tGeneral && t270 < 0.6 * tGeneral, "rotatie 90/270 niet sneller dan het algemene pad: $t90 / $t270 tegen $tGeneral ms")
    }

    /**
     * Live: een uitsnede die groter is dan de uitvoer (bron-uitsnede > 512 px, bijv. een roeier van 93 px romp = 558 px kader, of een kader dat groeit
     * omdat de roeier even kwijt is) belandde in het trage algemene pad (supersampling). Met `allowAlias` blijft het het snelle pad tot 3 x verkleinen.
     */
    @Test
    fun aliasFastPathForDownscaleIsMuchFasterThanGeneral() {
        val fbig = YuvFrame(1920, 1080, 0, 0, ByteArray(1920 * 1080) { (it % 200 + 16).toByte() }, 1920, 1, ByteArray(1920 * 540), 1920, 2, ByteArray(1920 * 540), 1920, 2, false, true)
        val big = IntArray(512 * 340)
        // 800 x 530 bronpixels -> 512 x 340: 1,56 x verkleinen
        val roi = Roi(0.3, 0.2, 800.0 / 1920, 530.0 / 1080)
        assertEquals(true, YuvCrop.usesGeneralPath(fbig, roi, 0, 512, 340, false))
        assertEquals(false, YuvCrop.usesGeneralPath(fbig, roi, 0, 512, 340, true))
        // te groot (> 3 x): ook met allowAlias het algemene pad
        assertEquals(true, YuvCrop.usesGeneralPath(fbig, Roi(0.0, 0.0, 1.0, 1.0), 0, 512, 340, true))
        fun time(alias: Boolean): Double {
            repeat(10) { YuvCrop.cropToArgb(fbig, roi, 0, 512, 340, big, alias) }
            val t0 = System.nanoTime()
            repeat(30) { YuvCrop.cropToArgb(fbig, roi, 0, 512, 340, big, alias) }
            return (System.nanoTime() - t0) / 1e6 / 30
        }
        val general = time(false); val fast = time(true)
        println("crop 800x530 -> 512x340 (JVM): algemeen pad %.2f ms, snel pad met alias %.2f ms".format(general, fast))
        assertEquals(true, fast < general / 3, "snel pad niet duidelijk sneller: $fast tegen $general ms")
        // de uitkomst blijft dicht bij het supersampled resultaat (zacht beeld): gemiddeld verschil klein
        val w = 128; val h = 96
        val yb = ByteArray(w * h) { i -> (16 + ((i % w) * 2 + (i / w) * 3) % 150).toByte() }
        val f = YuvFrame(w, h, 0, 0, yb, w, 1, ByteArray(w * h / 4) { 128.toByte() }, w / 2, 1, ByteArray(w * h / 4) { 128.toByte() }, w / 2, 1, false, true)
        val a = IntArray(48 * 36); val b = IntArray(48 * 36)
        val r = Roi(0.1, 0.1, 0.8, 0.8)
        YuvCrop.cropToArgb(f, r, 0, 48, 36, a, false); YuvCrop.cropToArgb(f, r, 0, 48, 36, b, true)
        var sum = 0L; for (i in a.indices) sum += Math.abs((a[i] and 0xFF) - (b[i] and 0xFF))
        assertEquals(true, sum.toDouble() / a.size < 6.0, "gemiddeld verschil alias/supersampled te groot: ${sum.toDouble() / a.size}")
    }
}
