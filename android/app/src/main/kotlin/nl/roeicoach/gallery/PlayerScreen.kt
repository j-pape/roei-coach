package nl.roeicoach.gallery

import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import nl.roeicoach.analysis.AnalysisInfo
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.refShares
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Stroke
import androidx.compose.runtime.collectAsState
import nl.roeicoach.video.LoopLogic
import nl.roeicoach.video.PlaybackMath
import nl.roeicoach.video.RepeatKind
import java.util.Locale
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppCard
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.ScreenHeader
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.analysing_progress
import nl.roeicoach.shared.resources.boat_src_hipmean
import nl.roeicoach.shared.resources.boat_src_hull
import nl.roeicoach.shared.resources.boat_src_tap
import nl.roeicoach.shared.resources.cancel
import nl.roeicoach.shared.resources.check_anchorMoves
import nl.roeicoach.shared.resources.check_catchTooOpen
import nl.roeicoach.shared.resources.check_fewMeasurements
import nl.roeicoach.shared.resources.check_hipNotMonotonic
import nl.roeicoach.shared.resources.check_legsNotExtended
import nl.roeicoach.shared.resources.check_legsUncertain
import nl.roeicoach.shared.resources.check_slideLong
import nl.roeicoach.shared.resources.check_slideShort
import nl.roeicoach.shared.resources.export_1080
import nl.roeicoach.shared.resources.export_720
import nl.roeicoach.shared.resources.export_button
import nl.roeicoach.shared.resources.export_close
import nl.roeicoach.shared.resources.export_desc
import nl.roeicoach.shared.resources.export_done
import nl.roeicoach.shared.resources.export_done_text
import nl.roeicoach.shared.resources.export_failed
import nl.roeicoach.shared.resources.export_running
import nl.roeicoach.shared.resources.export_share
import nl.roeicoach.shared.resources.export_share_title
import nl.roeicoach.shared.resources.export_start
import nl.roeicoach.shared.resources.export_title
import nl.roeicoach.shared.resources.flash_catch
import nl.roeicoach.shared.resources.flash_finish
import nl.roeicoach.shared.resources.gallery_other
import nl.roeicoach.shared.resources.gallery_other_rower
import nl.roeicoach.shared.resources.hud_lost
import nl.roeicoach.shared.resources.hud_spm
import nl.roeicoach.shared.resources.hud_spm_unknown
import nl.roeicoach.shared.resources.info_copied
import nl.roeicoach.shared.resources.info_copy
import nl.roeicoach.shared.resources.info_hide
import nl.roeicoach.shared.resources.info_show
import nl.roeicoach.shared.resources.info_title
import nl.roeicoach.shared.resources.player_pause
import nl.roeicoach.shared.resources.player_play
import nl.roeicoach.shared.resources.player_speed_short
import nl.roeicoach.shared.resources.repeat_all
import nl.roeicoach.shared.resources.repeat_off
import nl.roeicoach.shared.resources.repeat_stroke
import nl.roeicoach.shared.resources.result_boat_mix
import nl.roeicoach.shared.resources.result_lost
import nl.roeicoach.shared.resources.result_no_strokes
import nl.roeicoach.shared.resources.result_person_found
import nl.roeicoach.shared.resources.result_stopped
import nl.roeicoach.shared.resources.result_summary
import nl.roeicoach.shared.resources.result_time
import nl.roeicoach.shared.resources.skeleton_both
import nl.roeicoach.shared.resources.skeleton_one
import nl.roeicoach.shared.resources.stroke_handle_timing
import nl.roeicoach.shared.resources.stroke_ok
import nl.roeicoach.shared.resources.stroke_row
import nl.roeicoach.shared.resources.stroke_source
import nl.roeicoach.shared.resources.stroke_tempo_estimated
import nl.roeicoach.shared.resources.stroke_unsure
import nl.roeicoach.shared.resources.stroke_unsure_boat
import nl.roeicoach.shared.resources.tap_hidden
import nl.roeicoach.shared.resources.tap_shown
import nl.roeicoach.shared.resources.trail_prefix
import nl.roeicoach.ui.str

