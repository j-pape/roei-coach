package nl.roeicoach.shared.pose

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import nl.roeicoach.analysis.ArgbImage
import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.analysis.PoseDetector
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.Pose
import kotlin.time.TimeSource

// The link with MediaPipe on iOS (phase 9c-2). MediaPipeTasksVision is a binary xcframework from SPM; Swift (`iosApp/Sources/Pose/SwiftPoseBackend.swift`) implements
// the two interfaces below and puts its factory in [PoseBridge] at startup. Kotlin then only sees the shared interface `nl.roeicoach.analysis.PoseDetector`
// (via [IosPoseDetector]), so the orchestration in :core is the same as on Android.

/** (Prefixed with Pose: MediaPipe already has a Landmark type in Swift.) One detected body point: x and y normalised (0..1 over the image), z relative, visibility 0..1. */
data class PoseLandmark(val x: Float, val y: Float, val z: Float, val visibility: Float)

/** One MediaPipe PoseLandmarker (model, mode and number of persons are fixed); implemented by Swift. */
@OptIn(ExperimentalForeignApi::class)
interface IosPoseBackend {
    /** "CPU", "GPU" or "CPU (GPU fallback)". */
    val delegateUsed: String

    /**
     * Detects persons in a BGRA image (`pixels` points to `width * height` Ints `0xAARRGGBB`, little-endian = BGRA in memory; only valid during the call).
     * Returns the landmarks of all persons one after the other, 33 per person (empty = nobody found or an error). `timestampMs` is only for VIDEO mode.
     */
    fun detect(pixels: COpaquePointer?, width: Int, height: Int, timestampMs: Long): List<PoseLandmark>

    fun close()
}

/** Creates backends; null if the model is missing from the app or loading failed. `modelName` is [PoseModel.modelName] (the file `<name>.task` is in the app bundle). */
interface IosPoseBackendFactory {
    fun create(modelName: String, video: Boolean, numPoses: Int, preferGpu: Boolean): IosPoseBackend?
}

/** Where the Swift side puts its factory (`PoseBridge.shared.factory = SwiftPoseBackendFactory()`). */
object PoseBridge {
    var factory: IosPoseBackendFactory? = null
}

/** [PoseDetector] on iOS: passes the cropped ARGB image on to the Swift backend. */
@OptIn(ExperimentalForeignApi::class)
class IosPoseDetector(model: PoseModel, private val mode: DetectMode, numPoses: Int, preferGpu: Boolean) : PoseDetector {
    private val backend: IosPoseBackend = (PoseBridge.factory ?: error("PoseBridge.factory is not set (Swift bridge missing)"))
        .create(model.modelName, mode == DetectMode.VIDEO, numPoses, preferGpu)
        ?: error("Pose model ${model.fileName} could not be loaded (missing from the app bundle?)")

    override val delegateUsed: String get() = backend.delegateUsed
    override var lastDetectNs = 0L; private set
    override var lastConvertNs = 0L; private set

    override fun detect(image: ArgbImage, timestampMs: Long): List<Pose> {
        val t0 = TimeSource.Monotonic.markNow()
        val flat = image.pixels.usePinned { backend.detect(it.addressOf(0), image.width, image.height, timestampMs) }
        val t1 = TimeSource.Monotonic.markNow()
        lastDetectNs = (t1 - t0).inWholeNanoseconds
        val out = ArrayList<Pose>(flat.size / POINTS)
        var i = 0
        while (i + POINTS <= flat.size) {
            out.add(List(POINTS) { k -> flat[i + k].let { Landmark(it.x.toDouble(), it.y.toDouble(), it.z.toDouble(), it.visibility.toDouble()) } })
            i += POINTS
        }
        lastConvertNs = t1.elapsedNow().inWholeNanoseconds
        return out
    }

    override fun close() = backend.close()

    private companion object { const val POINTS = 33 }
}

/** Creates [IosPoseDetector]s for the shared orchestration. */
object IosPoseDetectorFactory : PoseDetectorFactory {
    override fun create(model: PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean): nl.roeicoach.analysis.PoseDetector = IosPoseDetector(model, mode, numPoses, preferGpu)
}
