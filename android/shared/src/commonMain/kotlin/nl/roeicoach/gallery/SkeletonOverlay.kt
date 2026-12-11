package nl.roeicoach.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Roi
import nl.roeicoach.core.Side
import nl.roeicoach.core.sideIndices
import nl.roeicoach.ui.drawTarget
import nl.roeicoach.video.FrameRaster

private val LINE = Color(0xDD4DD0E1)
private val LINE_SECOND = Color(0x884DD0E1)
private val POINT = Color(0xFFFFFFFF)
private val HAND = Color(0xFFFFC107)
private val LOW = Color(0x66FFFFFF)
private val ROI = Color(0x99FFC107)
private val TAP = Color(0xFF00E5FF)
private const val MIN_VISIBILITY = 0.5

/** Leg display: measured knee and ankle, the leg model, or hybrid (measured; the model only where the measurement is missing or impossible). */
enum class LegMode { Measured, Model, Hybrid }

/** Mapping of normalised frame coordinates to the canvas: (x - ox) * sx. Without a crop, the whole video. */
class Mapper(val ox: Float, val oy: Float, val sx: Float, val sy: Float) {
    fun x(v: Double) = (v.toFloat() - ox) * sx
    fun y(v: Double) = (v.toFloat() - oy) * sy
}

/**
 * Thin skeleton over the video frame, synchronised to the playback time: the frame with the largest pts <= `timeSec`.
 * Main side: hip to the foot stretcher (since 0.5.0; line with crosshair, only with a measured boat reference), shoulder-hip and shoulder-wrist (the arm directly).
 * Knee and elbow are not shown (since 0.7.1; they stay internal to the analysis). Other side: thinner and muted. Dotted: the frame of the tracking camera (only without `window`).
 * With `window` (normalised frame of the full image) only that part is shown, for the tracking-camera inset.
 */
@Composable
fun SkeletonOverlay(
    result: AnalysisResult, timeSec: Double, legsModel: LegMode, modifier: Modifier = Modifier.fillMaxSize(), window: Roi? = null, showRoi: Boolean = true, bothSides: Boolean = false,
    showTap: Boolean = false, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
) {
    Canvas(modifier = modifier) { drawSkeleton(result, timeSec, legsModel, window, showRoi, bothSides, showTap, trail) }
}

/**
 * The draw code of the skeleton (single source of truth): used by the Compose overlay and by the MP4 export (via `CanvasDrawScope` on a bitmap).
 */