private val SPEEDS = floatArrayOf(1f, 0.5f, 0.25f)

private val FOLLOW_TICK = Color(0xFFFFEB3B)

/**
 * Afspelen (Media3 ExoPlayer) met skelet-overlay, HUD (tijd, SPM) en een flits bij catch en finish. De player leeft in de ViewModel
 * (`player`), dus draaien van het scherm laat de weergave op dezelfde positie en met dezelfde status (spelen/pauze) doorgaan.
 * Staand: video boven, info eronder. Liggend: video links over de hele hoogte, bediening en haallijst rechts.
 */
@Composable
fun PlayerScreen(uri: Uri, result: AnalysisResult, player: ExoPlayer, inset: ExoPlayer, onClose: () -> Unit, onReselect: () -> Unit, vm: GalleryViewModel) {
    var position by remember { mutableDoubleStateOf(player.currentPosition / 1000.0) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var speedIndex by remember { mutableIntStateOf(SPEEDS.indexOfFirst { it == player.playbackParameters.speed }.coerceAtLeast(0)) }
    // beenweergave: het beenmodel (vast voetanker, constante beenlengtes) of de gemeten knie en enkel
    val appSettings = nl.roeicoach.ui.AppSettings.get(androidx.compose.ui.platform.LocalContext.current)
    var legMode by rememberSaveable { mutableStateOf(LegMode.Hybrid) }
    // skelet: alleen de zichtbare kant (standaard) of beide kanten
    var bothSides by rememberSaveable { mutableStateOf(false) }
    // het getrackte bootpunt (voetenbord) klein in beeld: optioneel aan/uit (alleen als de coach er een heeft aangewezen)
    var showTap by rememberSaveable { mutableStateOf(true) }
    // spoor: Normaal / Hand-modus / Rug-modus (zoals de andere weergave-instellingen alleen voor deze sessie van het scherm onthouden)
    var trail by rememberSaveable { mutableStateOf(appSettings.trail) }
    var showExportOptions by rememberSaveable { mutableStateOf(false) }
    ExportUi(vm, showExportOptions, { showExportOptions = false }, legMode, bothSides, trail)
    // hoofdbeeld: de ingezoomde roeier (standaard) of het volle beeld; overleeft draaien van het scherm
    var zoomMain by rememberSaveable { mutableStateOf(true) }
    // herhalen: uit / hele video / huidige haal (catch tot volgende catch); `loopStroke` = de te herhalen haal (index) of -1
    // vanuit het sessie-overzicht begint het scherm op een gekozen haal met herhalen aan
    val startLoop = remember { vm.initialLoopStroke.takeIf { it in result.strokeList.indices } ?: -1 }
    var repeatOrdinal by rememberSaveable { mutableIntStateOf(if (startLoop >= 0) RepeatKind.Stroke.ordinal else 0) }
    var loopStroke by rememberSaveable { mutableIntStateOf(startLoop) }
    LaunchedEffect(startLoop) {
        if (startLoop >= 0) {
            vm.initialLoopStroke = -1
            player.seekTo((result.strokeList[startLoop].catchTimeSec * 1000).toLong())
            player.playWhenReady = true
        }
    }
    // "toon moment" (erg-bevinding): naar die videotijd springen en pauzeren
    val startSeek = remember { vm.initialSeekSec }
    LaunchedEffect(startSeek) {
        if (startSeek >= 0) {
            vm.initialSeekSec = -1.0
            player.seekTo((startSeek * 1000).toLong())
            player.playWhenReady = false
        }
    }
    val repeat = RepeatKind.entries[repeatOrdinal]
    val strokesForLoop = result.strokeList
    val repeatNow by androidx.compose.runtime.rememberUpdatedState(repeat)
    val loopNow by androidx.compose.runtime.rememberUpdatedState(loopStroke)
    LaunchedEffect(repeat) { player.repeatMode = if (repeat == RepeatKind.All) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF }
    LaunchedEffect(player, inset) {
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            position = player.currentPosition / 1000.0
            playing = player.isPlaying
            // haal herhalen: na de volgende catch terug naar de catch van de gekozen haal (bij de laatste haal na het einde van de video)
            if (player.playWhenReady) {
                LoopLogic.loopTarget(repeatNow, position, strokesForLoop, loopNow.takeIf { it >= 0 }, result.video.durationSec)?.let { player.seekTo((it * 1000).toLong()) }
            }
            // de inset-player loopt gelijk met de hoofdplayer
            if (inset.playWhenReady != player.playWhenReady) inset.playWhenReady = player.playWhenReady
            if (inset.playbackParameters.speed != player.playbackParameters.speed) inset.setPlaybackSpeed(player.playbackParameters.speed)
            if (kotlin.math.abs(inset.currentPosition - player.currentPosition) > 100) inset.seekTo(player.currentPosition)
        }
    }
    // ergometer (alleen bij een opname in de Ergometer-stand): handmatige synchronisatieschuif, per sessie bewaard
    var ergManual by remember(result) { mutableDoubleStateOf(result.erg?.manualOffsetMs ?: 0.0) }
    val duration = result.video.durationSec
    val catches = remember(result) { result.strokes.catches.map { it.timeSec } }
    val finishes = remember(result) { result.strokes.finishes.map { it.timeSec } }
    val stroke = PlaybackMath.strokeAt(result.strokeList, position)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val ar = result.video.width.toFloat() / result.video.height

    val strokeIdx = stroke?.let { result.strokeList.indexOf(it) }?.takeIf { it >= 0 }
    val video: @Composable (Modifier) -> Unit = { m ->
        VideoWithOverlay(player, inset, result, position, catches, finishes, stroke, strokeIdx, landscape, legMode, bothSides, zoomMain, { zoomMain = !zoomMain }, m, showTap, trail)
    }
    val onRepeat = {
        val n = repeat.next()
        repeatOrdinal = n.ordinal
        if (n == RepeatKind.Stroke && loopStroke < 0) loopStroke = LoopLogic.defaultStroke(result.strokeList, position) ?: -1
        // zonder halen kan "haal herhalen" niets doen: dan door naar uit
        if (n == RepeatKind.Stroke && loopStroke < 0) repeatOrdinal = RepeatKind.Off.ordinal
    }
    val controls: @Composable ColumnScope.(Modifier) -> Unit = { m ->
        Controls(player, playing, position, duration, speedIndex, { speedIndex = it }, repeat, onRepeat)
        result.erg?.let { e -> ErgPanel(e, ergManual, position, landscape, { ergManual = it }, { vm.saveErgManual(e.sessionId, ergManual) }) }
        if (!landscape) SegmentChart(result, strokeIdx, position, compact = false, modifier = Modifier.fillMaxWidth().height(130.dp))
        Summary(result, legMode, { legMode = it }, bothSides, { bothSides = it }, showTap, { showTap = it }, trail, { trail = it })
        LazyColumn(modifier = m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { InfoCard(result) }
            itemsIndexed(result.strokeList) { i, s ->
                StrokeRow(
                    result, i, s, active = s === stroke, looping = repeat == RepeatKind.Stroke && loopStroke == i,
                    onClick = {
                        // een haalrij kiest die haal om te herhalen
                        loopStroke = i
                        repeatOrdinal = RepeatKind.Stroke.ordinal
                        player.seekTo((s.catchTimeSec * 1000).toLong())
                    },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton(onClick = onReselect, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_other_rower)) }
            AppOutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_other)) }
        }
        AppButton(onClick = { showExportOptions = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.export_button)) }
    }
    if (landscape) {
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(modifier = Modifier.weight(1.5f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Column {
                    video(Modifier.fillMaxWidth().aspectRatio(ar))
                    SeekBar(player, position, duration, catches, { position = it })
                }
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenHeader(result.fileName, onClose)
                controls(Modifier.weight(1f))
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScreenHeader(result.fileName, onClose)
            video(Modifier.fillMaxWidth().aspectRatio(ar))
            SeekBar(player, position, duration, catches, { position = it })
            controls(Modifier.weight(1f))
        }
    }
}

