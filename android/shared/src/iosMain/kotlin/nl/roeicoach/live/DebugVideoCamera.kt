package nl.roeicoach.live

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.core.Roi
import nl.roeicoach.gallery.IosFrameSource
import nl.roeicoach.gallery.resolveIosVideoPath
import nl.roeicoach.ui.logError
import nl.roeicoach.video.YuvCrop
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.AVFoundation.AVAssetReader
import platform.AVFoundation.AVAssetReaderTrackOutput
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.tracksWithMediaType
import platform.CoreFoundation.CFRelease
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMTimeGetSeconds
import platform.Foundation.NSNumber
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.numberWithUnsignedInt
import kotlin.concurrent.Volatile

/** The pixels (0xAARRGGBB) as an image for Compose. */
private fun argbToImage(px: IntArray, w: Int, h: Int): ImageBitmap {
    val bytes = ByteArray(w * h * 4)
    var j = 0
    for (p in px) { bytes[j++] = p.toByte(); bytes[j++] = (p shr 8).toByte(); bytes[j++] = (p shr 16).toByte(); bytes[j++] = (p shr 24).toByte() } // BGRA, little-endian
    return Image.makeRaster(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL), bytes, w * 4).toComposeImageBitmap()
}

/**
 * Only for the CI and the simulator (no camera there): a video file from the app bundle plays in real time as the camera. The samples (420f, with their own timestamps) take the same route as
 * those of the real camera ([IosCaptureCore]): frames for the engine, the recording with `AVAssetWriter`, so that a CI run exercises the live engine, the writer, the sidecar and the session.
 * The screen shows the frames of the video itself (`LiveViewModel.replayFrame`, like the Android debug replay), every third frame.
 */
@OptIn(ExperimentalForeignApi::class)
class DebugVideoCameraSource(engine: LiveEngine, private val rt: LiveRuntime, private val vm: LiveViewModel) {
    val core = IosCaptureCore(engine, rt) { 0 }
    @Volatile var ended = false; private set
    @Volatile private var stop = false
    private var thread: LiveThread? = null

    fun start(path: String) {
        var n = 0
        val fb = IosFrameSource.FrameBuffer()
        val px = IntArray(PREVIEW_W * PREVIEW_H)
        core.previewSink = { pb, rot ->
            if (n++ % 3 == 0) {
                fb.copyFrom(pb)
                YuvCrop.cropToArgb(fb.frame(), Roi(0.0, 0.0, 1.0, 1.0), rot, PREVIEW_W, PREVIEW_H, px)
                vm.replayFrame = argbToImage(px, PREVIEW_W, PREVIEW_H)
            }
        }
        thread = rt.startThread("live-debug-camera", LiveThreadKind.Worker) {
            try { play(path) } catch (t: Throwable) { logError("RoeiCoach", "live: debug camera failed", t) } finally { ended = true }
        }
    }

    fun stopPlaying() { stop = true; thread?.interrupt() }

    private fun play(path: String) {
        val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(resolveIosVideoPath(path)), null)
        val track = asset.tracksWithMediaType(AVMediaTypeVideo).firstOrNull() as? AVAssetTrack ?: error("no video track in $path")
        val reader = AVAssetReader.assetReaderWithAsset(asset, null) ?: error("AVAssetReader")
        val output = AVAssetReaderTrackOutput.assetReaderTrackOutputWithTrack(track, outputSettings = mapOf<Any?, Any?>("PixelFormatType" to NSNumber.numberWithUnsignedInt(0x34323066u)))
        output.alwaysCopiesSampleData = false
        reader.addOutput(output)
        check(reader.startReading()) { "AVAssetReader.startReading: ${reader.error?.localizedDescription}" }
        val wall0 = rt.elapsedNs()
        var first = Double.NaN
        while (!stop) {
            val sb = output.copyNextSampleBuffer() ?: break
            try {
                val pts = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sb))
                if (first.isNaN()) first = pts
                // real time: the sample is delivered when its time has come, like a camera
                val due = wall0 + ((pts - first) * 1e9).toLong()
                while (!stop && rt.elapsedNs() < due) NSThread.sleepForTimeInterval(0.002)
                core.onVideo(sb)
            } finally {
                CFRelease(sb)
            }
        }
        reader.cancelReading()
    }

    private companion object { const val PREVIEW_W = 960; const val PREVIEW_H = 540 }
}