fun DrawScope.drawSkeleton(result: AnalysisResult, timeSec: Double, legsModel: LegMode, window: Roi?, showRoi: Boolean, bothSides: Boolean, showTap: Boolean = false, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal) {
    val i = FrameRaster.frameIndexAt(result.times, timeSec)
    // before the first frame of the analysis (or after the last frame) there is no skeleton
    if (i < 0 || timeSec < result.times[0] - 0.1 || timeSec > result.times.last() + 0.2) return
    val w = size.width
    val h = size.height
    val vw = result.video.width.toDouble()
    val vh = result.video.height.toDouble()
    val m = if (window == null) Mapper(0f, 0f, w, h) else {
        // same mapping as the video layer (CoverTransform): window centre in the middle, covering, without distortion
        val xf = nl.roeicoach.video.CoverTransform.of(window, vw, vh, w.toDouble(), h.toDouble())
        Mapper((-xf.offX / xf.fullW).toFloat(), (-xf.offY / xf.fullH).toFloat(), xf.fullW.toFloat(), xf.fullH.toFloat())
    }
    if (window == null && showRoi) result.rois.getOrNull(i)?.let {
        drawRect(
            ROI, topLeft = Offset(m.x(it.x), m.y(it.y)), size = Size(it.w.toFloat() * m.sx, it.h.toFloat() * m.sy),
            style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
        )
    }
    // tracked boat point (foot stretcher or bow): small crosshair (circle with ticks and centre dot), only if the coach has designated one and the overlay shows it
    if (showTap) result.tapPointAt(i)?.let { tp ->
        val c = Offset(m.x(tp.x / vw), m.y(tp.y / vh))
        val r = 3.5.dp.toPx()
        drawTarget(TAP, c, r, 1.2.dp.toPx())
    }
    // trail (hand or back) under the current skeleton, same mapping as the skeleton
    if (trail != nl.roeicoach.core.TrailMode.Normal) {
        val dur = nl.roeicoach.core.TrailMath.durationAt(result.cycles, timeSec, result.strokeList.map { it.spmRobust }.filter { !it.isNaN() }.let { l -> if (l.isEmpty()) null else l.average() })
        drawTrail(result, timeSec, m, if (trail == nl.roeicoach.core.TrailMode.Hand) HAND else LINE, trail, dur, 0.8.dp.toPx(), 1.2.dp.toPx())
    }
    val pose = result.frames[i].persons.firstOrNull()?.smoothed ?: return
    val track = result.track ?: return
    // zoals lab/src/ui/overlay.ts (strokeSizes): thickness proportional to the displayed trunk length (shoulder-hip) in screen pixels, with limits;
    // dot ~ 1.2 x line thickness (radius), so the rower stays visible
    val mainIdx = sideIndices(track.side)
    val sh = pose[mainIdx.shoulder]
    val hp = pose[mainIdx.hip]
    val torsoDp = if (sh.v >= MIN_VISIBILITY && hp.v >= MIN_VISIBILITY) {
        (kotlin.math.hypot((sh.x - hp.x) * m.sx, (sh.y - hp.y) * m.sy) / density).toFloat()
    } else 0.12f * h / density
    val lineDp = (0.02f * torsoDp).coerceIn(1f, 2f)
    val line = lineDp.dp.toPx()
    val dot = (lineDp * 1.2f).coerceAtLeast(1.5f).dp.toPx()
    // secondary side first, so the main side lies on top
    val other = if (track.side == Side.Left) Side.Right else Side.Left
    // by default only the side facing the camera (the side of the analysis, fixed per clip from the visibility); optionally the other side too
    if (bothSides) drawSide(pose, other, false, null, null, m, line * 0.7f, dot * 0.7f)
    // legs (0.5.0): only the hip-foot stretcher distance; no thigh, shin, knee, ankle or foot. The foot stretcher point is the boat point the analysis uses
    // (tapped, automatically seeded or the hull anchor); without a measured boat reference in this frame, draw no leg (no guess).
    drawHipFootboard(result, i, pose, mainIdx.hip, m, line, dot)
    drawSide(pose, track.side, true, null, null, m, line, dot)
}

/** Colour of the legs (as in the O diagram). */
val LEGS_COLOR = Color(0xFF2F80ED)

/** Hip to foot stretcher: thin line in the leg colour with a small cross on the foot stretcher; nothing if there is no measured boat reference for this frame. */
fun DrawScope.drawHipFootboard(result: AnalysisResult, i: Int, pose: Pose, hipIdx: Int, m: Mapper, lineW: Float, dotR: Float, color: Color = LEGS_COLOR) {
    val lm = result.legs ?: return
    val foot = lm.foot.getOrNull(i) ?: return
    if (lm.ref.getOrNull(i) == nl.roeicoach.core.BoatKind.HipMean) return
    if (pose[hipIdx].v < MIN_VISIBILITY) return
    val vw = result.video.width.toDouble()
    val vh = result.video.height.toDouble()
    val f = Offset(m.x(foot.x / vw), m.y(foot.y / vh))
    val h = Offset(m.x(pose[hipIdx].x), m.y(pose[hipIdx].y))
    drawLine(color, h, f, lineW, StrokeCap.Round)
    val r = dotR * 1.4f
    drawTarget(color, f, r * 0.8f, lineW)
}

