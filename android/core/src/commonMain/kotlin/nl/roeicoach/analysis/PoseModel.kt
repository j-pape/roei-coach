package nl.roeicoach.analysis

import kotlin.concurrent.Volatile

/** Waarvoor een pose-model gebruikt wordt; [PoseModel.forUse] bepaalt per doel het model (een plek, voor Android en iOS). */
enum class PoseUse {
    /** Analyse van een opgenomen video (galerij, ploeg). */
    RecordedAnalysis,
    /** De live-stand. */
    Live,
    /** Personen zoeken op een beeld (kiezen van de roeier, ploegzaaiing, herdetectie). */
    FindPersons,
}

/**
 * Pose-modellen (MediaPipe Pose Landmarker, float16). Op Android zitten ze als asset in de APK (de Gradle-taken `fetchPoseModelFull` en `fetchPoseModelHeavy` voegen ze toe, niet in git),
 * op iOS als app-resource. Heavy is nauwkeuriger (lab-meting: rug-bijdrage ca. 7-9 % in plaats van ca. 15 % fout) maar ca. 3x trager per beeld; daarom
 * gebruikt alleen de analyse van opgenomen video heavy en blijven de live-stand en het zoeken van personen op full (besluit 0.7.2, docs/fase-9b-plan.md).
 */
enum class PoseModel(val modelName: String) {
    FULL("pose_landmarker_full"),
    HEAVY("pose_landmarker_heavy");

    /** Bestandsnaam van het model, zonder map. */
    val fileName: String get() = "$modelName.task"

    /** Pad van het model als Android-asset. */
    val asset: String get() = "models/$fileName"

    companion object {
        /** Model voor de analyse van opgenomen video (galerij, ploeg). Alleen DebugAutoRun (debuggable builds, `--es debug_model full`) zet dit om voor tijdsvergelijkingen. */
        @Volatile var analysis: PoseModel = HEAVY

        /** Het model voor een doel: opgenomen video [analysis] (standaard heavy), live en personen zoeken full. */
        fun forUse(use: PoseUse): PoseModel = when (use) {
            PoseUse.RecordedAnalysis -> analysis
            PoseUse.Live, PoseUse.FindPersons -> FULL
        }
    }
}
