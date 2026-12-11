package nl.roeicoach.gallery

import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.roundL
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.core.erg.SyncQuality
import nl.roeicoach.erg.ErgPlayerMap
import nl.roeicoach.erg.ErgSessionData
import nl.roeicoach.erg.ergPaceText
import nl.roeicoach.ui.AppCard
import kotlin.math.roundToInt
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_demo_label
import nl.roeicoach.shared.resources.erg_manual_label
import nl.roeicoach.shared.resources.erg_manual_reset
import nl.roeicoach.shared.resources.erg_panel_none
import nl.roeicoach.shared.resources.erg_panel_per_stroke
import nl.roeicoach.shared.resources.erg_panel_title
import nl.roeicoach.shared.resources.erg_q_fair
import nl.roeicoach.shared.resources.erg_q_fair_hint
import nl.roeicoach.shared.resources.erg_q_fair_hint_per_stroke
import nl.roeicoach.shared.resources.erg_q_good
import nl.roeicoach.shared.resources.erg_q_good_hint
import nl.roeicoach.shared.resources.erg_q_good_hint_per_stroke
import nl.roeicoach.shared.resources.erg_q_poor
import nl.roeicoach.shared.resources.erg_q_poor_hint
import nl.roeicoach.shared.resources.erg_q_poor_hint_per_stroke
import nl.roeicoach.shared.resources.erg_sync_detail
import nl.roeicoach.shared.resources.erg_sync_detail_stroke
import nl.roeicoach.shared.resources.erg_sync_quality
import nl.roeicoach.shared.resources.erg_sync_spread

/** Text ids for the quality of the synchronisation. */
fun ergQualityLabel(q: SyncQuality): org.jetbrains.compose.resources.StringResource = when (q) { SyncQuality.GOOD -> Res.string.erg_q_good; SyncQuality.FAIR -> Res.string.erg_q_fair; else -> Res.string.erg_q_poor }
/** Explanation of the quality, per method: for PER_STROKE (no curve) it is only about the pairing of strokes. */
fun ergQualityHint(q: SyncQuality, mode: ErgSyncMode = ErgSyncMode.EXACT): org.jetbrains.compose.resources.StringResource =
    if (mode == ErgSyncMode.PER_STROKE) when (q) { SyncQuality.GOOD -> Res.string.erg_q_good_hint_per_stroke; SyncQuality.FAIR -> Res.string.erg_q_fair_hint_per_stroke; else -> Res.string.erg_q_poor_hint_per_stroke }
    else when (q) { SyncQuality.GOOD -> Res.string.erg_q_good_hint; SyncQuality.FAIR -> Res.string.erg_q_fair_hint; else -> Res.string.erg_q_poor_hint }

/**
 * Erg below the video: for the PM5 the force curve of the current stroke with a marker of the position in the drive (video time -> erg time via the synchronisation and the manual slider,
 * [ErgPlayerMap]); for a WaterRower a small strip with the power per stroke (the current one highlighted), the split and the rate, with the label "synchronisation per stroke". Below it the slider
 * "Synchronisatie ± ms" (steps of 10 ms, immediate effect; `onManualDone` stores the value with the session) and the quality of the synchronisation (good / fair / unreliable).
 */
