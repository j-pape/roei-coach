package nl.roeicoach.analysis

import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvFrame

/**
 * Levert de frames van een video op het analyseraster ([nl.roeicoach.video.FrameRaster]): zelfde afspraak op elk platform. Android: MediaCodec
 * (`VideoDecoder`); iOS: AVAssetReader.
 */
interface FrameSource {
    /** Afmetingen na rotatie, rotatie (graden), duur en beeldsnelheid. */
    fun probe(): VideoInfo

    /**
     * Decodeert de hele video en roept `onFrame(rasterIndex, ptsSec, frame)` aan voor elk rasterframe `0 until frameCount(duur, fps)` (vanaf `startSec`)
     * in oplopende volgorde. `frame` is alleen geldig tijdens de aanroep. Annuleerbaar via de coroutine.
     */
    suspend fun decodeRaster(fps: Double, startSec: Double, onFrame: suspend (index: Int, ptsSec: Double, frame: YuvFrame) -> Unit)

    /** Informatie voor de analyse-info (na `decodeRaster`). */
    val decoderName: String? get() = null
    val decoderHardware: Boolean? get() = null
    val softwareFallback: Boolean get() = false
}
