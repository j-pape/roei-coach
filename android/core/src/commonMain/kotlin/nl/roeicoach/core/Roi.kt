// Corresponds to lab/src/analysis/roi.ts
// Tracking camera: frame around the rower (ROI), smoothed with an alpha-beta filter; wide view crop.
package nl.roeicoach.core

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Rectangle in normalised image coordinates of the full frame (0..1, y down). */
data class Roi(val x: Double, val y: Double, val w: Double, val h: Double)

data class RoiTrackerParams(
    /** Minimum visibility of shoulder/hip to count. */
    val minVisibility: Double = 0.4,
    /** Minimum width and height of the frame as a fraction of the frame. */
    val minSize: Double = 0.04,
    /** Frame width and height in torso lengths (shoulder-hip distance, in pixels). */
    val roiWidthTorsos: Double = 6.0,
    val roiHeightTorsos: Double = 4.0,
    /** Window (s) for the median of the torso length: at least one stroke. */
    val scaleWindowSec: Double = 2.5,
    /** Time constant (s) with which the frame size follows the median. */
    val sizeTimeConstantSec: Double = 2.0,
    /** Alpha-beta filter on the centre of the torso (per frame): position correction and velocity correction. */
    val alpha: Double = 0.3,
    val beta: Double = 0.04,
    /** Measurements further than this many torso lengths from the prediction are ignored (outlier)... */
    val gateTorsos: Double = 2.5,
    /** ...but after this many consecutive ignored measurements we trust the new position again. */
    val relockAfter: Int = 5,
    /** After this many consecutive frames without a usable measurement the frame returns to the start frame. */
    val resetAfterMisses: Int = 90,
    /** Without a measurement the frame grows by this fraction per frame (searching), up to `maxGrow` times the normal size. */
    val growthPerMiss: Double = 0.04,
    val maxGrow: Double = 2.5,
)

val DEFAULT_ROI_PARAMS = RoiTrackerParams()

/** Image dimensions and analysis frame rate: needed to compute torso lengths in pixels and time constants in frames. */
data class RoiTrackerContext(val width: Double = 1.0, val height: Double = 1.0, val fps: Double = 30.0)

/** Body points for the outline: nose, shoulders through wrists, hips through feet (no face/fingers). */
private val BODY_POINTS = intArrayOf(
    LM.nose,
    LM.leftShoulder, LM.rightShoulder, LM.leftElbow, LM.rightElbow, LM.leftWrist, LM.rightWrist,
    LM.leftHip, LM.rightHip, LM.leftKnee, LM.rightKnee, LM.leftAnkle, LM.rightAnkle,
    LM.leftHeel, LM.rightHeel, LM.leftFootIndex, LM.rightFootIndex,
)

fun clampRoi(r: Roi, minSize: Double = 0.01): Roi {
    val w = min(1.0, max(minSize, r.w))
    val h = min(1.0, max(minSize, r.h))
    val x = min(1 - w, max(0.0, r.x))
    val y = min(1 - h, max(0.0, r.y))
    return Roi(x, y, w, h)
}

/** Converts a landmark in frame coordinates (0..1 within the crop) to full-frame coordinates. */
fun mapLandmarkFromRoi(lm: Landmark, roi: Roi): Landmark =
    // z has the same scale as x in MediaPipe (width of the input image): scale along with the frame width.
    Landmark(roi.x + lm.x * roi.w, roi.y + lm.y * roi.h, lm.z * roi.w, lm.v)

fun mapPoseFromRoi(pose: Pose, roi: Roi): Pose = pose.map { mapLandmarkFromRoi(it, roi) }

/** Inverse mapping (full frame to frame), mainly for tests. */
fun mapLandmarkToRoi(lm: Landmark, roi: Roi): Landmark = Landmark((lm.x - roi.x) / roi.w, (lm.y - roi.y) / roi.h, lm.z / roi.w, lm.v)

class PixelSize(val width: Int, val height: Int)

