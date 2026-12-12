package nl.roeicoach.gallery

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.plus
import kotlinx.cinterop.ByteVar
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nl.roeicoach.analysis.FrameSource
import nl.roeicoach.video.FrameRaster
import nl.roeicoach.video.RasterMapper
import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvFrame
import platform.AVFoundation.AVAssetReader
import platform.AVFoundation.AVAssetReaderStatusCompleted
import platform.AVFoundation.AVAssetReaderStatusFailed
import platform.AVFoundation.AVAssetReaderTrackOutput
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.tracksWithMediaType
import platform.CoreFoundation.CFRelease
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimeRangeMake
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
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.numberWithUnsignedInt
import platform.posix.memcpy

/**
 * Frames of a video on iOS with `AVAssetReader` + `AVAssetReaderTrackOutput` (phase 9c-2), behind the same [FrameSource] as `VideoDecoder` on Android.
 *
 * - Pixel format: bi-planar 4:2:0 with full range (`420f`, NV12): a Y plane and one plane with alternating Cb and Cr. That fits [YuvFrame] (u and v with pixel stride 2, v shifted by a byte),
 *   so the crop code from :core ([nl.roeicoach.video.YuvCrop]) is the same as on Android. AVFoundation converts limited-range source video to full range itself.
 * - Rotation: the reader delivers the frames as stored (before `preferredTransform`); [VideoInfo.rotation] (from [probeIosVideo]) tells the crop how much to rotate, as on Android.
 * - Grid and timestamps: the same convention as `VideoDecoder`: the last frame with pts <= `i / fps + margin` belongs to grid frame `i` ([RasterMapper]); the real pts is passed on as `timeSec`.
 * - Memory: an `autoreleasepool` per frame; the `CMSampleBuffer` is released right after the planes are copied to Kotlin arrays (two reused buffers, no pixel buffers held on to).
 * - Colour matrix: BT.709 from 720 lines of height, otherwise BT.601 (like the default of `VideoDecoder`); the pixel buffer attachment is not read.
 */
@OptIn(ExperimentalForeignApi::class)
class IosFrameSource(private val uri: String) : FrameSource {
    override fun probe(): VideoInfo = probeIosVideo(uri)

    override val decoderName: String get() = "AVAssetReader"

    /** Measured in the simulator CI: total copy time of the planes (ms) for the timing indication. */
    var copyMsTotal = 0.0; private set
    var framesRead = 0; private set

