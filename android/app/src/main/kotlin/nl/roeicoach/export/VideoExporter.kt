package nl.roeicoach.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.core.Roi
import nl.roeicoach.gallery.drawChart
import nl.roeicoach.gallery.drawSkeleton
import nl.roeicoach.gallery.followWindow
import nl.roeicoach.gallery.formatTime
import nl.roeicoach.video.ArgbToYuv
import nl.roeicoach.video.FollowWindow
import nl.roeicoach.video.PlaybackMath
import nl.roeicoach.video.VideoDecoder
import nl.roeicoach.video.YuvCrop
import nl.roeicoach.video.YuvFrame
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale

/** Instellingen van de MP4-export. Standaard 720p: genoeg voor WhatsApp zonder zware hercompressie. */
class ExportOptions(
    val width: Int = 1280,
    val height: Int = 720,
    val bitrate: Int = 5_000_000,
    val legsModel: nl.roeicoach.gallery.LegMode = nl.roeicoach.gallery.LegMode.Hybrid,
    val bothSides: Boolean = false,
    /** Spoor-modus (Normaal / Hand / Rug), dezelfde tekencode als de speler. */
    val trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
)

private class StopExport : RuntimeException()

/** Schermdichtheid waarmee het skelet en de grafiek worden getekend (dp naar pixels). */
private const val DENSITY = 2f

/**
 * Exporteert de analysevideo als MP4 met alles ingebrand: de ingezoomde roeier als hoofdbeeld (volgcamera-venster uit :core), het volle beeld
 * klein linksonder, dun skelet/beenmodel, HUD (tijd, SPM), catch/finish-flits en de krachtbron-grafiek rechtsonder.
 *
 * Alternatief voor Media3 Transformer met overlay-effecten (niet gekozen): de inzet en het ingezoomde hoofdbeeld hebben elk een eigen,
 * per frame wisselend uitsnede van hetzelfde bronframe, en Transformer kan een bronframe niet twee keer met verschillende uitsneden
 * samenstellen. Hier wordt per frame dezelfde decode (`VideoDecoder`) en dezelfde snelle crop (`YuvCrop`) gebruikt als de analyse, het skelet en de
 * grafiek worden met precies dezelfde tekencode als de Compose-overlay getekend (`drawSkeleton`, `drawChart` via `CanvasDrawScope` op een
 * bitmap, één bron van waarheid) en de beelden gaan als YUV-buffers met eigen tijdstempels naar een H.264-encoder (MediaCodec) en MediaMuxer.
 * Het originele geluid wordt zonder hercodering overgenomen (AAC-passthrough, kost geen kwaliteit en weinig ruimte; de coach hoort de
 * aanwijzingen en het roeigeluid).
 */
object VideoExporter {
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC

    suspend fun export(context: Context, uri: Uri, result: AnalysisResult, out: File, opts: ExportOptions, onProgress: (done: Int, total: Int) -> Unit) {
        val total = result.frames.size
        if (total == 0) error("Geen beelden om te exporteren")
        out.parentFile?.mkdirs()
        if (out.exists()) out.delete()
        val fps = result.fps
        val first = result.frames.first().index
        val startSec = first / fps
        val w = opts.width and 1.inv()
        val h = opts.height and 1.inv()

        val format = MediaFormat.createVideoFormat(MIME, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, opts.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps.toInt())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        val encoder = MediaCodec.createEncoderByType(MIME)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val audio = AudioSource.open(context, uri, startSec)
        var videoTrack = -1
        var audioTrack = -1
        var started = false
        val info = MediaCodec.BufferInfo()
        var lastVideoPtsUs = 0L

        fun drain(endOfStream: Boolean) {
            while (true) {
                val idx = encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        videoTrack = muxer.addTrack(encoder.outputFormat)
                        if (audio != null) audioTrack = muxer.addTrack(audio.format)
                        muxer.start(); started = true
                    }
                    idx >= 0 -> {
                        val buf = encoder.getOutputBuffer(idx)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && started) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(videoTrack, buf, info)
                            lastVideoPtsUs = info.presentationTimeUs
                        }
                        encoder.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    else -> if (!endOfStream) return
                }
            }
        }

        val composer = FrameComposer(result, opts, w, h)
        var done = 0
        try {
            VideoDecoder(context, uri).decodeRaster(fps, startSec) { i, _, frame ->
                currentCoroutineContext().ensureActive()
                val k = i - first
                if (k >= total) throw StopExport()
                val argb = composer.compose(result.frames[k].timeSec, k, frame)
                val ptsUs = (k * 1_000_000.0 / fps).toLong()
                while (true) {
                    drain(false)
                    val idx = encoder.dequeueInputBuffer(5_000)
                    if (idx >= 0) {
                        val img = encoder.getInputImage(idx)!!
                        val p = img.planes
                        ArgbToYuv.fill(argb, w, h, p[0].buffer, p[0].rowStride, p[0].pixelStride, p[1].buffer, p[1].rowStride, p[1].pixelStride, p[2].buffer, p[2].rowStride, p[2].pixelStride)
                        encoder.queueInputBuffer(idx, 0, w * h * 3 / 2, ptsUs, 0)
                        break
                    }
                }
                done = k + 1
                onProgress(done, total)
            }
        } catch (_: StopExport) {
        } catch (e: Throwable) {
            try { encoder.stop() } catch (_: Exception) {}
            encoder.release(); audio?.release()
            try { muxer.release() } catch (_: Exception) {}
            out.delete()
            throw e
        }
        // einde: EOS naar de encoder en leegdrukken
        while (true) {
            val idx = encoder.dequeueInputBuffer(5_000)
            if (idx >= 0) { encoder.queueInputBuffer(idx, 0, 0, done * 1_000_000L / fps.toLong(), MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }
            drain(false)
        }
        drain(true)
        encoder.stop(); encoder.release()
        // geluid: rechtstreeks overnemen tot het einde van de video
        if (audio != null && started) audio.copyTo(muxer, audioTrack, lastVideoPtsUs)
        audio?.release()
        if (started) muxer.stop()
        muxer.release()
    }
}

