package nl.roeicoach.gallery

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.R
import nl.roeicoach.video.RoiSelection

/** Stand 2: video kiezen, roeier aanwijzen, analyseren, afspelen met skelet en SPM. */
@Composable
fun GalleryScreen(vm: GalleryViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.onVideoPicked(uri) }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }

    BackHandler {
        when (state) {
            is GalleryState.Idle -> onBack()
            is GalleryState.Analysing -> vm.cancelAnalysis()
            else -> vm.reset()
        }
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val s = state) {
                is GalleryState.Idle -> IdleContent(onPick = pick, onBack = onBack, gpu = vm.useGpu, onGpu = { vm.useGpu = it })
                is GalleryState.Selecting -> SelectContent(s, vm, onOther = pick)
                is GalleryState.Analysing -> AnalysingContent(s, onCancel = vm::cancelAnalysis)
                is GalleryState.Done -> PlayerScreen(s.uri, s.result, vm.playerFor(s.uri), vm.insetPlayerFor(s.uri), onClose = vm::reset, onReselect = { vm.reselect(s.uri, s.result.video) }, vm = vm)
                is GalleryState.Failed -> FailedContent(s, onRetry = vm::reset)
            }
        }
    }
}

private val TAP_COLOR = Color(0xFF00E5FF)

@Composable
private fun IdleContent(onPick: () -> Unit, onBack: () -> Unit, gpu: Boolean, onGpu: (Boolean) -> Unit) {
    Text(stringResource(R.string.gallery_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.gallery_intro), style = MaterialTheme.typography.bodyLarge)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Switch(checked = gpu, onCheckedChange = onGpu)
        Text(stringResource(R.string.gallery_gpu), style = MaterialTheme.typography.bodyMedium)
    }
    Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.gallery_pick)) }
    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.back)) }
}

@Composable
private fun ColumnScope.SelectContent(s: GalleryState.Selecting, vm: GalleryViewModel, onOther: () -> Unit) {
    val hint = when {
        s.autoBusy -> stringResource(R.string.gallery_select_auto_busy)
        s.needsTap == AutoPick.NeedsTapReason.Multiple -> stringResource(R.string.gallery_select_multiple)
        s.needsTap == AutoPick.NeedsTapReason.Small -> stringResource(R.string.gallery_select_small)
        s.needsTap == AutoPick.NeedsTapReason.NoPerson -> stringResource(R.string.gallery_select_none)
        s.roiIsAuto -> stringResource(R.string.gallery_select_auto)
        else -> stringResource(R.string.gallery_select_manual)
    }
    var sliderPos by remember(s.uri, s.timeSec) { mutableFloatStateOf(s.timeSec.toFloat()) }
    Text(stringResource(R.string.gallery_select_hint), style = MaterialTheme.typography.bodyMedium)
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        Image(
            bitmap = s.preview.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().pointerInput(s.uri) {
                detectTapGestures { p ->
                    RoiSelection.tapToImage(p.x, p.y, size.width.toFloat(), size.height.toFloat(), s.preview.width, s.preview.height)
                        ?.let { (u, v) -> vm.onTap(u, v) }
                }
            },
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val roi = s.roi ?: return@Canvas
            val scale = minOf(size.width / s.preview.width, size.height / s.preview.height)
            val dw = s.preview.width * scale
            val dh = s.preview.height * scale
            val left = (size.width - dw) / 2
            val top = (size.height - dh) / 2
            drawRect(
                Color(0xFFFFC107), topLeft = Offset(left + roi.x.toFloat() * dw, top + roi.y.toFloat() * dh),
                size = Size(roi.w.toFloat() * dw, roi.h.toFloat() * dh),
                style = Stroke(width = 3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
            // getikt voetenbord: cirkel met kruis in de bootpunt-kleur
            s.footTap?.let { f ->
                val c = Offset(left + f.x.toFloat() * dw, top + f.y.toFloat() * dh)
                val r = 9.dp.toPx()
                drawCircle(TAP_COLOR, r, c, style = Stroke(width = 3.dp.toPx()))
                drawLine(TAP_COLOR, Offset(c.x - r * 1.6f, c.y), Offset(c.x + r * 1.6f, c.y), 2.dp.toPx())
                drawLine(TAP_COLOR, Offset(c.x, c.y - r * 1.6f), Offset(c.x, c.y + r * 1.6f), 2.dp.toPx())
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.gallery_select_frame), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = sliderPos, onValueChange = { sliderPos = it }, onValueChangeFinished = { vm.onSeekPreview(sliderPos.toDouble()) },
            valueRange = 0f..(s.video.durationSec.toFloat() - 0.5f).coerceAtLeast(0.1f), modifier = Modifier.weight(1f),
        )
        Text("%.1f s".format(java.util.Locale.US, sliderPos), style = MaterialTheme.typography.bodySmall)
    }
    Text(hint, style = MaterialTheme.typography.bodyMedium, color = if (s.needsTap != null && s.roi == null) MaterialTheme.colorScheme.error else Color.Unspecified)
    // optionele tweede tik: het voetenbord van de gekozen roeier (overslaan mag)
    if (s.roi != null && !s.autoBusy) {
        Text(
            stringResource(if (s.footMode) R.string.gallery_foot_active else if (s.footTap != null) R.string.gallery_foot_set else R.string.gallery_foot_hint),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (s.footMode) Button(onClick = { vm.setFootMode(false) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.gallery_foot_done)) }
            else OutlinedButton(onClick = { vm.setFootMode(true) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.gallery_foot_button)) }
            if (s.footTap != null) OutlinedButton(onClick = vm::clearFootTap, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.gallery_foot_clear)) }
        }
    }
    Button(onClick = vm::startAnalysis, enabled = !s.autoBusy && s.roi != null, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.gallery_start)) }
    OutlinedButton(onClick = onOther, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.gallery_other)) }
}

@Composable
private fun AnalysingContent(s: GalleryState.Analysing, onCancel: () -> Unit) {
    // het scherm blijft aan zolang de analyse loopt
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val frac = if (s.total > 0) s.done.toFloat() / s.total else 0f
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(stringResource(R.string.analysing_title), style = MaterialTheme.typography.headlineMedium)
        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.analysing_progress, s.done, s.total, (frac * 100).toInt()), style = MaterialTheme.typography.bodyLarge)
        val elapsed = (android.os.SystemClock.elapsedRealtime() - s.startMs) / 1000.0
        if (s.done > 5 && elapsed > 1) {
            val rate = s.done / elapsed
            Text(stringResource(R.string.analysing_rate, rate.toInt(), ((s.total - s.done) / rate).toInt()), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.analysing_keep_open), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun FailedContent(s: GalleryState.Failed, onRetry: () -> Unit) {
    Text(stringResource(s.messageRes), style = MaterialTheme.typography.titleMedium)
    s.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.gallery_retry)) }
}
