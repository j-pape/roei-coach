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
internal class Mapper(val ox: Float, val oy: Float, val sx: Float, val sy: Float) {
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
    showTap: Boolean = false, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
) {
    Canvas(modifier = modifier) { drawSkeleton(result, timeSec, legsModel, window, showRoi, bothSides, showTap, trail) }
}

/**
 * De tekencode van het skelet (één bron van waarheid): gebruikt door de Compose-overlay én door de MP4-export (via `CanvasDrawScope` op een bitmap).
 */
fun DrawScope.drawSkeleton(result: AnalysisResult, timeSec: Double, legsModel: LegMode, window: Roi?, showRoi: Boolean, bothSides: Boolean, showTap: Boolean = false, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal) {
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
    // spoor (hand of rug) onder het huidige skelet, zelfde afbeelding als het skelet
    if (trail != nl.roeicoach.core.TrailMode.Normal) {
        val dur = nl.roeicoach.core.TrailMath.durationAt(result.cycles, timeSec, result.strokeList.map { it.spmRobust }.filter { !it.isNaN() }.let { l -> if (l.isEmpty()) null else l.average() })
        drawTrail(result, timeSec, m, if (trail == nl.roeicoach.core.TrailMode.Hand) HAND else LINE, trail, dur, 0.8.dp.toPx(), 1.2.dp.toPx())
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
    // benen (0.5.0): alleen de afstand heup-voetenbord; geen dij, scheen, knie, enkel of voet. Het voetenbordpunt is het bootpunt dat de analyse gebruikt
    // (getikt, automatisch gezaaid of het hull-anker); zonder gemeten bootreferentie in dit beeld geen been tekenen (geen gok).
    drawHipFootboard(result, i, pose, mainIdx.hip, m, line, dot)
    drawSide(pose, track.side, true, null, null, m, line, dot)
}

/** Kleur van de benen (zoals in het O-diagram). */
internal val LEGS_COLOR = Color(0xFF2F80ED)

/** Heup naar voetenbord: dunne lijn in de benenkleur met een klein kruisje op het voetenbord; niets als er voor dit beeld geen gemeten bootreferentie is. */
internal fun DrawScope.drawHipFootboard(result: AnalysisResult, i: Int, pose: Pose, hipIdx: Int, m: Mapper, lineW: Float, dotR: Float, color: Color = LEGS_COLOR) {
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
    drawLine(color, Offset(f.x - r, f.y), Offset(f.x + r, f.y), lineW)
    drawLine(color, Offset(f.x, f.y - r), Offset(f.x, f.y + r), lineW)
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
    if (shoulderOk && vis(idx.elbow)) seg(pt(idx.shoulder), pt(idx.elbow), true)
    if (vis(idx.elbow) && vis(idx.wrist)) seg(pt(idx.elbow), pt(idx.wrist), true)
    if (shoulderOk) point(pt(idx.shoulder), POINT, dotR)
    if (vis(idx.elbow)) point(pt(idx.elbow), POINT, dotR)
    if (vis(idx.wrist)) point(pt(idx.wrist), HAND, dotR * 1.3f)
}


/** Een spoor tekenen op volledig-beeld-afbeelding (de ploegweergave): één spoor per plaats in de kleur van de plaats. */
internal fun DrawScope.drawSeatTrail(result: AnalysisResult, t: Double, color: Color, mode: nl.roeicoach.core.TrailMode, durationSec: Double, widthScale: Float = 1f, cropSource: AnalysisResult = result) {
    if (mode == nl.roeicoach.core.TrailMode.Normal) return
    drawTrail(result, t, Mapper(0f, 0f, size.width, size.height), color, mode, durationSec, 0.8.dp.toPx() * widthScale, 1.2.dp.toPx() * widthScale, cropSource)
}

/** Maximale tijd tussen twee beelden waarover nog een lijn getrokken wordt (daarboven is het een gat). */
private const val TRAIL_MAX_GAP_SEC = 0.12

/**
 * Hand-modus: elk beeld laat het handpunt (pols) achter; rug-modus: elk beeld laat de lijn schouder-heup achter. De dekking daalt lineair van 1 (nu) naar 0 over één haal
 * (`TrailMath.window`, elke keer opnieuw uit de beelden opgebouwd). Beelden met een lage zichtbaarheid of een gat worden overgeslagen: geen lijnen over gaten.
 */
private fun DrawScope.drawTrail(result: AnalysisResult, t: Double, m: Mapper, color: Color, mode: nl.roeicoach.core.TrailMode, durationSec: Double, lineW: Float, dotR: Float, cropSource: AnalysisResult = result) {
    val track = result.track ?: return
    val idx = sideIndices(track.side)
    val win = nl.roeicoach.core.TrailMath.window(result.times, t, durationSec)
    // verankering: elk spoorpunt wordt in het ingezoomde kader (volgvenster) van zijn eigen beeld vastgelegd en via het kader van nu getekend,
    // zodat het spoor op roeier en boot blijft staan als de camera pant of zoomt (zelfde kader als de ingezoomde weergave)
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
