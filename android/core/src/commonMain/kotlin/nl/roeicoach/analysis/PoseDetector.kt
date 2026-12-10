package nl.roeicoach.analysis

import nl.roeicoach.core.Pose

/**
 * Een bijgesneden beeld als ARGB-pixels (`0xAARRGGBB` per Int, rij na rij), het formaat dat [nl.roeicoach.video.YuvCrop] schrijft.
 * Eén instantie wordt hergebruikt zolang de uitsnede even groot blijft: de inhoud is alleen geldig tot de volgende crop.
 */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray)

/** VIDEO: oplopende tijdstempels, MediaPipe volgt tussen beelden (de analyse van de roeier). IMAGE: losse beelden (zoeken van personen, herdetectie). */
enum class DetectMode { VIDEO, IMAGE }

/**
 * Pose-herkenner (op Android MediaPipe via `PoseRunner`, op iOS MediaPipeTasksVision via een Swift-brug). Een instantie hoort bij één model, modus
 * en aantal personen. VIDEO-modus eist strikt oplopende `timestampMs` per instantie. De aanroeper sluit hem met [close].
 */
interface PoseDetector : AutoCloseable {
    /** "CPU", "GPU" of "CPU (GPU-terugval)". */
    val delegateUsed: String

    /** Landmarks (genormaliseerd in het aangeboden beeld) per gevonden persoon. */
    fun detect(image: ArgbImage, timestampMs: Long): List<Pose>

    /** Tijd (ns) van de laatste aanroep, verdeeld in: het beeld voor het model klaarzetten (bitmap vullen), de MPImage bouwen, het model, het resultaat omzetten (alleen voor de tijdsinfo). */
    val lastPrepareNs: Long get() = 0L
    val lastBuildNs: Long get() = 0L
    val lastDetectNs: Long get() = 0L
    val lastConvertNs: Long get() = 0L
}

/** Maakt herkenners; het model volgt uit het doel via [PoseModel.forUse]. `preferGpu`: bij een fout volgt automatisch de CPU-delegate. */
fun interface PoseDetectorFactory {
    fun create(model: PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean): PoseDetector
}
