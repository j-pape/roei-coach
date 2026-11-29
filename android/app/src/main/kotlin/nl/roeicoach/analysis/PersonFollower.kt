package nl.roeicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.tasks.vision.core.RunningMode
import nl.roeicoach.core.DEFAULT_ROI_PARAMS
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Roi
import nl.roeicoach.core.RoiTracker
import nl.roeicoach.core.RoiTrackerContext
import nl.roeicoach.core.clampRoi
import nl.roeicoach.core.cropSizePx
import nl.roeicoach.core.mapPoseFromRoi
import nl.roeicoach.core.torsoMeasure
import nl.roeicoach.video.PersonPick
import nl.roeicoach.video.YuvCrop
import nl.roeicoach.video.YuvFrame

/** Bitmap + pixelbuffer die hergebruikt worden zolang de uitsnede even groot blijft. */
internal class Cropper {
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)

    /** Tijd (ns) van de laatste aanroep: YUV -> ARGB (de crop zelf) en Bitmap (aanmaken en setPixels); en of het trage algemene pad is gebruikt. */
    var lastYuvNs = 0L; private set
    var lastBitmapNs = 0L; private set
    var lastGeneral = false; private set

    fun crop(frame: YuvFrame, roi: Roi, rotation: Int, vw: Double, vh: Double, longSide: Double, allowAlias: Boolean = false): Bitmap {
        val tb0 = System.nanoTime()
        val size = cropSizePx(roi, vw, vh, longSide)
        var b = bitmap
        if (b == null || b.width != size.width || b.height != size.height) {
            b?.recycle()
            b = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            bitmap = b
            pixels = IntArray(size.width * size.height)
        }
        val ty0 = System.nanoTime()
        lastGeneral = YuvCrop.usesGeneralPath(frame, roi, rotation, size.width, size.height, allowAlias)
        YuvCrop.cropToArgb(frame, roi, rotation, size.width, size.height, pixels, allowAlias)
        val ty1 = System.nanoTime()
        b!!.setPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
        lastYuvNs = ty1 - ty0
        lastBitmapNs = (ty0 - tb0) + (System.nanoTime() - ty1)
        return b
    }

    fun release() { bitmap?.recycle(); bitmap = null }
}

/**
 * De volgcamera met identiteitsbewaking, per beeld: uitsnede van de Roi op volle resolutie, MediaPipe, terugzetten naar beeldcoördinaten,
 * de persoon het dichtst bij de vorige positie (sprongcontrole), herdetectie als de roeier kwijt is en stoppen als hij te lang kwijt is.
 * Gedeeld door de galerij (`VideoAnalyzer`) en de live-stand (`LiveEngine`): precies dezelfde code, dus dezelfde uitkomst.
 * Zie de uitleg bij [VideoAnalyzer] voor de identiteitsregels.
 */
