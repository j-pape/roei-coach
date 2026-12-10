package nl.roeicoach.drone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import nl.roeicoach.core.drone.DroneCycles
import nl.roeicoach.core.drone.DroneGeometry
import nl.roeicoach.core.drone.DronePrecheck
import nl.roeicoach.core.drone.OarSide
import nl.roeicoach.core.drone.OarTrack
import nl.roeicoach.core.drone.PrecheckLevel
import nl.roeicoach.core.drone.Vec2
import nl.roeicoach.gallery.GalleryState
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.gallery.PlayerIcons
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppCard
import nl.roeicoach.ui.AppIconButton
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.ScreenHeader
import org.jetbrains.compose.resources.stringResource
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.close
import nl.roeicoach.shared.resources.drone_angle_note
import nl.roeicoach.shared.resources.drone_both_oars
import nl.roeicoach.shared.resources.drone_catch_finish
import nl.roeicoach.shared.resources.drone_chart_title
import nl.roeicoach.shared.resources.drone_col_arc
import nl.roeicoach.shared.resources.drone_col_oar
import nl.roeicoach.shared.resources.drone_col_strokes
import nl.roeicoach.shared.resources.drone_crew_title
import nl.roeicoach.shared.resources.drone_guide_title
import nl.roeicoach.shared.resources.drone_heading_title
import nl.roeicoach.shared.resources.drone_heading_value
import nl.roeicoach.shared.resources.drone_report
import nl.roeicoach.shared.resources.drone_run_info
import nl.roeicoach.shared.resources.drone_spm_detail
import nl.roeicoach.shared.resources.drone_spm_title
import nl.roeicoach.shared.resources.drone_spm_value
import nl.roeicoach.shared.resources.drone_table_title
import nl.roeicoach.shared.resources.drone_title
import nl.roeicoach.shared.resources.drone_uncertain_intro
import nl.roeicoach.shared.resources.drone_uncertain_title
import nl.roeicoach.shared.resources.player_pause
import nl.roeicoach.shared.resources.player_play
import nl.roeicoach.shared.resources.side_port
import nl.roeicoach.shared.resources.side_port_lc
import nl.roeicoach.shared.resources.side_starboard
import nl.roeicoach.shared.resources.side_starboard_lc
import nl.roeicoach.shared.resources.unknown

private val PORT_COLOR = Color(0xFFE03131)
private val STARBOARD_COLOR = Color(0xFF1C7ED6)
private val AXIS_COLOR = Color(0xFFFFD43B)

internal fun sideLabel(s: OarSide) = if (s == OarSide.PORT) "Bakboord" else "Stuurboord"
internal fun nl1(x: Double) = String.format(Locale.US, "%.1f", x).replace('.', ',')
internal fun angleText(x: Double?) = if (x == null) "-" else DronePrecheck.ANGLE_PREFIX + String.format(Locale.US, "%.0f", x) + "°"

/** Gemiddelden per riem voor de tabel en het rapport. */
internal class OarRow(val label: String, val strokes: Int, val catchDeg: Double?, val finishDeg: Double?, val arcDeg: Double?)

internal fun oarRows(o: DroneOutcome): List<OarRow> {
    val rows = ArrayList<OarRow>()
    for (t in o.result.oars.sortedBy { it.side.sign }) {
        val st = t.strokes
        rows.add(OarRow(sideLabel(t.side), st.size, DroneCycles.meanSd(st.map { it.catchDeg })?.mean, DroneCycles.meanSd(st.map { it.finishDeg })?.mean, DroneCycles.meanSd(st.map { it.arcDeg })?.mean))
    }
    val s = o.result.seats.firstOrNull()
    if (s != null) rows.add(OarRow("Samen (gemiddelde van beide)", s.strokes, s.catchDeg?.mean, s.finishDeg?.mean, s.arcDeg?.mean))
    return rows
}

