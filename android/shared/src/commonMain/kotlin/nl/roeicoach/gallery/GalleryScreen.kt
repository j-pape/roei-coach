@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package nl.roeicoach.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import nl.roeicoach.sessions.label
import nl.roeicoach.ui.KeepScreenOn
import nl.roeicoach.shared.resources.home_unavailable
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.fmt
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.analysing_cancel_msg
import nl.roeicoach.shared.resources.analysing_cancel_title
import nl.roeicoach.shared.resources.analysing_continue
import nl.roeicoach.shared.resources.analysing_keep_open
import nl.roeicoach.shared.resources.analysing_progress
import nl.roeicoach.shared.resources.analysing_rate
import nl.roeicoach.shared.resources.analysing_stop
import nl.roeicoach.shared.resources.analysing_title
import nl.roeicoach.shared.resources.cancel
import nl.roeicoach.shared.resources.crew_add_seat
import nl.roeicoach.shared.resources.crew_add_tap
import nl.roeicoach.shared.resources.crew_busy
import nl.roeicoach.shared.resources.crew_camera_side
import nl.roeicoach.shared.resources.crew_check_seats
import nl.roeicoach.shared.resources.crew_move_hint
import nl.roeicoach.shared.resources.crew_no_cox
import nl.roeicoach.shared.resources.crew_remove_seat
import nl.roeicoach.shared.resources.crew_seats_hint
import nl.roeicoach.shared.resources.drone_experimental
import nl.roeicoach.shared.resources.drone_select_hint
import nl.roeicoach.shared.resources.drone_start
import nl.roeicoach.shared.resources.gallery_foot_active
import nl.roeicoach.shared.resources.gallery_foot_button
import nl.roeicoach.shared.resources.gallery_foot_clear
import nl.roeicoach.shared.resources.gallery_foot_done
import nl.roeicoach.shared.resources.gallery_foot_hint
import nl.roeicoach.shared.resources.gallery_foot_set
import nl.roeicoach.shared.resources.gallery_intro
import nl.roeicoach.shared.resources.gallery_other
import nl.roeicoach.shared.resources.gallery_pick
import nl.roeicoach.shared.resources.gallery_preview_cd
import nl.roeicoach.shared.resources.gallery_retry
import nl.roeicoach.shared.resources.gallery_select_auto
import nl.roeicoach.shared.resources.gallery_select_auto_busy
import nl.roeicoach.shared.resources.gallery_select_frame
import nl.roeicoach.shared.resources.gallery_select_hint
import nl.roeicoach.shared.resources.gallery_select_manual
import nl.roeicoach.shared.resources.gallery_select_multiple
import nl.roeicoach.shared.resources.gallery_select_none
import nl.roeicoach.shared.resources.gallery_select_small
import nl.roeicoach.shared.resources.gallery_start
import nl.roeicoach.shared.resources.gallery_start_crew
import nl.roeicoach.shared.resources.gallery_title
import nl.roeicoach.shared.resources.gallery_view_side
import nl.roeicoach.shared.resources.gallery_view_top

import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import nl.roeicoach.ui.drawTarget
import nl.roeicoach.ui.AppActionChip
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppChip
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.ScreenHeader
import androidx.compose.material3.Slider
import nl.roeicoach.video.AutoPick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.nativeCanvas
import nl.roeicoach.video.RoiSelection

