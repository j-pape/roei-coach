package nl.roeicoach.gallery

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
import java.util.Locale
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

/** Tekst-id's voor de kwaliteit van de synchronisatie. */
fun ergQualityLabel(q: SyncQuality): org.jetbrains.compose.resources.StringResource = when (q) { SyncQuality.GOOD -> Res.string.erg_q_good; SyncQuality.FAIR -> Res.string.erg_q_fair; else -> Res.string.erg_q_poor }
/** Uitleg bij de kwaliteit, per methode: bij PER_STROKE (geen curve) gaat het alleen om de koppeling van halen. */
fun ergQualityHint(q: SyncQuality, mode: ErgSyncMode = ErgSyncMode.EXACT): org.jetbrains.compose.resources.StringResource =
    if (mode == ErgSyncMode.PER_STROKE) when (q) { SyncQuality.GOOD -> Res.string.erg_q_good_hint_per_stroke; SyncQuality.FAIR -> Res.string.erg_q_fair_hint_per_stroke; else -> Res.string.erg_q_poor_hint_per_stroke }
    else when (q) { SyncQuality.GOOD -> Res.string.erg_q_good_hint; SyncQuality.FAIR -> Res.string.erg_q_fair_hint; else -> Res.string.erg_q_poor_hint }

/**
 * Ergometer onder de video: bij de PM5 de krachtcurve van de huidige haal met een markering van de positie in de drive (videotijd -> ergtijd via de synchronisatie en de handmatige schuif,
 * [ErgPlayerMap]); bij een WaterRower een strookje met het vermogen per haal (de huidige gemarkeerd), de split en het tempo, met het label "synchronisatie per haal". Daaronder de schuif
 * "Synchronisatie ± ms" (stappen van 10 ms, direct effect; `onManualDone` bewaart de waarde bij de sessie) en de kwaliteit van de synchronisatie (goed / matig / onbetrouwbaar).
 */
@Composable
fun ErgPanel(erg: ErgSessionData, manualMs: Double, position: Double, compact: Boolean, onManual: (Double) -> Unit, onManualDone: () -> Unit) {
    val pos = ErgPlayerMap.at(erg.rows, erg.sync.mode, position, manualMs)
    val q = erg.sync.quality
    val qColor = when (q) { SyncQuality.GOOD -> Color(0xFF2E7D32); SyncQuality.FAIR -> Color(0xFFEF6C00); else -> MaterialTheme.colorScheme.error }
    AppCard(title = stringResource(Res.string.erg_panel_title) + " · " + erg.deviceName + if (erg.isDemo) " (" + stringResource(Res.string.erg_demo_label) + ")" else "") {
        // huidige haal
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
                val prec = erg.sync.precisionSec?.let { String.format(Locale.US, "%.1f", it).replace('.', ',') } ?: "1"
                Text(stringResource(Res.string.erg_panel_per_stroke, prec), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        // synchronisatie: kwaliteit en schuif
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.erg_sync_quality, stringResource(ergQualityLabel(q))), color = qColor, style = MaterialTheme.typography.labelLarge)
            val sp = erg.sync.spreadMs
            Text(
                if (erg.sync.mode == ErgSyncMode.PER_STROKE) stringResource(Res.string.erg_sync_detail_stroke, erg.sync.matched)
                else stringResource(Res.string.erg_sync_detail, erg.sync.matched, Math.round(erg.sync.offsetSec * 1000).toInt()) + (if (sp != null) ", " + stringResource(Res.string.erg_sync_spread, Math.round(sp).toInt()) else ""),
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
    s.spm?.takeIf { it > 0 }?.let { parts += String.format(Locale.US, "%.0f spm", it) }
    s.peakForceN?.let { parts += "piek ${it.roundToInt()} N" }
    s.driveTimeSec?.let { parts += String.format(Locale.US, "drive %.2f s", it).replace('.', ',') }
    s.heartRate?.let { parts += "♥ $it" }
    return parts.joinToString(" · ")
}

/** De krachtcurve van de huidige haal als lijn; `fraction` (0..1) is de positie in de drive. Zonder curve een leeg vlak. */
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

/** Strookje met het vermogen per haal (WaterRower, of een PM5 zonder curves); de huidige haal is gemarkeerd. */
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