@Composable
private fun VideoWithOverlay(
    player: ExoPlayer, inset: ExoPlayer, result: AnalysisResult, position: Double, catches: List<Double>, finishes: List<Double>,
    stroke: Stroke?, strokeIdx: Int?, landscape: Boolean, legsModel: LegMode, bothSides: Boolean, zoomMain: Boolean, onSwap: () -> Unit, modifier: Modifier,
    showTap: Boolean, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
) {
    val flash = PlaybackMath.flashAt(catches, finishes, position)
    val win = followWindow(result, position)
    // hoofdbeeld: de ingezoomde roeier (volgcamera-venster) of het volle beeld; het kleine venster toont het andere
    val mainWin = if (zoomMain) win else null
    val smallWin = if (zoomMain) null else win
    Box(modifier = modifier.background(Color.Black)) {
        VideoLayer(player, mainWin, result, Modifier.fillMaxSize())
        SkeletonOverlay(result, position, legsModel, Modifier.fillMaxSize(), window = mainWin, showRoi = true, bothSides = bothSides, showTap = showTap, trail = trail)
        if (position >= result.raw.startSec && !result.hasPersonAt(position)) {
            Text(
                stringResource(Res.string.hud_lost), color = Color(0xFFFFC107), fontWeight = FontWeight.Bold, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        if (flash != null) {
            val catchEvent = flash.kind == PlaybackMath.EventKind.Catch
            Box(modifier = Modifier.fillMaxSize().alpha(flash.strength * 0.30f).background(if (catchEvent) Color(0xFF4CAF50) else Color(0xFFFF9800)))
            Text(
                stringResource(if (catchEvent) Res.string.flash_catch else Res.string.flash_finish),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp).alpha(flash.strength),
            )
        }
        // HUD linksboven: compact (tijd en SPM op één regel)
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatTime(position), color = Color.White, fontSize = 11.sp)
            Text(
                if (stroke != null) stringResource(Res.string.hud_spm, "%.0f".format(Locale.US, stroke.rollingSpmRobust)) else stringResource(Res.string.hud_spm_unknown),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            )
        }
        if (result.gps.isNotEmpty()) {
            // GPS uit het zijspoor van de live-opname: split per 500 m en km/u op deze afspeeltijd (onder de tijd en SPM)
            val g = remember(result, position.toInt()) { nl.roeicoach.live.GpsPlayback.at(result.gps, position) }
            Text(
                (g.splitSec?.let { nl.roeicoach.live.GpsMath.formatSplit(it) } ?: "\u2014") + "/500  " + (g.kmh?.let { "%.1f".format(Locale.US, it) } ?: "\u2014") + " km/u",
                color = if (g.weak) Color(0xFFFFC107) else Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 32.dp).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        // klein venster linksonder (vaste plek): een tik wisselt het met het hoofdbeeld. Krachtbron rechtsonder (alleen liggend; staand onder de video).
        val ar = result.video.width.toFloat() / result.video.height
        Box(
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).fillMaxWidth(if (landscape) 0.30f else 0.34f)
                .aspectRatio(if (zoomMain) ar else 16f / 9f).background(Color.Black).clickable(onClick = onSwap),
        ) {
            VideoLayer(inset, smallWin, result, Modifier.fillMaxSize())
            SkeletonOverlay(result, position, legsModel, Modifier.fillMaxSize(), window = smallWin, showRoi = false, bothSides = bothSides, showTap = showTap, trail = trail)
        }
        if (landscape) {
            SegmentChart(result, strokeIdx, position, compact = true, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).fillMaxWidth(0.34f).fillMaxHeight(0.30f))
        }
    }
}