/** Stand 2: video kiezen, roeier aanwijzen, analyseren, afspelen met skelet en SPM. */
@Composable
fun GalleryScreen(
    vm: GalleryViewModel, onBack: () -> Unit,
    /** De drone-weergave (bovenaanzicht): blijft in :app, niet in de eerste iOS-versie (`null`). */
    drone: (@Composable (s: GalleryState.DroneDone, player: VideoPlayer, onClose: () -> Unit) -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    val picker = rememberVideoPicker { uri -> vm.onVideoPicked(uri) }
    val pick = picker.launch
    var confirmCancel by rememberSaveable { mutableStateOf(false) }

    // terug verliest nooit werk: tijdens de analyse eerst vragen, een klaar resultaat staat al in de lijst "Analyse"
    BackHandler {
        when (state) {
            is GalleryState.Idle -> onBack()
            is GalleryState.Analysing -> confirmCancel = true
            else -> vm.reset()
        }
    }
    if (confirmCancel && state is GalleryState.Analysing) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false }, title = { Text(stringResource(Res.string.analysing_cancel_title)) },
            text = { Text(stringResource(Res.string.analysing_cancel_msg)) },
            confirmButton = { TextButton(onClick = { confirmCancel = false; vm.cancelAnalysis() }) { Text(stringResource(Res.string.analysing_stop), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text(stringResource(Res.string.analysing_continue)) } },
        )
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val s = state) {
                is GalleryState.Idle -> IdleContent(onPick = pick, canPick = picker.available, onBack = onBack)
                is GalleryState.Selecting -> SelectContent(s, vm, onOther = pick)
                is GalleryState.Viewing -> ViewerScreen(s, vm.playerFor(s.uri, s.video.durationSec), onClose = vm::reset, onOther = pick)
                is GalleryState.Analysing -> AnalysingContent(s, onCancel = { confirmCancel = true })
                is GalleryState.Done -> PlayerScreen(s.uri, s.result, vm.playerFor(s.uri, s.result.video.durationSec), vm.insetPlayerFor(s.uri, s.result.video.durationSec), onClose = vm::reset, onReselect = { vm.reselect(s.uri, s.result.video) }, vm = vm)
                is GalleryState.DroneDone -> drone?.invoke(s, vm.playerFor(s.uri), vm::reset) ?: FailedContent(GalleryState.Failed(nl.roeicoach.shared.resources.Res.string.home_unavailable, null), onRetry = vm::reset)
                is GalleryState.CrewDone -> CrewScreen(s, vm.playerFor(s.uri, s.crew.stroke.result.video.durationSec), onClose = vm::reset, vm = vm)
                is GalleryState.Failed -> FailedContent(s, onRetry = vm::reset)
            }
        }
    }
}

private val TAP_COLOR = Color(0xFF00E5FF)

@Composable
private fun IdleContent(onPick: () -> Unit, canPick: Boolean, onBack: () -> Unit) {
    ScreenHeader(stringResource(Res.string.gallery_title), onBack)
    Text(stringResource(Res.string.gallery_intro), style = MaterialTheme.typography.bodyMedium)
    AppButton(onClick = onPick, enabled = canPick, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.gallery_pick)) }
    if (!canPick) Text(stringResource(Res.string.home_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.SelectContent(s: GalleryState.Selecting, vm: GalleryViewModel, onOther: () -> Unit) {
    val hint = when {
        s.autoBusy -> stringResource(Res.string.gallery_select_auto_busy)
        s.needsTap == AutoPick.NeedsTapReason.Multiple -> stringResource(Res.string.gallery_select_multiple)
        s.needsTap == AutoPick.NeedsTapReason.Small -> stringResource(Res.string.gallery_select_small)
        s.needsTap == AutoPick.NeedsTapReason.NoPerson -> stringResource(Res.string.gallery_select_none)
        s.roiIsAuto -> stringResource(Res.string.gallery_select_auto)
        else -> stringResource(Res.string.gallery_select_manual)
    }
    var sliderPos by remember(s.uri, s.timeSec) { mutableFloatStateOf(s.timeSec.toFloat()) }
    val top = vm.viewMode == ViewMode.Top
    val win = LocalWindowInfo.current.containerSize
    val landscape = win.width > win.height
    val preview: @Composable (Modifier) -> Unit = { m -> SelectPreview(s, vm, m) }
    val controls: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.gallery_select_frame), style = MaterialTheme.typography.bodySmall)
            Slider(
                value = sliderPos, onValueChange = { sliderPos = it }, onValueChangeFinished = { vm.onSeekPreview(sliderPos.toDouble()) },
                valueRange = 0f..(s.video.durationSec.toFloat() - 0.5f).coerceAtLeast(0.1f), modifier = Modifier.weight(1f),
            )
            Text((fmt(sliderPos.toDouble(), 1) + " s"), style = MaterialTheme.typography.bodySmall)
        }
        if (top) Text(stringResource(Res.string.drone_select_hint), style = MaterialTheme.typography.bodyMedium)
        else Text(hint, style = MaterialTheme.typography.bodyMedium, color = if (s.needsTap != null && s.roi == null) MaterialTheme.colorScheme.error else Color.Unspecified)
        if (vm.host.supportsDrone) ViewChoice(vm)
        if (top) DroneBoatPanel(vm) else CrewPickPanel(s, vm)
        // optionele tweede tik: het voetenbord van de gekozen roeier (overslaan mag)
        if (s.roi != null && !s.autoBusy && !top) {
            Text(
                stringResource(if (s.footMode) Res.string.gallery_foot_active else if (s.footTap != null) Res.string.gallery_foot_set else Res.string.gallery_foot_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (s.footMode) AppButton(onClick = { vm.setFootMode(false) }, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_foot_done)) }
                else AppOutlinedButton(onClick = { vm.setFootMode(true) }, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_foot_button)) }
                if (s.footTap != null) AppOutlinedButton(onClick = vm::clearFootTap, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.gallery_foot_clear)) }
            }
        }
    }
    val actions: @Composable ColumnScope.() -> Unit = {
        val startLabel = if (top) stringResource(Res.string.drone_start) else vm.crewPick?.let { stringResource(Res.string.gallery_start_crew, it.seats.size) } ?: stringResource(Res.string.gallery_start)
        AppButton(
            onClick = vm::startAnalysis, modifier = Modifier.fillMaxWidth(),
            enabled = !s.autoBusy && s.roi != null && vm.crewPick?.busy != true && (!top || (vm.droneTap != null && vm.topBoat.seats <= 1)),
        ) { Text(startLabel) }
        AppOutlinedButton(onClick = onOther, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.gallery_other)) }
    }
    ScreenHeader(stringResource(Res.string.gallery_title), onBack = vm::reset)
    if (landscape) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(modifier = Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!top) Text(stringResource(Res.string.gallery_select_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                preview(Modifier.weight(1f).fillMaxWidth())
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { controls() }
                actions()
            }
        }
    } else {
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!top) Text(stringResource(Res.string.gallery_select_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val capDp = (win.height / LocalDensity.current.density * 0.5f).dp
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val h = minOf(capDp, maxWidth * (s.preview.height.toFloat() / s.preview.width))
                preview(Modifier.fillMaxWidth().height(h))
            }
            controls()
        }
        actions()
    }
}

