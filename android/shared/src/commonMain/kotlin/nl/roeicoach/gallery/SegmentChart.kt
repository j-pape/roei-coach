package nl.roeicoach.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.CycleProfile
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.seg_arms
import nl.roeicoach.shared.resources.seg_boatref
import nl.roeicoach.shared.resources.seg_legs
import nl.roeicoach.shared.resources.seg_legs_ext_unsure
import nl.roeicoach.shared.resources.seg_legs_extended
import nl.roeicoach.shared.resources.seg_none
import nl.roeicoach.shared.resources.seg_rest
import nl.roeicoach.shared.resources.seg_rest_hint
import nl.roeicoach.shared.resources.seg_title
import nl.roeicoach.shared.resources.seg_trunk
import nl.roeicoach.shared.resources.seg_unsure_short
import nl.roeicoach.shared.resources.stroke_unsure

val SEG_LEGS = Color(0xFF2F80ED)
val SEG_TRUNK = Color(0xFFF2994A)
val SEG_ARMS = Color(0xFFEB5757)
private val GREYS = listOf(Color(0xFF8B929C), Color(0xFF5F6670), Color(0xFFC3C8D0))
/** "Unassigned": the leg velocity after the extension moment, deliberately neutral grey and thin. */
val SEG_REST = Color(0xFF9CA3AF)

/**
 * Power source: stacked area chart of the contribution of legs, back and arms to the handle velocity over the whole stroke
 * (catch, finish, next catch), like lab/src/ui/segmentChart.ts. The curves come unchanged from :core (`CycleProfile`).
 * Positive velocity (direction of the drive) stacks upwards, negative downwards. An uncertain stroke gets grey areas and the reason.
 */