/** Pixel dimensions of the crop whose long side is `longSidePx` (keeping the frame's aspect ratio). */
fun cropSizePx(roi: Roi, videoWidth: Double, videoHeight: Double, longSidePx: Double): PixelSize {
    val pw = roi.w * videoWidth
    val ph = roi.h * videoHeight
    val s = longSidePx / max(pw, ph)
    return PixelSize(max(1, jsRound(pw * s)), max(1, jsRound(ph * s)))
}

/** Outline (full frame, normalised) of the visible body points, or null. */
fun poseBounds(pose: Pose, minVisibility: Double): Roi? {
    var x0 = Double.POSITIVE_INFINITY
    var y0 = Double.POSITIVE_INFINITY
    var x1 = Double.NEGATIVE_INFINITY
    var y1 = Double.NEGATIVE_INFINITY
    var n = 0
    for (i in BODY_POINTS) {
        val l = pose.getOrNull(i) ?: continue
        if (l.v < minVisibility) continue
        x0 = min(x0, l.x); x1 = max(x1, l.x)
        y0 = min(y0, l.y); y1 = max(y1, l.y)
        n++
    }
    return if (n < 4) null else Roi(x0, y0, x1 - x0, y1 - y0)
}

class TorsoMeasure(val x: Double, val y: Double, val torsoPx: Double)

/** Centre and length of the torso (shoulders to hips) from a pose, or null. */
fun torsoMeasure(pose: Pose, minVisibility: Double, width: Double, height: Double): TorsoMeasure? {
    fun mean(ids: IntArray): Pt? {
        val pts = ids.toList().mapNotNull { pose.getOrNull(it) }.filter { it.v >= minVisibility }
        if (pts.isEmpty()) return null
        return Pt(pts.fold(0.0) { a, l -> a + l.x } / pts.size, pts.fold(0.0) { a, l -> a + l.y } / pts.size)
    }
    val sh = mean(intArrayOf(LM.leftShoulder, LM.rightShoulder)) ?: return null
    val hp = mean(intArrayOf(LM.leftHip, LM.rightHip)) ?: return null
    val torsoPx = hypot((sh.x - hp.x) * width, (sh.y - hp.y) * height)
    if (torsoPx < 1e-6) return null
    return TorsoMeasure((sh.x + hp.x) / 2, (sh.y + hp.y) / 2, torsoPx)
}

/**
 * Tracking camera for the rower. Position and size of the frame are decoupled:
 * - size = fixed number of torso lengths (shoulder-hip, stroke-invariant; wrists, feet and knees do not count),
 *   median over `scaleWindowSec` and adjusted slowly with time constant `sizeTimeConstantSec`;
 * - position = centre of the torso (shoulders and hips), smoothed with an alpha-beta filter (constant velocity).
 *   Missed detections are bridged by extrapolation, outliers ignored.
 * Without a measurement the frame grows slowly (searching); after `resetAfterMisses` back to the start frame.
 * Until enough torso measurements are available (5) the size of the start frame applies; after that the size is adopted once and
 * follows the median.
 */
