package nl.roeicoach.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import nl.roeicoach.R
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppCard
import nl.roeicoach.ui.AppChip
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.ScreenHeader
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.analysis.SegMetric
import nl.roeicoach.core.CREW_SEGMENTS
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.WEB_AXES
import nl.roeicoach.core.webValues
import nl.roeicoach.sessions.OdLabels
import nl.roeicoach.sessions.OdSeries
import nl.roeicoach.sessions.Texts
import nl.roeicoach.sessions.WebAxisLabel
import nl.roeicoach.sessions.WebSeries
import nl.roeicoach.sessions.chartStyle
import nl.roeicoach.sessions.drawODiagram
import nl.roeicoach.sessions.drawWeb
import nl.roeicoach.core.Sig
import nl.roeicoach.core.TrailMode
import nl.roeicoach.core.sampleAt
import nl.roeicoach.core.sideIndices
import nl.roeicoach.video.FrameRaster

/**
 * Ploegscherm (fase 5a): de video met een skelet per plaats in de kleur van de plaats, de tijdlijn per haal (offset van elke plaats t.o.v. de slag met banden
 * van 50 en 100 ms), een kaart per plaats met oordeel en consistentie, en de curven van heup, romp en handvat van alle plaatsen op één tijdas.
 * Alles heet "lichaam/handvat-timing (geen bladmeting)".
 */
