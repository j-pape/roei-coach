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
 * MediaPipe Pose Landmarker (pose_landmarker_full of _heavy, Apache 2.0; zie [PoseModel]) in VIDEO-modus, dezelfde instellingen als het lab
 * (lab/src/pose/landmarker.ts): één persoon, drempels 0,5, tijdstempels in ms. Een nieuwe instantie per analyse-run, want
 * MediaPipe eist oplopende tijdstempels per instantie. De aanroeper sluit hem met [close].
 */
class PoseRunner(
    context: Context,
    /** Welk model: expliciet per gebruik. Opgenomen-video-analyse (galerij) gebruikt [PoseModel.HEAVY], de live-stand en het zoeken van personen [PoseModel.FULL]. */
    val model: PoseModel = PoseModel.FULL,
    /** GPU gewenst: bij een fout (geen ondersteuning, init mislukt) volgt automatisch de CPU-delegate; zie [delegateUsed]. */
    preferGpu: Boolean = false,
    minConfidence: Float = 0.5f,
    private val mode: RunningMode = RunningMode.VIDEO,
    numPoses: Int = 1,
) : AutoCloseable {
    /** "CPU", "GPU" of "CPU (GPU-terugval)". */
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
                android.util.Log.w("RoeiCoach", "GPU-delegate niet beschikbaar, terugval op CPU", e)
                used = "CPU (GPU-terugval)"
            }
        }
        landmarker = lm ?: build(Delegate.CPU)
        delegateUsed = used
    }

    /** Landmarks (genormaliseerd in de aangeboden bitmap) per gevonden persoon. */
    /** Tijd (ns) van de laatste aanroep, verdeeld: MPImage bouwen, het model (detect), en het omzetten van het resultaat. */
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
        /** Naam van het model dat de opgenomen-video-analyse gebruikt ([PoseModel.HEAVY]), voor info- en exportteksten. */
        val MODEL_NAME: String get() = PoseModel.analysis.modelName
    }
}

/**
 * Pose-modellen die als asset in de APK zitten. De Gradle-taken `fetchPoseModelFull` en `fetchPoseModelHeavy` voegen ze toe (niet in git).
 * Heavy is nauwkeuriger (lab-meting: rug-bijdrage ca. 7-9 % in plaats van ca. 15 % fout) maar ca. 3x trager per beeld; daarom
 * gebruikt alleen de analyse van opgenomen video heavy ([analysis]) en blijft de live-stand op full.
 */
enum class PoseModel(val modelName: String) {
    FULL("pose_landmarker_full"),
    HEAVY("pose_landmarker_heavy");

    val asset: String get() = "models/$modelName.task"

    companion object {
        /** Model voor de analyse van opgenomen video (galerij, ploeg). Alleen DebugAutoRun (debuggable builds, `--es debug_model full`) zet dit om voor tijdsvergelijkingen. */
        @Volatile var analysis: PoseModel = HEAVY
    }
}
