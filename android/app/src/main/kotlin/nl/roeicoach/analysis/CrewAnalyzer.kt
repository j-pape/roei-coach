package nl.roeicoach.analysis

import android.content.Context
import android.net.Uri
import android.util.Log
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoDecoder

/** Android entry point for the crew analysis; the orchestration lives in :core ([CrewExtractor]), see [VideoAnalyzer]. */
object CrewAnalyzer {
    suspend fun extract(
        context: Context,
        uri: Uri,
        /** Start windows per seat; seat 0 = stroke, then towards the bow. */
        seeds: List<Roi>,
        startSec: Double = 0.0,
        fps: Double = VideoAnalyzer.FPS,
        preferGpu: Boolean = false,
        autoFoot: Boolean = true,
        hullStride: HullStep.Stride = HullStep.Stride.Every,
        onProgress: (done: Int, total: Int) -> Unit,
    ): CrewRaw = CrewExtractor.extract(
        VideoDecoder(context, uri), AndroidPoseDetectorFactory(context), seeds, startSec, fps, preferGpu, autoFoot, hullStride, { Log.i("RoeiCrew", it) }, onProgress,
    )
}
