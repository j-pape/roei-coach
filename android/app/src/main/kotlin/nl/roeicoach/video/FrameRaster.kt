package nl.roeicoach.video

import kotlin.math.floor

/**
 * Het analyseraster: zelfde afspraak als het lab (docs/analyse-algoritmes.md hfst. 8). Rasterframe `i` hoort bij nominale tijd
 * `i / fps`; het aantal frames is `floor(duur * fps)`. Het getoonde videoframe bij rasterframe `i` is het laatste frame waarvan de
 * pts <= `i / fps + SEEK_EPSILON_SEC` (wat een browser na een seek naar die tijd toont). De werkelijke pts is de `timeSec` van het frame.
 */
object FrameRaster {
    /** Zelfde marge als SEEK_EPSILON_SEC in lab/src/pose/videoAnalysis.ts: een frame precies op het raster telt niet als vorig frame. */
    const val SEEK_EPSILON_SEC = 0.003

    fun frameCount(durationSec: Double, fps: Double): Int = maxOf(0, floor(durationSec * fps + 1e-6).toInt())

    fun nominalTimeSec(index: Int, fps: Double): Double = index / fps

    /** Eerste rasterframe op of na `startSec` (zoals `frameRange` in het lab). */
    fun firstIndexAtOrAfter(startSec: Double, fps: Double): Int = maxOf(0, kotlin.math.ceil(startSec * fps - 1e-6).toInt())

    /**
     * Index van het frame met de grootste pts <= t (pts oplopend gesorteerd); 0 als t vóór het eerste frame ligt, -1 bij een lege lijst.
     * Voor het afspelen: bij afspeeltijd t het skelet van dit frame tonen.
     */
    fun frameIndexAt(ptsSec: DoubleArray, t: Double): Int {
        if (ptsSec.isEmpty()) return -1
        var lo = 0
        var hi = ptsSec.size - 1
        var ans = 0
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            if (ptsSec[m] <= t) { ans = m; lo = m + 1 } else hi = m - 1
        }
        return ans
    }
}

/**
 * Koppelt de gedecodeerde frames (in presentatievolgorde, één voor één binnenkomend) aan rasterframes. Een frame is pas af te
 * handelen als het volgende frame binnen is, want pas dan is bekend welke rasterframes er nog bij horen.
 */
class RasterMapper(private val fps: Double, private val count: Int, first: Int = 0) {
    private var next = first

    /** Een nieuw frame met pts `ptsSec` is binnen: geeft de rasterframes die bij het VORIGE frame horen (nominale tijd + marge < pts). */
    fun indicesBefore(ptsSec: Double): IntRange {
        val start = next
        while (next < count && FrameRaster.nominalTimeSec(next, fps) + FrameRaster.SEEK_EPSILON_SEC < ptsSec) next++
        return start until next
    }

    /** Na het laatste frame: de resterende rasterframes horen bij dat laatste frame. */
    fun remaining(): IntRange {
        val start = next
        next = count
        return start until count
    }
}
