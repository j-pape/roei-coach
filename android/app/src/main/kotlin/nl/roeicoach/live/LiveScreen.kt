package nl.roeicoach.live

import nl.roeicoach.ui.str
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import nl.roeicoach.ui.drawTarget
import nl.roeicoach.erg.ErgLiveHooks
import nl.roeicoach.erg.recordHooks
import nl.roeicoach.erg.ErgOverlay
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.analysing_continue
import nl.roeicoach.shared.resources.back
import nl.roeicoach.shared.resources.info_copied
import nl.roeicoach.shared.resources.info_copy
import nl.roeicoach.shared.resources.live_camera_error
import nl.roeicoach.shared.resources.live_cd_back
import nl.roeicoach.shared.resources.live_cd_clear_rower
import nl.roeicoach.shared.resources.live_cd_rec_start
import nl.roeicoach.shared.resources.live_cd_rec_stop
import nl.roeicoach.shared.resources.live_cd_settings
import nl.roeicoach.shared.resources.live_cd_zoom
import nl.roeicoach.shared.resources.live_close
import nl.roeicoach.shared.resources.live_exit_msg
import nl.roeicoach.shared.resources.live_exit_stop
import nl.roeicoach.shared.resources.live_exit_title
import nl.roeicoach.shared.resources.live_gps_denied
import nl.roeicoach.shared.resources.live_gps_none
import nl.roeicoach.shared.resources.live_gps_weak
import nl.roeicoach.shared.resources.live_info_title
import nl.roeicoach.shared.resources.live_lost
import nl.roeicoach.shared.resources.live_perm_camera
import nl.roeicoach.shared.resources.live_perm_camera_denied
import nl.roeicoach.shared.resources.live_perm_grant
import nl.roeicoach.shared.resources.live_perm_intro
import nl.roeicoach.shared.resources.live_perm_location
import nl.roeicoach.shared.resources.live_perm_mic
import nl.roeicoach.shared.resources.live_perm_settings
import nl.roeicoach.shared.resources.live_perm_title
import nl.roeicoach.shared.resources.live_ratio_label
import nl.roeicoach.shared.resources.live_rec_failed
import nl.roeicoach.shared.resources.live_rec_no_audio
import nl.roeicoach.shared.resources.live_rec_saved
import nl.roeicoach.shared.resources.live_rec_saving
import nl.roeicoach.shared.resources.live_saved_later
import nl.roeicoach.shared.resources.live_saved_msg
import nl.roeicoach.shared.resources.live_saved_nosession
import nl.roeicoach.shared.resources.live_saved_now
import nl.roeicoach.shared.resources.live_saved_title
import nl.roeicoach.shared.resources.live_set_4k
import nl.roeicoach.shared.resources.live_set_applied
import nl.roeicoach.shared.resources.live_set_autozoom
import nl.roeicoach.shared.resources.live_set_debug
import nl.roeicoach.shared.resources.live_set_lens
import nl.roeicoach.shared.resources.live_set_stab
import nl.roeicoach.shared.resources.live_settings
import nl.roeicoach.shared.resources.live_split
import nl.roeicoach.shared.resources.live_spm
import nl.roeicoach.shared.resources.live_stopped
import nl.roeicoach.shared.resources.live_tap_hint
import nl.roeicoach.shared.resources.live_too_small_hard
import nl.roeicoach.shared.resources.live_too_small_soft
import nl.roeicoach.shared.resources.live_warming
import nl.roeicoach.shared.resources.ok

private val WARN = Color(0xFFFFB300)
private val BAD = Color(0xFFE53935)
private val PANEL = Color(0x99000000)

