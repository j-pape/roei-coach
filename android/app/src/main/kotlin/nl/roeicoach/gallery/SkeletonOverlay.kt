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
import nl.roeicoach.video.FrameRaster

private val LINE = Color(0xDD4DD0E1)
private val LINE_SECOND = Color(0x884DD0E1)
private val POINT = Color(0xFFFFFFFF)
private val HAND = Color(0xFFFFC107)
private val LOW = Color(0x66FFFFFF)
private val ROI = Color(0x99FFC107)
private val TAP = Color(0xFF00E5FF)
private const val MIN_VISIBILITY = 0.5

/** Beenweergave: gemeten knie en enkel, het beenmodel, of hybride (gemeten; het model alleen waar de meting ontbreekt of onmogelijk is). */
enum class LegMode { Measured, Model, Hybrid }

/** Afbeelding van genormaliseerde beeldcoördinaten naar het canvas: (x - ox) * sx. Zonder uitsnede de hele video. */
private class Mapper(val ox: Float, val oy: Float, val sx: Float, val sy: Float) {
    fun x(v: Double) = (v.toFloat() - ox) * sx
    fun y(v: Double) = (v.toFloat() - oy) * sy
}

/**
 * Dun skelet over het videobeeld, gesynchroniseerd op de afspeeltijd: het frame met de grootste pts <= `timeSec`.
 * Hoofdzijde: heup-knie-voet uit het beenmodel (`legsModel`, vast voetanker en constante beenlengtes) of de gemeten knie en enkel;
 * schouder-heup, schouder-elleboog-pols. Andere zijde: dunner en gedempt. Gestippeld: het kader van de volgcamera (alleen zonder `window`).
 * Met `window` (genormaliseerd kader van het volledige beeld) wordt alleen dat deel getoond, voor de volgcamera-inset.
 */
@Composable
fun SkeletonOverlay(
    result: AnalysisResult, timeSec: Double, legsModel: LegMode, modifier: Modifier = Modifier.fillMaxSize(), window: Roi? = null, showRoi: Boolean = true, bothSides: Boolean = false,
    showTap: Boolean = false,
) {
    Canvas(modifier = modifier) { drawSkeleton(result, timeSec, legsModel, window, showRoi, bothSides, showTap) }
}

/**
 * De tekencode van het skelet (één bron van waarheid): gebruikt door de Compose-overlay én door de MP4-export (via `CanvasDrawScope` op een bitmap).
 */
