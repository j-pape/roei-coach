package nl.roeicoach.video

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nl.roeicoach.analysis.FrameSource

/**
 * Decodes a video frame by frame with MediaExtractor + MediaCodec (to buffers, not to a screen) and delivers the
 * analysis raster (see [FrameRaster]).
 *
 * Why this and not MediaMetadataRetriever.getFrameAtTime per raster frame: the retriever returns a Bitmap without the actual pts of
 * the frame (the lab pipeline keeps exactly that as `timeSec`, important with variable frame rate), with OPTION_CLOSEST it sometimes picks the
 * next instead of the previous frame and decodes again from the previous key frame for every request. Sequential decoding
 * gives the exact pts at every frame, reads each source frame once and lets us do the cropping at full resolution (only the box) ourselves.
 */
class VideoDecoder(private val context: Context, private val uri: Uri) : FrameSource {
    /** Name of the decoder used, whether it is hardware accelerated, and whether the fallback to the software decoder was needed (after `decodeRaster`). */
    override var decoderName: String? = null
        private set
    override var decoderHardware: Boolean? = null
        private set
    override var softwareFallback: Boolean = false
        private set


    override fun probe(): VideoInfo {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            val (_, format) = videoTrack(ex)
            val srcW = format.getInteger(MediaFormat.KEY_WIDTH)
            val srcH = format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() else 30.0
            return VideoInfo(
                CropTransform.displayWidth(srcW, srcH, rotation), CropTransform.displayHeight(srcW, srcH, rotation), rotation,
                durationUs / 1e6, format.getString(MediaFormat.KEY_MIME)!!, fps,
            )
        } finally {
            ex.release()
        }
    }

    private fun videoTrack(ex: MediaExtractor): Pair<Int, MediaFormat> {
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) return i to f
        }
        error("Geen videospoor")
    }

    /**
     * Decodes the whole video and calls `onFrame(rasterIndex, ptsSec, frame)` for every raster frame 0 until `frameCount(duration, fps)`,
     * (from `startSec`) in ascending order. `frame` is only valid during the call. Cancellable via the coroutine.
     */
    override suspend fun decodeRaster(fps: Double, startSec: Double, onFrame: suspend (index: Int, ptsSec: Double, frame: YuvFrame) -> Unit) {
        var delivered = false
        val counting: suspend (Int, Double, YuvFrame) -> Unit = { i, p, f -> delivered = true; onFrame(i, p, f) }
        try {
            decodeWith(null, fps, startSec, counting)
        } catch (e: MediaCodec.CodecException) {
            // some (emulator) decoders do not accept buffer input: fall back to the Android software decoder
            if (delivered) throw e
            android.util.Log.w("RoeiCoach", "default decoder failed, falling back to software decoder", e)
            softwareFallback = true
            decodeWith(softwareDecoderName(probe().mime), fps, startSec, counting)
        }
    }

    private fun softwareDecoderName(mime: String): String? =
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } && (it.name.startsWith("c2.android.") || it.name.startsWith("OMX.google.")) }?.name

    private suspend fun decodeWith(codecName: String?, fps: Double, startSec: Double, onFrame: suspend (index: Int, ptsSec: Double, frame: YuvFrame) -> Unit) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val (track, format) = videoTrack(ex)
            ex.selectTrack(track)
            val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
            if (first > 0) ex.seekTo((first / fps * 1e6).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val durationSec = format.getLong(MediaFormat.KEY_DURATION) / 1e6
            val mapper = RasterMapper(fps, FrameRaster.frameCount(durationSec, fps), first)
            codec = if (codecName != null) MediaCodec.createByCodecName(codecName) else MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            decoderName = codec.name
            decoderHardware = codec.codecInfo.isHardwareAccelerated

            val info = MediaCodec.BufferInfo()
            val holder = FrameHolder()
            var inputDone = false
            var outputDone = false
            var bt709 = format.getInteger(MediaFormat.KEY_HEIGHT) >= 720
            var fullRange = false
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val size = ex.readSampleData(codec.getInputBuffer(ii)!!, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    oi >= 0 -> {
                        if (info.size > 0) {
                            val pts = info.presentationTimeUs / 1e6
                            if (holder.has) for (i in mapper.indicesBefore(pts)) onFrame(i, holder.pts, holder.frame(bt709, fullRange))
                            codec.getOutputImage(oi)?.use { holder.store(it, pts) }
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_COLOR_STANDARD)) bt709 = of.getInteger(MediaFormat.KEY_COLOR_STANDARD) != MediaFormat.COLOR_STANDARD_BT601_NTSC &&
                            of.getInteger(MediaFormat.KEY_COLOR_STANDARD) != MediaFormat.COLOR_STANDARD_BT601_PAL
                        if (of.containsKey(MediaFormat.KEY_COLOR_RANGE)) fullRange = of.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
                    }
                }
            }
            if (holder.has) for (i in mapper.remaining()) onFrame(i, holder.pts, holder.frame(bt709, fullRange))
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            ex.release()
        }
    }

    /** Keeps a copy of the last frame (the MediaCodec buffer goes back to the decoder as soon as the next frame is there). */
    private class FrameHolder {
        var has = false
        var pts = 0.0
        private var w = 0; private var h = 0; private var cl = 0; private var ct = 0
        private var y = ByteArray(0); private var u = ByteArray(0); private var v = ByteArray(0)
        private var ys = 0; private var yp = 0; private var us = 0; private var up = 0; private var vs = 0; private var vp = 0

        fun store(img: android.media.Image, pts: Double) {
            val planes = img.planes
            y = copy(planes[0].buffer, y); u = copy(planes[1].buffer, u); v = copy(planes[2].buffer, v)
            ys = planes[0].rowStride; yp = planes[0].pixelStride
            us = planes[1].rowStride; up = planes[1].pixelStride
            vs = planes[2].rowStride; vp = planes[2].pixelStride
            val c = img.cropRect
            w = c.width(); h = c.height(); cl = c.left; ct = c.top
            this.pts = pts
            has = true
        }

        private fun copy(b: java.nio.ByteBuffer, into: ByteArray): ByteArray {
            val d = b.duplicate()
            val a = if (into.size == d.remaining()) into else ByteArray(d.remaining())
            d.get(a)
            return a
        }

        fun frame(bt709: Boolean, fullRange: Boolean) = YuvFrame(w, h, cl, ct, y, ys, yp, u, us, up, v, vs, vp, bt709, fullRange)
    }
}
