package nl.roeicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.tasks.vision.core.RunningMode
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Roi

/**
 * De Android-invulling van [PoseDetector]: [PoseRunner] (MediaPipe) met een hergebruikte Bitmap (alleen opnieuw bij een andere uitsnedegrootte), zodat
 * dezelfde pixels dezelfde route volgen als vóór de splitsing van de orkestratie naar :core (ARGB-pixels -> `Bitmap.setPixels` -> `BitmapImageBuilder`).
 */
class AndroidPoseDetector(
    context: Context,
    model: PoseModel,
    mode: DetectMode,
    numPoses: Int,
    preferGpu: Boolean,
) : PoseDetector {
    private val runner = PoseRunner(context, model, preferGpu = preferGpu, mode = if (mode == DetectMode.VIDEO) RunningMode.VIDEO else RunningMode.IMAGE, numPoses = numPoses)
    private var bitmap: Bitmap? = null

    override val delegateUsed: String get() = runner.delegateUsed
    override var lastPrepareNs = 0L; private set
    override val lastBuildNs: Long get() = runner.lastBuildNs
    override val lastDetectNs: Long get() = runner.lastDetectNs
    override val lastConvertNs: Long get() = runner.lastConvertNs

    override fun detect(image: ArgbImage, timestampMs: Long): List<Pose> {
        val t0 = System.nanoTime()
        var b = bitmap
        if (b == null || b.width != image.width || b.height != image.height) {
            b?.recycle()
            b = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
            bitmap = b
        }
        b.setPixels(image.pixels, 0, image.width, 0, 0, image.width, image.height)
        lastPrepareNs = System.nanoTime() - t0
        return runner.detect(b, timestampMs)
    }

    override fun close() {
        runner.close()
        bitmap?.recycle(); bitmap = null
    }
}

/** Maakt [AndroidPoseDetector]s. */
class AndroidPoseDetectorFactory(private val context: Context) : PoseDetectorFactory {
    override fun create(model: PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean): PoseDetector =
        AndroidPoseDetector(context, model, mode, numPoses, preferGpu)
}

/** Dezelfde aanroep als vóór de splitsing: de volgcamera met MediaPipe op Android (galerij, ploeg en live). */
fun PersonFollower(
    context: Context,
    vw: Double,
    vh: Double,
    rotation: Int,
    fps: Double,
    initialRoi: Roi,
    preferGpu: Boolean = false,
    model: PoseModel = PoseModel.forUse(PoseUse.Live),
    fastDownscale: Boolean = false,
    crewGateTorsos: Double? = null,
    accept: ((Pose) -> Boolean)? = null,
    deferCommit: Boolean = false,
    abortAfter: Int = PersonFollower.ABORT_AFTER,
): PersonFollower = PersonFollower(AndroidPoseDetectorFactory(context), vw, vh, rotation, fps, initialRoi, preferGpu, model, fastDownscale, crewGateTorsos, accept, deferCommit, abortAfter)

/** Uitsnede naar een Bitmap, alleen voor de automatische roeierkeuze van de live-stand (de volger in :core gebruikt [FrameCropper]). */
internal class Cropper {
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)

    fun crop(frame: nl.roeicoach.video.YuvFrame, roi: Roi, rotation: Int, vw: Double, vh: Double, longSide: Double, allowAlias: Boolean = false): Bitmap {
        val size = nl.roeicoach.core.cropSizePx(roi, vw, vh, longSide)
        var b = bitmap
        if (b == null || b.width != size.width || b.height != size.height) {
            b?.recycle()
            b = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            bitmap = b
            pixels = IntArray(size.width * size.height)
        }
        nl.roeicoach.video.YuvCrop.cropToArgb(frame, roi, rotation, size.width, size.height, pixels, allowAlias)
        b.setPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        return b
    }

    fun release() { bitmap?.recycle(); bitmap = null }
}
