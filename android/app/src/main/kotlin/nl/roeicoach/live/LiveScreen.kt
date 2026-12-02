package nl.roeicoach.live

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
import androidx.compose.ui.res.stringResource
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
import nl.roeicoach.R
import nl.roeicoach.gallery.LegMode
import nl.roeicoach.gallery.SegmentChart
import nl.roeicoach.gallery.drawSkeleton
import nl.roeicoach.ui.drawTarget
import nl.roeicoach.erg.ErgLiveHooks
import nl.roeicoach.erg.ErgOverlay

private val WARN = Color(0xFFFFB300)
private val BAD = Color(0xFFE53935)
private val PANEL = Color(0x99000000)

private fun granted(ctx: android.content.Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/** Live-stand: camera met skelet, tempo, snelheid en split, opname met meetdata. Liggend, scherm blijft aan, camera wordt bij pauze losgelaten. */
@Composable
fun LiveScreen(vm: LiveViewModel, onBack: () -> Unit, erg: ErgLiveHooks? = null) {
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
    if (vm.replay) { LiveContent(vm, onBack, erg); return }
    if (vm.bench != null && !granted(ctx, Manifest.permission.CAMERA)) {
        android.util.Log.e(LiveBench.TAG, "geen cameratoestemming: voer eerst uit: adb shell pm grant nl.roeicoach android.permission.CAMERA")
        vm.bench = null; vm.liveOpen = false; activity?.finishAndRemoveTask()
        return
    }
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
    LiveContent(vm, onBack, erg)
}

@Composable
private fun PermissionScreen(asked: Boolean, onGrant: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(24.dp)) {
        Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.live_perm_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.live_perm_intro))
            Text("• " + stringResource(R.string.live_perm_camera))
            Text("• " + stringResource(R.string.live_perm_mic))
            Text("• " + stringResource(R.string.live_perm_location))
            if (asked) Text(stringResource(R.string.live_perm_camera_denied), color = BAD)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onGrant) { Text(stringResource(R.string.live_perm_grant)) }
                if (asked) OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }) { Text(stringResource(R.string.live_perm_settings)) }
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }
        }
    }
}

@Composable
private fun LiveContent(vm: LiveViewModel, onBack: () -> Unit, erg: ErgLiveHooks?) {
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
    LaunchedEffect(vm.rec, exitAfterSave) { if (exitAfterSave && (vm.rec is RecState.Saved || vm.rec is RecState.Failed || vm.rec is RecState.Idle)) onBack() }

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
    LaunchedEffect(vm.caps, vm.bench) { if (vm.bench != null && vm.caps != null) LiveBench.run(vm, camera, activity) }
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    val ergCaps by (erg?.vm?.capabilities ?: kotlinx.coroutines.flow.MutableStateFlow<nl.roeicoach.core.erg.ErgCapabilities?>(null)).collectAsState()
    val view = vm.view
    var tick by remember { mutableStateOf(0L) }
    LaunchedEffect(vm.footMarker) { if (vm.footMarker != null) { delay(3000); vm.footMarker = null } }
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
            vm.frozen?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
            Canvas(Modifier.fillMaxSize()) {
                val v = view
                val res = v?.result
                if (v != null && res != null && v.hasPerson) drawSkeleton(res, v.timeSec, vm.legMode, null, false, false, showTap = vm.showDebug)
                vm.footMarker?.let { f -> drawTarget(Color(0xFF00E5FF), Offset((f.x * size.width).toFloat(), (f.y * size.height).toFloat()), 10.dp.toPx(), 2.5.dp.toPx()) }
                if (v != null && vm.rowerTap != null) v.roi?.let {
                    // Ergometer-stand: de gekozen roeier krijgt een duidelijke, dikke kader; Live houdt de dunne stippellijn
                    drawRect(
                        if (erg != null) Color(0xFF00E5FF) else Color(0x99FFC107), Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat()), Size((it.w * size.width).toFloat(), (it.h * size.height).toFloat()),
                        style = if (erg != null) Stroke(3.dp.toPx()) else Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                    )
                }
                // Ergometer-stand: de personen die de zoekronde vond (nog niemand gekozen)
                if (erg != null && vm.rowerTap == null && ergTick >= 0) for (cd in vm.engine.autoCandidates) drawTarget(Color(0xFFFFFFFF), Offset((cd.x * size.width).toFloat(), (cd.y * size.height).toFloat()), 12.dp.toPx(), 2.dp.toPx())
                // flits bij catch (groen) en finish (oranje)
                val now = SystemClock.uptimeMillis()
                val ac = now - vm.lastCatchMs
                if (vm.lastCatchMs > 0 && ac < 220) drawRect(Color(0xFF43A047).copy(alpha = 1f - ac / 220f), style = Stroke(10.dp.toPx()))
                val af = now - vm.lastFinishMs
                if (vm.lastFinishMs > 0 && af < 220) drawRect(Color(0xFFFB8C00).copy(alpha = 1f - af / 220f), style = Stroke(10.dp.toPx()))
            }
        }
        Hud(vm, tick, showGps = erg == null, autoMode = erg != null, showVideoSpm = !(erg != null && ergCaps?.strokeRate == true))
        if (erg != null) ErgOverlay(erg, vm, camera)
        Controls(vm, camera, previewView, tryBack, onSettings = { showSettings = true }, Modifier.align(Alignment.CenterEnd), onRecordTap = erg?.let { h -> { h.vm.onRecordButton() } })
        // krachtbron van de laatste haal
        val v = view
        val ci = v?.chartIndex
        if (v?.result != null && ci != null) {
            val p = v.result.assessed?.profiles?.getOrNull(ci)
            if (p != null) SegmentChart(v.result, ci, p.nextCatchSec, compact = true, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).size(190.dp, 84.dp).clip(RoundedCornerShape(4.dp)))
        }
        vm.cameraError?.let { Text(stringResource(R.string.live_camera_error, it), color = BAD, modifier = Modifier.align(Alignment.Center).background(PANEL).padding(8.dp)) }
        if (vm.frozen != null) Text(stringResource(R.string.live_freeze_hint), color = Color.White, fontSize = 18.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp).background(PANEL).padding(8.dp))
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false }, title = { Text(stringResource(R.string.live_exit_title)) }, text = { Text(stringResource(R.string.live_exit_msg)) },
        confirmButton = { TextButton(onClick = { confirmExit = false; exitAfterSave = true; vm.stopRecording(camera) }) { Text(stringResource(R.string.live_exit_stop)) } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(stringResource(R.string.analysing_continue)) } },
    )
    if (showSettings) SettingsDialog(vm, recording) { showSettings = false; vm.saveSettings() }
}

