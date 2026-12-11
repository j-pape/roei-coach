package nl.roeicoach.drone

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import nl.roeicoach.core.Pt
import nl.roeicoach.core.drone.DroneAnalyzer
import nl.roeicoach.core.drone.DroneConfig
import nl.roeicoach.core.drone.DroneResult
import nl.roeicoach.core.drone.GrayFrame
import nl.roeicoach.core.drone.Vec2
import nl.roeicoach.video.CropTransform
import nl.roeicoach.video.FrameRaster
import nl.roeicoach.video.VideoDecoder
import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvFrame
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Outcome of a drone analysis (top view, experimental): the result from :core plus what is needed to show and save it. */
class DroneOutcome(
    val result: DroneResult,
    val video: VideoInfo,
    val fileName: String,
    val startSec: Double,
    /** Boat type of the preset (only "1x" is offered). */
    val preset: String,
    /** Tap on the boat (normalised in the displayed image). */
    val tapU: Double,
    val tapV: Double,
    /** Dimensions of the analysis grid (the displayed image, possibly downscaled). */
    val rasterW: Int,
    val rasterH: Int,
    val elapsedMs: Long,
) : nl.roeicoach.gallery.DroneHandle

/**
 * Drone analysis in two passes over the decoded video: grayscale on the analysis grid -> [DroneAnalyzer] (:core). The analysis grid has the
 * frame rate of the source (60 fps stays 60: the oar moves up to about 8 degrees per frame at 30 fps), the width is reduced to at most [MAX_WIDTH].
 */
object DroneRunner {
    /** At most this long is analysed (the analysis takes about as long as the video; see docs/fase-5b-drone.md). */
    const val MAX_SEC = 60.0
    const val MAX_WIDTH = 1280

    /** Frame rate from the timestamps of the first frames (59.94 becomes 60); falls back to the container format's hint. */
    fun estimateFps(context: Context, uri: Uri, hint: Double): Double {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { track = i; break }
            if (track < 0) return hint
            ex.selectTrack(track)
            val ts = ArrayList<Long>()
            while (ts.size < 40) { val t = ex.sampleTime; if (t < 0) break; ts.add(t); if (!ex.advance()) break }
            ts.sort()
            val diffs = ts.zipWithNext { a, b -> (b - a).toDouble() }.filter { it > 0 }.sorted()
            if (diffs.size < 5) return hint
            val fps = 1e6 / diffs[diffs.size / 2]
            return if (fps in 10.0..130.0) fps.roundToInt().toDouble() else hint
        } catch (_: Exception) {
            return hint
        } finally {
            ex.release()
        }
    }

    private class Stop : RuntimeException()

    suspend fun run(
        context: Context, uri: Uri, info: VideoInfo, fileName: String, startSec: Double, tap: Pt, preset: String, onProgress: (done: Int, total: Int) -> Unit,
    ): DroneOutcome {
        val t0 = SystemClock.elapsedRealtime()
        val fps = min(60.0, max(10.0, estimateFps(context, uri, info.frameRateHint)))
        val factor = max(1, ceil(info.width / MAX_WIDTH.toDouble()).toInt())
        val rw = info.width / factor
        val rh = info.height / factor
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val avail = FrameRaster.frameCount(info.durationSec, fps) - first
        val maxFrames = min(avail, (MAX_SEC * fps).toInt())
        require(maxFrames >= 30) { "te weinig beelden na het gekozen startpunt" }
        val cfg = DroneConfig.PRESETS[preset] ?: error("onbekende bootsoort $preset")
        val analyzer = DroneAnalyzer(cfg, Vec2(tap.x * rw, tap.y * rh), onProgress = null)
        val run = analyzer.newRun(fps)
        val total = 2 * maxFrames
        val decoder = VideoDecoder(context, uri)
        var n = 0
        try {
            decoder.decodeRaster(fps, startSec) { _, _, f ->
                if (n >= maxFrames) throw Stop()
                run.pass1(toGray(f, info.rotation, factor)); n++
                if (n % 10 == 0) onProgress(n, total)
            }
        } catch (_: Stop) { }
        val n1 = n
        run.endPass1()
        n = 0
        try {
            decoder.decodeRaster(fps, startSec) { _, _, f ->
                if (n >= n1) throw Stop()
                run.pass2(toGray(f, info.rotation, factor)); n++
                if (n % 10 == 0) onProgress(n1 + n, n1 * 2)
            }
        } catch (_: Stop) { }
        val result = run.finish()
        onProgress(n1 * 2, n1 * 2)
        return DroneOutcome(result, info, fileName, startSec, preset, tap.x, tap.y, rw, rh, SystemClock.elapsedRealtime() - t0)
    }

    /** Luma of the decoded frame as a grayscale image in the displayed orientation (rotation applied), reduced `factor` times (average per block). */
    fun toGray(f: YuvFrame, rotation: Int, factor: Int): GrayFrame {
        val rot = ((rotation % 360) + 360) % 360
        val dispW = CropTransform.displayWidth(f.width, f.height, rot)
        val dispH = CropTransform.displayHeight(f.width, f.height, rot)
        val ow = dispW / factor
        val oh = dispH / factor
        val out = ByteArray(ow * oh)
        val ys = f.y
        val rs = f.yRowStride
        val ps = f.yPixelStride
        fun luma(sx: Int, sy: Int): Int = ys[(f.cropTop + sy) * rs + (f.cropLeft + sx) * ps].toInt() and 0xFF
        if (rot == 0 && factor == 1) {
            for (y in 0 until oh) { val base = (f.cropTop + y) * rs + f.cropLeft * ps; for (x in 0 until ow) out[y * ow + x] = ys[base + x * ps] }
            return GrayFrame(ow, oh, out)
        }
        val area = factor * factor
        for (y in 0 until oh) for (x in 0 until ow) {
            var sum = 0
            for (j in 0 until factor) for (i in 0 until factor) {
                val dx = x * factor + i
                val dy = y * factor + j
                val sx: Int
                val sy: Int
                when (rot) {
                    90 -> { sx = dy; sy = f.height - 1 - dx }
                    180 -> { sx = f.width - 1 - dx; sy = f.height - 1 - dy }
                    270 -> { sx = f.width - 1 - dy; sy = dx }
                    else -> { sx = dx; sy = dy }
                }
                sum += luma(sx, sy)
            }
            out[y * ow + x] = (sum / area).toByte()
        }
        return GrayFrame(ow, oh, out)
    }
}