class RoiTracker(
    private val initial: Roi,
    private val params: RoiTrackerParams = DEFAULT_ROI_PARAMS,
    private val ctx: RoiTrackerContext = RoiTrackerContext(),
) {
    private var current: Roi = clampRoi(initial, params.minSize)
    private var pos: Pt? = null
    private var vx = 0.0
    private var vy = 0.0
    private var scalePx: Double? = null
    private val samples = ArrayList<Double>()
    private var misses = 0
    private var rejects = 0
    private var searchScale = 1.0
    private val w0: Double = current.w
    private val h0: Double = current.h

    val roi: Roi get() = current

    /** Pass the landmarks (full-frame coordinates) of the frame just processed, or null if there was no person. */
    fun update(pose: Pose?) {
        val p = params
        val m = if (pose != null) torsoMeasure(pose, p.minVisibility, ctx.width, ctx.height) else null
        if (m == null) return miss()
        val cur = pos
        if (cur != null) {
            val px = cur.x + vx
            val py = cur.y + vy
            val innovPx = hypot((m.x - px) * ctx.width, (m.y - py) * ctx.height)
            val ref = scalePx ?: m.torsoPx
            if (innovPx > p.gateTorsos * ref && rejects < p.relockAfter) {
                rejects++
                return miss(false)
            }
        }
        rejects = 0
        misses = 0
        // size: median over the window, adopt once and then follow slowly
        samples.add(m.torsoPx)
        val n = max(5, jsRound(p.scaleWindowSec * ctx.fps))
        if (samples.size > n) samples.removeAt(0)
        if (samples.size >= 5) {
            val med = median(samples)
            val sp = scalePx
            scalePx = if (sp == null) med else sp + (1 - exp(-1 / (ctx.fps * p.sizeTimeConstantSec))) * (med - sp)
        }
        // position: alpha-beta filter
        val c2 = pos
        if (c2 == null) {
            pos = Pt(m.x, m.y)
        } else {
            val px = c2.x + vx
            val py = c2.y + vy
            val rx = m.x - px
            val ry = m.y - py
            pos = Pt(px + p.alpha * rx, py + p.alpha * ry)
            vx += p.beta * rx
            vy += p.beta * ry
        }
        searchScale += (1 - searchScale) * 0.2
        layout()
    }

    /** No usable measurement: extrapolate. `search` = also let the frame grow (not for an ignored outlier). */
    private fun miss(search: Boolean = true) {
        val p = params
        misses++
        if (misses >= p.resetAfterMisses) {
            pos = null
            vx = 0.0
            vy = 0.0
            scalePx = null
            samples.clear()
            searchScale = 1.0
            misses = 0
            rejects = 0
            current = clampRoi(initial, p.minSize)
            return
        }
        pos?.let { pos = Pt(it.x + vx, it.y + vy) }
        if (search) searchScale = min(searchScale * (1 + p.growthPerMiss), p.maxGrow)
        layout()
    }

    private fun layout() {
        val p = params
        var w = w0
        var h = h0
        val sp = scalePx
        if (sp != null) {
            w = (p.roiWidthTorsos * sp) / ctx.width
            h = (p.roiHeightTorsos * sp) / ctx.height
        }
        w *= searchScale
        h *= searchScale
        val ps = pos
        val cx = if (ps != null) ps.x else initial.x + initial.w / 2
        val cy = if (ps != null) ps.y else initial.y + initial.h / 2
        current = clampRoi(Roi(cx - w / 2, cy - h / 2, w, h), p.minSize)
    }
}

/** Adjustable width, height and offset (in torso lengths T) of the wide view crop "rower + blade". */
data class WideFrameParams(
    val widthT: Double = 16.0,
    val heightT: Double = 9.0,
    /** Offset of the centre relative to the centre of the torso: along the boat axis in the direction of the feet (+), and down (+). */
    val shiftAlongT: Double = 0.5,
    val shiftDownT: Double = 2.0,
)

val DEFAULT_WIDE_FRAME = WideFrameParams()

/**
 * Wide view crop (for display only, not for the pose analysis): follows the centre and scale of the tracking frame, but covers
 * the whole oar up to the water. `direction` = +1/-1 from the direction detection. The window is shifted in the image (not
 * shrunk) so the zoom stays constant.
 */
fun wideWindow(
    trackRoi: Roi, trackWidthTorsos: Double, direction: Direction, videoWidth: Double, videoHeight: Double, p: WideFrameParams = DEFAULT_WIDE_FRAME,
): Roi {
    val torsoPx = (trackRoi.w * videoWidth) / trackWidthTorsos
    val cx = (trackRoi.x + trackRoi.w / 2) * videoWidth + direction * p.shiftAlongT * torsoPx
    val cy = (trackRoi.y + trackRoi.h / 2) * videoHeight + p.shiftDownT * torsoPx
    val w = min(videoWidth, p.widthT * torsoPx)
    val h = min(videoHeight, p.heightT * torsoPx)
    val x = min(videoWidth - w, max(0.0, cx - w / 2))
    val y = min(videoHeight - h, max(0.0, cy - h / 2))
    return Roi(x / videoWidth, y / videoHeight, w / videoWidth, h / videoHeight)
}
