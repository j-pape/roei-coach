package nl.roeicoach.video

import nl.roeicoach.core.Roi
import kotlin.math.max
import kotlin.math.min

/** Hoe een volgcamera-venster (genormaliseerd kader van het volledige beeld) een container vult: dekkend (cover), venstermidden in het midden. */
class CoverTransform(
    /** Grootte waarop het hele videobeeld wordt getekend, in eenheden van de container. */
    val fullW: Double,
    val fullH: Double,
    /** Linksboven van het videobeeld ten opzichte van de container (<= 0). */
    val offX: Double,
    val offY: Double,
) {
    /** Genormaliseerd beeldpunt naar containerpositie. */
    fun x(nx: Double) = nx * fullW + offX
    fun y(ny: Double) = ny * fullH + offY

    companion object {
        /**
         * Schaal `k` zo dat het venster de container dekt (max van beide verhoudingen, geen vervorming), het venstermidden in het midden van de
         * container, en het videobeeld nooit verder verschoven dan de randen (geen zwarte rand naast het beeld).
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
     * Venster met vaste beeldverhouding `aspect` (breedte/hoogte in pixels) dat `win` volledig bevat, zelfde midden, binnen het beeld geschoven
     * (en zo nodig verkleind). Voor de MP4-export: de uitvoer heeft een vaste verhouding, het volgcamera-venster kan er licht van afwijken.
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

    /** Lineaire interpolatie tussen twee vensters (voor vloeiend verschuiven tussen de analyseframes op 30 Hz). */
    fun lerp(a: Roi, b: Roi, f: Double): Roi {
        val t = f.coerceIn(0.0, 1.0)
        return Roi(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.w + (b.w - a.w) * t, a.h + (b.h - a.h) * t)
    }

    /** Fractie (0..1) van `t` tussen de frametijden `t0` en `t1`. */
    fun fraction(t: Double, t0: Double, t1: Double): Double = if (t1 > t0) ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0) else 0.0
}
