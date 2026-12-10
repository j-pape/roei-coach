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
 * Frames van een video op iOS met `AVAssetReader` + `AVAssetReaderTrackOutput` (fase 9c-2), achter dezelfde [FrameSource] als `VideoDecoder` op Android.
 *
 * - Pixelformaat: bi-planair 4:2:0 met vol bereik (`420f`, NV12): een Y-plaan en één plaan met afwisselend Cb en Cr. Dat past op [YuvFrame] (u en v met pixelstap 2, v een byte verschoven),
 *   dus de crop-code uit :core ([nl.roeicoach.video.YuvCrop]) is dezelfde als op Android. AVFoundation zet bronvideo met beperkt bereik zelf om naar vol bereik.
 * - Rotatie: de reader levert de frames zoals opgeslagen (vóór `preferredTransform`); [VideoInfo.rotation] (uit [probeIosVideo]) vertelt de crop hoeveel er gedraaid moet worden, net als op Android.
 * - Raster en tijdstempels: dezelfde afspraak als `VideoDecoder`: het laatste frame met pts <= `i / fps + marge` hoort bij rasterframe `i` ([RasterMapper]); de werkelijke pts gaat mee als `timeSec`.
 * - Geheugen: per frame een `autoreleasepool`; het `CMSampleBuffer` wordt direct losgelaten nadat de planen naar Kotlin-arrays zijn gekopieerd (twee hergebruikte buffers, geen pixelbuffers vastgehouden).
 * - Kleurmatrix: BT.709 vanaf 720 regels hoogte, anders BT.601 (zoals de standaard van `VideoDecoder`); de bijlage van de pixelbuffer wordt niet gelezen.
 */
@OptIn(ExperimentalForeignApi::class)
class IosFrameSource(private val uri: String) : FrameSource {
    override fun probe(): VideoInfo = probeIosVideo(uri)

    override val decoderName: String get() = "AVAssetReader"

    /** Gemeten per frame in de simulator-CI: kopieertijd van de planen (ms, gemiddeld) voor de tijdsindicatie. */
    var copyMsTotal = 0.0; private set
    var framesRead = 0; private set

    override suspend fun decodeRaster(fps: Double, startSec: Double, onFrame: suspend (index: Int, ptsSec: Double, frame: YuvFrame) -> Unit) {
        val info = probe()
        val path = resolveIosVideoPath(uri)
        val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path), null)
        val track = asset.tracksWithMediaType(AVMediaTypeVideo).firstOrNull() as? AVAssetTrack ?: error("geen videospoor in $path")
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val mapper = RasterMapper(fps, FrameRaster.frameCount(info.durationSec, fps), first)

        val reader = memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            AVAssetReader.assetReaderWithAsset(asset, err.ptr) ?: error("AVAssetReader: ${err.value?.localizedDescription}")
        }
        // 420f = kCVPixelFormatType_420YpCbCr8BiPlanarFullRange; de sleutel is de waarde van kCVPixelBufferPixelFormatTypeKey
        val settings = mapOf<Any?, Any?>("PixelFormatType" to NSNumber.numberWithUnsignedInt(0x34323066u))
        val output = AVAssetReaderTrackOutput.assetReaderTrackOutputWithTrack(track, outputSettings = settings)
        output.alwaysCopiesSampleData = false
        reader.addOutput(output)
        if (first > 0) {
            // begin een tel eerder: het frame dat bij rasterframe `first` hoort heeft een pts vóór `first / fps`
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
                // het VORIGE frame hoort bij de rasterframes vóór deze pts; pas daarna wordt het overschreven
                if (cur.has) for (i in mapper.indicesBefore(pts)) onFrame(i, cur.pts, cur.frame())
                nxt.pts = pts
                nxt.has = true
                val t = cur; cur = nxt; nxt = t
            }
            check(reader.status != AVAssetReaderStatusFailed) { "AVAssetReader mislukt: ${reader.error?.localizedDescription}" }
            if (cur.has) for (i in mapper.remaining()) onFrame(i, cur.pts, cur.frame())
        } finally {
            if (reader.status != AVAssetReaderStatusCompleted) reader.cancelReading()
        }
    }

    /** Kopie van het laatste frame in Kotlin-arrays (hergebruikt zolang de afmetingen gelijk blijven). */
    private class FrameBuffer {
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
            CVPixelBufferLockBaseAddress(pb, 1uL) // alleen lezen
            try {
                require(CVPixelBufferGetPlaneCount(pb) >= 2uL) { "pixelbuffer is niet bi-planair" }
                w = CVPixelBufferGetWidth(pb).toInt()
                h = CVPixelBufferGetHeight(pb).toInt()
                yStride = CVPixelBufferGetBytesPerRowOfPlane(pb, 0uL).toInt()
                cStride = CVPixelBufferGetBytesPerRowOfPlane(pb, 1uL).toInt()
                val yBytes = yStride * CVPixelBufferGetHeightOfPlane(pb, 0uL).toInt()
                val cBytes = cStride * CVPixelBufferGetHeightOfPlane(pb, 1uL).toInt()
                if (y.size != yBytes) y = ByteArray(yBytes)
                if (cbcr.size != cBytes) { cbcr = ByteArray(cBytes); cr = ByteArray(cBytes) }
                val yBase = CVPixelBufferGetBaseAddressOfPlane(pb, 0uL) ?: error("geen Y-plaan")
                val cBase = CVPixelBufferGetBaseAddressOfPlane(pb, 1uL) ?: error("geen CbCr-plaan")
                y.usePinned { memcpy(it.addressOf(0), yBase, yBytes.convert()) }
                cbcr.usePinned { memcpy(it.addressOf(0), cBase, cBytes.convert()) }
                // Cr is de tweede byte van elk paar: dezelfde plaan, een byte verschoven
                cr.usePinned { memcpy(it.addressOf(0), cBase.reinterpret<ByteVar>() + 1, (cBytes - 1).convert()) }
            } finally {
                CVPixelBufferUnlockBaseAddress(pb, 1uL)
            }
        }

        fun frame() = YuvFrame(w, h, 0, 0, y, yStride, 1, cbcr, cStride, 2, cr, cStride, 2, bt709 = h >= 720, fullRange = true)
    }
}