    override suspend fun decodeRaster(fps: Double, startSec: Double, onFrame: suspend (index: Int, ptsSec: Double, frame: YuvFrame) -> Unit) {
        val info = probe()
        val path = resolveIosVideoPath(uri)
        val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path), null)
        val track = asset.tracksWithMediaType(AVMediaTypeVideo).firstOrNull() as? AVAssetTrack ?: error("no video track in $path")
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val mapper = RasterMapper(fps, FrameRaster.frameCount(info.durationSec, fps), first)

        val reader = memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            AVAssetReader.assetReaderWithAsset(asset, err.ptr) ?: error("AVAssetReader: ${err.value?.localizedDescription}")
        }
        // 420f = kCVPixelFormatType_420YpCbCr8BiPlanarFullRange; the key is the value of kCVPixelBufferPixelFormatTypeKey
        val settings = mapOf<Any?, Any?>("PixelFormatType" to NSNumber.numberWithUnsignedInt(0x34323066u))
        val output = AVAssetReaderTrackOutput.assetReaderTrackOutputWithTrack(track, outputSettings = settings)
        output.alwaysCopiesSampleData = false
        reader.addOutput(output)
        if (first > 0) {
            // start a second earlier: the frame belonging to grid frame `first` has a pts before `first / fps`
            val from = maxOf(0.0, first / fps - 1.0)
            reader.timeRange = CMTimeRangeMake(CMTimeMakeWithSeconds(from, 600), CMTimeMakeWithSeconds(info.durationSec + 1.0, 600))
        }
        check(reader.startReading()) { "AVAssetReader.startReading: ${reader.error?.localizedDescription}" }

        var cur = FrameBuffer()
        var nxt = FrameBuffer()
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                var gotSample = false
                var pts = Double.NaN
                autoreleasepool {
                    val sb = output.copyNextSampleBuffer()
                    if (sb != null) {
                        gotSample = true
                        try {
                            val pb = CMSampleBufferGetImageBuffer(sb)
                            if (pb != null) {
                                val t0 = kotlin.time.TimeSource.Monotonic.markNow()
                                nxt.copyFrom(pb)
                                copyMsTotal += t0.elapsedNow().inWholeNanoseconds / 1e6
                                framesRead++
                                pts = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sb))
                            }
                        } finally {
                            CFRelease(sb)
                        }
                    }
                }
                if (!gotSample) break
                if (pts.isNaN()) continue
                // the PREVIOUS frame belongs to the grid frames before this pts; only then is it overwritten
                if (cur.has) for (i in mapper.indicesBefore(pts)) onFrame(i, cur.pts, cur.frame())
                nxt.pts = pts
                nxt.has = true
                val t = cur; cur = nxt; nxt = t
            }
            check(reader.status != AVAssetReaderStatusFailed) { "AVAssetReader failed: ${reader.error?.localizedDescription}" }
            if (cur.has) for (i in mapper.remaining()) onFrame(i, cur.pts, cur.frame())
        } finally {
            if (reader.status != AVAssetReaderStatusCompleted) reader.cancelReading()
        }
    }

    /** Copy of the last frame in Kotlin arrays (reused as long as the dimensions stay the same). */
    internal class FrameBuffer {
        var has = false
        var pts = 0.0
        private var w = 0
        private var h = 0
        private var y = ByteArray(0)
        private var cbcr = ByteArray(0)
        private var cr = ByteArray(0)
        private var yStride = 0
        private var cStride = 0

        fun copyFrom(pb: CVPixelBufferRef) {
            CVPixelBufferLockBaseAddress(pb, 1uL) // read-only
            try {
                require(CVPixelBufferGetPlaneCount(pb) >= 2uL) { "pixel buffer is not bi-planar" }
                w = CVPixelBufferGetWidth(pb).toInt()
                h = CVPixelBufferGetHeight(pb).toInt()
                yStride = CVPixelBufferGetBytesPerRowOfPlane(pb, 0uL).toInt()
                cStride = CVPixelBufferGetBytesPerRowOfPlane(pb, 1uL).toInt()
                val yBytes = yStride * CVPixelBufferGetHeightOfPlane(pb, 0uL).toInt()
                val cBytes = cStride * CVPixelBufferGetHeightOfPlane(pb, 1uL).toInt()
                if (y.size != yBytes) y = ByteArray(yBytes)
                if (cbcr.size != cBytes) { cbcr = ByteArray(cBytes); cr = ByteArray(cBytes) }
                val yBase = CVPixelBufferGetBaseAddressOfPlane(pb, 0uL) ?: error("no Y plane")
                val cBase = CVPixelBufferGetBaseAddressOfPlane(pb, 1uL) ?: error("no CbCr plane")
                y.usePinned { memcpy(it.addressOf(0), yBase, yBytes.convert()) }
                cbcr.usePinned { memcpy(it.addressOf(0), cBase, cBytes.convert()) }
                // Cr is the second byte of each pair: the same plane, shifted by a byte
                cr.usePinned { memcpy(it.addressOf(0), cBase.reinterpret<ByteVar>() + 1, (cBytes - 1).convert()) }
            } finally {
                CVPixelBufferUnlockBaseAddress(pb, 1uL)
            }
        }

        fun frame() = YuvFrame(w, h, 0, 0, y, yStride, 1, cbcr, cStride, 2, cr, cStride, 2, bt709 = h >= 720, fullRange = true)
    }
}