fun DrawScope.drawSkeleton(result: AnalysisResult, timeSec: Double, legsModel: LegMode, window: Roi?, showRoi: Boolean, bothSides: Boolean, showTap: Boolean = false) {
    val i = FrameRaster.frameIndexAt(result.times, timeSec)
    // vóór het beginbeeld van de analyse (of daarna, na het laatste frame) is er geen skelet
    if (i < 0 || timeSec < result.times[0] - 0.1 || timeSec > result.times.last() + 0.2) return
    val w = size.width
    val h = size.height
    val vw = result.video.width.toDouble()
    val vh = result.video.height.toDouble()
    val m = if (window == null) Mapper(0f, 0f, w, h) else {
        // zelfde afbeelding als de videolaag (CoverTransform): venstermidden in het midden, dekkend, zonder vervorming
        val xf = nl.roeicoach.video.CoverTransform.of(window, vw, vh, w.toDouble(), h.toDouble())
        Mapper((-xf.offX / xf.fullW).toFloat(), (-xf.offY / xf.fullH).toFloat(), xf.fullW.toFloat(), xf.fullH.toFloat())
    }
    if (window == null && showRoi) result.rois.getOrNull(i)?.let {
        drawRect(
            ROI, topLeft = Offset(m.x(it.x), m.y(it.y)), size = Size(it.w.toFloat() * m.sx, it.h.toFloat() * m.sy),
            style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
        )
    }
    // getrackt bootpunt (voetenbord of boeg): klein cirkeltje met kruis, alleen als de coach er een heeft aangewezen en de overlay het toont
    if (showTap) result.tapPointAt(i)?.let { tp ->
        val c = Offset(m.x(tp.x / vw), m.y(tp.y / vh))
        val r = 3.5.dp.toPx()
        drawCircle(TAP, r, c, style = Stroke(width = 1.2.dp.toPx()))
        drawLine(TAP, Offset(c.x - r * 1.8f, c.y), Offset(c.x + r * 1.8f, c.y), 1.dp.toPx())
        drawLine(TAP, Offset(c.x, c.y - r * 1.8f), Offset(c.x, c.y + r * 1.8f), 1.dp.toPx())
    }
    val pose = result.frames[i].persons.firstOrNull()?.smoothed ?: return
    val track = result.track ?: return
    // zoals lab/src/ui/overlay.ts (strokeSizes): dikte evenredig met de getoonde romplengte (schouder-heup) in schermpixels, met grenzen;
    // punt ~ 1,2 x lijndikte (straal), zodat de roeier zelf zichtbaar blijft
    val mainIdx = sideIndices(track.side)
    val sh = pose[mainIdx.shoulder]
    val hp = pose[mainIdx.hip]
    val torsoDp = if (sh.v >= MIN_VISIBILITY && hp.v >= MIN_VISIBILITY) {
        (kotlin.math.hypot((sh.x - hp.x) * m.sx, (sh.y - hp.y) * m.sy) / density).toFloat()
    } else 0.12f * h / density
    val lineDp = (0.02f * torsoDp).coerceIn(1f, 2f)
    val line = lineDp.dp.toPx()
    val dot = (lineDp * 1.2f).coerceAtLeast(1.5f).dp.toPx()
    // secundaire zijde eerst, zodat de hoofdzijde erboven ligt
    val other = if (track.side == Side.Left) Side.Right else Side.Left
    // standaard alleen de kant die naar de camera wijst (de zijde van de analyse, per clip vast uit de zichtbaarheid); optioneel ook de andere kant
    if (bothSides) drawSide(pose, other, false, null, null, m, line * 0.7f, dot * 0.7f)
    var kneeO: Offset? = null
    var footO: Offset? = null
    var legsUncertain = false
    if (legsModel != LegMode.Measured) {
        // het been dat getekend wordt komt uit `displayLeg` (:core): altijd mogelijk (vaste dij en scheen, heup-voet 0,25–1,0 x been,
        // knie omhoog en niet achter de heup). Is het model niet bruikbaar of onzeker, dan de gemeten knie en enkel in de onzeker-kleur.
        val hipPt = nl.roeicoach.core.Pt(pose[mainIdx.hip].x * vw, pose[mainIdx.hip].y * vh)
        val dl = result.legs?.let { nl.roeicoach.core.displayLeg(it, i, hipPt, track.direction, result.times[i]) }
        val lm = result.legs
        // hybride: de gemeten knie en enkel als die er zijn en mogelijk zijn; het model alleen voor uitgevallen of onmogelijke beelden
        val useMeasured = legsModel == LegMode.Hybrid && lm != null && lm.thighT != null && lm.shankT != null &&
            pose[mainIdx.hip].v >= MIN_VISIBILITY && pose[mainIdx.knee].v >= MIN_VISIBILITY && pose[mainIdx.ankle].v >= MIN_VISIBILITY &&
            nl.roeicoach.core.measuredLegPlausible(
                hipPt, nl.roeicoach.core.Pt(pose[mainIdx.knee].x * vw, pose[mainIdx.knee].y * vh), nl.roeicoach.core.Pt(pose[mainIdx.ankle].x * vw, pose[mainIdx.ankle].y * vh),
                lm.thighT!! * lm.torsoPx, lm.shankT!! * lm.torsoPx, track.direction,
            )
        if (useMeasured) {
            // kneeO/footO blijven null: drawSide tekent dan de gemeten knie en enkel (in de gewone kleur)
        } else if (dl != null) {
            kneeO = Offset(m.x(dl.knee.x / vw), m.y(dl.knee.y / vh))
            footO = Offset(m.x(dl.foot.x / vw), m.y(dl.foot.y / vh))
        } else legsUncertain = legsModel == LegMode.Model || pose[mainIdx.knee].v < MIN_VISIBILITY || pose[mainIdx.ankle].v < MIN_VISIBILITY
    }
    drawSide(pose, track.side, true, kneeO, footO, m, line, dot, legsUncertain)
}

private fun DrawScope.drawSide(pose: Pose, side: Side, main: Boolean, kneeModel: Offset?, footModel: Offset?, m: Mapper, lineW: Float, dotR: Float, legsUncertain: Boolean = false) {
    val idx = sideIndices(side)
    fun vis(k: Int) = pose[k].v >= MIN_VISIBILITY
    fun pt(k: Int) = Offset(m.x(pose[k].x), m.y(pose[k].y))
    val color = if (main) LINE else LINE_SECOND
    fun seg(a: Offset, b: Offset, ok: Boolean) = drawLine(if (ok) color else LOW, a, b, lineW, StrokeCap.Round)
    fun point(o: Offset, c: Color, r: Float) = drawCircle(c, r, o)

    if (main) {
        if (vis(idx.hip) && kneeModel != null && footModel != null) {
            // beenmodel: vaste voet, constante beenlengtes
            seg(pt(idx.hip), kneeModel, true)
            seg(kneeModel, footModel, true)
            point(kneeModel, POINT, dotR)
            point(footModel, POINT, dotR)
        } else if (vis(idx.hip) && vis(idx.knee)) {
            // gemeten knie en enkel; in de onzeker-kleur als het beenmodel niet kon worden getekend
            val ok = !legsUncertain
            seg(pt(idx.hip), pt(idx.knee), ok)
            point(pt(idx.knee), if (ok) POINT else LOW, dotR)
            if (vis(idx.ankle)) {
                seg(pt(idx.knee), pt(idx.ankle), ok)
                point(pt(idx.ankle), if (ok) POINT else LOW, dotR)
            }
        }
        if (vis(idx.hip) && vis(idx.shoulder)) seg(pt(idx.shoulder), pt(idx.hip), true)
        if (vis(idx.hip)) point(pt(idx.hip), POINT, dotR)
    }
    val shoulderOk = vis(idx.shoulder)
    if (shoulderOk && vis(idx.elbow)) seg(pt(idx.shoulder), pt(idx.elbow), true)
    if (vis(idx.elbow) && vis(idx.wrist)) seg(pt(idx.elbow), pt(idx.wrist), true)
    if (shoulderOk) point(pt(idx.shoulder), POINT, dotR)
    if (vis(idx.elbow)) point(pt(idx.elbow), POINT, dotR)
    if (vis(idx.wrist)) point(pt(idx.wrist), HAND, dotR * 1.3f)
}