/** Geluidsspoor van de bronvideo, vanaf `startSec`, voor de passthrough naar de MP4. */
private class AudioSource private constructor(private val ex: MediaExtractor, val format: MediaFormat, private val startUs: Long) {
    fun copyTo(muxer: MediaMuxer, track: Int, endUs: Long) {
        val buf = ByteBuffer.allocate(256 * 1024)
        val bi = MediaCodec.BufferInfo()
        while (true) {
            val size = ex.readSampleData(buf, 0)
            if (size < 0) break
            val t = ex.sampleTime - startUs
            if (t > endUs) break
            if (t >= 0) {
                bi.set(0, size, t, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track, buf, bi)
            }
            ex.advance()
        }
    }

    fun release() = ex.release()

    companion object {
        fun open(context: Context, uri: Uri, startSec: Double): AudioSource? {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(context, uri, null)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        ex.selectTrack(i)
                        ex.seekTo((startSec * 1e6).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        return AudioSource(ex, f, (startSec * 1e6).toLong())
                    }
                }
            } catch (_: Exception) {}
            ex.release()
            return null
        }
    }
}

/** Stelt per frame het beeld samen: hoofdbeeld (volgcamera), klein venster, skelet, grafiek, HUD en flits. */
private class FrameComposer(private val result: AnalysisResult, private val opts: ExportOptions, private val w: Int, private val h: Int) {
    private val main = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val mainCanvas = AndroidCanvas(main)
    private val mainPx = IntArray(w * h)
    private val ar = result.video.width.toDouble() / result.video.height
    private val sw = (w * 0.30).toInt() and 1.inv()
    private val sh = (sw / ar).toInt() and 1.inv()
    private val small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
    private val smallPx = IntArray(sw * sh)
    private val cw = (w * 0.34).toInt()
    private val ch = (h * 0.30).toInt()
    private val chart = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
    private val scope = CanvasDrawScope()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fullRoi = Roi(0.0, 0.0, 1.0, 1.0)
    private val catches = result.strokes.catches.map { it.timeSec }
    private val finishes = result.strokes.finishes.map { it.timeSec }

    private fun withDraw(bitmap: Bitmap, translateY: Float = 0f, block: DrawScope.() -> Unit) {
        val c = Canvas(bitmap.asImageBitmap())
        if (translateY != 0f) c.translate(0f, translateY)
        scope.draw(Density(DENSITY), LayoutDirection.Ltr, c, Size(bitmap.width.toFloat(), bitmap.height.toFloat() - translateY), block)
    }