/** Het stilstaande beeld met de aanwijskaders (roeier, ploegmarkeringen, voetenbord of de drone-tik). */
@Composable
private fun SelectPreview(s: GalleryState.Selecting, vm: GalleryViewModel, modifier: Modifier) {
    Box(modifier = modifier) {
        Image(
            bitmap = s.preview, contentDescription = stringResource(Res.string.gallery_preview_cd), contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().pointerInput(s.uri) {
                detectTapGestures { p ->
                    RoiSelection.tapToImage(p.x, p.y, size.width.toFloat(), size.height.toFloat(), s.preview.width, s.preview.height)
                        ?.let { (u, v) -> vm.onTap(u, v) }
                }
            },
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scale = minOf(size.width / s.preview.width, size.height / s.preview.height)
            val dw = s.preview.width * scale
            val dh = s.preview.height * scale
            val left = (size.width - dw) / 2
            val top = (size.height - dh) / 2
            if (vm.viewMode == ViewMode.Top) {
                // bovenaanzicht: alleen de tik op de boot (cirkel met kruis)
                vm.droneTap?.let { f ->
                    val c = Offset(left + f.x.toFloat() * dw, top + f.y.toFloat() * dh)
                    val r = 11.dp.toPx()
                    drawCircle(TAP_COLOR, r, c, style = Stroke(width = 3.dp.toPx()))
                    drawLine(TAP_COLOR, Offset(c.x - r * 1.6f, c.y), Offset(c.x + r * 1.6f, c.y), 2.dp.toPx())
                    drawLine(TAP_COLOR, Offset(c.x, c.y - r * 1.6f), Offset(c.x, c.y + r * 1.6f), 2.dp.toPx())
                }
                return@Canvas
            }
            val roi = s.roi ?: return@Canvas
            drawRect(
                Color(0xFFFFC107), topLeft = Offset(left + roi.x.toFloat() * dw, top + roi.y.toFloat() * dh),
                size = Size(roi.w.toFloat() * dw, roi.h.toFloat() * dh),
                style = Stroke(width = 3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
            // ploegmarkeringen: genummerd in de kleur van de plaats; een verwachte plek (geen detectie) gestippeld
            vm.crewPick?.let { c ->
                c.seats.forEachIndexed { k, m ->
                    val ctr = Offset(left + m.x.toFloat() * dw, top + m.y.toFloat() * dh)
                    val col = CrewTexts.color(k)
                    val r = (if (c.selected == k) 16.dp else 13.dp).toPx()
                    drawCircle(col, r, ctr, style = Stroke(width = 3.dp.toPx(), pathEffect = if (m.found) null else PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
                    label(CrewTexts.short(k, c.seats.size), ctr.x - r, ctr.y - r - 6.dp.toPx(), col, 14.sp.toPx(), bold = true, glow = true)
                }
            }
            // getikt voetenbord: richtkruis in de bootpunt-kleur
            s.footTap?.let { f ->
                val c = Offset(left + f.x.toFloat() * dw, top + f.y.toFloat() * dh)
                val r = 9.dp.toPx()
                drawTarget(TAP_COLOR, c, r, 2.5.dp.toPx())
            }
        }
    }
}

/** Kijkhoek van de opname: zijaanzicht (standaard) of bovenaanzicht met een drone (experimenteel). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ViewChoice(vm: GalleryViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppChip(vm.viewMode == ViewMode.Side, { vm.setView(ViewMode.Side) }, stringResource(Res.string.gallery_view_side))
        AppChip(vm.viewMode == ViewMode.Top, { vm.setView(ViewMode.Top) }, stringResource(Res.string.gallery_view_top))
    }
}

/** Bootsoort in het bovenaanzicht: alleen de skiff wordt geanalyseerd; een ploegboot toont de ploegtekst (nog niet betrouwbaar). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DroneBoatPanel(vm: GalleryViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (spec in nl.roeicoach.core.BoatSpec.entries) AppChip(vm.topBoat == spec, { vm.setBoat(spec) }, spec.id)
    }
    if (vm.topBoat.seats > 1) Text(nl.roeicoach.core.drone.DronePrecheck.CREW_TEXT, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    else Text(stringResource(Res.string.drone_experimental), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Bootsoort en plaatsen (fase 5a): kies 1x, 2x of 4x; de app stelt de overige plaatsen voor, de coach bevestigt, verplaatst, verwijdert of voegt toe. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CrewPickPanel(s: GalleryState.Selecting, vm: GalleryViewModel) {
    val c = vm.crewPick
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (spec in nl.roeicoach.core.BoatSpec.entries) AppChip((c?.spec ?: nl.roeicoach.core.BoatSpec.Single) == spec, { vm.setBoat(spec) }, spec.id)
    }
    if (c == null) return
    if (c.busy) { Text(stringResource(Res.string.crew_busy), style = MaterialTheme.typography.bodySmall); return }
    val unfound = c.seats.drop(1).count { !it.found }
    val seatsHint = buildString {
        append(stringResource(Res.string.crew_seats_hint))
        if (unfound > 0) append(" ").append(stringResource(Res.string.crew_check_seats, unfound))
        if (c.spec.id.endsWith("+")) append(" ").append(stringResource(Res.string.crew_no_cox))
    }
    Text(seatsHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        c.seats.forEachIndexed { k, _ ->
            AppChip(c.selected == k, { vm.selectSeat(if (c.selected == k) null else k) }, CrewTexts.short(k, c.seats.size), color = CrewTexts.color(k))
        }
        AppActionChip(vm::addSeatMode, stringResource(if (c.add) Res.string.crew_add_tap else Res.string.crew_add_seat))
        val sel = c.selected
        if (sel != null && sel > 0) AppActionChip({ vm.removeSeat(sel) }, stringResource(Res.string.crew_remove_seat, CrewTexts.seatNo(sel, c.seats.size)))
    }
    val sel = c.selected
    if (sel != null && sel > 0) Text(stringResource(Res.string.crew_move_hint, CrewTexts.seatNo(sel, c.seats.size)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (c.spec.sweep) {
        // boordroeien: de kant van de riem per plaats; tik om te wisselen
        Text(CrewTexts.SWEEP_HINT, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val sides = c.oarSides()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sides.forEachIndexed { k, o ->
                AppChip(true, { vm.toggleOar(k) }, CrewTexts.short(k, c.seats.size) + ": " + CrewTexts.oarLabel(o), color = CrewTexts.color(k))
            }
        }
        c.direction?.let { d ->
            Text(stringResource(Res.string.crew_camera_side, CrewTexts.oarLabel(nl.roeicoach.core.cameraSide(d))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AnalysingContent(s: GalleryState.Analysing, onCancel: () -> Unit) {
    // het scherm blijft aan zolang de analyse loopt
    KeepScreenOn()
    val frac = if (s.total > 0) s.done.toFloat() / s.total else 0f
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(stringResource(Res.string.analysing_title), style = MaterialTheme.typography.headlineSmall)
        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(Res.string.analysing_progress, s.done, s.total, (frac * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
        val elapsed = (elapsedMs() - s.startMs) / 1000.0
        if (s.done > 5 && elapsed > 1) {
            val rate = s.done / elapsed
            Text(stringResource(Res.string.analysing_rate, rate.toInt(), ((s.total - s.done) / rate).toInt()), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(Res.string.analysing_keep_open), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppOutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.cancel)) }
    }
}

@Composable
private fun FailedContent(s: GalleryState.Failed, onRetry: () -> Unit) {
    Text(stringResource(s.messageRes), style = MaterialTheme.typography.titleMedium)
    s.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    AppButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.gallery_retry)) }
}