private fun granted(ctx: android.content.Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/**
 * Live-stand (sinds 0.8.0 eenvoudig): camerabeeld om te richten, groot het tempo (SPM), de split uit gps en optioneel de verhouding haal : recover; opname met zijspoor.
 * Geen skelet of andere tekening: de uitgebreide analyse volgt achteraf. Na het stoppen vraagt een venster of de opname nu of later geanalyseerd wordt.
 * Liggend, scherm blijft aan, camera wordt bij pauze losgelaten.
 */
@Composable
fun LiveScreen(vm: LiveViewModel, onBack: () -> Unit, erg: ErgLiveHooks? = null, onAnalyse: (Long) -> Unit = {}) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    BackHandler { onBack() }
    DisposableEffect(Unit) {
        // liggend als hoofdoriëntatie, scherm aan tijdens live
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        vm.enter()
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    if (vm.replay) { LiveContent(vm, onBack, erg, onAnalyse); return }
    var cameraOk by remember { mutableStateOf(granted(ctx, Manifest.permission.CAMERA)) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        cameraOk = granted(ctx, Manifest.permission.CAMERA)
        asked = true
    }
    if (!cameraOk) {
        PermissionScreen(asked, onGrant = {
            // Ergometer-stand: geen gps, dus ook geen locatie vragen
            launcher.launch(
                if (erg != null) arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                else arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }, onBack = onBack)
        return
    }
    // locatie kan apart gevraagd worden als de rest al is toegekend (eerste keer samen met de rest)
    val locGranted = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) || granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
    val owner = LocalLifecycleOwner.current
    // Ergometer-stand: gps staat uit (de split komt van het apparaat)
    if (erg == null) DisposableEffect(owner, locGranted) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) vm.startGps(locGranted)
            if (e == Lifecycle.Event.ON_STOP) vm.stopGps()
        }
        owner.lifecycle.addObserver(obs)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.startGps(locGranted)
        onDispose { owner.lifecycle.removeObserver(obs); vm.stopGps() }
    }
    if (erg == null) LaunchedEffect(Unit) { while (true) { delay(1000); vm.tickGps() } }
    LiveContent(vm, onBack, erg, onAnalyse)
}

@Composable
private fun PermissionScreen(asked: Boolean, onGrant: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(24.dp)) {
        Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.live_perm_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(Res.string.live_perm_intro))
            Text("• " + stringResource(Res.string.live_perm_camera))
            Text("• " + stringResource(Res.string.live_perm_mic))
            Text("• " + stringResource(Res.string.live_perm_location))
            if (asked) Text(stringResource(Res.string.live_perm_camera_denied), color = BAD)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onGrant) { Text(stringResource(Res.string.live_perm_grant)) }
                if (asked) OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }) { Text(stringResource(Res.string.live_perm_settings)) }
                OutlinedButton(onClick = onBack) { Text(stringResource(Res.string.back)) }
            }
        }
    }
}

