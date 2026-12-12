package nl.roeicoach.live

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import nl.roeicoach.data.appSupportDir
import nl.roeicoach.ui.logWarn
import platform.AVFoundation.AVAssetWriter
import platform.AVFoundation.AVAssetWriterInput
import platform.AVFoundation.AVAssetWriterStatusCompleted
import platform.AVFoundation.AVAssetWriterStatusFailed
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVVideoAverageBitRateKey
import platform.AVFoundation.AVVideoCodecKey
import platform.AVFoundation.AVVideoCodecTypeH264
import platform.AVFoundation.AVVideoCompressionPropertiesKey
import platform.AVFoundation.AVVideoExpectedSourceFrameRateKey
import platform.AVFoundation.AVVideoHeightKey
import platform.AVFoundation.AVVideoProfileLevelH264HighAutoLevel
import platform.AVFoundation.AVVideoProfileLevelKey
import platform.AVFoundation.AVVideoWidthKey
import platform.AVFoundation.AVEncoderBitRateKey
import platform.AVFoundation.AVFormatIDKey
import platform.AVFoundation.AVNumberOfChannelsKey
import platform.AVFoundation.AVSampleRateKey
import platform.CoreGraphics.CGAffineTransformMakeRotation
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreVideo.CVPixelBufferGetBaseAddressOfPlane
import platform.CoreVideo.CVPixelBufferGetBytesPerRowOfPlane
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetHeightOfPlane
import platform.CoreVideo.CVPixelBufferGetPlaneCount
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferRef
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSLock
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.numberWithUnsignedInt
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.time.TimeSource

/** The rotation (degrees, clockwise) that the camera frames need to be upright on the screen: follows the interface orientation, kept by the platform ([IosLivePlatform]). */
object IosLiveOrientation {
    @Volatile var rotation = 0
}

/** The folder of the recorded videos: the same one as the copies of chosen videos, so that a session keeps its video and the cleanup leaves it alone. */
internal fun iosVideosDir(): String = appSupportDir().toString() + "/videos"

/**
 * The part of the live camera on iOS that is the same for the real camera ([IosLiveCamera]) and the test video ([DebugVideoCameraSource]): sample buffers (420f, NV12) in, frames for the
 * [LiveEngine] and the recording with `AVAssetWriter` out (phase 9c-4).
 *
 * Frames: the same rules as `LiveCamera.analyze` on Android: only when the engine wants them, at most `targetFps` (the recording stays 30 fps), only with a free buffer (else dropped), the
 * time in seconds since the first frame, the planes copied into the pooled frame (the CbCr plane serves as u and v with pixel stride 2, v shifted a byte).
 *
 * Recording: `AVAssetWriter` fed with the very same sample buffers (see docs/fase-9b-plan.md, "Uitkomst 9c-4"), so the video frames and the frames in the sidecar share one clock.
 * H.264 in an MP4 container with the display rotation as track transform; audio (AAC) if the microphone may be used.
 */
@OptIn(ExperimentalForeignApi::class)
class IosCaptureCore(private val engine: LiveEngine, private val rt: LiveRuntime, private val rotation: () -> Int) : CameraSource {
    override val timestampSource = "REALTIME"
    @Volatile override var clockRef: Pair<Long, Long> = 0L to 0L; private set
    @Volatile override var lastFrameSec = 0.0; private set
    @Volatile private var t0Ns = Long.MIN_VALUE
    private var lastAcceptedSec = -1.0

    /** Set by the camera: changes the zoom. */
    var zoomHandler: ((Float) -> Unit)? = null
    /** Debug: sees every video sample (for the preview picture of the test video). */
    var previewSink: ((CVPixelBufferRef, Int) -> Unit)? = null
    @Volatile var droppedByWriter = 0; private set

    override fun cameraNsAt(sec: Double): Long? = if (t0Ns == Long.MIN_VALUE) null else t0Ns + (sec * 1e9).roundToLong()
    override fun analysisSecOfPhone(phoneNanos: Long): Double? = if (t0Ns == Long.MIN_VALUE) null else (phoneNanos - t0Ns) / 1e9
    override fun setZoom(ratio: Float) { zoomHandler?.invoke(ratio) }

