// Trail modes of the player: the hand (wrist) or the trunk line (shoulder-hip) of each frame stays behind and fades linearly over exactly one stroke.
package nl.roeicoach.core

enum class TrailMode(val id: String) { Normal("normal"), Hand("hand"), Back("back") }

/** A frame in the trail: index in the time series, age (s) relative to the playback time and opacity (1 at age 0, 0 at age = stroke duration). */
class TrailSample(val index: Int, val ageSec: Double, val alpha: Double)

object TrailMath {
    /**
     * The frames that belong to the trail at playback time `t`: every frame with time <= t and age < `durationSec` (older ones drop off), from old to new. Rebuilt from the time series
     * on every call (no accumulated drawing state), so pausing, seeking, repeating a stroke and rotating always give the correct trail.
     */
    fun window(times: DoubleArray, t: Double, durationSec: Double): List<TrailSample> {
        if (times.isEmpty() || durationSec <= 0) return emptyList()
        // last index with time <= t
        var lo = 0
        var hi = times.size - 1
        if (times[0] > t) return emptyList()
        while (lo < hi) { val m = (lo + hi + 1) shr 1; if (times[m] <= t) lo = m else hi = m - 1 }
        val out = ArrayList<TrailSample>()
        var i = lo
        while (i >= 0) {
            val age = t - times[i]
            if (age >= durationSec) break
            out.add(TrailSample(i, age, 1.0 - age / durationSec))
            i--
        }
        out.reverse()
        return out
    }

    /** A point in frame-normalised coordinates (0..1 within the zoomed frame of the image in which it was recorded). */
    class CropPoint(val u: Double, val v: Double)

    /** Records a point (normalised full image) in coordinates of the zoomed frame `crop` of that same image. */
    fun recordInCrop(x: Double, y: Double, crop: Roi): CropPoint = CropPoint((x - crop.x) / crop.w, (y - crop.y) / crop.h)

    /** Maps a recorded frame point back via the frame `crop` of the current image to a normalised full image (position and scale). */
    fun renderViaCrop(p: CropPoint, crop: Roi): CropPoint = CropPoint(crop.x + p.u * crop.w, crop.y + p.v * crop.h)

    /**
     * Trail point (normalised full image in the image in which it was recorded, frame `recorded`) to the current image (frame `current`). Without either of the two
     * frames the point stays unchanged (image coordinates). This keeps the trail in place relative to rower and boat when the camera pans or zooms.
     */
    fun anchor(x: Double, y: Double, recorded: Roi?, current: Roi?): CropPoint {
        if (recorded == null || current == null || recorded.w <= 0 || recorded.h <= 0) return CropPoint(x, y)
        return renderViaCrop(recordInCrop(x, y, recorded), current)
    }

    /** Stroke duration for the trail: catch to next catch of the stroke in which `t` falls; otherwise 60 / average SPM of the session; otherwise 2.2 s. */
    fun durationAt(cycles: List<Cycle>, t: Double, meanSpm: Double?): Double {
        val c = cycles.firstOrNull { t >= it.catchSec && t < it.nextCatchSec }
        if (c != null) return c.nextCatchSec - c.catchSec
        if (meanSpm != null && meanSpm > 1) return 60.0 / meanSpm
        if (cycles.isNotEmpty()) return cycles.map { it.nextCatchSec - it.catchSec }.average()
        return 2.2
    }
}
