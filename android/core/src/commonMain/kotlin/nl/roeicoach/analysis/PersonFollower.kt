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

/** The pixel buffer that is reused as long as the crop keeps the same size (the platform converts the pixels to its own image type, see [PoseDetector]). */
class FrameCropper {
    private var image: ArgbImage? = null

    /** Time (ns) of the last call: YUV -> ARGB (the crop itself) and preparing the buffer; and whether the slow general path was used. */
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
 * The follow camera with identity tracking, per frame: crop of the Roi at full resolution, MediaPipe, mapping back to image coordinates,
 * the person closest to the previous position (jump check), re-detection when the rower is lost and stopping when he has been lost too long.
 * Shared by the gallery (`VideoAnalyzer`) and the live mode (`LiveEngine`): exactly the same code, hence the same result.
 * See the explanation at [VideoAnalyzer] for the identity rules.
 */
class PersonFollower(
    /** Creates the detectors (Android: MediaPipe, iOS: Swift bridge); `preferGpu` applies to the main detector. */
    private val detectors: PoseDetectorFactory,
    private val vw: Double,
    private val vh: Double,
    private val rotation: Int,
    fps: Double,
    initialRoi: Roi,
    preferGpu: Boolean = false,
    /** Pose model, also for re-detection. Gallery/crew: [PoseUse.RecordedAnalysis] (heavy); live: full. */
    private val model: PoseModel = PoseModel.forUse(PoseUse.Live),
    /** Live: the crop may be downscaled up to [YuvCrop.ALIAS_MAX_SCALE] x in the fast path (the gallery keeps the supersampling). */
    private val fastDownscale: Boolean = false,
    /**
     * Crew mode (phase 5a): identity and re-detection gate in trunk lengths (1.1 instead of 2.5; the seat spacing is 2.5-3 T) and a filter that
     * rejects candidates outside the stroke of this seat. With `deferCommit` the result is only processed after [commit], so that the crew loop can first
     * decide whether two followers are on the same person.
     */
    private val crewGateTorsos: Double? = null,
    private val accept: ((Pose) -> Boolean)? = null,
    private val deferCommit: Boolean = false,
    /** This many frames in a row lost: stop. Seats behind the stroke in a crew never stop (they keep re-detecting). */
    private val abortAfter: Int = ABORT_AFTER,
) : AutoCloseable {
    class Step(
        val chosen: Pose?,
        /** The frame in which `chosen` was found (on re-detection the wider search frame). */
        val usedRoi: Roi,
        /** The follow frame of this image (for the crop), `usedRoi` equals it except on re-detection. */
        val roi: Roi,
        /** Long side of the crop in source pixels. */
        val cropSourcePx: Int,
        /** The rower has been lost too long: the analysis must stop (identity can no longer be guaranteed). */
        val stopped: Boolean,
        val poseMs: Double,
        val cropMs: Double,
        val redetectMs: Double,
        /** Breakdown (ms): the crop itself, bitmap, building the MPImage, model, converting the result; the rest of the step (identity, follow frame) and whether the slow path was used. */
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
    /** Trunk length in source pixels of the last detection (for the live size warning); 0 = not yet known. */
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
        // preparing the image for the model (on Android: filling the Bitmap) counts as crop time, as it did before the crop and the detector were split
        val prepNs = pose.lastPrepareNs
        val cropDt = cropDt0 + prepNs
        val poseDt = MonoClock.nanoTime() - tp0 - prepNs
        cropNs += cropDt
        poseNs += poseDt
        // identity: the person closest to the previous position (the centre of the follow frame)
        val lost = misses >= LOST_AFTER && lastTorsoPx > 0
        val hx = if (lost) hint?.x ?: lastX else lastX
        val hy = if (lost) hint?.y ?: lastY else lastY
        val hinted = lost && hint != null
        val gate = if (lost) (if (hinted) HINT_GATE_TORSOS else (crewGateTorsos ?: REACQUIRE_GATE_TORSOS)) * lastTorsoPx else Double.MAX_VALUE
        // crew mode: the reference is the last seen position of the person (not the centre of the frame, which lags behind when the boat moves)
        val refX = if (crewGateTorsos != null && detected > 0) lastX else roi.x + roi.w / 2
        val refY = if (crewGateTorsos != null && detected > 0) lastY else roi.y + roi.h / 2
        val near = if (gate == Double.MAX_VALUE) PersonPick.nearest(persons, refX, refY, vw, vh)
        else PersonPick.nearest(persons, hx, hy, vw, vh, gate)
        var chosen: Pose? = persons.getOrNull(near)
        if (chosen != null && misses == 0) {
            // jump check: a person other than the one being followed (e.g. in a crew) does not count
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
                // for the full image only within 8 trunk lengths of the last position (otherwise it is probably someone else)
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

    /** Only with `deferCommit`: processes the result of [process]. `vetoed` = the crew loop declares this seat lost for this frame (same person as another seat). */
    fun commit(step: Step, vetoed: Boolean = false) {
        if (vetoed && step.chosen != null) {
            // the detection does not count: process as a miss (without repeating the re-detection bookkeeping)
            if (misses == 0) firstMissPts = lastPts
            misses++
            tracker.update(null)
        } else commitTail(step.chosen, step.usedRoi, step.roi)
    }

    private var lastPts = 0.0
    /**
     * Crew mode (5c): expected position (normalised) of a lost seat according to the rigid seat model (the seats still visible plus their last measured
     * mutual distance). As long as the seat is lost, this position serves as the reference for the gate and the re-detection instead of the last seen position: during a
     * long interruption (reeds in front of the camera, J03) the boat moves relative to the image and the last position is outdated.
     */
    var hint: Pt? = null
    /** Measured centre (normalised) and trunk length of the last accepted detection; for the crew model. */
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
         * One person in the crop, like the lab: more persons (numPoses > 1) noticeably changes the MediaPipe result (J06: 3 px median
         * landmark deviation and worse SPM, versus < 1 px with numPoses = 1). Identity is guarded with a jump check and re-detection.
         */
        private const val NUM_POSES = 1
        /** A person standing further than this many trunk lengths from the centre of the follow frame is another person (jump), unless we are already lost. */
        private const val JUMP_GATE_TORSOS = 2.5
        /** This many frames in a row lost (2 s): the position no longer says anything and another person would be followed, so stop and let the coach choose. */
        const val ABORT_AFTER = 60
        /** After a loss a candidate only counts if it lies within this many trunk lengths of the last position. */
        private const val REACQUIRE_GATE_TORSOS = 2.5
        /** Gate (trunk lengths) around the expected position from the seat model; the neighbour sits at >= 2.5 T, the hip shifts +-1 T relative to the mean position. */
        private const val HINT_GATE_TORSOS = 1.5
    }
}
