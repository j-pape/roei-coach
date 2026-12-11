package nl.roeicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.Pose

/**
 * MediaPipe Pose Landmarker (pose_landmarker_full or _heavy, Apache 2.0; see [PoseModel]) in VIDEO mode, the same settings as the lab
 * (lab/src/pose/landmarker.ts): one person, thresholds 0.5, timestamps in ms. A new instance per analysis run, because
 * MediaPipe requires increasing timestamps per instance. The caller closes it with [close].
 */
class PoseRunner(
    context: Context,
    /** Which model: explicit per use. Recorded-video analysis (gallery) uses [PoseUse.RecordedAnalysis] (heavy), the live mode and the search for persons use [PoseUse.Live] and [PoseUse.FindPersons] (full). */
    val model: PoseModel = PoseModel.forUse(PoseUse.FindPersons),
    /** GPU wanted: on an error (no support, init failed) the CPU delegate follows automatically; see [delegateUsed]. */
    preferGpu: Boolean = false,
    minConfidence: Float = 0.5f,
    private val mode: RunningMode = RunningMode.VIDEO,
    numPoses: Int = 1,
) : AutoCloseable {
    /** "CPU", "GPU" or "CPU (GPU-terugval)". */
    val delegateUsed: String
    private val landmarker: PoseLandmarker

    init {
        fun build(delegate: Delegate) = PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(model.asset).setDelegate(delegate).build())
                .setRunningMode(mode)
                .setNumPoses(numPoses)
                .setMinPoseDetectionConfidence(minConfidence)
                .setMinPosePresenceConfidence(minConfidence)
                .setMinTrackingConfidence(minConfidence)
                .build(),
        )
        var lm: PoseLandmarker? = null
        var used = "CPU"
        if (preferGpu) {
            try {
                lm = build(Delegate.GPU)
                used = "GPU"
            } catch (e: Throwable) {
                android.util.Log.w("RoeiCoach", "GPU delegate not available, falling back to CPU", e)
                used = "CPU (GPU-terugval)"
            }
        }
        landmarker = lm ?: build(Delegate.CPU)
        delegateUsed = used
    }

    /** Landmarks (normalised in the supplied bitmap) per person found. */
    /** Time (ns) of the last call, split: building the MPImage, the model (detect), and converting the result. */
    var lastBuildNs = 0L; private set
    var lastDetectNs = 0L; private set
    var lastConvertNs = 0L; private set

    fun detect(bitmap: Bitmap, timestampMs: Long): List<Pose> {
        val t0 = System.nanoTime()
        val image = BitmapImageBuilder(bitmap).build()
        val t1 = System.nanoTime()
        val result = if (mode == RunningMode.VIDEO) landmarker.detectForVideo(image, timestampMs) else landmarker.detect(image)
        val t2 = System.nanoTime()
        val out = result.landmarks().map { p ->
            p.map { Landmark(it.x().toDouble(), it.y().toDouble(), it.z().toDouble(), it.visibility().orElse(0f).toDouble()) }
        }
        lastBuildNs = t1 - t0; lastDetectNs = t2 - t1; lastConvertNs = System.nanoTime() - t2
        return out
    }

    override fun close() = landmarker.close()

    companion object {
        /** Name of the model used by the recorded-video analysis ([PoseModel.HEAVY]), for info and export texts. */
        val MODEL_NAME: String get() = PoseModel.forUse(PoseUse.RecordedAnalysis).modelName
    }
}
