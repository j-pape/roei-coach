package nl.roeicoach.video

import nl.roeicoach.core.Roi
import nl.roeicoach.core.clampRoi
import kotlin.math.max

/** Rower selection: from a tap on the image to the start frame of the tracking camera. */
object RoiSelection {
    /**
     * Start frame around a tap (normalised 0..1 in the displayed image). Size: width 15% of the longest image side with aspect ratio
     * 4:3 in pixels; that is the size of the start frames in lab/eval/manifest.json (288 x 216 px at 1080p). The tracking camera adjusts the size
     * to the trunk length after a few frames (Roi.kt), so it does not need to be exact.
     */
    fun initialRoiAt(tapX: Double, tapY: Double, videoW: Int, videoH: Int): Roi {
        val wPx = 0.15 * max(videoW, videoH)
        val hPx = wPx * 0.75
        val w = wPx / videoW
        val h = hPx / videoH
        return clampRoi(Roi(tapX - w / 2, tapY - h / 2, w, h))
    }

    /**
     * Tap position in screen pixels to normalised image coordinates, for an image drawn with `ContentScale.Fit` in a box.
     * Returns null if the tap falls outside the image.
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
