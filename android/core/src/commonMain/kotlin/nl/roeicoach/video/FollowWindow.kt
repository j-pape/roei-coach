package nl.roeicoach.video

import nl.roeicoach.core.Roi
import kotlin.math.max
import kotlin.math.min

/** How a follow-camera window (normalised frame of the full image) fills a container: covering (cover), window centre in the middle. */
class CoverTransform(
    /** Size at which the whole video image is drawn, in units of the container. */
    val fullW: Double,
    val fullH: Double,
    /** Top left of the video image relative to the container (<= 0). */
    val offX: Double,
    val offY: Double,
) {
    /** Normalised image point to container position. */
    fun x(nx: Double) = nx * fullW + offX
    fun y(ny: Double) = ny * fullH + offY

    companion object {
        /**
         * Scale `k` such that the window covers the container (max of both ratios, no distortion), the window centre in the middle of the
         * container, and the video image never shifted beyond the edges (no black border next to the image).
         */
        fun of(win: Roi, videoW: Double, videoH: Double, cw: Double, ch: Double): CoverTransform {
            val k = max(cw / (win.w * videoW), ch / (win.h * videoH))
            val fw = videoW * k
            val fh = videoH * k
            val ox = (cw / 2 - (win.x + win.w / 2) * fw).coerceIn(min(0.0, cw - fw), 0.0)
            val oy = (ch / 2 - (win.y + win.h / 2) * fh).coerceIn(min(0.0, ch - fh), 0.0)
            return CoverTransform(fw, fh, ox, oy)
        }
    }
}

object FollowWindow {
    /**
     * Window with fixed aspect ratio `aspect` (width/height in pixels) that fully contains `win`, same centre, shifted inside the image
     * (and shrunk if necessary). For the MP4 export: the output has a fixed ratio, the follow-camera window may deviate slightly from it.
     */
    fun coverRoi(win: Roi, videoW: Double, videoH: Double, aspect: Double): Roi {
        var w = max(win.w * videoW, win.h * videoH * aspect)
        var h = w / aspect
        if (w > videoW) { w = videoW; h = w / aspect }
        if (h > videoH) { h = videoH; w = h * aspect }
        val cx = (win.x + win.w / 2) * videoW
        val cy = (win.y + win.h / 2) * videoH
        val x = (cx - w / 2).coerceIn(0.0, videoW - w)
        val y = (cy - h / 2).coerceIn(0.0, videoH - h)
        return Roi(x / videoW, y / videoH, w / videoW, h / videoH)
    }

    /** Linear interpolation between two windows (for smooth shifting between the analysis frames at 30 Hz). */
    fun lerp(a: Roi, b: Roi, f: Double): Roi {
        val t = f.coerceIn(0.0, 1.0)
        return Roi(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.w + (b.w - a.w) * t, a.h + (b.h - a.h) * t)
    }

    /** Fraction (0..1) of `t` between the frame times `t0` and `t1`. */
    fun fraction(t: Double, t0: Double, t1: Double): Double = if (t1 > t0) ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0) else 0.0
}