@Composable
fun CrewScreen(s: GalleryState.CrewDone, player: ExoPlayer, onClose: () -> Unit, vm: GalleryViewModel) {
    val crew = s.crew
    val n = crew.seats.size
    var pos by remember { mutableDoubleStateOf(0.0) }
    var playing by remember { mutableStateOf(false) }
    var stroke by remember { mutableIntStateOf(0) }
    val defaultTrail = nl.roeicoach.ui.AppSettings.get(androidx.compose.ui.platform.LocalContext.current).trail
    var trail by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(defaultTrail) }
    // 5c: één roeier uitlichten, de referentie van tijdlijn en samenvatting, en de keuzes voor de segmenttabel en het O-diagram
    var highlight by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
    var reference by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(CrewReference.Stroke) }
    var segMetric by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(SegMetric.DrivePeak) }
    var odSeat by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(1) }
    var odKind by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val ref = if (crew.hasCrewReference) reference else CrewReference.Stroke
    val chartLabels = CrewChartLabels(stringResource(R.string.crew_chart_later), stringResource(R.string.crew_chart_earlier), stringResource(R.string.crew_chart_above_later))
    val hl = highlight?.takeIf { it in 0 until n }
    LaunchedEffect(player) {
        while (true) { pos = player.currentPosition / 1000.0; playing = player.isPlaying; delay(33) }
    }
    val v = crew.stroke.result.video
    val aspect = if (v.rotation % 180 == 0) v.width.toFloat() / v.height else v.height.toFloat() / v.width
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    Column(modifier = Modifier.fillMaxSize().then(if (landscape) Modifier else Modifier.verticalScroll(rememberScrollState())), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenHeader(stringResource(R.string.crew_title, s.boatType), onClose)
        Text(CrewTexts.LABEL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // bij het openen naar het eerste beeld van de analyse: eerder is er geen skelet
    LaunchedEffect(s.uri) { player.seekTo((crew.stroke.result.raw.startSec * 1000).toLong().coerceAtLeast(0)) }
    val videoBlock: @Composable () -> Unit = {
        Column(modifier = if (landscape) Modifier.fillMaxSize() else Modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Box(modifier = if (landscape) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(modifier = (if (landscape) Modifier else Modifier.fillMaxWidth()).aspectRatio(aspect).background(Color.Black)) {
                androidx.media3.ui.compose.PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // uitgelicht: de andere plaatsen eerst (gedimd en dun), de uitgelichte plaats als laatste, vol en dik
                    val order = crew.seats.indices.sortedBy { if (it == hl) 1 else 0 }
                    for (k in order) drawSeatTrail(crew.seats[k].result, pos, CrewTexts.seatColor(k, hl), trail, crewStrokeDuration(crew, pos), CrewTexts.seatWidth(k, hl))
                    for (k in order) drawSeatSkeleton(crew.seats[k].result, pos, CrewTexts.seatColor(k, hl), CrewTexts.seatWidth(k, hl), halo = k == hl)
                }
            }
          }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.FilledIconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                    androidx.compose.material3.Icon(
                        if (playing) PlayerIcons.Pause else PlayerIcons.PlayArrow,
                        contentDescription = stringResource(if (playing) R.string.player_pause else R.string.player_play),
                    )
                }
                for (m in TrailMode.entries) AppChip(trail == m, { trail = m }, stringResource(nl.roeicoach.ui.trailLabelRes(m)))
            }
        }
    }
    val details: @Composable () -> Unit = {
        // ---- uitlichten (5c)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(stringResource(R.string.crew_highlight_label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.CenterVertically))
            AppChip(hl == null, { highlight = null }, stringResource(R.string.crew_none))
            for (k in 0 until n) AppChip(hl == k, { highlight = if (hl == k) null else k; if (hl != k && k > 0) odSeat = k }, CrewTexts.short(k, n), color = CrewTexts.color(k), bold = hl == k)
        }
        if (hl != null) Text(stringResource(R.string.crew_highlight_note, CrewTexts.title(hl, n)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // ---- referentie (5c)
        if (crew.hasCrewReference) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text(stringResource(R.string.crew_ref_label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.CenterVertically))
                for (r in CrewReference.entries) AppChip(ref == r, { reference = r }, CrewTexts.refLabel(r))
            }
        }
        Text(CrewTexts.refExplain(ref), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // ---- tijdlijn
        CrewCard(stringResource(R.string.crew_timeline_title, CrewTexts.refLabel(ref))) {
            Text(stringResource(R.string.crew_timeline_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (k in (if (ref == CrewReference.Crew) 0 until n else 1 until n)) {
                val tl = crew.timeline(ref, k) ?: continue
                Text(CrewTexts.title(k, n), color = CrewTexts.seatColor(k, hl), style = MaterialTheme.typography.labelMedium, fontWeight = if (hl == k) FontWeight.Bold else FontWeight.Normal)
                Canvas(
                    modifier = Modifier.fillMaxWidth().height(88.dp).pointerInput(k) {
                        detectTapGestures { p ->
                            val cnt = crew.strokeCycles.size
                            if (cnt > 0) {
                                val i = (p.x / size.width * cnt).toInt().coerceIn(0, cnt - 1)
                                stroke = i
                                player.seekTo((crew.strokeCycles[i].catchSec * 1000).toLong())
                            }
                        }
                    },
                ) { drawTimeline(crew, k, stroke, tl, CrewTexts.seatColor(k, hl), ref, hl == k, chartLabels) }
            }
        }
        // ---- kaart per plaats
        for (k in (if (ref == CrewReference.Crew) 0 until n else 1 until n)) SeatCard(crew, k, ref, hl, s, vm)
        if (ref == CrewReference.Stroke && crew.strokeIsOutlier) Text(CrewTexts.OUTLIER, color = Color(0xFFEB5757), style = MaterialTheme.typography.titleSmall)
        if (ref == CrewReference.Crew && crew.strokeDeviatesFromMedian) Text(CrewTexts.OUTLIER_MEDIAN, color = Color(0xFFEB5757), style = MaterialTheme.typography.titleSmall)
        // ---- lichaam-timing per segment (5c)
        SegmentCard(crew, segMetric, { segMetric = it }, stroke, hl, chartLabels)
        // ---- O-diagram en web per roeier t.o.v. de slag (5c)
        OdPerSeatCard(crew, odSeat.coerceIn(0, n - 1), { odSeat = it }, odKind, { odKind = it }, hl)
        WebPerSeatCard(crew, hl)
        // ---- curven
        CrewCard(stringResource(R.string.crew_curves_title, stroke + 1)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.TextButton(onClick = { stroke = (stroke - 1).coerceAtLeast(0) }) { Text(stringResource(R.string.crew_prev)) }
                androidx.compose.material3.TextButton(onClick = { stroke = (stroke + 1).coerceAtMost(crew.strokeCycles.size - 1) }) { Text(stringResource(R.string.crew_next)) }
            }
            if (crew.strokeCycles.isNotEmpty()) for ((name, pick) in listOf<Pair<String, (nl.roeicoach.core.SeatSignals) -> Sig>>(stringResource(R.string.crew_curve_hip) to { it.slide }, stringResource(R.string.crew_curve_handle) to { it.handle }, stringResource(R.string.crew_curve_trunk) to { it.trunk })) {
                Text(name, style = MaterialTheme.typography.labelMedium)
                Canvas(modifier = Modifier.fillMaxWidth().height(90.dp)) { drawCurves(crew, stroke.coerceIn(0, crew.strokeCycles.size - 1), hl, pick) }
            }
        }
        for (k in 0 until n) Text(CrewTexts.coverageLine(CrewTexts.title(k, n), crew.seats[k].detectedFraction), style = MaterialTheme.typography.bodySmall)
        AppButton(onClick = { vm.shareCrewReport(s, hl, ref) }, modifier = Modifier.fillMaxWidth(), enabled = s.sessionId != null) { Text(stringResource(R.string.crew_share_pdf)) }
        Text(
            if (hl != null) stringResource(R.string.crew_share_hl, CrewTexts.short(hl, n), CrewTexts.refLabel(ref)) else stringResource(R.string.crew_share_ref, CrewTexts.refLabel(ref)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AppOutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.close)) }
    }
    if (landscape) {
        Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(modifier = Modifier.weight(1.3f).fillMaxHeight()) { videoBlock() }
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { details() }
        }
    } else {
        videoBlock()
        details()
    }
    }
}