@Composable
fun SegmentChart(result: AnalysisResult, strokeIndex: Int?, timeSec: Double, compact: Boolean, modifier: Modifier = Modifier) {
    val p: CycleProfile? = strokeIndex?.let { result.assessed?.profiles?.getOrNull(it) }
    val reasons = p?.quality?.checks.orEmpty().mapNotNull { checkRes(it) }.map { stringResource(it) }
    val unsure = p != null && p.valid && reasons.isNotEmpty()
    val fs = if (compact) 9.sp else 11.sp
    Column(modifier = modifier.background(Color(if (compact) 0x66000000 else 0xAA000000)).padding(if (compact) 3.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // legend and footnote on one line
        Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!compact) Text(stringResource(Res.string.seg_title), color = Color.White, fontSize = fs)
            Legend(if (unsure) GREYS[0] else SEG_LEGS, Res.string.seg_legs, fs)
            Legend(if (unsure) GREYS[1] else SEG_TRUNK, Res.string.seg_trunk, fs)
            Legend(if (unsure) GREYS[2] else SEG_ARMS, Res.string.seg_arms, fs)
            if (p != null && p.valid && p.rest.any { it != null && kotlin.math.abs(it) > 1e-9 }) Legend(SEG_REST, Res.string.seg_rest, fs)
            if (p != null && p.valid && p.quality != null) Text(stringResource(Res.string.seg_boatref, stringResource(boatSourceName(p.quality!!.source))), color = Color(0xFFCCCCCC), fontSize = fs, maxLines = 1)
        }
        if (!compact && p != null && p.valid) {
            // extension moment of the legs (dotted in the chart) and explanation of the grey band
            val caption = when {
                p.legsExtSec != null -> "┆ " + stringResource(Res.string.seg_legs_extended)
                else -> stringResource(Res.string.seg_legs_ext_unsure)
            }
            val hint = if (p.rest.any { it != null && kotlin.math.abs(it) > 1e-9 }) " · " + stringResource(Res.string.seg_rest_hint) else ""
            Text(caption + hint, color = Color(0xFFCCCCCC), fontSize = 9.sp, maxLines = 2)
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (p == null || !p.valid) {
                Text(stringResource(Res.string.seg_none), color = Color.White, fontSize = fs, modifier = Modifier.align(Alignment.Center))
            } else {
                val upTo = ((timeSec - p.catchSec) / (p.nextCatchSec - p.catchSec)).coerceIn(0.0, 1.0)
                Canvas(modifier = Modifier.fillMaxSize()) { drawChart(p, result.segScale, upTo, unsure) }
                if (unsure) {
                    Text(
                        if (compact) stringResource(Res.string.seg_unsure_short) else stringResource(Res.string.stroke_unsure) + ": " + reasons.joinToString(", "), color = Color.White, fontSize = fs, maxLines = 2,
                        modifier = Modifier.align(Alignment.Center).background(Color(0x99000000)).padding(3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: org.jetbrains.compose.resources.StringResource, fs: androidx.compose.ui.unit.TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(modifier = Modifier.size(7.dp).background(color))
        Text(stringResource(label), color = Color.White, fontSize = fs, maxLines = 1)
    }
}

fun DrawScope.drawChart(p: CycleProfile, scale: Pair<Double, Double>, upTo: Double, grey: Boolean) {
    val w = size.width
    val h = size.height
    val (yTop, yBot) = scale
    fun yOf(v: Double) = (h * (1 - (v - yBot) / (yTop - yBot))).toFloat()
    fun xOf(f: Double) = (w * f).toFloat()
    // background tint: drive and recovery
    drawRect(Color(0x22FFFFFF), Offset(0f, 0f), androidx.compose.ui.geometry.Size(xOf(p.finishFrac), h))
    drawRect(Color(0x11FFFFFF), Offset(xOf(p.finishFrac), 0f), androidx.compose.ui.geometry.Size(w - xOf(p.finishFrac), h))
    drawLine(Color(0x88FFFFFF), Offset(0f, yOf(0.0)), Offset(w, yOf(0.0)), 1f)
    val n = p.legs.size
    val last = ((n - 1) * upTo).toInt().coerceIn(0, n - 1)
    val hasRest = p.rest.size == n && p.rest.any { it != null && kotlin.math.abs(it) > 1e-9 }
    // fourth layer: unassigned (leg velocity after the extension moment), thin grey on top
    val curves = if (hasRest) listOf(p.legs, p.trunk, p.arms, p.rest) else listOf(p.legs, p.trunk, p.arms)
    val colors = (if (grey) GREYS else listOf(SEG_LEGS, SEG_TRUNK, SEG_ARMS)) + SEG_REST
    for (sign in listOf(1, -1)) {
        for (s in curves.indices) {
            val path = Path()
            fun cum(i: Int, upToSeg: Int): Double {
                var t = 0.0
                for (k in 0..upToSeg) { val v = curves[k][i] ?: 0.0; t += if (sign > 0) maxOf(0.0, v) else minOf(0.0, v) }
                return t
            }
            for (i in 0..last) {
                val x = xOf(i.toDouble() / (n - 1)); val y = yOf(cum(i, s))
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (i in last downTo 0) path.lineTo(xOf(i.toDouble() / (n - 1)), yOf(if (s == 0) 0.0 else cum(i, s - 1)))
            path.close()
            drawPath(path, colors[s].copy(alpha = if (s == 3) 0.45f else 0.85f))
        }
    }
    // catch (start), finish and next catch (end)
    for (f in listOf(0.0, p.finishFrac, 1.0)) drawLine(Color.White, Offset(xOf(f), 0f), Offset(xOf(f), h), 1.5f)
    // legs extended: dotted marker at the extension moment (time -> position in the stroke)
    p.legsExtSec?.let { ext ->
        val f = (ext - p.catchSec) / (p.nextCatchSec - p.catchSec)
        drawLine(Color.White, Offset(xOf(f), 0f), Offset(xOf(f), h), 2f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))
    }
    drawLine(Color(0xFFFFEB3B), Offset(xOf(upTo), 0f), Offset(xOf(upTo), h), 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
}
