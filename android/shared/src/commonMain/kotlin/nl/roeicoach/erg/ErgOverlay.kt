package nl.roeicoach.erg

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.roeicoach.core.erg.ForceCurve
import nl.roeicoach.live.LiveScreen
import nl.roeicoach.live.HudSplit
import nl.roeicoach.live.HudSpm
import nl.roeicoach.live.LiveViewModel
import nl.roeicoach.live.RecState
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppCard
import nl.roeicoach.ui.AppChip
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.ScreenHeader
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_after_share
import nl.roeicoach.shared.resources.erg_btn_countdown
import nl.roeicoach.shared.resources.erg_btn_start
import nl.roeicoach.shared.resources.erg_connect_demo
import nl.roeicoach.shared.resources.erg_continue
import nl.roeicoach.shared.resources.erg_demo_badge
import nl.roeicoach.shared.resources.erg_demo_hint
import nl.roeicoach.shared.resources.erg_demo_label
import nl.roeicoach.shared.resources.erg_device
import nl.roeicoach.shared.resources.erg_disclaimer
import nl.roeicoach.shared.resources.erg_hud_connected
import nl.roeicoach.shared.resources.erg_hud_failed
import nl.roeicoach.shared.resources.erg_hud_lost
import nl.roeicoach.shared.resources.erg_hud_reconnecting
import nl.roeicoach.shared.resources.erg_name_hint
import nl.roeicoach.shared.resources.erg_no_log
import nl.roeicoach.shared.resources.erg_phase_active
import nl.roeicoach.shared.resources.erg_phase_countdown
import nl.roeicoach.shared.resources.erg_phase_idle
import nl.roeicoach.shared.resources.erg_phase_recording_hint
import nl.roeicoach.shared.resources.erg_phase_saving
import nl.roeicoach.shared.resources.erg_phase_waiting
import nl.roeicoach.shared.resources.erg_pick_ambiguous
import nl.roeicoach.shared.resources.erg_pick_chosen
import nl.roeicoach.shared.resources.erg_pick_intro
import nl.roeicoach.shared.resources.erg_pick_searching
import nl.roeicoach.shared.resources.erg_pick_stabilizing
import nl.roeicoach.shared.resources.erg_ratio_source_pm5
import nl.roeicoach.shared.resources.erg_scan
import nl.roeicoach.shared.resources.erg_screen_title
import nl.roeicoach.shared.resources.erg_sounds
import nl.roeicoach.shared.resources.erg_sounds_hint
import nl.roeicoach.shared.resources.erg_status
import nl.roeicoach.shared.resources.erg_stop_idle
import nl.roeicoach.shared.resources.erg_stop_manual
import nl.roeicoach.shared.resources.erg_stop_nostrokes
import nl.roeicoach.shared.resources.erg_stop_workout
import nl.roeicoach.shared.resources.erg_sum_duration
import nl.roeicoach.shared.resources.erg_sum_power
import nl.roeicoach.shared.resources.erg_sum_split
import nl.roeicoach.shared.resources.erg_sum_strokes
import nl.roeicoach.shared.resources.live_saved_later
import nl.roeicoach.shared.resources.live_saved_msg
import nl.roeicoach.shared.resources.live_saved_now
import nl.roeicoach.shared.resources.live_saved_title
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.str
import nl.roeicoach.live.LiveRecordHooks
import okio.Path as OkioPath

/** What the Live camera needs to work as the Ergometer mode (see `LiveScreen(erg = ...)`): the erg state and what happens after the recording. */
class ErgLiveHooks(val vm: ErgViewModel, val settings: AppSettings, val noPermissionText: String, val onAnalysis: (Long?) -> Unit) {
    /** The Ergometer mode as the common live screen wants it: the erg state, the recording hooks (the erg log) and the HUD on top of the camera. */
    fun asLiveMode(): nl.roeicoach.live.LiveErgMode = nl.roeicoach.live.LiveErgMode(vm, vm.liveRecordHooks()) { live, camera -> ErgOverlay(this, live, camera) }
}

/** The erg log gets the name of the live recording when it starts and is closed (and linked to the session) when it stops. */
fun ErgViewModel.liveRecordHooks(): LiveRecordHooks = object : LiveRecordHooks {
    override fun onStarted(name: String, sidecarDir: OkioPath) = onRecordingStarted(name, sidecarDir.toString())
    override fun onFinished(name: String, ok: Boolean, sessionId: Long?) = onRecordingFinished(name, ok, sessionId)
}

private val WARN = Color(0xFFFFB300)
private val PANEL = Color(0x99000000)

private fun mmss(sec: Long) = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

/**
 * Erg HUD on top of the Live camera, large enough to read from 2-3 m: split, watts, rate and heart rate (only what the capabilities of the device say), for the PM5 the force curve of the
 * last stroke as a small graph (no panel for the WaterRower), the connection status (the recording continues when the connection drops), the choice of rower (automatic; tapping overrides),
 * hands-free start and stop ([ErgRecordFlow]) and a summary afterwards. The camera carries out the actions of the flow.
 */