/** Teksten in de grafieken (die niet composable tekenen), vooraf uit de resources gehaald. */
internal class CrewChartLabels(val later: String, val earlier: String, val aboveLater: String)

/** Duur van de huidige haal (catch tot volgende catch) van de slag op tijd `t`; terugval 60 / SPM van de sessie. */
internal fun crewStrokeDuration(crew: CrewResult, t: Double): Double = nl.roeicoach.core.TrailMath.durationAt(crew.stroke.result.cycles, t, crew.stroke.meanSpm)

@Composable
private fun CrewCard(title: String, accent: Color? = null, content: @Composable () -> Unit) = AppCard(title, accent = accent, content = content)

@Composable
private fun SeatCard(crew: CrewResult, k: Int, ref: CrewReference, hl: Int?, s: GalleryState.CrewDone, vm: GalleryViewModel) {
    val n = crew.seats.size
    val seat = crew.seats[k]
    val tl = crew.timeline(ref, k) ?: return
    val v = tl.verdict
    val dim = hl != null && hl != k
    Box(modifier = Modifier.alpha(if (dim) 0.55f else 1f)) {
        CrewCard(CrewTexts.title(k, n) + (if (ref == CrewReference.Crew) stringResource(R.string.crew_vs_crew) else "") + ": " + CrewTexts.verdictLine(v), if (hl == k) CrewTexts.color(k) else null) {
            Text(CrewTexts.eventLine("catch", tl.catchSummary), style = MaterialTheme.typography.bodyMedium)
            Text(CrewTexts.eventLine("finish", tl.finishSummary), style = MaterialTheme.typography.bodyMedium)
            Text(CrewTexts.consistencyLine(tl.catchSummary, tl.finishSummary), style = MaterialTheme.typography.bodySmall)
            val sm = crew.stroke.meanSpm
            val om = seat.meanSpm
            if (k > 0 && sm != null && om != null) Text(stringResource(R.string.crew_avg_spm, "%.1f".format(java.util.Locale.US, om), "%.1f".format(java.util.Locale.US, sm)), style = MaterialTheme.typography.bodySmall)
            Text(CrewTexts.coverageShort(seat.detectedFraction), style = MaterialTheme.typography.bodySmall)
            if (k > 0) CrewTexts.handleTimingLine(seat.placementMs, seat.extractionMs, crew.stroke.placementMs, crew.stroke.extractionMs)?.let { Text(it + if (seat.armsBiased) stringResource(R.string.crew_arm_approx) else "", style = MaterialTheme.typography.bodySmall) }
            if (seat.armsBiased) Text(CrewTexts.ARMS_BIAS_NOTE, style = MaterialTheme.typography.labelSmall, color = Color(0xFFF2994A))
            if (seat.oar != nl.roeicoach.core.OarSide.None) OarSideRow(s, k, seat.oar, vm)
            Text(CrewTexts.LABEL, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Kant van de riem (boordroeien) van een plaats; wisselen rekent de ploeganalyse opnieuw uit de bewaarde gegevens, zonder de video opnieuw te analyseren. */
@Composable
private fun OarSideRow(s: GalleryState.CrewDone, k: Int, oar: nl.roeicoach.core.OarSide, vm: GalleryViewModel) {
    val busy = vm.crewRecomputing
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Text(stringResource(R.string.crew_oar_label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.CenterVertically))
        for ((side, res) in listOf(nl.roeicoach.core.OarSide.Port to R.string.side_port, nl.roeicoach.core.OarSide.Starboard to R.string.side_starboard)) {
            AppChip(oar == side, { if (oar != side) vm.setCrewOarSide(s, k, side) }, stringResource(res), enabled = !busy && s.sessionId != null)
        }
    }
    Text(stringResource(if (busy) R.string.crew_oar_busy else R.string.crew_oar_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Tabel van de sessie-uitkomst per segment en gebeurtenis, en per haal stippen voor de gekozen gebeurtenis (alleen "binnen de meetmarge" of "mogelijk", nooit stellig). */
@Composable
private fun SegmentCard(crew: CrewResult, metric: SegMetric, onMetric: (SegMetric) -> Unit, selected: Int, hl: Int?, chartLabels: CrewChartLabels) {
    val n = crew.seats.size
    CrewCard(CrewTexts.SEGMENT_TITLE) {
        Text(CrewTexts.SEGMENT_HINT, style = MaterialTheme.typography.bodySmall)
        for (k in 1 until n) {
            val seat = crew.seats[k]
            val dim = hl != null && hl != k
            Column(modifier = Modifier.alpha(if (dim) 0.5f else 1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(CrewTexts.title(k, n) + if (seat.oar != nl.roeicoach.core.OarSide.None) " (${CrewTexts.oarLabel(seat.oar)})" else "", color = CrewTexts.color(k), style = MaterialTheme.typography.labelLarge, fontWeight = if (hl == k) FontWeight.Bold else FontWeight.Normal)
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("", modifier = Modifier.weight(0.8f))
                    for (m in SegMetric.entries) Text(CrewTexts.metricLabel(m), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for (sg in CREW_SEGMENTS) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(CrewTexts.segName(sg), modifier = Modifier.weight(0.8f), style = MaterialTheme.typography.bodySmall)
                        for (m in SegMetric.entries) {
                            val sum = seat.segmentSummaries[CrewResult.segKey(m, sg)]
                            Text(CrewTexts.segCell(sum, seat.armsBiased && sg == SegmentName.Arms), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = CrewTexts.segCellColor(sum))
                        }
                    }
                }
                val nOk = seat.segments.count { it != null }
                Text(stringResource(R.string.crew_n_strokes, nOk), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (seat.armsBiased) Text(stringResource(R.string.crew_arms_approx_note), style = MaterialTheme.typography.labelSmall, color = Color(0xFFF2994A))
            }
        }
        Text(CrewTexts.SEGMENT_LEGEND, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // stippen per haal
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            for (m in SegMetric.entries) AppChip(metric == m, { onMetric(m) }, CrewTexts.metricLabel(m))
        }
        for (k in 1 until n) {
            val seat = crew.seats[k]
            val dim = hl != null && hl != k
            Text(stringResource(R.string.crew_metric_per_stroke, CrewTexts.title(k, n), CrewTexts.metricLabel(metric)), color = CrewTexts.seatColor(k, hl), style = MaterialTheme.typography.labelMedium)
            Canvas(modifier = Modifier.fillMaxWidth().height(96.dp).alpha(if (dim) 0.5f else 1f)) { drawSegmentDots(crew, k, metric, selected, CrewTexts.seatColor(k, hl), chartLabels) }
        }
        Text(CrewTexts.SEGMENT_LABEL, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** O-diagram: het gemiddelde van de gekozen halen van een plaats over dat van de slag (grijs), met de plaatskleur; per curve (handvat, benen, rug, armen). */
@Composable
private fun OdPerSeatCard(crew: CrewResult, seatIdx: Int, onSeat: (Int) -> Unit, kind: Int, onKind: (Int) -> Unit, hl: Int?) {
    val n = crew.seats.size
    val st = chartStyle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ref = crew.stroke.derived
    val seat = crew.seats[seatIdx]
    val texts = Texts(ctx, ref?.torsoMeters ?: 0.5, ref?.torsoFromHeight ?: false)
    val labels = OdLabels(ctx.getString(nl.roeicoach.R.string.ov_o_catch), ctx.getString(nl.roeicoach.R.string.ov_o_drive), ctx.getString(nl.roeicoach.R.string.ov_o_finish), ctx.getString(nl.roeicoach.R.string.ov_o_recover), texts.speedUnit())
    CrewCard(stringResource(R.string.crew_od_title)) {
        Text(stringResource(R.string.crew_od_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            for (k in 1 until n) AppChip(seatIdx == k, { onSeat(k) }, CrewTexts.short(k, n), color = CrewTexts.color(k))
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            for ((i, name) in listOf(R.string.crew_od_handle, R.string.crew_od_legs, R.string.crew_od_back, R.string.crew_od_arms).withIndex()) AppChip(kind == i, { onKind(i) }, stringResource(name))
        }
        val od0 = crew.stroke.derived?.odiagram
        val od1 = seat.derived?.odiagram
        if (seatIdx == 0 || od0 == null || od1 == null) Text(stringResource(R.string.crew_od_empty, seatIdx + 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        else {
            val series = listOf(
                OdSeries(od0, 0.9f, 0.9f, gray = true, tint = Color(0xFF8E96A0), only = kind),
                OdSeries(od1, 1f, 1.7f, tint = CrewTexts.color(seatIdx), only = kind),
            )
            Canvas(modifier = Modifier.fillMaxWidth().height(250.dp)) { drawODiagram(series, if (texts.meters) texts.torsoM else 1.0, labels, st) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Box(Modifier.size(width = 14.dp, height = 3.dp).background(Color(0xFF8E96A0))); Text(stringResource(R.string.crew_od_legend_stroke, crew.stroke.derived?.averageIndices?.size ?: 0), style = MaterialTheme.typography.labelMedium) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Box(Modifier.size(width = 14.dp, height = 4.dp).background(CrewTexts.color(seatIdx))); Text(stringResource(R.string.crew_od_legend_seat, CrewTexts.title(seatIdx, n), seat.derived?.averageIndices?.size ?: 0), style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

/** Web: de kentallen van elke plaats als % van de slag (de slag is de middelste ring, 100%); de uitgelichte plaats dik en gekleurd. */
@Composable
private fun WebPerSeatCard(crew: CrewResult, hl: Int?) {
    val n = crew.seats.size
    val st = chartStyle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ref = crew.stroke.derived
    val texts = Texts(ctx, ref?.torsoMeters ?: 0.5, ref?.torsoFromHeight ?: false)
    val axes = WEB_AXES.map { WebAxisLabel(texts.webLabel(it.id), it.better) }
    val refK = ref?.kpiMean
    CrewCard(stringResource(R.string.crew_web_title)) {
        Text(stringResource(R.string.crew_web_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val series = (1 until n).mapNotNull { k ->
            val m = crew.seats[k].derived?.kpiMean
            if (refK == null || m == null) null else k to webValues(m, refK)
        }
        if (series.isEmpty()) Text(stringResource(R.string.crew_web_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        else {
            val ws = series.sortedBy { if (it.first == hl) 1 else 0 }.map { (k, v) -> WebSeries(v, CrewTexts.seatColor(k, hl), hl == null || hl == k, hl == k) }
            Canvas(modifier = Modifier.fillMaxWidth().height(300.dp)) { drawWeb(ws, axes, st) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((k, _) in series) Text("● ${CrewTexts.short(k, n)}", color = CrewTexts.seatColor(k, hl), style = MaterialTheme.typography.labelMedium, fontWeight = if (hl == k) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

// ---- tekenen ----

private val GRID = Color(0x33888888)

private fun DrawScope.drawTimeline(crew: CrewResult, k: Int, selected: Int, tl: nl.roeicoach.analysis.SeatTimeline, col: Color, ref: CrewReference, thick: Boolean, labels: CrewChartLabels) {
    val w = size.width
    val h = size.height
    val range = 160.0 // ms zichtbaar boven en onder de 0-lijn
    fun y(ms: Double) = (h / 2 - (ms.coerceIn(-range, range) / range) * (h / 2 - 4.dp.toPx())).toFloat()
    // banden: ±100 ms lichter, ±50 ms grijs
    drawRect(Color(0x14808080), Offset(0f, y(100.0)), androidx.compose.ui.geometry.Size(w, y(-100.0) - y(100.0)))
    drawRect(Color(0x30808080), Offset(0f, y(50.0)), androidx.compose.ui.geometry.Size(w, y(-50.0) - y(50.0)))
    drawLine(Color(0xFF9AA1AB), Offset(0f, y(0.0)), Offset(w, y(0.0)), 1.dp.toPx())
    val cnt = crew.strokeCycles.size
    if (cnt == 0) return
    val cw = w / cnt
    val r = if (thick) 6.dp.toPx() else 4.5.dp.toPx()
    val sw = if (thick) 3.dp.toPx() else 2.dp.toPx()
    if (selected in 0 until cnt) drawRect(Color(0x22FFC107), Offset(cw * selected, 0f), androidx.compose.ui.geometry.Size(cw, h))
    for (i in 0 until cnt) {
        val cx = cw * (i + 0.5f)
        drawContext.canvas.nativeCanvas.drawText("${i + 1}", cx - 4.dp.toPx(), h - 1.dp.toPx(), android.graphics.Paint().apply { textSize = 10.sp.toPx(); color = 0xFF6B7280.toInt() })
        tl.catchRows.getOrNull(i)?.let { st -> st.offsetMs?.takeIf { st.kind != nl.roeicoach.core.CrewKind.None }?.let { drawCircle(col, r, Offset(cx - 5.dp.toPx(), y(it))) } }
        tl.finishRows.getOrNull(i)?.let { st -> st.offsetMs?.takeIf { st.kind != nl.roeicoach.core.CrewKind.None }?.let { drawCircle(col, r, Offset(cx + 5.dp.toPx(), y(it)), style = Stroke(sw)) } }
    }
    val lp = android.graphics.Paint().apply { textSize = 10.sp.toPx(); color = 0xFF6B7280.toInt() }
    val who = CrewTexts.refLabel(ref)
    drawContext.canvas.nativeCanvas.drawText("+${range.toInt()} ms (${labels.later} $who)", 2.dp.toPx(), 10.dp.toPx(), lp)
    drawContext.canvas.nativeCanvas.drawText("-${range.toInt()} ms (${labels.earlier} $who)", 2.dp.toPx(), h - 12.dp.toPx(), lp)
}

/** Per haal een stip voor benen, rug en armen (drie rijen): het verschil t.o.v. de slag (ms) voor de gekozen gebeurtenis. Grijs = binnen 50 ms, gekleurd = mogelijk; nooit stellig. */
private fun DrawScope.drawSegmentDots(crew: CrewResult, k: Int, metric: SegMetric, selected: Int, col: Color, labels: CrewChartLabels) {
    val seat = crew.seats[k]
    val cnt = crew.strokeCycles.size
    if (cnt == 0) return
    val labelW = 44.dp.toPx()
    val w = size.width - labelW
    val rowH = size.height / 3f
    val range = 160.0
    val cw = w / cnt
    val lp = android.graphics.Paint().apply { textSize = 10.sp.toPx(); color = android.graphics.Color.GRAY }
    for ((r, sg) in CREW_SEGMENTS.withIndex()) {
        val y0 = rowH * r
        fun y(ms: Double) = (y0 + rowH / 2 - (ms.coerceIn(-range, range) / range) * (rowH / 2 - 3.dp.toPx())).toFloat()
        drawRect(Color(0x30808080), Offset(labelW, y(50.0)), androidx.compose.ui.geometry.Size(w, y(-50.0) - y(50.0)))
        drawLine(Color(0xFF9AA1AB), Offset(labelW, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
        drawContext.canvas.nativeCanvas.drawText(CrewTexts.segName(sg) + if (seat.armsBiased && sg == SegmentName.Arms) " ≈" else "", 0f, y0 + rowH / 2 + 4.dp.toPx(), lp)
        if (selected in 0 until cnt) drawRect(Color(0x22FFC107), Offset(labelW + cw * selected, y0), androidx.compose.ui.geometry.Size(cw, rowH))
        seat.segments.forEachIndexed { i, d ->
            val v = d?.let { (when (metric) { SegMetric.DriveOnset -> it.driveOnset; SegMetric.DrivePeak -> it.drivePeak; SegMetric.RecoveryOnset -> it.recoveryOnset; SegMetric.RecoveryPeak -> it.recoveryPeak })[sg] } ?: return@forEachIndexed
            val c = if (kotlin.math.abs(v) < nl.roeicoach.core.CREW_STROKE_MARGIN_MS) Color(0xFF7F8791) else col
            val p = Offset(labelW + cw * (i + 0.5f), y(v))
            if (seat.armsBiased && sg == SegmentName.Arms) drawCircle(c, 4.dp.toPx(), p, style = Stroke(1.5.dp.toPx())) else drawCircle(c, 4.dp.toPx(), p)
        }
    }
    drawContext.canvas.nativeCanvas.drawText("±${range.toInt()} ms; ${labels.aboveLater}", labelW + 2.dp.toPx(), 10.dp.toPx(), lp)
}

private fun DrawScope.drawCurves(crew: CrewResult, stroke: Int, hl: Int?, pick: (nl.roeicoach.core.SeatSignals) -> Sig) {
    val cy = crew.strokeCycles[stroke]
    val t0 = cy.catchSec - 0.6
    val t1 = cy.nextCatchSec
    val pts = 120
    val w = size.width
    val h = size.height
    // elke plaats rond het eigen gemiddelde in het venster: vergelijkt de vorm en timing, niet het niveau
    // uitgelicht: de uitgelichte plaats als laatste getekend (bovenop), dik en gekleurd; de rest grijs en dun
    for (k in crew.seats.indices.sortedBy { if (it == hl) 1 else 0 }) {
        val seat = crew.seats[k]
        val sig = pick(seat.signals)
        val vals = List(pts) { i -> sampleAt(seat.signals.times, sig, t0 + (t1 - t0) * i / (pts - 1), 0.2) }
        val ok = vals.filterNotNull()
        if (ok.size < 5) continue
        val mean = ok.average()
        val sc = ok.maxOf { kotlin.math.abs(it - mean) }.coerceAtLeast(1e-6)
        val path = Path()
        var open = false
        vals.forEachIndexed { i, v ->
            if (v == null) { open = false; return@forEachIndexed }
            val p = Offset(w * i / (pts - 1), (h / 2 - ((v - mean) / sc) * (h / 2 - 4.dp.toPx())).toFloat())
            if (!open) { path.moveTo(p.x, p.y); open = true } else path.lineTo(p.x, p.y)
        }
        drawPath(path, CrewTexts.seatColor(k, hl), style = Stroke((1.6f * CrewTexts.seatWidth(k, hl)).dp.toPx(), cap = StrokeCap.Round))
    }
    // catch en finish van de slag
    for (t in listOf(cy.catchSec, cy.finishSec, cy.nextCatchSec)) {
        val x = (w * (t - t0) / (t1 - t0)).toFloat()
        drawLine(GRID, Offset(x, 0f), Offset(x, h), 1.dp.toPx())
    }
}

/** Dun skelet van één plaats op tijd `t` in de kleur van de plaats. */
internal fun DrawScope.drawSeatSkeleton(r: nl.roeicoach.analysis.AnalysisResult, t: Double, color: Color, widthScale: Float = 1f, halo: Boolean = false) {
    val i = FrameRaster.frameIndexAt(r.times, t)
    if (i < 0 || t < r.times[0] - 0.1 || t > r.times.last() + 0.2) return
    val pose = r.frames[i].persons.firstOrNull()?.smoothed ?: return
    val track = r.track ?: return
    val idx = sideIndices(track.side)
    // 0.5.0: geen dij, scheen of voet; wel schouder-heup, arm en de lijn heup-voetenbord (in de kleur van de plaats)
    val order = listOf(idx.hip, idx.shoulder, idx.elbow, idx.wrist)
    val w = size.width
    val h = size.height
    val line = 1.5.dp.toPx() * widthScale
    if (halo) {
        // een lichte rand onder de uitgelichte plaats, zodat hij op elke achtergrond opvalt
        for (q in 0 until order.size - 1) {
            val a = pose[order[q]]
            val b = pose[order[q + 1]]
            if (a.v >= 0.5 && b.v >= 0.5) drawLine(Color.White.copy(alpha = 0.85f), Offset(a.x.toFloat() * w, a.y.toFloat() * h), Offset(b.x.toFloat() * w, b.y.toFloat() * h), line + 3.dp.toPx(), StrokeCap.Round)
        }
    }
    for (q in 0 until order.size - 1) {
        val a = pose[order[q]]
        val b = pose[order[q + 1]]
        if (a.v >= 0.5 && b.v >= 0.5) drawLine(color, Offset(a.x.toFloat() * w, a.y.toFloat() * h), Offset(b.x.toFloat() * w, b.y.toFloat() * h), line, StrokeCap.Round)
    }
    for (k in order) if (pose[k].v >= 0.5) drawCircle(color, line * 1.3f, Offset(pose[k].x.toFloat() * w, pose[k].y.toFloat() * h))
    drawHipFootboard(r, i, pose, idx.hip, Mapper(0f, 0f, w, h), line, line * 1.3f, color)
}
