package nl.roeicoach.analysis

import nl.roeicoach.core.DEFAULT_ROI_PARAMS
import nl.roeicoach.core.MonoClock
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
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
import kotlin.math.hypot

/** De pixelbuffer die hergebruikt wordt zolang de uitsnede even groot blijft (het platform zet de pixels om naar zijn eigen beeldtype, zie [PoseDetector]). */
class FrameCropper {
    private var image: ArgbImage? = null

    /** Tijd (ns) van de laatste aanroep: YUV -> ARGB (de crop zelf) en het klaarzetten van de buffer; en of het trage algemene pad is gebruikt. */
    var lastYuvNs = 0L; private set
    var lastBitmapNs = 0L; private set
    var lastGeneral = false; private set

    fun crop(frame: YuvFrame, roi: Roi, rotation: Int, vw: Double, vh: Double, longSide: Double, allowAlias: Boolean = false): ArgbImage {
        val tb0 = MonoClock.nanoTime()
        val size = cropSizePx(roi, vw, vh, longSide)
        var b = image
        if (b == null || b.width != size.width || b.height != size.height) {
            b = ArgbImage(size.width, size.height, IntArray(size.width * size.height))
            image = b
        }
        val ty0 = MonoClock.nanoTime()
        lastGeneral = YuvCrop.usesGeneralPath(frame, roi, rotation, size.width, size.height, allowAlias)
        YuvCrop.cropToArgb(frame, roi, rotation, size.width, size.height, b.pixels, allowAlias)
        val ty1 = MonoClock.nanoTime()
        lastYuvNs = ty1 - ty0
        lastBitmapNs = ty0 - tb0
        return b
    }

    fun release() { image = null }
}

/**
 * De volgcamera met identiteitsbewaking, per beeld: uitsnede van de Roi op volle resolutie, MediaPipe, terugzetten naar beeldcoördinaten,
 * de persoon het dichtst bij de vorige positie (sprongcontrole), herdetectie als de roeier kwijt is en stoppen als hij te lang kwijt is.
 * Gedeeld door de galerij (`VideoAnalyzer`) en de live-stand (`LiveEngine`): precies dezelfde code, dus dezelfde uitkomst.
 * Zie de uitleg bij [VideoAnalyzer] voor de identiteitsregels.
 */