@Composable
fun ErgPanel(erg: ErgSessionData, manualMs: Double, position: Double, compact: Boolean, onManual: (Double) -> Unit, onManualDone: () -> Unit) {
    val pos = ErgPlayerMap.at(erg.rows, erg.sync.mode, position, manualMs)
    val q = erg.sync.quality
    val qColor = when (q) { SyncQuality.GOOD -> Color(0xFF2E7D32); SyncQuality.FAIR -> Color(0xFFEF6C00); else -> MaterialTheme.colorScheme.error }
    AppCard(title = stringResource(Res.string.erg_panel_title) + " · " + erg.deviceName + if (erg.isDemo) " (" + stringResource(Res.string.erg_demo_label) + ")" else "") {
        // current stroke
        val cur = pos?.let { erg.rows[it.row] }
        if (erg.sync.mode == ErgSyncMode.EXACT && erg.hasCurves) {
            val curve = cur?.stroke?.forceCurve
            CurveChart(curve?.forcesN, pos?.driveFraction, Modifier.fillMaxWidth().height(if (compact) 70.dp else 110.dp))
            Text(
                if (cur == null) stringResource(Res.string.erg_panel_none) else strokeLine(cur),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            StrokeStrip(erg, pos?.row, Modifier.fillMaxWidth().height(if (compact) 56.dp else 80.dp))
            Text(if (cur == null) stringResource(Res.string.erg_panel_none) else strokeLine(cur), style = MaterialTheme.typography.bodySmall)
            if (erg.sync.mode == ErgSyncMode.PER_STROKE) {
                val prec = erg.sync.precisionSec?.let { fmt(it, 1).replace('.', ',') } ?: "1"
                Text(stringResource(Res.string.erg_panel_per_stroke, prec), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        // synchronisation: quality and slider
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.erg_sync_quality, stringResource(ergQualityLabel(q))), color = qColor, style = MaterialTheme.typography.labelLarge)
            val sp = erg.sync.spreadMs
            Text(
                if (erg.sync.mode == ErgSyncMode.PER_STROKE) stringResource(Res.string.erg_sync_detail_stroke, erg.sync.matched)
                else stringResource(Res.string.erg_sync_detail, erg.sync.matched, roundL(erg.sync.offsetSec * 1000).toInt()) + (if (sp != null) ", " + stringResource(Res.string.erg_sync_spread, roundL(sp).toInt()) else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!compact) Text(stringResource(ergQualityHint(q, erg.sync.mode)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.erg_manual_label, (if (manualMs > 0) "+" else "") + manualMs.roundToInt()), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f, fill = false))
            TextButton(onClick = { onManual(0.0); onManualDone() }, enabled = manualMs != 0.0) { Text(stringResource(Res.string.erg_manual_reset)) }
        }
        Slider(
            value = manualMs.toFloat(), onValueChange = { onManual((it / 10f).roundToInt() * 10.0) }, onValueChangeFinished = onManualDone,
            valueRange = -1000f..1000f, steps = 199,
        )
    }
}

private fun strokeLine(r: nl.roeicoach.erg.ErgStrokeRow): String {
    val s = r.stroke
    val parts = ArrayList<String>()
    s.powerW?.let { parts += "$it W" }
    s.splitSec500?.takeIf { it > 0 }?.let { parts += ergPaceText(it).substringBeforeLast('.') + "/500" }
    s.spm?.takeIf { it > 0 }?.let { parts += fmt(it, 0) + " spm" }
    s.peakForceN?.let { parts += "piek ${it.roundToInt()} N" }
    s.driveTimeSec?.let { parts += ("drive " + fmt(it, 2) + " s").replace('.', ',') }
    s.heartRate?.let { parts += "♥ $it" }
    return parts.joinToString(" · ")
}

/** The force curve of the current stroke as a line; `fraction` (0..1) is the position in the drive. Without a curve an empty area. */
@Composable
private fun CurveChart(forces: List<Double>?, fraction: Double?, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val marker = Color(0xFFE53935)
    Canvas(modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(6.dp))) {
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height))
        if (forces == null || forces.size < 2) return@Canvas
        val maxN = maxOf(forces.max(), 1.0).toFloat()
        val p = Path()
        forces.forEachIndexed { i, f ->
            val x = size.width * i / (forces.size - 1)
            val y = size.height - (f.toFloat() / maxN) * size.height * 0.9f
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, line, style = Stroke(width = 2.5.dp.toPx()))
        if (fraction != null) {
            val x = (size.width * fraction.toFloat()).coerceIn(0f, size.width)
            drawLine(marker, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
            val idx = (fraction * (forces.size - 1)).roundToInt().coerceIn(0, forces.size - 1)
            val y = size.height - (forces[idx].toFloat() / maxN) * size.height * 0.9f
            drawCircle(marker, 4.dp.toPx(), Offset(x, y))
        }
    }
}

/** Small strip with the power per stroke (WaterRower, or a PM5 without curves); the current stroke is highlighted. */
@Composable
private fun StrokeStrip(erg: ErgSessionData, current: Int?, modifier: Modifier) {
    val bar = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val hi = Color(0xFFE53935)
    val values = erg.rows.map { it.stroke.powerW?.toDouble() ?: 0.0 }
    Canvas(modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(6.dp))) {
        if (values.isEmpty()) return@Canvas
        val maxV = maxOf(values.max(), 1.0).toFloat()
        val w = size.width / values.size
        values.forEachIndexed { i, v ->
            val h = (v.toFloat() / maxV) * size.height * 0.95f
            drawRect(if (i == current) hi else bar, Offset(i * w + w * 0.1f, size.height - h), Size(w * 0.8f, h))
        }
    }
}