/**
 * Het volgcamera-venster (`wideWindow` uit :core: 16 x 9 romplengtes, ruim genoeg voor het blad) op afspeeltijd `t`. Het volgkader is al
 * gladgestreken (alfa-bèta-filter in :core); tussen twee analyseframes (30 Hz) wordt lineair geïnterpoleerd, zodat het venster niet verspringt.
 * Null zonder volgkader of vóór het beginbeeld van de analyse.
 */
internal fun followWindow(result: AnalysisResult, t: Double): nl.roeicoach.core.Roi? {
    val track = result.track ?: return null
    if (t < result.raw.startSec - 0.1 || result.times.isEmpty()) return null
    val i = nl.roeicoach.video.FrameRaster.frameIndexAt(result.times, t)
    fun roiAt(k: Int) = result.raw.frames.getOrNull(k)?.rois?.firstOrNull()?.roi  // direct (result.rois bouwt elke keer de hele lijst)
    val r0 = roiAt(i) ?: return null
    fun wide(r: nl.roeicoach.core.Roi) = nl.roeicoach.core.wideWindow(
        r, nl.roeicoach.core.DEFAULT_ROI_PARAMS.roiWidthTorsos, track.direction, result.video.width.toDouble(), result.video.height.toDouble(),
    )
    val w0 = wide(r0)
    val r1 = roiAt(i + 1) ?: return w0
    return nl.roeicoach.video.FollowWindow.lerp(w0, wide(r1), nl.roeicoach.video.FollowWindow.fraction(t, result.times[i], result.times[i + 1]))
}