    // ---------------------------------------------------------------- frames
    /** A video sample from the camera (or the test video); called on the camera thread. */
    fun onVideo(sb: CMSampleBufferRef) {
        val pb = CMSampleBufferGetImageBuffer(sb) ?: return
        val ptsNs = (CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sb)) * 1e9).roundToLong()
        if (t0Ns == Long.MIN_VALUE) t0Ns = ptsNs
        val sec = (ptsNs - t0Ns) / 1e9
        lastFrameSec = sec
        val rot = rotation()
        handleRecording(sb, pb, ptsNs, rot)
        previewSink?.invoke(pb, rot)
        if (!engine.wantsFrames) return
        // 15 fps fallback: drop every 2nd frame (the recording stays 30 fps)
        if (lastAcceptedSec >= 0 && sec - lastAcceptedSec < 0.92 / engine.targetFps) return
        val pf = engine.pool.obtain() ?: run { engine.stats.framesDropped++; return }
        val c0 = TimeSource.Monotonic.markNow()
        copyPlanes(pb, pf, rot)
        val ms = c0.elapsedNow().inWholeNanoseconds / 1e6
        engine.stats.copyMs = engine.stats.mix(engine.stats.copyMs, ms, engine.stats.framesIn)
        engine.stats.copy.add(ms)
        pf.timeSec = sec
        lastAcceptedSec = sec
        engine.offer(pf)
    }

    private fun copyPlanes(pb: CVPixelBufferRef, pf: PooledFrame, rot: Int) {
        CVPixelBufferLockBaseAddress(pb, 1uL) // read-only
        try {
            require(CVPixelBufferGetPlaneCount(pb) >= 2uL) { "pixel buffer is not bi-planar" }
            val w = CVPixelBufferGetWidth(pb).toInt()
            val h = CVPixelBufferGetHeight(pb).toInt()
            val yStride = CVPixelBufferGetBytesPerRowOfPlane(pb, 0uL).toInt()
            val cStride = CVPixelBufferGetBytesPerRowOfPlane(pb, 1uL).toInt()
            val yBytes = yStride * CVPixelBufferGetHeightOfPlane(pb, 0uL).toInt()
            val cBytes = cStride * CVPixelBufferGetHeightOfPlane(pb, 1uL).toInt()
            if (pf.y.size != yBytes) pf.y = ByteArray(yBytes)
            if (pf.u.size != cBytes) pf.u = ByteArray(cBytes)
            if (pf.v.size != cBytes) pf.v = ByteArray(cBytes)
            val yBase = CVPixelBufferGetBaseAddressOfPlane(pb, 0uL) ?: error("no Y plane")
            val cBase = CVPixelBufferGetBaseAddressOfPlane(pb, 1uL) ?: error("no CbCr plane")
            pf.y.usePinned { memcpy(it.addressOf(0), yBase, yBytes.convert()) }
            pf.u.usePinned { memcpy(it.addressOf(0), cBase, cBytes.convert()) }
            // Cr is the second byte of each pair: the same plane, shifted by a byte
            pf.v.usePinned { memcpy(it.addressOf(0), cBase.reinterpret<ByteVar>() + 1, (cBytes - 1).convert()) }
            pf.setLayout(yStride, 1, cStride, 2, cStride, 2, w, h, 0, 0, rot, bt709 = true, fullRange = true)
        } finally {
            CVPixelBufferUnlockBaseAddress(pb, 1uL)
        }
    }

    // ---------------------------------------------------------------- recording
    private class Request(val name: String, val withAudio: Boolean, val onStarted: (Double) -> Unit, val onFinished: (RecordResult) -> Unit)

    private class Rec(
        val path: String, val writer: AVAssetWriter, val video: AVAssetWriterInput, val audio: AVAssetWriterInput?,
        val startPtsNs: Long, val request: Request,
    ) {
        var lastPtsNs = startPtsNs
        var finishing = false
    }

    private val recLock = NSLock()
    private var pending: Request? = null
    private var rec: Rec? = null
    @Volatile private var stopRequested = false

    override val isRecording: Boolean get() = locked { pending != null || rec != null }

    override fun startRecording(displayName: String, withAudio: Boolean, onStarted: (Double) -> Unit, onFinished: (RecordResult) -> Unit): Boolean {
        return locked {
            if (pending != null || rec != null) return@locked false
            clockRef = rt.elapsedNs() to rt.elapsedNs()
            stopRequested = false
            pending = Request(displayName, withAudio, onStarted, onFinished)
            true
        }
    }

    override fun stopRecording() { stopRequested = true }

    private inline fun <T> locked(block: () -> T): T { recLock.lock(); try { return block() } finally { recLock.unlock() } }

    private fun onMain(block: () -> Unit) { dispatch_async(dispatch_get_main_queue()) { block() } }

    /** Starts the writer at the first sample after the request, appends the samples, and finishes the file after [stopRecording]. Called for every video sample, on the camera thread. */
    private fun handleRecording(sb: CMSampleBufferRef, pb: CVPixelBufferRef, ptsNs: Long, rot: Int) {
        val (running, req) = locked { rec to (if (rec == null) pending else null) }
        var cur = running
        if (cur == null && req != null) {
            if (stopRequested) { // stopped before the first frame: nothing to save
                locked { pending = null }
                onMain { req.onFinished(RecordResult(null, 2, 0.0)) }
                return
            }
            cur = startWriter(req, sb, pb, ptsNs, rot)
            val started = cur
            locked { pending = null; rec = started }
            if (started == null) { onMain { req.onFinished(RecordResult(null, 1, 0.0)) }; return }
            val sec = (ptsNs - t0Ns) / 1e9
            onMain { req.onStarted(sec) }
        }
        if (cur == null) return
        if (cur.finishing) return
        if (stopRequested) { finishWriter(cur); return }
        if (cur.video.readyForMoreMediaData) {
            if (cur.video.appendSampleBuffer(sb)) cur.lastPtsNs = ptsNs else droppedByWriter++
        } else droppedByWriter++
    }

    /** An audio sample (only while recording, after the first video frame). */
    fun onAudio(sb: CMSampleBufferRef) {
        val cur = rec ?: return
        if (cur.finishing) return
        val a = cur.audio ?: return
        if (a.readyForMoreMediaData) a.appendSampleBuffer(sb)
    }

    private fun startWriter(req: Request, sb: CMSampleBufferRef, pb: CVPixelBufferRef, ptsNs: Long, rot: Int): Rec? = try {
        val w = CVPixelBufferGetWidth(pb).toInt()
        val h = CVPixelBufferGetHeight(pb).toInt()
        val dir = iosVideosDir()
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        val path = "$dir/${req.name}.mp4"
        NSFileManager.defaultManager.removeItemAtPath(path, null)
        val writer = memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            AVAssetWriter.assetWriterWithURL(NSURL.fileURLWithPath(path), AVFileTypeMPEG4, err.ptr) ?: error("AVAssetWriter: ${err.value?.localizedDescription}")
        }
        // H.264 at about 12 Mbit/s for 1080p30 (CameraX picks about the same for FHD); the display rotation goes in the track transform, like the rotation of an Android recording
        val videoSettings = mapOf<Any?, Any?>(
            AVVideoCodecKey to AVVideoCodecTypeH264, AVVideoWidthKey to w, AVVideoHeightKey to h,
            AVVideoCompressionPropertiesKey to mapOf<Any?, Any?>(AVVideoAverageBitRateKey to 12_000_000, AVVideoExpectedSourceFrameRateKey to 30, AVVideoProfileLevelKey to AVVideoProfileLevelH264HighAutoLevel),
        )
        val video = AVAssetWriterInput.assetWriterInputWithMediaType(AVMediaTypeVideo, outputSettings = videoSettings)
        video.expectsMediaDataInRealTime = true
        video.transform = when (((rot % 360) + 360) % 360) {
            90 -> CGAffineTransformMakeRotation(PI / 2)
            180 -> CGAffineTransformMakeRotation(PI)
            270 -> CGAffineTransformMakeRotation(3 * PI / 2)
            else -> CGAffineTransformMakeRotation(0.0)
        }
        check(writer.canAddInput(video)) { "cannot add the video input" }
        writer.addInput(video)
        var audio: AVAssetWriterInput? = null
        if (req.withAudio) {
            // AAC, mono, 44.1 kHz, 96 kbit/s (kAudioFormatMPEG4AAC = 'aac ')
            val audioSettings = mapOf<Any?, Any?>(AVFormatIDKey to NSNumber.numberWithUnsignedInt(0x61616320u), AVSampleRateKey to 44100.0, AVNumberOfChannelsKey to 1, AVEncoderBitRateKey to 96000)
            val a = AVAssetWriterInput.assetWriterInputWithMediaType(AVMediaTypeAudio, outputSettings = audioSettings)
            a.expectsMediaDataInRealTime = true
            if (writer.canAddInput(a)) { writer.addInput(a); audio = a }
        }
        check(writer.startWriting()) { "startWriting: ${writer.error?.localizedDescription}" }
        writer.startSessionAtSourceTime(CMSampleBufferGetPresentationTimeStamp(sb))
        Rec(path, writer, video, audio, ptsNs, req)
    } catch (t: Throwable) {
        logWarn("RoeiCoach", "live: the video writer could not start", t)
        null
    }

    private fun finishWriter(cur: Rec) {
        cur.finishing = true
        cur.video.markAsFinished()
        cur.audio?.markAsFinished()
        val dur = (cur.lastPtsNs - cur.startPtsNs) / 1e9
        cur.writer.finishWritingWithCompletionHandler {
            val ok = cur.writer.status == AVAssetWriterStatusCompleted
            val code = if (ok) 0 else (cur.writer.error?.code?.toInt() ?: -1)
            if (cur.writer.status == AVAssetWriterStatusFailed) logWarn("RoeiCoach", "live: video writer failed: ${cur.writer.error?.localizedDescription}")
            locked { rec = null }
            onMain { cur.request.onFinished(RecordResult(if (ok) cur.path else null, code, dur)) }
        }
    }
}
