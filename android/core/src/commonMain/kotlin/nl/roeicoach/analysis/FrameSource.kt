package nl.roeicoach.analysis

import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvFrame

/**
 * Supplies the frames of a video on the analysis grid ([nl.roeicoach.video.FrameRaster]): the same convention on every platform. Android: MediaCodec
 * (`VideoDecoder`); iOS: AVAssetReader.
 */
interface FrameSource {
    /** Dimensions after rotation, rotation (degrees), duration and frame rate. */
    fun probe(): VideoInfo

    /**
     * Decodes the whole video and calls `onFrame(gridIndex, ptsSec, frame)` for every grid frame `0 until frameCount(duration, fps)` (from `startSec`)
     * in increasing order. `frame` is only valid during the call. Cancellable via the coroutine.
     */
    suspend fun decodeRaster(fps: Double, startSec: Double, onFrame: suspend (index: Int, ptsSec: Double, frame: YuvFrame) -> Unit)

    /** Information for the analysis info (after `decodeRaster`). */
    val decoderName: String? get() = null
    val decoderHardware: Boolean? get() = null
    val softwareFallback: Boolean get() = false
}