/**
 * Videolaag: de speler op een TextureView. Zonder venster het hele beeld (de container heeft de beeldverhouding van de video); met venster
 * zo vergroot en verschoven dat alleen dat venster zichtbaar is (`CoverTransform`). De TextureView is in schermpixels even groot als het
 * vergrote beeld en wordt door de speler uit de 1080p-bron getekend: geen extra schaling via een kleinere texture.
 */
@Composable
private fun VideoLayer(player: ExoPlayer, win: nl.roeicoach.core.Roi?, result: AnalysisResult, modifier: Modifier) {
    if (win == null) {
        androidx.media3.ui.compose.PlayerSurface(player = player, modifier = modifier, surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
        return
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier.clip(androidx.compose.ui.graphics.RectangleShape)) {
        val xf = nl.roeicoach.video.CoverTransform.of(win, result.video.width.toDouble(), result.video.height.toDouble(), maxWidth.value.toDouble(), maxHeight.value.toDouble())
        Box(modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(xf.fullW.dp, xf.fullH.dp).offset(xf.offX.dp, xf.offY.dp)) {
            androidx.media3.ui.compose.PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
        }
    }
}

@Composable
private fun Controls(
    player: ExoPlayer, playing: Boolean, position: Double, duration: Double, speedIndex: Int, onSpeed: (Int) -> Unit, repeat: RepeatKind, onRepeat: () -> Unit,
) {
    // compacte rij: afspelen/pauze (icoon), herhalen (icoon, drie standen), snelheid (tekst) en de tijd
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        androidx.compose.material3.FilledIconButton(onClick = { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }) {
            androidx.compose.material3.Icon(
                if (playing) PlayerIcons.Pause else PlayerIcons.PlayArrow,
                contentDescription = stringResource(if (playing) Res.string.player_pause else Res.string.player_play),
            )
        }
        androidx.compose.material3.IconToggleButton(checked = repeat != RepeatKind.Off, onCheckedChange = { onRepeat() }) {
            androidx.compose.material3.Icon(
                if (repeat == RepeatKind.Stroke) PlayerIcons.RepeatOne else PlayerIcons.Repeat,
                contentDescription = stringResource(
                    when (repeat) { RepeatKind.Off -> Res.string.repeat_off; RepeatKind.All -> Res.string.repeat_all; RepeatKind.Stroke -> Res.string.repeat_stroke },
                ),
                tint = if (repeat == RepeatKind.Off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
        }
        androidx.compose.material3.TextButton(onClick = {
            val n = (speedIndex + 1) % SPEEDS.size
            onSpeed(n)
            player.setPlaybackSpeed(SPEEDS[n])
        }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
            Text(stringResource(Res.string.player_speed_short, "${SPEEDS[speedIndex]}".removeSuffix(".0")), style = MaterialTheme.typography.labelLarge)
        }
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        Text(formatTime(position) + " / " + formatTime(duration), style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * Dunne zoekbalk over de volle breedte onder de video: smalle track, kleine duim die groter wordt tijdens slepen, en streepjes voor de catch-momenten.
 * Eigen tekenwerk (Canvas + tik/sleep) zodat de balk zo dun kan zijn als gewenst.
 */
@Composable
private fun SeekBar(player: ExoPlayer, position: Double, duration: Double, catches: List<Double>, onSeek: (Double) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    val max = duration.coerceAtLeast(0.1)
    val primary = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.outlineVariant
    fun seekTo(x: Float, width: Int) {
        val t = (x / width).coerceIn(0f, 1f) * max
        player.seekTo((t * 1000).toLong())
        onSeek(t)
    }
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxWidth().height(24.dp)
            .pointerInput(max) { detectTapGestures { seekTo(it.x, size.width) } }
            .pointerInput(max) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; seekTo(it.x, size.width) }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false },
                ) { change, _ -> seekTo(change.position.x, size.width) }
            },
    ) {
        val y = size.height / 2
        val x = (position / max).toFloat().coerceIn(0f, 1f) * size.width
        drawLine(inactive, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 3.dp.toPx())
        drawLine(primary, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(x, y), 3.dp.toPx())
        for (c in catches) {
            val cx = (c / max).toFloat() * size.width
            drawLine(FOLLOW_TICK, androidx.compose.ui.geometry.Offset(cx, y - 5.dp.toPx()), androidx.compose.ui.geometry.Offset(cx, y + 5.dp.toPx()), 1.5.dp.toPx())
        }
        drawCircle(primary, (if (dragging) 8.dp else 5.dp).toPx(), androidx.compose.ui.geometry.Offset(x, y))
    }
}