/** Resultaatscherm van de drone-analyse (bovenaanzicht, experimenteel): bij "onzeker" alleen de redenen en de opnamehandleiding, anders video met overlay, grafiek en tabel. */
@Composable
fun DroneScreen(s: GalleryState.DroneDone, player: ExoPlayer, onClose: () -> Unit, vm: GalleryViewModel) {
    val o = s.outcome as nl.roeicoach.drone.DroneOutcome
    val res = o.result
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeader(stringResource(Res.string.drone_title), onBack = onClose)
        Text(o.fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (res.precheck.level) {
            PrecheckLevel.OK -> OkContent(s, player)
            PrecheckLevel.ONZEKER -> UncertainContent(res.precheck.reasons)
            PrecheckLevel.PLOEG -> DroneCard(stringResource(Res.string.drone_crew_title)) { Text(DronePrecheck.CREW_TEXT, style = MaterialTheme.typography.bodyMedium) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            AppButton(onClick = { vm.shareDroneReport(s) }, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.drone_report)) }
            AppOutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.close)) }
        }
        Text(stringResource(Res.string.drone_run_info, (o.elapsedMs / 1000).toInt(), res.times.size, nl1(res.fps)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DroneCard(title: String, accent: Color? = null, content: @Composable () -> Unit) = AppCard(title, accent = accent, content = content)

@Composable
private fun UncertainContent(reasons: List<String>) {
    DroneCard(stringResource(Res.string.drone_uncertain_title), MaterialTheme.colorScheme.error) {
        Text(stringResource(Res.string.drone_uncertain_intro), style = MaterialTheme.typography.bodyMedium)
        for (r in reasons) Text("• $r", style = MaterialTheme.typography.bodyMedium)
    }
    DroneCard(stringResource(Res.string.drone_guide_title)) { for (h in DronePrecheck.HELP_NL) Text("• $h", style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun OkContent(s: GalleryState.DroneDone, player: ExoPlayer) {
    val o = s.outcome as nl.roeicoach.drone.DroneOutcome
    val res = o.result
    var position by remember { mutableDoubleStateOf(player.currentPosition / 1000.0) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    LaunchedEffect(player) {
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            position = player.currentPosition / 1000.0
            playing = player.isPlaying
        }
    }
    val duration = max(0.1, o.video.durationSec)
    // begin op het eerste geanalyseerde beeld (de overlay bestaat pas vanaf de starttijd van de analyse)
    LaunchedEffect(player) { if (player.currentPosition < (o.startSec * 1000).toLong() - 100) player.seekTo((o.startSec * 1000).toLong()) }
    // video met een dunne overlay: boot-as en riemlijnen
    Box(modifier = Modifier.fillMaxWidth().aspectRatio(o.video.width.toFloat() / o.video.height).background(Color.Black)) {
        androidx.media3.ui.compose.PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
        Canvas(modifier = Modifier.fillMaxSize()) { drawOverlay(o, position) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIconButton(
            if (playing) PlayerIcons.Pause else PlayerIcons.PlayArrow, stringResource(if (playing) Res.string.player_pause else Res.string.player_play),
            { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo((o.startSec * 1000).toLong()); player.play() } },
        )
        Slider(value = position.toFloat().coerceIn(0f, duration.toFloat()), onValueChange = { player.seekTo((it * 1000).toLong()); position = it.toDouble() }, valueRange = 0f..duration.toFloat(), modifier = Modifier.weight(1f))
        Text(String.format(Locale.US, "%.1f s", position), style = MaterialTheme.typography.bodySmall)
    }
    DroneCard(stringResource(Res.string.drone_spm_title)) {
        Text(res.spm?.let { stringResource(Res.string.drone_spm_value, nl1(it)) } ?: stringResource(Res.string.unknown), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        val st = res.seats.firstOrNull()
        Text(stringResource(Res.string.drone_spm_detail, st?.strokes ?: 0, res.spmAuto?.let { nl1(it) } ?: "-"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DroneCard(stringResource(Res.string.drone_chart_title)) {
        AngleChart(o, position) { t -> player.seekTo((t * 1000).toLong()); position = t }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("— " + stringResource(Res.string.side_port_lc), color = PORT_COLOR, style = MaterialTheme.typography.labelMedium)
            Text("— " + stringResource(Res.string.side_starboard_lc), color = STARBOARD_COLOR, style = MaterialTheme.typography.labelMedium)
            Text("● " + stringResource(Res.string.drone_catch_finish), style = MaterialTheme.typography.labelMedium)
        }
    }
    DroneCard(stringResource(Res.string.drone_table_title)) {
        TableRow(stringResource(Res.string.drone_col_oar), stringResource(Res.string.drone_col_strokes), "Catch", "Finish", stringResource(Res.string.drone_col_arc), header = true)
        for (r in oarRows(o)) TableRow(localOarLabel(r.label), r.strokes.toString(), angleText(r.catchDeg), angleText(r.finishDeg), angleText(r.arcDeg))
        Text(stringResource(Res.string.drone_angle_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DroneCard(stringResource(Res.string.drone_heading_title)) {
        val h = res.heading
        Text(DronePrecheck.HEADING_LABEL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (h == null) stringResource(Res.string.unknown) else stringResource(Res.string.drone_heading_value, nl1(h.sdDeg), nl1(h.p2pDeg), nl1(h.maxRateDegS)), style = MaterialTheme.typography.bodyMedium)
    }
}

/** De labels uit [oarRows] (gedeeld met het pdf-rapport) in de taal van de app-resources. */
@Composable
private fun localOarLabel(label: String): String = when (label) {
    sideLabel(OarSide.PORT) -> stringResource(Res.string.side_port)
    sideLabel(OarSide.STARBOARD) -> stringResource(Res.string.side_starboard)
    else -> stringResource(Res.string.drone_both_oars)
}

@Composable
private fun TableRow(a: String, b: String, c: String, d: String, e: String, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(a, style = style, modifier = Modifier.weight(2.4f), fontWeight = if (header) FontWeight.SemiBold else null, maxLines = 2)
        for (x in listOf(b, c, d, e)) Text(x, style = style, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = if (header) FontWeight.SemiBold else null)
    }
}

/** Dunne overlay (boot-as en riemlijnen) voor het frame op `positionSec` (analyseraster -> getoond beeld). */
private fun DrawScope.drawOverlay(o: DroneOutcome, positionSec: Double) {
    val res = o.result
    val n = res.times.size
    if (n == 0 || positionSec < o.startSec - 0.05) return
    val i = ((positionSec - o.startSec) * res.fps).roundToInt()
    if (i !in 0 until n || !res.valid[i]) return
    val sx = size.width / o.rasterW
    val sy = size.height / o.rasterH
    val pose = res.poses[i]
    val sc = max(0.3, min(3.0, pose.lengthPx / res.refLengthPx))
    val thin = 1.2.dp.toPx()
    fun pt(p: Vec2) = Offset((p.x * sx).toFloat(), (p.y * sy).toFloat())
    val ax = Math.cos(pose.axisRad)
    val ay = Math.sin(pose.axisRad)
    val half = pose.lengthPx * 0.6
    drawLine(AXIS_COLOR, pt(Vec2(pose.cx - ax * half, pose.cy - ay * half)), pt(Vec2(pose.cx + ax * half, pose.cy + ay * half)), thin)
    for (t in res.oars) {
        val a = t.angleDeg[i]
        if (a.isNaN()) continue
        val piv = DroneGeometry.fromBoat(Vec2(t.pivotU * sc, t.pivotV * sc), pose)
        val d = DroneGeometry.oarDirectionImage(a, t.side, pose.axisRad)
        val len = 2.05 * res.rig.sigma * sc
        drawLine(if (t.side == OarSide.PORT) PORT_COLOR else STARBOARD_COLOR, pt(piv), pt(Vec2(piv.x + d.x * len, piv.y + d.y * len)), thin)
    }
}

@Composable
private fun AngleChart(o: DroneOutcome, position: Double, onSeek: (Double) -> Unit) {
    val res = o.result
    val grid = MaterialTheme.colorScheme.outlineVariant
    val text = MaterialTheme.colorScheme.onSurfaceVariant
    val n = res.times.size
    val t0 = o.startSec
    val t1 = o.startSec + (n - 1) / res.fps
    Canvas(
        modifier = Modifier.fillMaxWidth().height(170.dp).pointerInput(n) {
            detectTapGestures { p -> onSeek((t0 + (p.x / size.width) * (t1 - t0)).coerceIn(0.0, o.video.durationSec)) }
        },
    ) {
        val padL = 26.dp.toPx()
        val w = size.width - padL
        val h = size.height
        fun y(a: Double) = (h * (0.5 - a / 180.0)).toFloat()
        fun x(t: Double) = (padL + (t - t0) / (t1 - t0) * w).toFloat()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = text.toArgb(); textSize = 10.sp.toPx() }
        for (a in listOf(-60, -30, 0, 30, 60)) {
            drawLine(grid, Offset(padL, y(a.toDouble())), Offset(size.width, y(a.toDouble())), if (a == 0) 1.5.dp.toPx() else 0.7.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText("$a", 0f, y(a.toDouble()) + 4.dp.toPx(), paint)
        }
        val step = max(1, n / 900)
        for (t in res.oars) {
            val col = if (t.side == OarSide.PORT) PORT_COLOR else STARBOARD_COLOR
            val path = Path()
            var pen = false
            var k = 0
            while (k < n) {
                val a = t.angleDeg[k]
                if (a.isNaN()) pen = false else {
                    val px = x(t0 + k / res.fps)
                    if (pen) path.lineTo(px, y(a)) else { path.moveTo(px, y(a)); pen = true }
                }
                k += step
            }
            drawPath(path, col, style = Stroke(width = 1.4.dp.toPx()))
            for (s in t.strokes) {
                drawCircle(Color.Black, 2.6.dp.toPx(), Offset(x(t0 + s.tCatch), y(s.catchDeg)))
                drawCircle(Color.Black, 2.6.dp.toPx(), Offset(x(t0 + s.tFinish), y(s.finishDeg)))
            }
        }
        val cx = x(position.coerceIn(t0, t1))
        drawLine(Color(0xFF444444), Offset(cx, 0f), Offset(cx, h), 1.dp.toPx())
    }
}
