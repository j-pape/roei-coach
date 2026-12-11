package nl.roeicoach.video

import kotlin.math.floor

/**
 * The analysis raster: same convention as the lab (docs/analyse-algoritmes.md ch. 8). Raster frame `i` belongs to nominal time
 * `i / fps`; the number of frames is `floor(duration * fps)`. The displayed video frame at raster frame `i` is the last frame whose
 * pts <= `i / fps + SEEK_EPSILON_SEC` (what a browser shows after a seek to that time). The actual pts is the `timeSec` of the frame.
 */
object FrameRaster {
    /** Same margin as SEEK_EPSILON_SEC in lab/src/pose/videoAnalysis.ts: a frame exactly on the raster does not count as the previous frame. */
    const val SEEK_EPSILON_SEC = 0.003

    fun frameCount(durationSec: Double, fps: Double): Int = maxOf(0, floor(durationSec * fps + 1e-6).toInt())

    fun nominalTimeSec(index: Int, fps: Double): Double = index / fps

    /** First raster frame at or after `startSec` (like `frameRange` in the lab). */
    fun firstIndexAtOrAfter(startSec: Double, fps: Double): Int = maxOf(0, kotlin.math.ceil(startSec * fps - 1e-6).toInt())

    /**
     * Index of the frame with the greatest pts <= t (pts sorted ascending); 0 if t lies before the first frame, -1 for an empty list.
     * For playback: at playback time t show the skeleton of this frame.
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
 * Maps the decoded frames (in presentation order, arriving one by one) to raster frames. A frame can only be
 * finalised once the next frame has arrived, because only then is it known which raster frames still belong to it.
 */
class RasterMapper(private val fps: Double, private val count: Int, first: Int = 0) {
    private var next = first

    /** A new frame with pts `ptsSec` has arrived: returns the raster frames that belong to the PREVIOUS frame (nominal time + margin < pts). */
    fun indicesBefore(ptsSec: Double): IntRange {
        val start = next
        while (next < count && FrameRaster.nominalTimeSec(next, fps) + FrameRaster.SEEK_EPSILON_SEC < ptsSec) next++
        return start until next
    }

    /** After the last frame: the remaining raster frames belong to that last frame. */
    fun remaining(): IntRange {
        val start = next
        next = count
        return start until count
    }
}