@Composable
private fun Summary(r: AnalysisResult, legsModel: LegMode, onLegs: (LegMode) -> Unit, bothSides: Boolean, onSides: (Boolean) -> Unit, showTap: Boolean, onTap: (Boolean) -> Unit, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal, onTrail: (nl.roeicoach.core.TrailMode) -> Unit = {}) {
    val n = r.strokeList.size
    Column {
        r.raw.stoppedAtSec?.let {
            Text(stringResource(Res.string.result_stopped, "%.1f".format(Locale.US, it)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (n == 0) {
            Text(stringResource(Res.string.result_no_strokes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        } else {
            val mean = r.strokeList.map { it.spmRobust }.average()
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.result_summary, n, "%.1f".format(Locale.US, mean)), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.TextButton(onClick = { onTrail(nl.roeicoach.core.TrailMode.entries[(trail.ordinal + 1) % nl.roeicoach.core.TrailMode.entries.size]) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(Res.string.trail_prefix, nl.roeicoach.ui.trailLabel(trail)), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                    androidx.compose.material3.TextButton(onClick = { onSides(!bothSides) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(if (bothSides) Res.string.skeleton_both else Res.string.skeleton_one), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                    if (r.footTapPx != null) androidx.compose.material3.TextButton(onClick = { onTap(!showTap) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(if (showTap) Res.string.tap_shown else Res.string.tap_hidden), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        val sh = r.refShares()
        Text(
            stringResource(Res.string.result_boat_mix, "%.0f".format(Locale.US, 100 * sh.hull), "%.0f".format(Locale.US, 100 * sh.tap), "%.0f".format(Locale.US, 100 * sh.hipMean)),
            style = MaterialTheme.typography.labelSmall,
        )
        Text(
            stringResource(Res.string.result_person_found, r.raw.detectedFrames, r.frames.size) + " " +
                (if (r.raw.lostEpisodes > 0) stringResource(Res.string.result_lost, r.raw.lostEpisodes, r.raw.refound) + " " else "") +
                stringResource(Res.string.result_time, "%.0f s".format(Locale.US, r.raw.elapsedMs / 1000.0)),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun StrokeRow(r: AnalysisResult, i: Int, s: Stroke, active: Boolean, looping: Boolean, onClick: () -> Unit) {
    val q = r.assessed?.profiles?.getOrNull(i)?.quality
    val reasons = (q?.checks ?: emptyList()).mapNotNull { checkRes(it) }.map { stringResource(it) }
    val note = when {
        reasons.isNotEmpty() -> stringResource(Res.string.stroke_unsure) + ": " + reasons.joinToString(", ")
        q != null && !q.reliable -> stringResource(Res.string.stroke_unsure) + ": " + stringResource(Res.string.stroke_unsure_boat)
        else -> stringResource(Res.string.stroke_ok)
    } + (if (q != null) " · " + stringResource(Res.string.stroke_source, stringResource(boatSourceName(q.source))) else "") +
        (if (s.tempoEstimated) " · " + stringResource(Res.string.stroke_tempo_estimated) else "")
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .then(if (looping) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary) else Modifier).padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(
            stringResource(Res.string.stroke_row, i + 1, "%.1f".format(Locale.US, s.spmRobust), "%.2f".format(Locale.US, s.catchTimeSec), "%.2f".format(Locale.US, s.finishTimeSec)),
            style = MaterialTheme.typography.bodyMedium,
        )
        // handvat-timing (geen blad): plaatsingstijd (catch, indicatief) en uitdraaitijd (finish); alleen als het keerpunt van de haal te vinden is
        val ht = androidx.compose.runtime.remember(r, i) {
            val ser = r.assessed?.series?.getOrNull(i)
            val cy = r.cycles.getOrNull(i)
            if (ser == null || cy == null) null else nl.roeicoach.core.strokeOdiagram(ser, nl.roeicoach.core.calibrateCycle(cy, nl.roeicoach.core.PhaseCalibrations.forMethod(r.params.strokes.method))).result.kpis
        }
        val pl = ht?.get("placementMs"); val ex = ht?.get("extractionMs")
        if (pl != null || ex != null) Text(
            stringResource(Res.string.stroke_handle_timing, pl?.let { "%.0f".format(Locale.US, it) } ?: "—", ex?.let { "%.0f".format(Locale.US, it) } ?: "—"),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(note, style = MaterialTheme.typography.bodySmall)
    }
}

/** Naam van de bootreferentie-bron voor in de lijst ('romp', 'voetenbord', 'heupgem.'). */
internal fun boatSourceName(k: BoatKind): org.jetbrains.compose.resources.StringResource = when (k) {
    BoatKind.Hull -> Res.string.boat_src_hull
    BoatKind.Tap -> Res.string.boat_src_tap
    BoatKind.HipMean -> Res.string.boat_src_hipmean
}

internal fun checkRes(id: String): org.jetbrains.compose.resources.StringResource? = when (id) {
    "slideShort" -> Res.string.check_slideShort
    "slideLong" -> Res.string.check_slideLong
    "legsNotExtended" -> Res.string.check_legsNotExtended
    "catchTooOpen" -> Res.string.check_catchTooOpen
    "hipNotMonotonic" -> Res.string.check_hipNotMonotonic
    "anchorMoves" -> Res.string.check_anchorMoves
    "fewMeasurements" -> Res.string.check_fewMeasurements
    "legsUncertain" -> Res.string.check_legsUncertain
    else -> null
}

internal fun formatTime(sec: Double): String {
    val m = (sec / 60).toInt()
    return String.format(Locale.US, "%d:%04.1f", m, sec - m * 60)
}

/** Inklapbaar blok met de analyse-info (standaard zichtbaar in debug-builds) en een knop om alles als platte tekst te kopiëren. */
@Composable
private fun InfoCard(result: AnalysisResult) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(AnalysisInfo.isDebuggable(context)) }
    val text = remember(result) { AnalysisInfo.text(context, result) }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.info_title), style = MaterialTheme.typography.titleMedium)
            Row {
                androidx.compose.material3.TextButton(onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("analyse-info", text))
                    android.widget.Toast.makeText(context, str(Res.string.info_copied), android.widget.Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(Res.string.info_copy), style = MaterialTheme.typography.labelMedium) }
                androidx.compose.material3.TextButton(onClick = { open = !open }) {
                    Text(stringResource(if (open) Res.string.info_hide else Res.string.info_show), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (open) Text(text, style = MaterialTheme.typography.labelSmall, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

/** Export-dialogen: opties (720p of 1080p), voortgang met annuleren, en na afloop het deelmenu. */
@Composable
private fun ExportUi(vm: GalleryViewModel, showOptions: Boolean, onCloseOptions: () -> Unit, legsModel: LegMode, bothSides: Boolean, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal) {
    val state by vm.exportState.collectAsState()
    val context = LocalContext.current
    var hd by rememberSaveable { mutableStateOf(false) }
    if (showOptions && state is ExportState.Idle) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onCloseOptions,
            title = { Text(stringResource(Res.string.export_title)) },
            text = {
                Column {
                    Text(stringResource(Res.string.export_desc), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = !hd, onClick = { hd = false }); Text(stringResource(Res.string.export_720))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = hd, onClick = { hd = true }); Text(stringResource(Res.string.export_1080))
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    onCloseOptions()
                    vm.startExport(if (hd) nl.roeicoach.export.ExportOptions(1920, 1080, 8_000_000, legsModel, bothSides, trail) else nl.roeicoach.export.ExportOptions(1280, 720, 5_000_000, legsModel, bothSides, trail))
                }) { Text(stringResource(Res.string.export_start)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = onCloseOptions) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    when (val s = state) {
        is ExportState.Running -> {
            val frac = if (s.total > 0) s.done.toFloat() / s.total else 0f
            androidx.compose.material3.AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(Res.string.export_running)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(Res.string.analysing_progress, s.done, s.total, (frac * 100).toInt()))
                    }
                },
                confirmButton = { androidx.compose.material3.TextButton(onClick = vm::cancelExport) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        is ExportState.Done -> {
            // één keer automatisch het deelmenu openen; daarna blijft een knop in het dialoogvenster
            androidx.compose.runtime.LaunchedEffect(s.file) { if (!s.shared) { vm.markShared(); shareVideo(context, s.file) } }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = vm::dismissExport,
                title = { Text(stringResource(Res.string.export_done)) },
                text = { Text(stringResource(Res.string.export_done_text, "%.1f".format(Locale.US, s.file.length() / 1_048_576.0), "%.0f".format(Locale.US, s.elapsedMs / 1000.0))) },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { shareVideo(context, s.file) }) { Text(stringResource(Res.string.export_share)) } },
                dismissButton = { androidx.compose.material3.TextButton(onClick = vm::dismissExport) { Text(stringResource(Res.string.export_close)) } },
            )
        }
        is ExportState.Failed -> androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::dismissExport,
            title = { Text(stringResource(Res.string.export_failed)) },
            text = { Text(s.detail ?: "") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = vm::dismissExport) { Text(stringResource(Res.string.export_close)) } },
        )
        else -> {}
    }
}

/** Deelmenu (ACTION_SEND, video/mp4) via een FileProvider-URI. */
private fun shareVideo(context: android.content.Context, file: java.io.File) {
    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(android.content.Intent.createChooser(send, str(Res.string.export_share_title)))
}
