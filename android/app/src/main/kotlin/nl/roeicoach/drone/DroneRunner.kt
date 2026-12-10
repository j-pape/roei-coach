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

/** Uitkomst van een drone-analyse (bovenaanzicht, experimenteel): het resultaat uit :core plus wat nodig is om het te tonen en te bewaren. */
class DroneOutcome(
    val result: DroneResult,
    val video: VideoInfo,
    val fileName: String,
    val startSec: Double,
    /** Bootsoort van de voorinstelling (alleen "1x" wordt aangeboden). */
    val preset: String,
    /** Tik op de boot (genormaliseerd in het getoonde beeld). */
    val tapU: Double,
    val tapV: Double,
    /** Afmetingen van het analyseraster (het getoonde beeld, eventueel verkleind). */
    val rasterW: Int,
    val rasterH: Int,
    val elapsedMs: Long,
) : nl.roeicoach.gallery.DroneHandle

/**
 * Drone-analyse in twee passes over de gedecodeerde video: grijswaarden op het analyseraster -> [DroneAnalyzer] (:core). Het analyseraster heeft de
 * beeldfrequentie van de bron (60 fps blijft 60: de riem beweegt tot ca. 8 graden per beeld bij 30 fps), de breedte wordt verkleind tot hooguit [MAX_WIDTH].
 */
object DroneRunner {
    /** Hooguit zo lang wordt geanalyseerd (de analyse duurt ongeveer even lang als de video; zie docs/fase-5b-drone.md). */
    const val MAX_SEC = 60.0
    const val MAX_WIDTH = 1280

    /** Beeldfrequentie uit de tijdstempels van de eerste beelden (59,94 wordt 60); terugval op de hint van het containerformaat. */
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

    /** Luma van het gedecodeerde frame als grijsbeeld in de getoonde richting (rotatie toegepast), `factor` keer verkleind (gemiddelde per blok). */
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