class PersonFollower(
    private val context: Context,
    private val vw: Double,
    private val vh: Double,
    private val rotation: Int,
    fps: Double,
    initialRoi: Roi,
    preferGpu: Boolean = false,
    /** Live: de uitsnede mag tot [YuvCrop.ALIAS_MAX_SCALE] x verkleind worden in het snelle pad (de galerij houdt de supersampling). */
    private val fastDownscale: Boolean = false,
) : AutoCloseable {
    class Step(
        val chosen: Pose?,
        /** Het kader waarin `chosen` is gevonden (bij herdetectie het ruimere zoekkader). */
        val usedRoi: Roi,
        /** Het volgkader van dit beeld (voor de uitsnede), `usedRoi` is daar gelijk aan behalve bij herdetectie. */
        val roi: Roi,
        /** Lange zijde van de uitsnede in bronpixels. */
        val cropSourcePx: Int,
        /** De roeier is te lang kwijt: de analyse moet stoppen (identiteit niet meer te garanderen). */
        val stopped: Boolean,
        val poseMs: Double,
        val cropMs: Double,
        val redetectMs: Double,
        /** Verdeling (ms): de crop zelf, bitmap, MPImage bouwen, model, resultaat omzetten; de rest van de stap (identiteit, volgkader) en of het trage pad is gebruikt. */
        val cropYuvMs: Double = 0.0, val cropBitmapMs: Double = 0.0, val mpImageMs: Double = 0.0, val detectMs: Double = 0.0, val convertMs: Double = 0.0,
        val restMs: Double = 0.0, val generalPath: Boolean = false, val lost: Boolean = false,
    )

    private val ctx = RoiTrackerContext(vw, vh, fps)
    private var tracker = RoiTracker(initialRoi, DEFAULT_ROI_PARAMS, ctx)
    private val main = Cropper()
    private val wideCropper = Cropper()
    private var wide: PoseRunner? = null
    private val pose = PoseRunner(context, preferGpu = preferGpu, numPoses = NUM_POSES)
    val delegateUsed: String get() = pose.delegateUsed

    private var misses = 0
    private var lastX = initialRoi.x + initialRoi.w / 2
    private var lastY = initialRoi.y + initialRoi.h / 2
    private var lastRoi = initialRoi
    private var lastTorsoPx = 0.0
    private var firstMissPts = 0.0

    var detected = 0; private set
    var lostEpisodes = 0; private set
    var refound = 0; private set
    var stoppedAt: Double? = null; private set
    var cropNs = 0L; private set
    var poseNs = 0L; private set
    var redetectNs = 0L; private set
    var cropMin = Int.MAX_VALUE; private set
    var cropMax = 0; private set
    val torsos = ArrayList<Double>()
    val crops = ArrayList<Double>()
    /** Romplengte in bronpixels van de laatste detectie (voor de grootte-waarschuwing live); 0 = nog niet bekend. */
    val lastTorsoPxNow: Double get() = lastTorsoPx
    val currentRoi: Roi get() = tracker.roi
    val missCount: Int get() = misses

    fun process(frame: YuvFrame, pts: Double, timestampMs: Long): Step {
        val t0 = System.nanoTime()
        val st = processInner(frame, pts, timestampMs)
        val total = (System.nanoTime() - t0) / 1e6
        val known = st.cropMs + st.poseMs + st.redetectMs
        return Step(
            st.chosen, st.usedRoi, st.roi, st.cropSourcePx, st.stopped, st.poseMs, st.cropMs, st.redetectMs,
            main.lastYuvNs / 1e6, main.lastBitmapNs / 1e6, pose.lastBuildNs / 1e6, pose.lastDetectNs / 1e6, pose.lastConvertNs / 1e6,
            maxOf(0.0, total - known), main.lastGeneral, st.chosen == null,
        )
    }

    private fun processInner(frame: YuvFrame, pts: Double, timestampMs: Long): Step {
        val roi = tracker.roi
        val tc0 = System.nanoTime()
        val bmp = main.crop(frame, roi, rotation, vw, vh, LONG_SIDE_PX, fastDownscale)
        val cropDt = System.nanoTime() - tc0
        cropNs += cropDt
        val srcPx = CropMath.sourceLongSidePx(roi, frame.width, frame.height, rotation)
        cropMin = minOf(cropMin, srcPx); cropMax = maxOf(cropMax, srcPx); crops.add(srcPx.toDouble())
        val tp0 = System.nanoTime()
        val persons = pose.detect(bmp, timestampMs).map { mapPoseFromRoi(it, roi) }
        val poseDt = System.nanoTime() - tp0
        poseNs += poseDt
        // identiteit: de persoon het dichtst bij de vorige positie (het midden van het volgkader)
        val gate = if (misses >= LOST_AFTER && lastTorsoPx > 0) REACQUIRE_GATE_TORSOS * lastTorsoPx else Double.MAX_VALUE
        val near = if (gate == Double.MAX_VALUE) PersonPick.nearest(persons, roi.x + roi.w / 2, roi.y + roi.h / 2, vw, vh)
        else PersonPick.nearest(persons, lastX, lastY, vw, vh, gate)
        var chosen: Pose? = persons.getOrNull(near)
        if (chosen != null && misses == 0) {
            // sprongcontrole: een andere persoon dan de gevolgde (bijv. in een ploeg) telt niet mee
            val c = PersonPick.centre(chosen, vw, vh)
            val t = torsoMeasure(chosen, 0.4, vw, vh)?.torsoPx ?: lastTorsoPx
            if (c != null && t > 0 && kotlin.math.hypot((c.x - (roi.x + roi.w / 2)) * vw, (c.y - (roi.y + roi.h / 2)) * vh) > JUMP_GATE_TORSOS * t) chosen = null
        }
        var usedRoi = roi
        var redetectDt = 0L
        if (chosen == null) {
            if (misses == 0) firstMissPts = pts
            misses++
            if (misses >= ABORT_AFTER) {
                stoppedAt = firstMissPts
                return Step(null, roi, roi, srcPx, true, poseDt / 1e6, cropDt / 1e6, 0.0)
            }
            if (misses >= LOST_AFTER && (misses - LOST_AFTER) % REDETECT_EVERY == 0) {
                if (misses == LOST_AFTER) lostEpisodes++
                val full = misses - LOST_AFTER >= FULL_FRAME_AFTER - LOST_AFTER
                val region = if (full) Roi(0.0, 0.0, 1.0, 1.0)
                else clampRoi(Roi(lastX - 1.5 * lastRoi.w, lastY - 1.5 * lastRoi.h, 3 * lastRoi.w, 3 * lastRoi.h))
                val tr0 = System.nanoTime()
                if (wide == null) wide = PoseRunner(context, mode = RunningMode.IMAGE, numPoses = 5)
                val wb = wideCropper.crop(frame, region, rotation, vw, vh, WIDE_LONG_SIDE_PX)
                val cands = wide!!.detect(wb, 0).map { mapPoseFromRoi(it, region) }
                // bij het volledige beeld alleen binnen 8 romplengtes van de laatste positie (anders is het waarschijnlijk een ander)
                val maxD = if (full && lastTorsoPx > 0) 8 * lastTorsoPx else Double.MAX_VALUE
                val k = PersonPick.nearest(cands, lastX, lastY, vw, vh, maxD)
                redetectDt = System.nanoTime() - tr0
                redetectNs += redetectDt
                if (k >= 0) {
                    chosen = cands[k]
                    usedRoi = region
                    refound++
                    val c = PersonPick.centre(chosen, vw, vh)!!
                    tracker = RoiTracker(clampRoi(Roi(c.x - lastRoi.w / 2, c.y - lastRoi.h / 2, lastRoi.w, lastRoi.h)), DEFAULT_ROI_PARAMS, ctx)
                }
            }
        }
        if (chosen != null) {
            misses = 0
            detected++
            PersonPick.centre(chosen, vw, vh)?.let { lastX = it.x; lastY = it.y }
            torsoMeasure(chosen, 0.4, vw, vh)?.let { lastTorsoPx = it.torsoPx; torsos.add(it.torsoPx) }
            if (usedRoi === roi) lastRoi = roi
        }
        tracker.update(chosen)
        return Step(chosen, usedRoi, roi, srcPx, false, poseDt / 1e6, cropDt / 1e6, redetectDt / 1e6)
    }

    override fun close() {
        main.release(); wideCropper.release(); wide?.close(); pose.close()
    }

    companion object {
        const val LONG_SIDE_PX = 512.0
        private const val WIDE_LONG_SIDE_PX = 768.0
        private const val LOST_AFTER = 10
        private const val REDETECT_EVERY = 10
        private const val FULL_FRAME_AFTER = 30
        /**
         * Eén persoon in de uitsnede, zoals het lab: meer personen (numPoses > 1) verandert de MediaPipe-uitkomst merkbaar (J06: 3 px mediane
         * landmarkafwijking en slechtere SPM, tegen < 1 px bij numPoses = 1). Identiteit wordt bewaakt met een sprongcontrole en herdetectie.
         */
        private const val NUM_POSES = 1
        /** Een persoon die verder dan zoveel romplengtes van het midden van het volgkader staat is een andere persoon (sprong), tenzij we al kwijt zijn. */
        private const val JUMP_GATE_TORSOS = 2.5
        /** Zoveel beelden achtereen kwijt (2 s): de positie zegt niets meer en een andere persoon zou worden gevolgd, dus stoppen en de coach laten kiezen. */
        private const val ABORT_AFTER = 60
        /** Na verlies telt een kandidaat alleen als hij binnen zoveel romplengtes van de laatste positie ligt. */
        private const val REACQUIRE_GATE_TORSOS = 2.5
    }
}