    fun compose(t: Double, k: Int, frame: YuvFrame): IntArray {
        val rot = result.video.rotation
        val vw = result.video.width.toDouble(); val vh = result.video.height.toDouble()
        val win = followWindow(result, t)
        val mainRoi = if (win != null) FollowWindow.coverRoi(win, vw, vh, w.toDouble() / h) else fullRoi
        // hoofdbeeld
        YuvCrop.cropToArgb(frame, mainRoi, rot, w, h, mainPx)
        main.setPixels(mainPx, 0, w, 0, 0, w, h)
        withDraw(main) { drawSkeleton(result, t, opts.legsModel, if (win != null) mainRoi else null, false, opts.bothSides, false, opts.trail) }
        // klein venster met het volle beeld
        YuvCrop.cropToArgb(frame, fullRoi, rot, sw, sh, smallPx)
        small.setPixels(smallPx, 0, sw, 0, 0, sw, sh)
        withDraw(small) { drawSkeleton(result, t, opts.legsModel, null, false, opts.bothSides, false, opts.trail) }
        val margin = 12f
        mainCanvas.drawBitmap(small, margin, h - sh - margin, null)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = 0xCCFFFFFF.toInt()
        mainCanvas.drawRect(margin, h - sh - margin, margin + sw, h - margin, paint)
        // krachtbron rechtsonder
        drawChartPanel(t)
        mainCanvas.drawBitmap(chart, w - cw - margin, h - ch - margin, null)
        // HUD en flits
        drawHud(t)
        main.getPixels(mainPx, 0, w, 0, 0, w, h)
        return mainPx
    }

    private fun drawChartPanel(t: Double) {
        chart.eraseColor(0x66000000)
        val stroke = PlaybackMath.strokeAt(result.strokeList, t)
        val idx = stroke?.let { result.strokeList.indexOf(it) }?.takeIf { it >= 0 }
        val p = idx?.let { result.assessed?.profiles?.getOrNull(it) }
        val canvas = AndroidCanvas(chart)
        paint.style = Paint.Style.FILL; paint.typeface = Typeface.DEFAULT; paint.textSize = 15f
        val legendH = 24f
        val unsure = p != null && p.valid && !(p.quality?.checks.isNullOrEmpty())
        val cols = if (unsure) intArrayOf(0xFF8B929C.toInt(), 0xFF5F6670.toInt(), 0xFFC3C8D0.toInt()) else intArrayOf(0xFF2F80ED.toInt(), 0xFFF2994A.toInt(), 0xFFEB5757.toInt())
        val names = listOf("benen", "rug", "armen")
        var x = 8f
        for (n in 0 until 3) {
            paint.color = cols[n]; canvas.drawRect(x, 7f, x + 10f, 17f, paint)
            paint.color = 0xFFFFFFFF.toInt(); canvas.drawText(names[n], x + 14f, 17f, paint)
            x += 14f + paint.measureText(names[n]) + 12f
        }
        if (p != null && p.valid && p.quality?.source == nl.roeicoach.core.BoatKind.HipMean) { paint.color = 0xFFCCCCCC.toInt(); canvas.drawText("· bootref. heupgem.", x, 17f, paint) }
        if (p == null || !p.valid) {
            paint.color = 0xFFFFFFFF.toInt(); canvas.drawText("nog geen haal", 12f, legendH + (ch - legendH) / 2, paint)
        } else {
            val upTo = ((t - p.catchSec) / (p.nextCatchSec - p.catchSec)).coerceIn(0.0, 1.0)
            withDraw(chart, legendH) { drawChart(p, result.segScale, upTo, unsure) }
            if (unsure) { paint.color = 0xFFFFFFFF.toInt(); canvas.drawText("onzeker", cw / 2f - 28f, legendH + (ch - legendH) / 2, paint) }
        }
    }

    private fun drawHud(t: Double) {
        val stroke = PlaybackMath.strokeAt(result.strokeList, t)
        val spm = if (stroke != null) "SPM %.0f".format(Locale.US, stroke.rollingSpmRobust) else "SPM –"
        paint.style = Paint.Style.FILL
        paint.color = 0x99000000.toInt(); mainCanvas.drawRect(8f, 8f, 250f, 52f, paint)
        paint.color = 0xFFFFFFFF.toInt(); paint.textSize = 22f; paint.typeface = Typeface.DEFAULT
        mainCanvas.drawText(formatTime(t), 18f, 38f, paint)
        paint.textSize = 30f; paint.typeface = Typeface.DEFAULT_BOLD
        mainCanvas.drawText(spm, 110f, 40f, paint)
        val flash = PlaybackMath.flashAt(catches, finishes, t)
        if (flash != null) {
            val catchEvent = flash.kind == PlaybackMath.EventKind.Catch
            val a = (flash.strength * 0.30f * 255).toInt().coerceIn(0, 255)
            paint.color = (a shl 24) or (if (catchEvent) 0x4CAF50 else 0xFF9800); mainCanvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.color = ((flash.strength * 255).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF; paint.textSize = 40f; paint.typeface = Typeface.DEFAULT_BOLD
            mainCanvas.drawText(if (catchEvent) "CATCH" else "FINISH", w / 2f - 70f, 56f, paint)
        }
    }
}
