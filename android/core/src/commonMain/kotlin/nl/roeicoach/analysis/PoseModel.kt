package nl.roeicoach.analysis

import kotlin.concurrent.Volatile

/** What a pose model is used for; [PoseModel.forUse] determines the model per purpose (one place, for Android and iOS). */
enum class PoseUse {
    /** Analysis of a recorded video (gallery, crew). */
    RecordedAnalysis,
    /** The live mode. */
    Live,
    /** Finding people in an image (choosing the rower, crew seeding, re-detection). */
    FindPersons,
}

/**
 * Pose models (MediaPipe Pose Landmarker, float16). On Android they are an asset in the APK (the Gradle tasks `fetchPoseModelFull` and `fetchPoseModelHeavy` add them, not in git),
 * on iOS as an app resource. Heavy is more accurate (lab measurement: back contribution ca. 7-9 % instead of ca. 15 % error) but ca. 3x slower per frame; therefore
 * only the analysis of recorded video uses heavy, and the live mode and finding people stay on full (decision 0.7.2, docs/fase-9b-plan.md).
 */
enum class PoseModel(val modelName: String) {
    FULL("pose_landmarker_full"),
    HEAVY("pose_landmarker_heavy");

    /** File name of the model, without directory. */
    val fileName: String get() = "$modelName.task"

    /** Path of the model as Android asset. */
    val asset: String get() = "models/$fileName"

    companion object {
        /** Model for the analysis of recorded video (gallery, crew). Only DebugAutoRun (debuggable builds, `--es debug_model full`) switches this for timing comparisons. */
        @Volatile var analysis: PoseModel = HEAVY

        /** The model for a purpose: recorded video [analysis] (default heavy), live and finding people full. */
        fun forUse(use: PoseUse): PoseModel = when (use) {
            PoseUse.RecordedAnalysis -> analysis
            PoseUse.Live, PoseUse.FindPersons -> FULL
        }
    }
}