@Composable
private fun LiveContent(vm: LiveViewModel, onBack: () -> Unit, erg: ErgLiveHooks?, onAnalyse: (Long) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val activity = ctx as? Activity
    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val camera = remember { LiveCamera(ctx.applicationContext, vm.engine) }
    val replay = vm.replay
    var showSettings by remember { mutableStateOf(false) }
    val recording = vm.rec is RecState.Recording || vm.rec is RecState.Saving || vm.rec is RecState.Starting
    // terug tijdens een opname verliest nooit werk: eerst vragen, dan de opname stoppen en bewaren voordat het scherm sluit
    var confirmExit by remember { mutableStateOf(false) }
    var exitAfterSave by remember { mutableStateOf(false) }
    val tryBack = { if (vm.rec is RecState.Recording) confirmExit = true else if (vm.rec !is RecState.Saving) onBack() }
    BackHandler(onBack = tryBack)
    // na een mislukte opname en bij een opname zonder dialoog (Ergometer-stand heeft een eigen venster) sluit het scherm meteen
    LaunchedEffect(vm.rec, exitAfterSave) { if (exitAfterSave && (vm.rec is RecState.Failed || vm.rec is RecState.Idle || (vm.rec is RecState.Saved && erg != null))) onBack() }

    // Ergometer-stand: de opname bewaart ook het erg-log onder dezelfde naam
    DisposableEffect(erg) {
        vm.recorder.hooks = erg?.vm?.recordHooks
        onDispose { vm.recorder.hooks = null }
    }
    // camera binden en bij pauze/herconfigureren loslaten
    DisposableEffect(owner, vm.lensId, vm.record4k, vm.stabilization, replay) {
        if (replay) return@DisposableEffect onDispose { }
        vm.cameraError = null
        camera.bind(
            owner, previewView, LiveCamera.Config(vm.lensId, vm.record4k, vm.stabilization),
            onBound = { caps ->
                vm.caps = caps
                vm.displayRotationText = (camera.displayRotation * 90).toString()
                vm.zoomSetter = { z -> camera.setZoom(z) }
                camera.zoomState()?.observe(owner) { z -> vm.onZoomChanged(z.zoomRatio) }
            },
            onError = { vm.cameraError = it.message ?: it.javaClass.simpleName },
        )
        onDispose { camera.release(); vm.zoomSetter = null }
    }
    // tijdens de opname de oriëntatie vastzetten; daarna weer liggend met sensor
    DisposableEffect(recording) {
        if (recording) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        else activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { }
    }
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    val ergCaps by (erg?.vm?.capabilities ?: kotlinx.coroutines.flow.MutableStateFlow<nl.roeicoach.core.erg.ErgCapabilities?>(null)).collectAsState()
    val view = vm.view
    var tick by remember { mutableStateOf(0L) }
    LaunchedEffect(recording) { while (recording) { delay(500); tick = SystemClock.elapsedRealtime() } }
    // Ergometer-stand: ververs de zoekmarkeringen (de engine heeft er geen compose-toestand voor)
    var ergTick by remember { mutableStateOf(0L) }
    if (erg != null) LaunchedEffect(Unit) { while (true) { delay(400); ergTick = SystemClock.elapsedRealtime() } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = false).onSizeChanged { boxSize = it }
                .pointerInput(Unit) {
                    detectTapGestures { o -> vm.onTapRower((o.x / size.width).toDouble().coerceIn(0.0, 1.0), (o.y / size.height).toDouble().coerceIn(0.0, 1.0)) }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) vm.caps?.let { c -> camera.setZoom((vm.currentZoom * zoom).coerceIn(c.minZoom, c.maxZoom)) }
                    }
                },
        ) {
            if (replay) vm.replayFrame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } else AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val v = view
                if (v != null && vm.rowerTap != null) v.roi?.let {
                    // Ergometer-stand: de gekozen roeier krijgt een duidelijke, dikke kader; Live houdt de dunne stippellijn
                    drawRect(
                        if (erg != null) Color(0xFF00E5FF) else Color(0x99FFC107), Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat()), Size((it.w * size.width).toFloat(), (it.h * size.height).toFloat()),
                        style = if (erg != null) Stroke(3.dp.toPx()) else Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                    )
                }
                // Ergometer-stand: de personen die de zoekronde vond (nog niemand gekozen)
                if (erg != null && vm.rowerTap == null && ergTick >= 0) for (cd in vm.engine.autoCandidates) drawTarget(Color(0xFFFFFFFF), Offset((cd.x * size.width).toFloat(), (cd.y * size.height).toFloat()), 12.dp.toPx(), 2.dp.toPx())
            }
        }
        Hud(vm, tick, showGps = erg == null, autoMode = erg != null, showVideoSpm = !(erg != null && ergCaps?.strokeRate == true))
        if (erg != null) ErgOverlay(erg, vm, camera)
        Controls(vm, camera, previewView, tryBack, onSettings = { showSettings = true }, Modifier.align(Alignment.CenterEnd), onRecordTap = erg?.let { h -> { h.vm.onRecordButton() } })
        vm.cameraError?.let { Text(stringResource(Res.string.live_camera_error, it), color = BAD, modifier = Modifier.align(Alignment.Center).background(PANEL).padding(8.dp)) }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false }, title = { Text(stringResource(Res.string.live_exit_title)) }, text = { Text(stringResource(Res.string.live_exit_msg)) },
        confirmButton = { TextButton(onClick = { confirmExit = false; exitAfterSave = true; vm.stopRecording(camera) }) { Text(stringResource(Res.string.live_exit_stop)) } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(stringResource(Res.string.analysing_continue)) } },
    )
    if (showSettings) SettingsDialog(vm, recording) { showSettings = false; vm.saveSettings() }
    // na het stoppen: nu analyseren (zwaar model, duurt even) of later vanuit de lijst "Analyse"; de Ergometer-stand heeft hiervoor een eigen venster
    val saved = vm.rec as? RecState.Saved
    if (saved != null && erg == null) SavedDialog(
        sessionId = saved.sessionId,
        onNow = { id -> vm.dismissRec(); onAnalyse(id) },
        onLater = { vm.dismissRec(); if (exitAfterSave) onBack() },
    )
}

/** "Opname bewaard": nu analyseren of later. Zonder sessie (bewaren in de lijst mislukte) alleen een melding. */
@Composable
fun SavedDialog(sessionId: Long?, onNow: (Long) -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(Res.string.live_saved_title)) },
        text = { Text(stringResource(if (sessionId != null) Res.string.live_saved_msg else Res.string.live_saved_nosession)) },
        confirmButton = {
            if (sessionId != null) TextButton(onClick = { onNow(sessionId) }) { Text(stringResource(Res.string.live_saved_now)) }
            else TextButton(onClick = onLater) { Text(stringResource(Res.string.ok)) }
        },
        dismissButton = { if (sessionId != null) TextButton(onClick = onLater) { Text(stringResource(Res.string.live_saved_later)) } },
    )
}

