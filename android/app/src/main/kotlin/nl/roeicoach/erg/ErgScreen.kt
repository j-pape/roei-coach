package nl.roeicoach.erg

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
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
import nl.roeicoach.ui.str

/** Wat de Live-camera nodig heeft om als Ergometer-stand te werken (zie `LiveScreen(erg = ...)`): de erg-toestand en wat er na de opname gebeurt. */
class ErgLiveHooks(val vm: ErgViewModel, val onAnalysis: (Long?) -> Unit)

/**
 * Ergometer-stand: (a) apparaat kiezen en verbinden, daarna (b) de Live-camera: roeier aantikken (zoals in Live) en een naam invullen, (c) opnemen (video en Bluetooth tegelijk),
 * (d) stoppen en (e) naar de analyse. De camera- en opnamelogica is die van Live ([LiveViewModel], [LiveScreen]); gps staat uit.
 */
@Composable
fun ErgScreen(erg: ErgViewModel, live: LiveViewModel, onBack: () -> Unit, onAnalysis: (Long?) -> Unit) {
    erg.sessionMode = true
    var camera by remember { mutableStateOf(false) }
    val leave = { erg.disconnect(); onBack() }
    if (camera) {
        LiveScreen(live, onBack = { live.exit(); camera = false }, erg = ErgLiveHooks(erg, onAnalysis = { id -> live.exit(); erg.disconnect(); camera = false; onAnalysis(id) }))
    } else {
        BackHandler(onBack = leave)
        ErgConnectStage(erg, onBack = leave, onContinue = { camera = true })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErgConnectStage(vm: ErgViewModel, onBack: () -> Unit, onContinue: () -> Unit) {
    val ctx = LocalContext.current
    val state by vm.state.collectAsState()
    val scanState by vm.scanState.collectAsState()
    val devices by vm.scanner.devices.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.scan() }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.scan() }

    fun startScan() {
        when (val block = ErgPermissions.check(ctx)) {
            null -> { message = null; vm.scan() }
            ErgBlock.NO_PERMISSION -> { message = ErgPermissions.message(ctx, block); askPerms.launch(ErgPermissions.required()) }
            ErgBlock.BLUETOOTH_OFF -> { message = ErgPermissions.message(ctx, block); enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
            else -> message = ErgPermissions.message(ctx, block)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(stringResource(Res.string.erg_screen_title), onBack)
            Column(modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.erg_pick_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Res.string.erg_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AppCard(stringResource(Res.string.erg_device)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in ErgChoice.entries) AppChip(vm.choice == c, { vm.disconnect(); vm.choice = c }, if (c.demo) c.label + " (" + stringResource(Res.string.erg_demo_label) + ")" else c.label)
                    }
                    if (vm.isDemo) {
                        Text(stringResource(Res.string.erg_demo_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppButton({ vm.connect(null) }) { Text(stringResource(Res.string.erg_connect_demo)) }
                    } else {
                        AppButton({ startScan() }) { Text(stringResource(Res.string.erg_scan)) }
                        if (scanState != ErgConnState.Idle) Text(ergStateText(ctx, scanState), style = MaterialTheme.typography.bodySmall)
                        for (d in devices) AppOutlinedButton({ vm.connect(d) }, Modifier.fillMaxWidth()) { Text("${d.name}  (${d.rssi} dBm)") }
                    }
                    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                }
                AppCard(stringResource(Res.string.erg_status)) {
                    Text(ergStateText(ctx, state), style = MaterialTheme.typography.bodyLarge)
                    if (state is ErgConnState.Failed || state is ErgConnState.Lost || state is ErgConnState.BluetoothOff || state is ErgConnState.NoPermission) {
                        Text(ergStateText(ctx, state), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    val settings = nl.roeicoach.ui.AppSettings.get(ctx)
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.erg_sounds), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(checked = settings.ergSounds, onCheckedChange = { settings.updateErgSounds(it) })
                    }
                    Text(stringResource(Res.string.erg_sounds_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        vm.rowerName, { vm.rowerName = it.take(60) }, singleLine = true, label = { Text(stringResource(Res.string.erg_name_hint)) }, modifier = Modifier.fillMaxWidth(),
                    )
                    AppButton(onContinue, enabled = state is ErgConnState.Connected) { Text(stringResource(Res.string.erg_continue)) }
                    AppOutlinedButton({ vm.shareableLog()?.let { ErgShare.share(ctx, it) } ?: run { message = str(Res.string.erg_no_log) } }, enabled = state is ErgConnState.Connected) { Text(stringResource(Res.string.erg_after_share)) }
                }
            }
        }
    }
}

private val WARN = Color(0xFFFFB300)
private val PANEL = Color(0x99000000)

private fun mmss(sec: Long) = "%d:%02d".format(sec / 60, sec % 60)

/**
 * Erg-HUD boven op de Live-camera, groot genoeg om op 2-3 m te lezen: split, watt, tempo en hartslag (alleen wat de mogelijkheden van het apparaat zeggen), bij de PM5 de krachtcurve van de
 * laatste haal als kleine grafiek (bij de WaterRower geen paneel), de verbindingsstatus (de opname loopt door bij verbreken), de keuze van de roeier (automatisch; tikken overschrijft),
 * hands-free starten en stoppen ([ErgRecordFlow]) en na afloop een samenvatting. De camera voert de acties van de flow uit.
 */
@Composable
fun ErgOverlay(hooks: ErgLiveHooks, live: LiveViewModel, camera: nl.roeicoach.live.LiveCamera) {
    val vm = hooks.vm
    val ctx = LocalContext.current
    val state by vm.state.collectAsState()
    val caps by vm.capabilities.collectAsState()
    val data by vm.live.collectAsState()
    val phase by vm.phase.collectAsState()
    var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    val c = caps
    val rec = live.rec

    // de camera kiest zelf de roeier (de telefoon staat op een statief) en kent de halen van de ergometer; tikken blijft voorgaan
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
    // geluidssignalen (de roeier kijkt niet naar het scherm): roeier gevonden, opname loopt, gestopt, verbinding weg; standaard aan, uit te zetten bij het apparaat kiezen
    val settings = nl.roeicoach.ui.AppSettings.get(ctx)
    val signals = remember { ErgSignalLogic() }
    val beeper = remember { ErgBeeper(ctx) }
    DisposableEffect(Unit) { onDispose { beeper.release() } }
    val chosenNow by androidx.compose.runtime.rememberUpdatedState(live.rowerTap != null)
    val connectedNow by androidx.compose.runtime.rememberUpdatedState(state is ErgConnState.Connected)
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(250); now = android.os.SystemClock.elapsedRealtime(); vm.tickFlow()
            val sig = signals.update(now, chosenNow, vm.flow.phase, connectedNow)
            if (settings.ergSounds) sig.forEach { beeper.play(it) }
        }
    }
    LaunchedEffect(live.rec) { if (live.rec is RecState.Failed) vm.recordingEnded() }

    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        // zelfde panelen als Live: links boven SPM (met de verhouding van de PM5 eronder), rechts boven de split; beide van het apparaat
        if (c == null || c.strokeRate) HudSpm(data.spm?.takeIf { it > 0 }?.let { "%.0f".format(java.util.Locale.US, it) } ?: "--") {
            if (ergProvidesRatio(vm.choice, data)) nl.roeicoach.live.RatioLine(nl.roeicoach.core.LiveRatio.format(data.ratio), stringResource(Res.string.erg_ratio_source_pm5))
        }
        if (c == null || c.splitPace) HudSplit(data.paceSec500?.let { ergPaceText(it).substringBeforeLast('.') } ?: "—")
        // links in het midden: de grote status en de knoppen voor hands-free opnemen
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
                // stoppen (of het aftellen afbreken) gaat met de ronde knop rechts, zoals in Live; hier geen tweede stopknop
                ErgRecordFlow.Phase.COUNTDOWN, ErgRecordFlow.Phase.WAITING, ErgRecordFlow.Phase.ACTIVE, ErgRecordFlow.Phase.STOPPING -> {}
            }
        }
        // midden onder: roeierkeuze, naam en verbindingsstatus
        // rechts blijft ruimte voor de krachtcurve-kaart (PM5), zodat de elementen elkaar niet raken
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
                else -> ergStateText(ctx, s) to WARN
            }
            Row(Modifier.background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (state is ErgConnState.Connected) "●" else "⚠", color = if (state is ErgConnState.Connected) Color(0xFF66BB6A) else WARN, fontSize = 14.sp)
                Text(text, color = color, fontSize = 14.sp, fontWeight = if (state is ErgConnState.Connected) FontWeight.Normal else FontWeight.Bold)
                if (vm.isDemo) Text(stringResource(Res.string.erg_demo_badge), color = Color(0xFF81D4FA), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    // na het opslaan: samenvatting en naar de analyse, ruwe data delen of opnieuw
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
                    TextButton(enabled = log != null, onClick = { log?.let { ErgShare.share(ctx, it) } }) { Text(stringResource(Res.string.erg_after_share)) }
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


/** De verhouding haal : recover komt alleen van een PM5 (die meldt drive- en recoverytijd per haal); de WaterRower/FTMS meldt ze niet, dus daar geen verhouding. */
internal fun ergProvidesRatio(choice: ErgChoice, data: ErgLive): Boolean = choice == ErgChoice.PM5 || choice == ErgChoice.DEMO_PM5
