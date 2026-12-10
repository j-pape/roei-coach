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

// De koppeling met MediaPipe op iOS (fase 9c-2). MediaPipeTasksVision is een binair xcframework uit SPM; Swift (`iosApp/Sources/Pose/SwiftPoseBackend.swift`) implementeert
// de twee interfaces hieronder en zet zijn fabriek bij het starten in [PoseBridge]. Kotlin ziet daarna alleen de gedeelde interface `nl.roeicoach.analysis.PoseDetector`
// (via [IosPoseDetector]), dus de orkestratie in :core is dezelfde als op Android.

/** (Naam met voorvoegsel Pose: MediaPipe heeft in Swift al een type Landmark.) Eén herkend lichaamspunt: x en y genormaliseerd (0..1 over het beeld), z relatief, zichtbaarheid 0..1. */
data class PoseLandmark(val x: Float, val y: Float, val z: Float, val visibility: Float)

/** Eén MediaPipe-PoseLandmarker (model, modus en aantal personen liggen vast); door Swift geïmplementeerd. */
@OptIn(ExperimentalForeignApi::class)
interface IosPoseBackend {
    /** "CPU", "GPU" of "CPU (GPU-terugval)". */
    val delegateUsed: String

    /**
     * Herkent personen in een BGRA-beeld (`pixels` wijst naar `width * height` Int's `0xAARRGGBB`, little-endian = BGRA in het geheugen; alleen geldig tijdens de aanroep).
     * Geeft de landmarks van alle personen achter elkaar, 33 per persoon (leeg = niemand gevonden of een fout). `timestampMs` is alleen voor de VIDEO-modus.
     */
    fun detect(pixels: COpaquePointer?, width: Int, height: Int, timestampMs: Long): List<PoseLandmark>

    fun close()
}

/** Maakt backends; null als het model ontbreekt in de app of het laden mislukte. `modelName` is [PoseModel.modelName] (het bestand `<naam>.task` zit in de app-bundle). */
interface IosPoseBackendFactory {
    fun create(modelName: String, video: Boolean, numPoses: Int, preferGpu: Boolean): IosPoseBackend?
}

/** Plek waar de Swift-kant zijn fabriek neerzet (`PoseBridge.shared.factory = SwiftPoseBackendFactory()`). */
object PoseBridge {
    var factory: IosPoseBackendFactory? = null
}

/** [PoseDetector] op iOS: zet het bijgesneden ARGB-beeld door naar de Swift-backend. */
@OptIn(ExperimentalForeignApi::class)
class IosPoseDetector(model: PoseModel, private val mode: DetectMode, numPoses: Int, preferGpu: Boolean) : PoseDetector {
    private val backend: IosPoseBackend = (PoseBridge.factory ?: error("PoseBridge.factory is niet gezet (Swift-brug ontbreekt)"))
        .create(model.modelName, mode == DetectMode.VIDEO, numPoses, preferGpu)
        ?: error("Posemodel ${model.fileName} kon niet worden geladen (ontbreekt in de app-bundle?)")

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

/** Maakt [IosPoseDetector]s voor de gedeelde orkestratie. */
object IosPoseDetectorFactory : PoseDetectorFactory {
    override fun create(model: PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean): nl.roeicoach.analysis.PoseDetector = IosPoseDetector(model, mode, numPoses, preferGpu)
}
