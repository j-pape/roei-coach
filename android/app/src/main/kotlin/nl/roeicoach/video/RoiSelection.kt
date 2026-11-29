package nl.roeicoach.video

import nl.roeicoach.core.Roi
import nl.roeicoach.core.clampRoi
import kotlin.math.max

/** Roeierkeuze: van een tik op het beeld naar het startkader van de volgcamera. */
object RoiSelection {
    /**
     * Startkader rond een tik (genormaliseerd 0..1 in het getoonde beeld). Grootte: breedte 15% van de langste beeldzijde met beeldverhouding
     * 4:3 in pixels; dat is de maat van de startkaders in lab/eval/manifest.json (288 x 216 px op 1080p). De volgcamera past de grootte
     * na enkele frames aan de romplengte aan (Roi.kt), dus het hoeft niet precies te zijn.
     */
    fun initialRoiAt(tapX: Double, tapY: Double, videoW: Int, videoH: Int): Roi {
        val wPx = 0.15 * max(videoW, videoH)
        val hPx = wPx * 0.75
        val w = wPx / videoW
        val h = hPx / videoH
        return clampRoi(Roi(tapX - w / 2, tapY - h / 2, w, h))
    }

    /**
     * Tikpositie in schermpixels naar genormaliseerde beeldcoördinaten, voor een beeld dat met `ContentScale.Fit` in een vak is getekend.
     * Geeft null als de tik buiten het beeld valt.
     */
    fun tapToImage(tapPx: Float, tapPy: Float, boxW: Float, boxH: Float, imageW: Int, imageH: Int): Pair<Double, Double>? {
        val scale = minOf(boxW / imageW, boxH / imageH)
        val dw = imageW * scale
        val dh = imageH * scale
        val left = (boxW - dw) / 2
        val top = (boxH - dh) / 2
        val u = (tapPx - left) / dw
        val v = (tapPy - top) / dh
        return if (u in 0f..1f && v in 0f..1f) u.toDouble() to v.toDouble() else null
    }
}
