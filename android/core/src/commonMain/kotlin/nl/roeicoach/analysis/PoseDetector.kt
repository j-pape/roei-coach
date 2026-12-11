package nl.roeicoach.analysis

import nl.roeicoach.core.Pose

/**
 * A cropped image as ARGB pixels (`0xAARRGGBB` per Int, row by row), the format written by [nl.roeicoach.video.YuvCrop].
 * One instance is reused as long as the crop keeps the same size: the contents are only valid until the next crop.
 */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray)

/** VIDEO: increasing timestamps, MediaPipe tracks between frames (the rider analysis). IMAGE: single images (finding persons, re-detection). */
enum class DetectMode { VIDEO, IMAGE }

/**
 * Pose detector (on Android MediaPipe via `PoseRunner`, on iOS MediaPipeTasksVision via a Swift bridge). An instance belongs to one model, mode
 * and number of persons. VIDEO mode requires strictly increasing `timestampMs` per instance. The caller closes it with [close].
 */
interface PoseDetector : AutoCloseable {
    /** "CPU", "GPU" or "CPU (GPU fallback)". */
    val delegateUsed: String

    /** Landmarks (normalised within the given image) per detected person. */
    fun detect(image: ArgbImage, timestampMs: Long): List<Pose>

    /** Time (ns) of the last call, split into: preparing the image for the model (filling the bitmap), building the MPImage, the model, converting the result (timing info only). */
    val lastPrepareNs: Long get() = 0L
    val lastBuildNs: Long get() = 0L
    val lastDetectNs: Long get() = 0L
    val lastConvertNs: Long get() = 0L
}

/** Creates detectors; the model follows from the use via [PoseModel.forUse]. `preferGpu`: on failure the CPU delegate is used automatically. */
fun interface PoseDetectorFactory {
    fun create(model: PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean): PoseDetector
}
