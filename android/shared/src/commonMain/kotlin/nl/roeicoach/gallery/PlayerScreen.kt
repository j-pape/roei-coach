package nl.roeicoach.gallery

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.platform.LocalWindowInfo
import nl.roeicoach.ui.LocalPlatformActions
import nl.roeicoach.ui.LocalVideoSurface
import nl.roeicoach.ui.fmt
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.refShares
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Stroke
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.video.LoopLogic
import nl.roeicoach.video.ScrubController
import nl.roeicoach.video.PlaybackMath
import nl.roeicoach.video.RepeatKind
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

internal val SPEEDS = floatArrayOf(1f, 0.5f, 0.25f)

private val FOLLOW_TICK = Color(0xFFFFEB3B)

/**
 * Playback (Media3 ExoPlayer) with skeleton overlay, HUD (time, SPM) and a flash at catch and finish. The player lives in the ViewModel
 * (`player`), so rotating the screen lets the playback continue at the same position and with the same state (playing/paused).
 * Portrait: video on top, info below. Landscape: video on the left over the full height, controls and stroke list on the right.
 */
@Composable
fun PlayerScreen(uri: String, result: AnalysisResult, player: VideoPlayer, inset: VideoPlayer, onClose: () -> Unit, onReselect: () -> Unit, vm: GalleryViewModel) {
    var position by remember { mutableDoubleStateOf(player.positionMs / 1000.0) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var speedIndex by remember { mutableIntStateOf(SPEEDS.indexOfFirst { it == player.speed }.coerceAtLeast(0)) }
    // leg display: the leg model (fixed foot anchor, constant leg lengths) or the measured knee and ankle
    val appSettings = vm.settings
    var legMode by rememberSaveable { mutableStateOf(LegMode.Hybrid) }
    // skeleton: only the visible side (default) or both sides
    var bothSides by rememberSaveable { mutableStateOf(false) }
    // the tracked boat point (foot stretcher) small in the frame: optionally on/off (only if the coach has designated one)
    var showTap by rememberSaveable { mutableStateOf(true) }
    // trail: Normal / Hand mode / Back mode (like the other display settings remembered only for this session of the screen)
    var trail by rememberSaveable { mutableStateOf(appSettings.trail) }
    var showExportOptions by rememberSaveable { mutableStateOf(false) }
    ExportUi(vm, showExportOptions, { showExportOptions = false }, legMode, bothSides, trail)
    // main view: the zoomed rower (default) or the full frame; survives screen rotation
    var zoomMain by rememberSaveable { mutableStateOf(true) }
    // repeat: off / whole video / current stroke (catch to next catch); `loopStroke` = the stroke to repeat (index) or -1
    // from the session overview the screen starts on a chosen stroke with repeat on
    val startLoop = remember { vm.initialLoopStroke.takeIf { it in result.strokeList.indices } ?: -1 }
    var repeatOrdinal by rememberSaveable { mutableIntStateOf(if (startLoop >= 0) RepeatKind.Stroke.ordinal else 0) }
    var loopStroke by rememberSaveable { mutableIntStateOf(startLoop) }
    LaunchedEffect(startLoop) {
        if (startLoop >= 0) {
            vm.initialLoopStroke = -1
            player.seekToMs((result.strokeList[startLoop].catchTimeSec * 1000).toLong())
            player.playWhenReady = true
        }
    }
    // "toon moment" (erg finding): jump to that video time and pause
    val startSeek = remember { vm.initialSeekSec }
    LaunchedEffect(startSeek) {
        if (startSeek >= 0) {
            vm.initialSeekSec = -1.0
            player.seekToMs((startSeek * 1000).toLong())
            player.playWhenReady = false
        }
    }
    val repeat = RepeatKind.entries[repeatOrdinal]
    val strokesForLoop = result.strokeList
    val repeatNow by androidx.compose.runtime.rememberUpdatedState(repeat)
    val loopNow by androidx.compose.runtime.rememberUpdatedState(loopStroke)
    LaunchedEffect(repeat) { player.repeatAll = repeat == RepeatKind.All }
    val scrub = rememberScrub(player)
    LaunchedEffect(player, inset) {
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            position = scrub.displayMs(player.positionMs) / 1000.0
            playing = player.isPlaying
            // repeat stroke: after the next catch go back to the catch of the chosen stroke (for the last stroke after the end of the video)
            if (player.playWhenReady && !scrub.active) {
                LoopLogic.loopTarget(repeatNow, position, strokesForLoop, loopNow.takeIf { it >= 0 }, result.video.durationSec)?.let { player.seekToMs((it * 1000).toLong()) }
            }
            // the inset player runs in sync with the main player
            if (inset.playWhenReady != player.playWhenReady) inset.playWhenReady = player.playWhenReady
            if (inset.speed != player.speed) inset.setSpeed(player.speed)
            if (kotlin.math.abs(inset.positionMs - player.positionMs) > 100) inset.seekToMs(player.positionMs, !scrub.active) {}
        }
    }
    // erg (only for a recording in the Ergometer mode): manual synchronisation slider, stored per session
    var ergManual by remember(result) { mutableDoubleStateOf(result.erg?.manualOffsetMs ?: 0.0) }
    val duration = result.video.durationSec
    val catches = remember(result) { result.strokes.catches.map { it.timeSec } }
    val finishes = remember(result) { result.strokes.finishes.map { it.timeSec } }
    val stroke = PlaybackMath.strokeAt(result.strokeList, position)
    val win = LocalWindowInfo.current.containerSize
    val landscape = win.width > win.height
    val ar = result.video.width.toFloat() / result.video.height

    val strokeIdx = stroke?.let { result.strokeList.indexOf(it) }?.takeIf { it >= 0 }
    val video: @Composable (Modifier) -> Unit = { m ->
        VideoWithOverlay(player, inset, result, position, catches, finishes, stroke, strokeIdx, landscape, legMode, bothSides, zoomMain, { zoomMain = !zoomMain }, m, showTap, trail)
    }
    val onRepeat = {
        val n = repeat.next()
        repeatOrdinal = n.ordinal
        if (n == RepeatKind.Stroke && loopStroke < 0) loopStroke = LoopLogic.defaultStroke(result.strokeList, position) ?: -1
        // without strokes "haal herhalen" can do nothing: then continue to off
        if (n == RepeatKind.Stroke && loopStroke < 0) repeatOrdinal = RepeatKind.Off.ordinal
    }
    val controls: @Composable ColumnScope.(Modifier) -> Unit = { m ->
        Controls(player, playing, position, duration, speedIndex, { speedIndex = it }, repeat, onRepeat)
        result.erg?.let { e -> ErgPanel(e, ergManual, position, landscape, { ergManual = it }, { vm.saveErgManual(e.sessionId, ergManual) }) }
        if (!landscape) SegmentChart(result, strokeIdx, position, compact = false, modifier = Modifier.fillMaxWidth().height(130.dp))
        Summary(result, legMode, { legMode = it }, bothSides, { bothSides = it }, showTap, { showTap = it }, trail, { trail = it })
        LazyColumn(modifier = m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { InfoCard(result, vm) }
            itemsIndexed(result.strokeList) { i, s ->
                StrokeRow(
                    result, i, s, active = s === stroke, looping = repeat == RepeatKind.Stroke && loopStroke == i,
                    onClick = {
                        // a stroke row selects that stroke to repeat
                        loopStroke = i
                        repeatOrdinal = RepeatKind.Stroke.ordinal
                        player.seekToMs((s.catchTimeSec * 1000).toLong())
                    },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton(onClick = onReselect, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_other_rower)) }
            AppOutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_other)) }
        }
        if (vm.host.canExport) AppButton(onClick = { showExportOptions = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.export_button)) }
    }
    if (landscape) {
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(modifier = Modifier.weight(1.5f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Column {
                    video(Modifier.fillMaxWidth().aspectRatio(ar))
                    SeekBar(scrub, position, duration, catches, { position = it })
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
            SeekBar(scrub, position, duration, catches, { position = it })
            controls(Modifier.weight(1f))
        }
    }
}

@Composable
private fun VideoWithOverlay(
    player: VideoPlayer, inset: VideoPlayer, result: AnalysisResult, position: Double, catches: List<Double>, finishes: List<Double>,
    stroke: Stroke?, strokeIdx: Int?, landscape: Boolean, legsModel: LegMode, bothSides: Boolean, zoomMain: Boolean, onSwap: () -> Unit, modifier: Modifier,
    showTap: Boolean, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
) {
    val flash = PlaybackMath.flashAt(catches, finishes, position)
    val win = followWindow(result, position)
    // main view: the zoomed rower (tracking-camera window) or the full frame; the small window shows the other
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
        // HUD top left: compact (time and SPM on one line)
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatTime(position), color = Color.White, fontSize = 11.sp)
            Text(
                if (stroke != null) stringResource(Res.string.hud_spm, fmt(stroke.rollingSpmRobust, 0)) else stringResource(Res.string.hud_spm_unknown),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            )
        }
        if (result.gps.isNotEmpty()) {
            // GPS from the side track of the live recording: split per 500 m and km/h at this playback time (below the time and SPM)
            val g = remember(result, position.toInt()) { nl.roeicoach.live.GpsPlayback.at(result.gps, position) }
            Text(
                (g.splitSec?.let { nl.roeicoach.live.GpsMath.formatSplit(it) } ?: "\u2014") + "/500  " + (g.kmh?.let { fmt(it, 1) } ?: "\u2014") + " km/u",
                color = if (g.weak) Color(0xFFFFC107) else Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 32.dp).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        // small window bottom left (fixed spot): a tap swaps it with the main view. Power source bottom right (landscape only; portrait below the video).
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
 * The tracking-camera window (`wideWindow` from :core: 16 x 9 trunk lengths, wide enough for the blade) at playback time `t`. The tracking box is already
 * smoothed (alpha-beta filter in :core); between two analysis frames (30 Hz) it is interpolated linearly, so the window does not jump.
 * Null without a tracking box or before the first frame of the analysis.
 */
fun followWindow(result: AnalysisResult, t: Double): nl.roeicoach.core.Roi? {
    val track = result.track ?: return null
    if (t < result.raw.startSec - 0.1 || result.times.isEmpty()) return null
    val i = nl.roeicoach.video.FrameRaster.frameIndexAt(result.times, t)
    fun roiAt(k: Int) = result.raw.frames.getOrNull(k)?.rois?.firstOrNull()?.roi  // direct (result.rois rebuilds the whole list each time)
    val r0 = roiAt(i) ?: return null
    fun wide(r: nl.roeicoach.core.Roi) = nl.roeicoach.core.wideWindow(
        r, nl.roeicoach.core.DEFAULT_ROI_PARAMS.roiWidthTorsos, track.direction, result.video.width.toDouble(), result.video.height.toDouble(),
    )
    val w0 = wide(r0)
    val r1 = roiAt(i + 1) ?: return w0
    return nl.roeicoach.video.FollowWindow.lerp(w0, wide(r1), nl.roeicoach.video.FollowWindow.fraction(t, result.times[i], result.times[i + 1]))
}

/**
 * Video layer: the player on a TextureView. Without a window the whole frame (the container has the aspect ratio of the video); with a window
 * enlarged and shifted so that only that window is visible (`CoverTransform`). The TextureView is the same size in screen pixels as the
 * enlarged frame and is drawn by the player from the 1080p source: no extra scaling via a smaller texture.
 */
@Composable
private fun VideoLayer(player: VideoPlayer, win: nl.roeicoach.core.Roi?, result: AnalysisResult, modifier: Modifier) {
    val surface = LocalVideoSurface.current
    if (win == null) {
        surface(player, modifier)
        return
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier.clip(androidx.compose.ui.graphics.RectangleShape)) {
        val xf = nl.roeicoach.video.CoverTransform.of(win, result.video.width.toDouble(), result.video.height.toDouble(), maxWidth.value.toDouble(), maxHeight.value.toDouble())
        Box(modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(xf.fullW.dp, xf.fullH.dp).offset(xf.offX.dp, xf.offY.dp)) {
            surface(player, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun Controls(
    player: VideoPlayer, playing: Boolean, position: Double, duration: Double, speedIndex: Int, onSpeed: (Int) -> Unit, repeat: RepeatKind, onRepeat: () -> Unit,
) {
    // compact row: play/pause (icon), repeat (icon, three modes), speed (text) and the time
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        androidx.compose.material3.FilledIconButton(onClick = { if (player.isPlaying) player.pause() else { if (player.isEnded) player.seekToMs(0); player.play() } }) {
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
            player.setSpeed(SPEEDS[n])
        }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
            Text(stringResource(Res.string.player_speed_short, "${SPEEDS[speedIndex]}".removeSuffix(".0")), style = MaterialTheme.typography.labelLarge)
        }
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        Text(formatTime(position) + " / " + formatTime(duration), style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * Thin seek bar over the full width below the video: narrow track, small thumb that grows while dragging, and ticks for the catch moments.
 * Custom drawing (Canvas + tap/drag) so the bar can be as thin as desired.
 */
@Composable
internal fun SeekBar(scrub: ScrubController, position: Double, duration: Double, catches: List<Double>, onSeek: (Double) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    val max = duration.coerceAtLeast(0.1)
    val primary = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.outlineVariant
    val last = remember { LongArray(1) }
    fun timeAt(x: Float, width: Int): Long {
        val t = (x / width).coerceIn(0f, 1f) * max
        last[0] = (t * 1000).toLong()
        onSeek(t)
        return last[0]
    }
    // while dragging, pending (throttled) seeks are also sent when the finger stands still
    LaunchedEffect(dragging) {
        while (dragging) { scrub.pump(); delay(16) }
    }
    DisposableEffect(scrub) { onDispose { if (scrub.active) scrub.end(last[0]) } }
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxWidth().height(24.dp)
            .pointerInput(max) { detectTapGestures { scrub.end(timeAt(it.x, size.width)) } }
            .pointerInput(max) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; scrub.begin(timeAt(it.x, size.width)) },
                    onDragEnd = { dragging = false; scrub.end(last[0]) }, onDragCancel = { dragging = false; scrub.end(last[0]) },
                ) { change, _ -> scrub.drag(timeAt(change.position.x, size.width)) }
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
            Text(stringResource(Res.string.result_stopped, fmt(it, 1)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (n == 0) {
            Text(stringResource(Res.string.result_no_strokes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        } else {
            val mean = r.strokeList.map { it.spmRobust }.average()
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.result_summary, n, fmt(mean, 1)), style = MaterialTheme.typography.titleMedium)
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
            stringResource(Res.string.result_boat_mix, fmt(100 * sh.hull, 0), fmt(100 * sh.tap, 0), fmt(100 * sh.hipMean, 0)),
            style = MaterialTheme.typography.labelSmall,
        )
        Text(
            stringResource(Res.string.result_person_found, r.raw.detectedFrames, r.frames.size) + " " +
                (if (r.raw.lostEpisodes > 0) stringResource(Res.string.result_lost, r.raw.lostEpisodes, r.raw.refound) + " " else "") +
                stringResource(Res.string.result_time, (fmt(r.raw.elapsedMs / 1000.0, 0) + " s")),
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
            stringResource(Res.string.stroke_row, i + 1, fmt(s.spmRobust, 1), fmt(s.catchTimeSec, 2), fmt(s.finishTimeSec, 2)),
            style = MaterialTheme.typography.bodyMedium,
        )
        // handle timing (no blade): placement time (catch, indicative) and extraction time (finish); only if the turning point of the stroke can be found
        val ht = androidx.compose.runtime.remember(r, i) {
            val ser = r.assessed?.series?.getOrNull(i)
            val cy = r.cycles.getOrNull(i)
            if (ser == null || cy == null) null else nl.roeicoach.core.strokeOdiagram(ser, nl.roeicoach.core.calibrateCycle(cy, nl.roeicoach.core.PhaseCalibrations.forMethod(r.params.strokes.method))).result.kpis
        }
        val pl = ht?.get("placementMs"); val ex = ht?.get("extractionMs")
        if (pl != null || ex != null) Text(
            stringResource(Res.string.stroke_handle_timing, pl?.let { fmt(it, 0) } ?: "—", ex?.let { fmt(it, 0) } ?: "—"),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(note, style = MaterialTheme.typography.bodySmall)
    }
}

/** Name of the boat reference source for the list ('romp', 'voetenbord', 'heupgem.'). */
fun boatSourceName(k: BoatKind): org.jetbrains.compose.resources.StringResource = when (k) {
    BoatKind.Hull -> Res.string.boat_src_hull
    BoatKind.Tap -> Res.string.boat_src_tap
    BoatKind.HipMean -> Res.string.boat_src_hipmean
}

fun checkRes(id: String): org.jetbrains.compose.resources.StringResource? = when (id) {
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

fun formatTime(sec: Double): String {
    val m = (sec / 60).toInt()
    return m.toString() + ":" + fmt(sec - m * 60, 1).padStart(4, '0')
}

/** Collapsible block with the analysis info (visible by default in debug builds) and a button to copy everything as plain text. */
@Composable
private fun InfoCard(result: AnalysisResult, vm: GalleryViewModel) {
    val actions = LocalPlatformActions.current
    var open by rememberSaveable { mutableStateOf(vm.host.isDebuggable) }
    val text = remember(result) { vm.host.analysisInfo(result) }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.info_title), style = MaterialTheme.typography.titleMedium)
            Row {
                androidx.compose.material3.TextButton(onClick = {
                    actions.copyText("analyse-info", text)
                    actions.toast(str(Res.string.info_copied))
                }) { Text(stringResource(Res.string.info_copy), style = MaterialTheme.typography.labelMedium) }
                androidx.compose.material3.TextButton(onClick = { open = !open }) {
                    Text(stringResource(if (open) Res.string.info_hide else Res.string.info_show), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (open) Text(text, style = MaterialTheme.typography.labelSmall, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

/** Export dialogs: options (720p or 1080p), progress with cancel, and afterwards the share menu. */
@Composable
private fun ExportUi(vm: GalleryViewModel, showOptions: Boolean, onCloseOptions: () -> Unit, legsModel: LegMode, bothSides: Boolean, trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal) {
    val state by vm.exportState.collectAsState()
    val actions = LocalPlatformActions.current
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
            // open the share menu automatically once; after that a button remains in the dialog
            androidx.compose.runtime.LaunchedEffect(s.path) { if (!s.shared) { vm.markShared(); actions.shareFile(s.path, "video/mp4", str(Res.string.export_share_title)) } }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = vm::dismissExport,
                title = { Text(stringResource(Res.string.export_done)) },
                text = { Text(stringResource(Res.string.export_done_text, fmt(s.sizeBytes / 1_048_576.0, 1), fmt(s.elapsedMs / 1000.0, 0))) },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { actions.shareFile(s.path, "video/mp4", str(Res.string.export_share_title)) }) { Text(stringResource(Res.string.export_share)) } },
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

/** The scrub controller of a player: throttled inexact seeks while dragging, one exact seek on release (see [ScrubController]). */
@Composable
internal fun rememberScrub(player: VideoPlayer): ScrubController =
    remember(player) { ScrubController({ ms, exact, done -> player.seekToMs(ms, exact, done) }, ::elapsedMs) }