@Composable
private fun Hud(vm: LiveViewModel, tick: Long, showGps: Boolean = true, autoMode: Boolean = false, showVideoSpm: Boolean = true) {
    val v = vm.view
    val g = vm.gps
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        // links boven: tempo (video), groot; in de Ergometer-stand verborgen zodra de ergometer zelf het tempo levert
        if (showVideoSpm) HudSpm(if (v == null || v.lost) "--" else v.spm?.let { "%.0f".format(java.util.Locale.US, it) } ?: "--") {
            // verhouding haal : recover; alleen met inpik/uitpik op het blad ([LiveParams.showRatio])
            if (LiveParams.showRatio(nl.roeicoach.ui.AppSettings.get(LocalContext.current).eventDefinition)) RatioLine(nl.roeicoach.core.LiveRatio.format(if (v == null || v.lost) null else v.ratio), null)
        }
        // rechts boven: split (gps), groot
        if (showGps) HudSplit(g.splitSec?.let { GpsMath.formatSplit(it) } ?: "—", warn = g.weak) {
            when {
                vm.gpsDenied -> Text(stringResource(Res.string.live_gps_denied), color = WARN, fontSize = 12.sp)
                !g.hasFix -> Text(stringResource(Res.string.live_gps_none), color = WARN, fontSize = 13.sp)
                g.weak -> Text(stringResource(Res.string.live_gps_weak), color = WARN, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        // midden boven: meldingen
        Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val rec = vm.rec
            if (rec is RecState.Recording) {
                val sec = ((SystemClock.elapsedRealtime() - rec.startMs) / 1000).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(PANEL, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Box(Modifier.size(12.dp).background(BAD, CircleShape))
                    Text(" REC %d:%02d".format(sec / 60, sec % 60) + (if (tick < 0) "" else ""), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            when {
                vm.rowerTap == null && !vm.lostNotice -> if (!autoMode) Banner(stringResource(Res.string.live_tap_hint), Color.White)
                vm.lostNotice -> Banner(stringResource(Res.string.live_stopped), WARN)
                v != null && v.lost -> Banner(stringResource(Res.string.live_lost), WARN)
                v != null && v.sizeLevel == SizeLevel.Hard -> Banner(stringResource(Res.string.live_too_small_hard), BAD)
                v != null && v.sizeLevel == SizeLevel.Soft -> Banner(stringResource(Res.string.live_too_small_soft), WARN)
                v == null || v.spm == null -> if (vm.rowerTap != null) Banner(stringResource(Res.string.live_warming), Color.White)
            }
            when (val r = rec) {
                RecState.Starting -> Banner("…", Color.White)
                RecState.Saving -> Banner(stringResource(Res.string.live_rec_saving), Color.White)
                is RecState.Saved -> Banner(stringResource(Res.string.live_rec_saved), Color(0xFF81C784))
                is RecState.Failed -> Banner(stringResource(Res.string.live_rec_failed, r.reason), BAD)
                else -> if (rec is RecState.Recording && vm.recNoAudio) Banner(stringResource(Res.string.live_rec_no_audio), WARN)
            }
        }
        // rechts onder (naast de knoppen): debug
        if (vm.showDebug && v != null) {
            val st = vm.engine.stats
            Text(
                "%.0f fps · %.0f ms · pose %.0f · %.0f px · drop %d".format(java.util.Locale.US, v.analysisFps, v.avgMs, st.poseMs, v.torsoPx, st.framesDropped) +
                    (vm.device.last()?.let { d -> " · acc %d%% %s mAh · therm %s".format(java.util.Locale.US, d.batteryPct, vm.device.consumedMah()?.let { "%.0f".format(it) } ?: "-", DeviceMonitor.thermalName(d.thermalStatus)) } ?: ""),
                color = Color(0xFFB0BEC5), fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 76.dp).widthIn(max = 420.dp).background(PANEL).padding(2.dp),
            )
        }
    }
}

/** Het tempo-paneel (links boven), gedeeld door Live en de Ergometer-stand: groot, "SPM", met optioneel de verhoudingsregel eronder. */
@Composable
fun BoxScope.HudSpm(spm: String, ratio: (@Composable () -> Unit)? = null) {
    Column(Modifier.align(Alignment.TopStart).background(PANEL, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(spm, color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(" " + stringResource(Res.string.live_spm), color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        ratio?.invoke()
    }
}

/** Het split-paneel (rechts boven), gedeeld door Live (gps) en de Ergometer-stand (apparaat): "m:ss" en "/500 m"; `extra` voor meldingen eronder. */
@Composable
fun BoxScope.HudSplit(split: String, warn: Boolean = false, extra: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.align(Alignment.TopEnd).padding(end = 76.dp).background(PANEL, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.End) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(split, color = if (warn) WARN else Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold)
            Text(" " + stringResource(Res.string.live_split), color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        extra()
    }
}

/** De regel "Verhouding 1 : 2,1" (met een optionele kleine bron-aanduiding, bijv. "van de PM5"). */
@Composable
fun RatioLine(text: String, source: String?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(stringResource(Res.string.live_ratio_label) + " ", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
        Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (source != null) Text(" " + source, color = Color(0xFFCCCCCC), fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    Text(text, color = color, fontSize = 14.sp, modifier = Modifier.widthIn(max = 400.dp).background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
private fun Controls(vm: LiveViewModel, camera: LiveCamera, previewView: PreviewView, onBack: () -> Unit, onSettings: () -> Unit, modifier: Modifier, onRecordTap: (() -> Unit)? = null) {
    val rec = vm.rec
    val recording = rec is RecState.Recording
    Column(modifier.safeDrawingPadding().padding(end = 6.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
        SmallBtn("‹", stringResource(Res.string.live_cd_back), onBack)
        // zoom
        val caps = vm.caps
        if (caps != null) {
            val presets = listOf(0.5f, 1f, 2f, 3f, 5f, 10f).filter { it >= caps.minZoom - 0.01f && it <= caps.maxZoom + 0.01f }
            for (z in presets.take(4)) {
                val sel = kotlin.math.abs(vm.zoom - z) < 0.15f
                SmallBtn((if (z < 1f) "0,5" else "%.0f".format(z)) + "×", stringResource(Res.string.live_cd_zoom, if (z < 1f) "0,5" else "%.0f".format(z)), { camera.setZoom(z) }, sel)
            }
        }
        // opnameknop
        val recDesc = stringResource(if (recording) Res.string.live_cd_rec_stop else Res.string.live_cd_rec_start)
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(Color.White).padding(5.dp).clip(CircleShape).background(if (recording) Color(0xFF424242) else BAD)
                .semantics { contentDescription = recDesc; role = androidx.compose.ui.semantics.Role.Button }
                .pointerInput(recording, rec, onRecordTap) { detectTapGestures { if (onRecordTap != null) onRecordTap() else if (recording) vm.stopRecording(camera) else if (rec !is RecState.Saving && rec !is RecState.Starting) { vm.dismissRec(); vm.startRecording(camera) } } },
            contentAlignment = Alignment.Center,
        ) { if (recording) Box(Modifier.size(20.dp).background(Color.White)) }
        if (vm.rowerTap != null) SmallBtn("↺", stringResource(Res.string.live_cd_clear_rower), { vm.clearRower() })
        SmallBtn("⚙", stringResource(Res.string.live_cd_settings), onSettings)
    }
}

@Composable
private fun SmallBtn(label: String, description: String, onClick: () -> Unit, selected: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Button(
        onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.size(width = 52.dp, height = 36.dp).semantics { contentDescription = description },
        colors = ButtonDefaults.buttonColors(containerColor = if (selected) Color(0xFFFFC107) else Color(0xAA222222), contentColor = if (selected) Color.Black else Color.White),
    ) { if (icon != null) androidx.compose.material3.Icon(icon, null, Modifier.size(22.dp)) else Text(label, fontSize = 14.sp) }
}

@Composable
private fun SettingsDialog(vm: LiveViewModel, recording: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val info = remember { LiveInfo.text(ctx, vm) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(Res.string.live_close)) } },
        title = { Text(stringResource(Res.string.live_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val caps = vm.caps
                if (caps != null && caps.lenses.size > 1) {
                    Text(stringResource(Res.string.live_set_lens))
                    for (l in caps.lenses) Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = (vm.lensId ?: caps.lenses.first { it.label == "hoofd" || it === caps.lenses.first() }.id) == l.id, enabled = !recording, onClick = { vm.lensId = l.id })
                        Text(l.label)
                    }
                }
                Toggle(stringResource(Res.string.live_set_4k), vm.record4k, enabled = !recording && (caps?.supports4k ?: false)) { vm.record4k = it }
                Toggle(stringResource(Res.string.live_set_stab), vm.stabilization, enabled = !recording) { vm.stabilization = it }
                Toggle(stringResource(Res.string.live_set_autozoom), vm.autoZoom) { vm.autoZoom = it }
                Toggle(stringResource(Res.string.live_set_debug), vm.showDebug) { vm.showDebug = it }
                Text(stringResource(Res.string.live_set_applied), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.live_info_title), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("analyse-info", info))
                        android.widget.Toast.makeText(ctx, str(Res.string.info_copied), android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text(stringResource(Res.string.info_copy)) }
                }
                Text(info, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace)
            }
        },
    )
}

@Composable
private fun Toggle(label: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = value, onCheckedChange = onChange, enabled = enabled)
    }
}
