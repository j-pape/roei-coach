package nl.roeicoach.analysis

import android.content.Context
import android.net.Uri
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoDecoder

/**
 * Android-ingang van de beeldverwerking per video: de orkestratie (frame-keuze, volgkader, identiteitspoort, herdetectie, resultaat) staat sinds 9c-2
 * in :core ([RiderExtractor], gedeeld met iOS); hier komen alleen MediaCodec ([VideoDecoder]) en MediaPipe ([AndroidPoseDetectorFactory]) bij.
 */
object VideoAnalyzer {
    const val FPS = RiderExtractor.FPS
    const val LONG_SIDE_PX = PersonFollower.LONG_SIDE_PX

    suspend fun extract(
        context: Context,
        uri: Uri,
        initialRoi: Roi,
        startSec: Double = 0.0,
        fps: Double = FPS,
        preferGpu: Boolean = false,
        footTap: Pt? = null,
        hullTracking: Boolean = true,
        autoFoot: Boolean = false,
        hullStride: HullStep.Stride = HullStep.Stride.Every,
        onProgress: (done: Int, total: Int) -> Unit,
    ): RawExtraction = RiderExtractor.extract(
        VideoDecoder(context, uri), AndroidPoseDetectorFactory(context), initialRoi, startSec, fps, preferGpu, footTap, hullTracking, autoFoot, hullStride, onProgress,
    )

    /**
     * Parameters van de app: de standaardwaarden uit :core (handmethode, zoals de lab-UI). De cyclusmethode (heup- en kniehoek) is
     * per clip wisselend beter of slechter (J07 beter, J06 veel slechter, zie README), dus geen standaard.
     */
    val PARAMS = DEFAULT_PARAMS
}