@Composable
fun ErgOverlay(hooks: ErgLiveHooks, live: LiveViewModel, camera: nl.roeicoach.live.CameraSource) {
    val vm = hooks.vm
    val state by vm.state.collectAsState()
    val caps by vm.capabilities.collectAsState()
    val data by vm.live.collectAsState()
    val phase by vm.phase.collectAsState()
    var now by remember { mutableStateOf(elapsedMs()) }
    val c = caps
    val rec = live.rec

    // the camera picks the rower itself (the phone is on a tripod) and knows the strokes of the ergometer; tapping still takes precedence
    DisposableEffect(Unit) {
        live.engine.autoSelect = true
        live.engine.autoStrokeTimes = { vm.recentStrokes().mapNotNull { camera.analysisSecOfPhone(it) } }
        onDispose { live.engine.autoSelect = false; live.engine.autoStrokeTimes = null }
    }
    LaunchedEffect(Unit) {
        for (a in vm.actions) when (a) {
            ErgRecordFlow.Action.StartRecording -> if (!live.startRecording(camera)) vm.recordingEnded()
            is ErgRecordFlow.Action.StopRecording -> {
                var guard = 0
                while (live.rec is RecState.Starting && guard++ < 100) kotlinx.coroutines.delay(100)
                live.stopRecording(camera)
            }
        }
    }
    // sound cues (the rower is not looking at the screen): rower found, recording running, stopped, connection lost; on by default, can be turned off when choosing the device
    val settings = hooks.settings
    val signals = remember { ErgSignalLogic() }
    val beeper = rememberErgBeeper()
    DisposableEffect(Unit) { onDispose { beeper.release() } }
    val chosenNow by androidx.compose.runtime.rememberUpdatedState(live.rowerTap != null)
    val connectedNow by androidx.compose.runtime.rememberUpdatedState(state is ErgConnState.Connected)
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(250); now = elapsedMs(); vm.tickFlow()
            val sig = signals.update(now, chosenNow, vm.flow.phase, connectedNow)
            if (settings.ergSounds) sig.forEach { beeper.play(it) }
        }
    }
    LaunchedEffect(live.rec) { if (live.rec is RecState.Failed) vm.recordingEnded() }

    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        // same panels as Live: SPM top left (with the PM5 ratio below it), split top right; both from the device
        if (c == null || c.strokeRate) HudSpm(data.spm?.takeIf { it > 0 }?.let { fmt(it, 0) } ?: "--") {
            if (ergProvidesRatio(vm.choice, data)) nl.roeicoach.live.RatioLine(nl.roeicoach.core.LiveRatio.format(data.ratio), stringResource(Res.string.erg_ratio_source_pm5))
        }
        if (c == null || c.splitPace) HudSplit(data.paceSec500?.let { ergPaceText(it).substringBeforeLast('.') } ?: "—")
        // middle left: the large status and the buttons for hands-free recording
        if (phase != ErgRecordFlow.Phase.ACTIVE) Column(Modifier.align(Alignment.CenterStart).widthIn(max = 260.dp).background(PANEL, RoundedCornerShape(10.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val statusText = when (phase) {
                ErgRecordFlow.Phase.IDLE -> if (rec is RecState.Saving) stringResource(Res.string.erg_phase_saving) else stringResource(Res.string.erg_phase_idle)
                ErgRecordFlow.Phase.COUNTDOWN -> stringResource(Res.string.erg_phase_countdown, vm.flow.countdownLeft(now))
                ErgRecordFlow.Phase.WAITING -> stringResource(Res.string.erg_phase_waiting)
                ErgRecordFlow.Phase.ACTIVE -> stringResource(Res.string.erg_phase_active, mmss(((now - ((rec as? RecState.Recording)?.startMs ?: now)) / 1000).coerceAtLeast(0)))
                ErgRecordFlow.Phase.STOPPING -> stringResource(Res.string.erg_phase_saving)
            }
            Text(statusText, color = if (phase == ErgRecordFlow.Phase.ACTIVE) Color(0xFFFF8A80) else Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            if (phase == ErgRecordFlow.Phase.WAITING && rec is RecState.Recording) Text(stringResource(Res.string.erg_phase_recording_hint, mmss(((now - rec.startMs) / 1000).coerceAtLeast(0))), color = Color(0xFFCCCCCC), fontSize = 13.sp)
            when (phase) {
                ErgRecordFlow.Phase.IDLE -> if (rec !is RecState.Saving) {
                    AppButton({ vm.startHandsFree() }, Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text(stringResource(Res.string.erg_btn_start), fontSize = 24.sp) }
                    AppOutlinedButton({ vm.startCountdown() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(Res.string.erg_btn_countdown, 10), fontSize = 16.sp, color = Color.White) }
                }
                // stopping (or aborting the countdown) uses the round button on the right, as in Live; no second stop button here
                ErgRecordFlow.Phase.COUNTDOWN, ErgRecordFlow.Phase.WAITING, ErgRecordFlow.Phase.ACTIVE, ErgRecordFlow.Phase.STOPPING -> {}
            }
        }
        // bottom centre: rower choice, name and connection status
        // room is left on the right for the force curve card (PM5), so the elements do not touch each other
        Column(Modifier.align(Alignment.BottomCenter).padding(end = if (c != null && c.forceCurve) 330.dp else 90.dp, start = 280.dp).widthIn(max = 520.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val recActive = rec is RecState.Recording || rec is RecState.Saving || rec is RecState.Starting
            val pickText = when {
                live.rowerTap != null -> stringResource(Res.string.erg_pick_chosen)
                else -> when (val st = live.engine.autoStatus) {
                    is nl.roeicoach.video.AutoSelector.Status.Ambiguous -> stringResource(Res.string.erg_pick_ambiguous, st.count)
                    is nl.roeicoach.video.AutoSelector.Status.Stabilizing -> stringResource(Res.string.erg_pick_stabilizing)
                    else -> stringResource(Res.string.erg_pick_searching)
                }
            }
            Text(pickText, color = if (live.rowerTap != null) Color(0xFF81C784) else Color.White, fontSize = 15.sp, maxLines = 2, fontWeight = FontWeight.SemiBold, modifier = Modifier.background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
            if (!recActive) NameField(vm)
            val (text, color) = when (val s = state) {
                is ErgConnState.Connected -> stringResource(Res.string.erg_hud_connected) to Color.White
                is ErgConnState.Reconnecting -> stringResource(Res.string.erg_hud_reconnecting) to WARN
                is ErgConnState.Lost -> stringResource(Res.string.erg_hud_lost) to WARN
                is ErgConnState.Failed -> stringResource(Res.string.erg_hud_failed) to WARN
                else -> ergStateText(s, hooks.noPermissionText) to WARN
            }
            Row(Modifier.background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (state is ErgConnState.Connected) "●" else "⚠", color = if (state is ErgConnState.Connected) Color(0xFF66BB6A) else WARN, fontSize = 14.sp)
                Text(text, color = color, fontSize = 14.sp, fontWeight = if (state is ErgConnState.Connected) FontWeight.Normal else FontWeight.Bold)
                if (vm.isDemo) Text(stringResource(Res.string.erg_demo_badge), color = Color(0xFF81D4FA), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    // after saving: summary and go to the analysis, share raw data or start again
    if (rec is RecState.Saved) {
        val log by vm.lastRecordingLog.collectAsState()
        val sum by vm.summary.collectAsState()
        AlertDialog(
            onDismissRequest = { live.dismissRec() },
            title = { Text(stringResource(Res.string.live_saved_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(Res.string.live_saved_msg))
                    sum?.let { sm ->
                        val parts = ArrayList<String>()
                        parts += stringResource(Res.string.erg_sum_strokes, sm.strokes)
                        parts += stringResource(Res.string.erg_sum_duration, mmss(sm.durationSec.toLong()))
                        sm.avgPowerW?.let { parts += stringResource(Res.string.erg_sum_power, it) }
                        sm.avgSplitSec?.let { parts += stringResource(Res.string.erg_sum_split, ergPaceText(it).substringBeforeLast('.')) }
                        Text(parts.joinToString(" · "), fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(
                                when (sm.reason) {
                                    ErgRecordFlow.StopReason.IDLE -> Res.string.erg_stop_idle
                                    ErgRecordFlow.StopReason.WORKOUT_END -> Res.string.erg_stop_workout
                                    ErgRecordFlow.StopReason.NO_STROKES -> Res.string.erg_stop_nostrokes
                                    else -> Res.string.erg_stop_manual
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { val id = (rec as? RecState.Saved)?.sessionId; live.dismissRec(); hooks.onAnalysis(id) }) { Text(stringResource(Res.string.live_saved_now)) } },
            dismissButton = {
                Row {
                    TextButton(enabled = log != null, onClick = { log?.let { vm.host.shareLog(it) } }) { Text(stringResource(Res.string.erg_after_share)) }
                    TextButton(onClick = { live.dismissRec() }) { Text(stringResource(Res.string.live_saved_later)) }
                }
            },
        )
    }
}

@Composable
private fun NameField(vm: ErgViewModel) {
    Box(Modifier.widthIn(min = 160.dp, max = 240.dp).background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        BasicTextField(
            vm.rowerName, { vm.rowerName = it.take(60) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), cursorBrush = SolidColor(Color.White),
            decorationBox = { inner -> if (vm.rowerName.isEmpty()) Text(stringResource(Res.string.erg_name_hint), color = Color(0xFFAAAAAA), fontSize = 13.sp); inner() },
        )
    }
}


/** The stroke : recovery ratio only comes from a PM5 (which reports drive and recovery time per stroke); the WaterRower/FTMS does not report them, so there is no ratio there. */
fun ergProvidesRatio(choice: ErgChoice, data: ErgLive): Boolean = choice == ErgChoice.PM5 || choice == ErgChoice.DEMO_PM5