@Composable
private fun Hud(vm: LiveViewModel, tick: Long, showGps: Boolean = true, autoMode: Boolean = false, showVideoSpm: Boolean = true) {
    val v = vm.view
    val g = vm.gps
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        // links boven: tempo (video); in de Ergometer-stand verborgen zodra de ergometer zelf het tempo levert
        if (showVideoSpm) Column(Modifier.align(Alignment.TopStart).background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(v?.spm?.let { "%.1f".format(java.util.Locale.US, it) } ?: "--", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                Text(" " + stringResource(R.string.live_spm), color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
            if (v != null) {
                Text(stringResource(R.string.live_strokes, v.strokeCount), color = Color(0xFFCCCCCC), fontSize = 11.sp)
                v.bootSource?.let { Text(stringResource(R.string.live_boat_src, stringResource(bootLabel(it))), color = Color(0xFFCCCCCC), fontSize = 11.sp) }
            }
        }
        // rechts boven: split en snelheid
        if (showGps) Column(Modifier.align(Alignment.TopEnd).padding(end = 76.dp).background(PANEL, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(g.splitSec?.let { GpsMath.formatSplit(it) } ?: "—", color = if (g.weak) WARN else Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(" " + stringResource(R.string.live_split), color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
            }
            Text((g.kmh?.let { "%.1f".format(java.util.Locale.US, it) } ?: "—") + " " + stringResource(R.string.live_kmh), color = Color.White, fontSize = 18.sp)
            when {
                vm.gpsDenied -> Text(stringResource(R.string.live_gps_denied), color = WARN, fontSize = 10.sp)
                !g.hasFix -> Text(stringResource(R.string.live_gps_none), color = WARN, fontSize = 11.sp)
                g.weak -> Text(stringResource(R.string.live_gps_weak), color = WARN, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        // midden boven: meldingen
        Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val rec = vm.rec
            if (rec is RecState.Recording) {
                val sec = ((SystemClock.elapsedRealtime() - rec.startMs) / 1000).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(PANEL, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Box(Modifier.size(10.dp).background(BAD, CircleShape))
                    Text(" %d:%02d".format(sec / 60, sec % 60) + (if (tick < 0) "" else ""), color = Color.White, fontSize = 14.sp)
                }
            }
            when {
                vm.rowerTap == null && !vm.lostNotice -> if (!autoMode) Banner(stringResource(R.string.live_tap_hint), Color.White)
                vm.lostNotice -> Banner(stringResource(R.string.live_stopped), WARN)
                v != null && v.lost -> Banner(stringResource(R.string.live_lost), WARN)
                v != null && v.sizeLevel == SizeLevel.Hard -> Banner(stringResource(R.string.live_too_small_hard), BAD)
                v != null && v.sizeLevel == SizeLevel.Soft -> Banner(stringResource(R.string.live_too_small_soft), WARN)
                v == null || v.result == null -> if (vm.rowerTap != null) Banner(stringResource(R.string.live_warming), Color.White)
            }
            when (val r = rec) {
                RecState.Starting -> Banner("…", Color.White)
                RecState.Saving -> Banner(stringResource(R.string.live_rec_saving), Color.White)
                is RecState.Saved -> Banner(stringResource(R.string.live_rec_saved), Color(0xFF81C784))
                is RecState.Failed -> Banner(stringResource(R.string.live_rec_failed, r.reason), BAD)
                else -> if (rec is RecState.Recording && vm.recNoAudio) Banner(stringResource(R.string.live_rec_no_audio), WARN)
            }
        }
        // rechts onder (naast de knoppen): debug
        if (vm.showDebug && v != null) {
            val st = vm.engine.stats
            Text(
                "%.0f fps · %.0f ms · pose %.0f · romp %.0f · tap %.0f · %.0f px · drop %d · skip %d".format(java.util.Locale.US, v.analysisFps, v.avgMs, st.poseMs, st.hullMs, st.tapMs, v.torsoPx, st.framesDropped, vm.engine.hullSkippedFrames) +
                    (vm.device.last()?.let { d -> " · acc %d%% %s mAh · therm %s".format(java.util.Locale.US, d.batteryPct, vm.device.consumedMah()?.let { "%.0f".format(it) } ?: "-", DeviceMonitor.thermalName(d.thermalStatus)) } ?: ""),
                color = Color(0xFFB0BEC5), fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 76.dp).widthIn(max = 420.dp).background(PANEL).padding(2.dp),
            )
        }
    }
}

private fun bootLabel(source: String): Int = when (source) {
    "hull" -> R.string.live_src_hull
    "tap" -> R.string.live_src_tap
    "tap-auto" -> R.string.live_src_tap_auto
    "tap-late" -> R.string.live_src_tap_late
    else -> R.string.live_src_hip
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
        SmallBtn("‹", stringResource(R.string.live_cd_back), onBack)
        // zoom
        val caps = vm.caps
        if (caps != null) {
            val presets = listOf(0.5f, 1f, 2f, 3f, 5f, 10f).filter { it >= caps.minZoom - 0.01f && it <= caps.maxZoom + 0.01f }
            for (z in presets.take(4)) {
                val sel = kotlin.math.abs(vm.zoom - z) < 0.15f
                SmallBtn((if (z < 1f) "0,5" else "%.0f".format(z)) + "×", stringResource(R.string.live_cd_zoom, if (z < 1f) "0,5" else "%.0f".format(z)), { camera.setZoom(z) }, sel)
            }
        }
        // opnameknop
        val recDesc = stringResource(if (recording) R.string.live_cd_rec_stop else R.string.live_cd_rec_start)
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(Color.White).padding(5.dp).clip(CircleShape).background(if (recording) Color(0xFF424242) else BAD)
                .semantics { contentDescription = recDesc; role = androidx.compose.ui.semantics.Role.Button }
                .pointerInput(recording, rec, onRecordTap) { detectTapGestures { if (onRecordTap != null) onRecordTap() else if (recording) vm.stopRecording(camera) else if (rec !is RecState.Saving && rec !is RecState.Starting) { vm.dismissRec(); vm.startRecording(camera) } } },
            contentAlignment = Alignment.Center,
        ) { if (recording) Box(Modifier.size(20.dp).background(Color.White)) }
        SmallBtn(if (vm.frozen != null) "▶" else "", stringResource(if (vm.frozen != null) R.string.live_cd_unfreeze else R.string.live_cd_freeze), { if (vm.frozen != null) vm.unfreeze() else vm.freeze(previewView.bitmap ?: vm.replayFrame) }, icon = if (vm.frozen != null) null else nl.roeicoach.ui.FootIcon)
        if (vm.rowerTap != null) SmallBtn("↺", stringResource(R.string.live_cd_clear_rower), { vm.clearRower() })
        SmallBtn("⚙", stringResource(R.string.live_cd_settings), onSettings)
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
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.live_close)) } },
        title = { Text(stringResource(R.string.live_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val caps = vm.caps
                if (caps != null && caps.lenses.size > 1) {
                    Text(stringResource(R.string.live_set_lens))
                    for (l in caps.lenses) Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = (vm.lensId ?: caps.lenses.first { it.label == "hoofd" || it === caps.lenses.first() }.id) == l.id, enabled = !recording, onClick = { vm.lensId = l.id })
                        Text(l.label)
                    }
                }
                Toggle(stringResource(R.string.live_set_4k), vm.record4k, enabled = !recording && (caps?.supports4k ?: false)) { vm.record4k = it }
                Toggle(stringResource(R.string.live_set_stab), vm.stabilization, enabled = !recording) { vm.stabilization = it }
                Toggle(stringResource(R.string.live_set_autozoom), vm.autoZoom) { vm.autoZoom = it }
                Toggle(stringResource(R.string.live_set_debug), vm.showDebug) { vm.showDebug = it }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.live_set_legs))
                    for (m in LegMode.entries) OutlinedButton(onClick = { vm.legMode = m }, enabled = vm.legMode != m) {
                        Text(stringResource(when (m) { LegMode.Model -> R.string.legs_model; LegMode.Measured -> R.string.legs_measured; LegMode.Hybrid -> R.string.legs_hybrid }), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
                Text(stringResource(R.string.live_set_applied), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.live_info_title), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("analyse-info", info))
                        android.widget.Toast.makeText(ctx, R.string.info_copied, android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text(stringResource(R.string.info_copy)) }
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
