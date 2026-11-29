package nl.roeicoach.video

import java.nio.ByteBuffer

/** ARGB naar YUV 4:2:0 (BT.709, beperkt bereik) voor de encoder-invoer van de MP4-export. */
object ArgbToYuv {
    /**
     * Schrijft `argb` (breedte x hoogte, rij voor rij) in de planen van een encoder-invoerbeeld. Chroma = gemiddelde van het 2x2-blok.
     * Strides komen van `MediaCodec.getInputImage` (rij- en pixelstap per plaan). Breedte en hoogte moeten even zijn.
     */
    fun fill(
        argb: IntArray, w: Int, h: Int,
        y: ByteBuffer, yRow: Int, yPix: Int, u: ByteBuffer, uRow: Int, uPix: Int, v: ByteBuffer, vRow: Int, vPix: Int,
    ) {
        for (j in 0 until h step 2) {
            for (i in 0 until w step 2) {
                var su = 0; var sv = 0
                for (dj in 0..1) for (di in 0..1) {
                    val p = argb[(j + dj) * w + i + di]
                    val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
                    y.put((j + dj) * yRow + (i + di) * yPix, (((47 * r + 157 * g + 16 * b + 128) shr 8) + 16).toByte())
                    su += -26 * r - 87 * g + 112 * b
                    sv += 112 * r - 102 * g - 10 * b
                }
                u.put((j / 2) * uRow + (i / 2) * uPix, (((su / 4 + 128) shr 8) + 128).coerceIn(0, 255).toByte())
                v.put((j / 2) * vRow + (i / 2) * vPix, (((sv / 4 + 128) shr 8) + 128).coerceIn(0, 255).toByte())
            }
        }
    }
}