class PersonFollower(
    /** Maakt de herkenners (Android: MediaPipe, iOS: Swift-brug); `preferGpu` hoort bij de hoofdherkenner. */
    private val detectors: PoseDetectorFactory,
    private val vw: Double,
    private val vh: Double,
    private val rotation: Int,
    fps: Double,
    initialRoi: Roi,
    preferGpu: Boolean = false,
    /** Pose-model, ook voor de herdetectie. Galerij/ploeg: [PoseUse.RecordedAnalysis] (heavy); live: full. */
    private val model: PoseModel = PoseModel.forUse(PoseUse.Live),
    /** Live: de uitsnede mag tot [YuvCrop.ALIAS_MAX_SCALE] x verkleind worden in het snelle pad (de galerij houdt de supersampling). */
    private val fastDownscale: Boolean = false,
    /**
     * Ploegstand (fase 5a): identiteits- en herdetectiepoort in romplengtes (1,1 in plaats van 2,5; de plaatsafstand is 2,5-3 T) en een filter dat
     * kandidaten buiten de slag van deze plaats weigert. Met `deferCommit` wordt het resultaat pas na [commit] verwerkt, zodat de ploeglus eerst
     * kan beslissen of twee volgers op dezelfde persoon zitten.
     */
    private val crewGateTorsos: Double? = null,
    private val accept: ((Pose) -> Boolean)? = null,
    private val deferCommit: Boolean = false,
    /** Zoveel beelden achtereen kwijt: stoppen. Plaatsen achter de slag in een ploeg stoppen nooit (ze blijven herdetecteren). */
    private val abortAfter: Int = ABORT_AFTER,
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
    private val main = FrameCropper()
    private val wideCropper = FrameCropper()
    private var wide: PoseDetector? = null
    private val pose = detectors.create(model, DetectMode.VIDEO, NUM_POSES, preferGpu)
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
        val t0 = MonoClock.nanoTime()
        val st = processInner(frame, pts, timestampMs)
        val total = (MonoClock.nanoTime() - t0) / 1e6
        val known = st.cropMs + st.poseMs + st.redetectMs
        return Step(
            st.chosen, st.usedRoi, st.roi, st.cropSourcePx, st.stopped, st.poseMs, st.cropMs, st.redetectMs,
            main.lastYuvNs / 1e6, (main.lastBitmapNs + pose.lastPrepareNs) / 1e6, pose.lastBuildNs / 1e6, pose.lastDetectNs / 1e6, pose.lastConvertNs / 1e6,
            maxOf(0.0, total - known), main.lastGeneral, st.chosen == null,
        )
    }

    private fun processInner(frame: YuvFrame, pts: Double, timestampMs: Long): Step {
        lastPts = pts
        val roi = tracker.roi
        val tc0 = MonoClock.nanoTime()
        val img = main.crop(frame, roi, rotation, vw, vh, LONG_SIDE_PX, fastDownscale)
        val cropDt0 = MonoClock.nanoTime() - tc0
        val srcPx = CropMath.sourceLongSidePx(roi, frame.width, frame.height, rotation)
        cropMin = minOf(cropMin, srcPx); cropMax = maxOf(cropMax, srcPx); crops.add(srcPx.toDouble())
        val tp0 = MonoClock.nanoTime()
        val persons = pose.detect(img, timestampMs).map { mapPoseFromRoi(it, roi) }.let { l -> accept?.let { f -> l.filter(f) } ?: l }
        // het klaarzetten van het beeld voor het model (op Android: de Bitmap vullen) hoort bij de crop, zoals voordat de crop en de herkenner gesplitst waren
        val prepNs = pose.lastPrepareNs
        val cropDt = cropDt0 + prepNs
        val poseDt = MonoClock.nanoTime() - tp0 - prepNs
        cropNs += cropDt
        poseNs += poseDt
        // identiteit: de persoon het dichtst bij de vorige positie (het midden van het volgkader)
        val lost = misses >= LOST_AFTER && lastTorsoPx > 0
        val hx = if (lost) hint?.x ?: lastX else lastX
        val hy = if (lost) hint?.y ?: lastY else lastY
        val hinted = lost && hint != null
        val gate = if (lost) (if (hinted) HINT_GATE_TORSOS else (crewGateTorsos ?: REACQUIRE_GATE_TORSOS)) * lastTorsoPx else Double.MAX_VALUE
        // ploegstand: de referentie is de laatst geziene positie van de persoon (niet het midden van het kader, dat achterloopt als de boot beweegt)
        val refX = if (crewGateTorsos != null && detected > 0) lastX else roi.x + roi.w / 2
        val refY = if (crewGateTorsos != null && detected > 0) lastY else roi.y + roi.h / 2
        val near = if (gate == Double.MAX_VALUE) PersonPick.nearest(persons, refX, refY, vw, vh)
        else PersonPick.nearest(persons, hx, hy, vw, vh, gate)
        var chosen: Pose? = persons.getOrNull(near)
        if (chosen != null && misses == 0) {
            // sprongcontrole: een andere persoon dan de gevolgde (bijv. in een ploeg) telt niet mee
            val c = PersonPick.centre(chosen, vw, vh)
            val t = torsoMeasure(chosen, 0.4, vw, vh)?.torsoPx ?: lastTorsoPx
            if (c != null && t > 0 && hypot((c.x - refX) * vw, (c.y - refY) * vh) > (crewGateTorsos ?: JUMP_GATE_TORSOS) * t) chosen = null
        }
        var usedRoi = roi
        var redetectDt = 0L
        if (chosen == null) {
            if (misses == 0) firstMissPts = pts
            misses++
            if (misses >= abortAfter) {
                stoppedAt = firstMissPts
                return Step(null, roi, roi, srcPx, true, poseDt / 1e6, cropDt / 1e6, 0.0)
            }
            if (misses >= LOST_AFTER && (misses - LOST_AFTER) % REDETECT_EVERY == 0) {
                if (misses == LOST_AFTER) lostEpisodes++
                val full = misses - LOST_AFTER >= FULL_FRAME_AFTER - LOST_AFTER
                val region = if (full) Roi(0.0, 0.0, 1.0, 1.0)
                else clampRoi(Roi(hx - 1.5 * lastRoi.w, hy - 1.5 * lastRoi.h, 3 * lastRoi.w, 3 * lastRoi.h))
                val tr0 = MonoClock.nanoTime()
                if (wide == null) wide = detectors.create(model, DetectMode.IMAGE, 5, false)
                val wb = wideCropper.crop(frame, region, rotation, vw, vh, WIDE_LONG_SIDE_PX)
                val cands = wide!!.detect(wb, 0).map { mapPoseFromRoi(it, region) }
                // bij het volledige beeld alleen binnen 8 romplengtes van de laatste positie (anders is het waarschijnlijk een ander)
                val maxD = if (hinted) HINT_GATE_TORSOS * lastTorsoPx else if (crewGateTorsos != null && lastTorsoPx > 0) crewGateTorsos * lastTorsoPx else if (full && lastTorsoPx > 0) 8 * lastTorsoPx else Double.MAX_VALUE
                val k = PersonPick.nearest(cands, hx, hy, vw, vh, maxD)
                redetectDt = MonoClock.nanoTime() - tr0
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
        val step = Step(chosen, usedRoi, roi, srcPx, false, poseDt / 1e6, cropDt / 1e6, redetectDt / 1e6)
        if (!deferCommit) commitTail(chosen, usedRoi, roi)
        return step
    }

    private fun commitTail(chosen: Pose?, usedRoi: Roi, roi: Roi) {
        if (chosen != null) {
            misses = 0
            detected++
            PersonPick.centre(chosen, vw, vh)?.let { lastX = it.x; lastY = it.y }
            torsoMeasure(chosen, 0.4, vw, vh)?.let { lastTorsoPx = it.torsoPx; torsos.add(it.torsoPx) }
            if (usedRoi === roi) lastRoi = roi
        }
        tracker.update(chosen)
    }

    /** Alleen met `deferCommit`: verwerkt het resultaat van [process]. `vetoed` = de ploeglus verklaart deze plaats dit beeld kwijt (zelfde persoon als een andere plaats). */
    fun commit(step: Step, vetoed: Boolean = false) {
        if (vetoed && step.chosen != null) {
            // de detectie telt niet: verwerk als gemis (zonder de herdetectie-bookkeeping te herhalen)
            if (misses == 0) firstMissPts = lastPts
            misses++
            tracker.update(null)
        } else commitTail(step.chosen, step.usedRoi, step.roi)
    }

    private var lastPts = 0.0
    /**
     * Ploegstand (5c): verwachte plek (genormaliseerd) van een kwijte plaats volgens het stijve zitplaatsmodel (de nog zichtbare plaatsen plus hun laatst gemeten
     * onderlinge afstand). Zolang de plaats kwijt is geldt deze plek als referentie voor de poort en de herdetectie in plaats van de laatst geziene positie: bij een
     * lange onderbreking (riet voor de camera, J03) beweegt de boot zich ten opzichte van het beeld en is de laatste plek verouderd.
     */
    var hint: Pt? = null
    /** Gemeten centrum (genormaliseerd) en romplengte van de laatste geaccepteerde detectie; voor het ploegmodel. */
    val lastCentre: Pt? get() = if (detected > 0) Pt(lastX, lastY) else null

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
        const val ABORT_AFTER = 60
        /** Na verlies telt een kandidaat alleen als hij binnen zoveel romplengtes van de laatste positie ligt. */
        private const val REACQUIRE_GATE_TORSOS = 2.5
        /** Poort (romplengtes) rond de verwachte plek uit het zitplaatsmodel; de buurman zit op >= 2,5 T, de heup schuift +-1 T t.o.v. de gemiddelde plek. */
        private const val HINT_GATE_TORSOS = 1.5
    }
}
