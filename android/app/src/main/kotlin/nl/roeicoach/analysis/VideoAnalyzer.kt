package nl.roeicoach.analysis

import android.content.Context
import android.net.Uri
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoDecoder

/**
 * Android entry point for per-video image processing: the orchestration (frame choice, follow window, identity gate, re-detection, result) lives since 9c-2
 * in :core ([RiderExtractor], shared with iOS); only MediaCodec ([VideoDecoder]) and MediaPipe ([AndroidPoseDetectorFactory]) are added here.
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
     * App parameters: the defaults from :core (hand method, like the lab UI). The cycle method (hip and knee angle) is
     * better or worse per clip (J07 better, J06 much worse, see README), so not the default.
     */
    val PARAMS = DEFAULT_PARAMS
}