private fun DrawScope.drawSide(pose: Pose, side: Side, main: Boolean, kneeModel: Offset?, footModel: Offset?, m: Mapper, lineW: Float, dotR: Float, legsUncertain: Boolean = false) {
    val idx = sideIndices(side)
    fun vis(k: Int) = pose[k].v >= MIN_VISIBILITY
    fun pt(k: Int) = Offset(m.x(pose[k].x), m.y(pose[k].y))
    val color = if (main) LINE else LINE_SECOND
    fun seg(a: Offset, b: Offset, ok: Boolean) = drawLine(if (ok) color else LOW, a, b, lineW, StrokeCap.Round)
    fun point(o: Offset, c: Color, r: Float) = drawCircle(c, r, o)

    if (main) {
        if (vis(idx.hip) && vis(idx.shoulder)) seg(pt(idx.shoulder), pt(idx.hip), true)
        if (vis(idx.hip)) point(pt(idx.hip), POINT, dotR)
    }
    val shoulderOk = vis(idx.shoulder)
    // arm (0.7.1): directly shoulder-wrist; the elbow stays internal to the analysis but is not shown
    if (shoulderOk && vis(idx.wrist)) seg(pt(idx.shoulder), pt(idx.wrist), true)
    if (shoulderOk) point(pt(idx.shoulder), POINT, dotR)
    if (vis(idx.wrist)) point(pt(idx.wrist), HAND, dotR * 1.3f)
}


/** Draw a trail on a full-frame mapping (the crew view): one trail per seat in the seat's colour. */
fun DrawScope.drawSeatTrail(result: AnalysisResult, t: Double, color: Color, mode: nl.roeicoach.core.TrailMode, durationSec: Double, widthScale: Float = 1f, cropSource: AnalysisResult = result) {
    if (mode == nl.roeicoach.core.TrailMode.Normal) return
    drawTrail(result, t, Mapper(0f, 0f, size.width, size.height), color, mode, durationSec, 0.8.dp.toPx() * widthScale, 1.2.dp.toPx() * widthScale, cropSource)
}

/** Maximum time between two frames over which a line is still drawn (above that it is a gap). */
private const val TRAIL_MAX_GAP_SEC = 0.12

/**
 * Hand mode: each frame leaves behind the hand point (wrist); back mode: each frame leaves behind the shoulder-hip line. The opacity falls linearly from 1 (now) to 0 over one stroke
 * (`TrailMath.window`, rebuilt from the frames each time). Frames with low visibility or a gap are skipped: no lines across gaps.
 */
private fun DrawScope.drawTrail(result: AnalysisResult, t: Double, m: Mapper, color: Color, mode: nl.roeicoach.core.TrailMode, durationSec: Double, lineW: Float, dotR: Float, cropSource: AnalysisResult = result) {
    val track = result.track ?: return
    val idx = sideIndices(track.side)
    val win = nl.roeicoach.core.TrailMath.window(result.times, t, durationSec)
    // anchoring: each trail point is recorded in the zoomed frame (tracking window) of its own frame and drawn via the current frame,
    // so the trail stays on rower and boat when the camera pans or zooms (same frame as the zoomed view)
    val cropNow = followWindow(cropSource, t)
    fun anchored(x: Double, y: Double, ts: Double): Offset {
        val a = nl.roeicoach.core.TrailMath.anchor(x, y, followWindow(cropSource, ts), cropNow)
        return Offset(m.x(a.u), m.y(a.v))
    }
    var prev: Offset? = null
    var prevT = 0.0
    for (smp in win) {
        val pose = result.frames[smp.index].persons.firstOrNull()?.smoothed
        val ts = result.times[smp.index]
        if (pose == null) { prev = null; continue }
        val a = smp.alpha.toFloat()
        if (mode == nl.roeicoach.core.TrailMode.Hand) {
            val w = pose[idx.wrist]
            if (w.v < MIN_VISIBILITY) { prev = null; continue }
            val p = anchored(w.x, w.y, ts)
            if (prev != null && ts - prevT <= TRAIL_MAX_GAP_SEC) drawLine(color.copy(alpha = a * color.alpha), prev, p, lineW, StrokeCap.Round)
            drawCircle(color.copy(alpha = a * color.alpha), dotR, p)
            prev = p; prevT = ts
        } else {
            val sh = pose[idx.shoulder]
            val hp = pose[idx.hip]
            if (sh.v < MIN_VISIBILITY || hp.v < MIN_VISIBILITY) continue
            drawLine(color.copy(alpha = a * color.alpha), anchored(hp.x, hp.y, ts), anchored(sh.x, sh.y, ts), lineW, StrokeCap.Round)
        }
    }
}
