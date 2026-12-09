package nl.roeicoach.sessions

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import nl.roeicoach.ui.ScreenHeader
import androidx.compose.ui.unit.sp
import nl.roeicoach.core.Verdict
import nl.roeicoach.core.WEB_AXES
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionEntity
import nl.roeicoach.gallery.GalleryScreen
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.gallery.PlayerScreen
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.analysing_cancel_title
import nl.roeicoach.shared.resources.analysing_continue
import nl.roeicoach.shared.resources.analysing_keep_open
import nl.roeicoach.shared.resources.analysing_progress
import nl.roeicoach.shared.resources.analysing_rate
import nl.roeicoach.shared.resources.analysing_stop
import nl.roeicoach.shared.resources.analysing_title
import nl.roeicoach.shared.resources.ang_catch
import nl.roeicoach.shared.resources.ang_finish
import nl.roeicoach.shared.resources.ang_hip
import nl.roeicoach.shared.resources.ang_knee
import nl.roeicoach.shared.resources.back
import nl.roeicoach.shared.resources.cancel
import nl.roeicoach.shared.resources.erg_card_basis
import nl.roeicoach.shared.resources.erg_card_curve_distance
import nl.roeicoach.shared.resources.erg_card_curve_hint
import nl.roeicoach.shared.resources.erg_card_curve_title
import nl.roeicoach.shared.resources.erg_card_few
import nl.roeicoach.shared.resources.erg_card_findings
import nl.roeicoach.shared.resources.erg_card_none
import nl.roeicoach.shared.resources.erg_card_power_stats
import nl.roeicoach.shared.resources.erg_card_power_title
import nl.roeicoach.shared.resources.erg_card_title
import nl.roeicoach.shared.resources.erg_demo_label
import nl.roeicoach.shared.resources.erg_show_moment
import nl.roeicoach.shared.resources.ok
import nl.roeicoach.shared.resources.ov_angles_hint
import nl.roeicoach.shared.resources.ov_angles_title
import nl.roeicoach.shared.resources.ov_clear
import nl.roeicoach.shared.resources.ov_f_deg
import nl.roeicoach.shared.resources.ov_f_ratio
import nl.roeicoach.shared.resources.ov_f_ratio_v
import nl.roeicoach.shared.resources.ov_f_slide
import nl.roeicoach.shared.resources.ov_f_speed
import nl.roeicoach.shared.resources.ov_f_speed_v
import nl.roeicoach.shared.resources.ov_f_spm
import nl.roeicoach.shared.resources.ov_f_spm_v
import nl.roeicoach.shared.resources.ov_f_strokes
import nl.roeicoach.shared.resources.ov_f_strokes_v
import nl.roeicoach.shared.resources.ov_height
import nl.roeicoach.shared.resources.ov_height_dialog
import nl.roeicoach.shared.resources.ov_height_edit
import nl.roeicoach.shared.resources.ov_height_hint
import nl.roeicoach.shared.resources.ov_height_none
import nl.roeicoach.shared.resources.ov_height_set
import nl.roeicoach.shared.resources.ov_indicative_note
import nl.roeicoach.shared.resources.ov_kpi_diff
import nl.roeicoach.shared.resources.ov_kpi_note
import nl.roeicoach.shared.resources.ov_kpi_ref
import nl.roeicoach.shared.resources.ov_kpi_title
import nl.roeicoach.shared.resources.ov_kpi_you_mean
import nl.roeicoach.shared.resources.ov_kpi_you_stroke
import nl.roeicoach.shared.resources.ov_laps_hint
import nl.roeicoach.shared.resources.ov_laps_title
import nl.roeicoach.shared.resources.ov_laps_total
import nl.roeicoach.shared.resources.ov_nothing
import nl.roeicoach.shared.resources.ov_o_all
import nl.roeicoach.shared.resources.ov_o_catch
import nl.roeicoach.shared.resources.ov_o_drive
import nl.roeicoach.shared.resources.ov_o_finish
import nl.roeicoach.shared.resources.ov_o_handle
import nl.roeicoach.shared.resources.ov_o_hint
import nl.roeicoach.shared.resources.ov_o_legend_all
import nl.roeicoach.shared.resources.ov_o_legend_mean
import nl.roeicoach.shared.resources.ov_o_legend_selected
import nl.roeicoach.shared.resources.ov_o_mean
import nl.roeicoach.shared.resources.ov_o_phase_note
import nl.roeicoach.shared.resources.ov_o_recover
import nl.roeicoach.shared.resources.ov_o_ref_note
import nl.roeicoach.shared.resources.ov_o_ref_on
import nl.roeicoach.shared.resources.ov_o_selected
import nl.roeicoach.shared.resources.ov_o_title
import nl.roeicoach.shared.resources.ov_o_unsure_note
import nl.roeicoach.shared.resources.ov_open_crew
import nl.roeicoach.shared.resources.ov_play
import nl.roeicoach.shared.resources.ov_quality
import nl.roeicoach.shared.resources.ov_quality_note
import nl.roeicoach.shared.resources.ov_quality_v
import nl.roeicoach.shared.resources.ov_reason_unknown
import nl.roeicoach.shared.resources.ov_selected
import nl.roeicoach.shared.resources.ov_selected_none
import nl.roeicoach.shared.resources.ov_selected_unsure
import nl.roeicoach.shared.resources.ov_seq_hint
import nl.roeicoach.shared.resources.ov_seq_peaks
import nl.roeicoach.shared.resources.ov_seq_summary
import nl.roeicoach.shared.resources.ov_seq_title
import nl.roeicoach.shared.resources.ov_seq_unsure_note
import nl.roeicoach.shared.resources.ov_share
import nl.roeicoach.shared.resources.ov_share_busy
import nl.roeicoach.shared.resources.ov_share_failed
import nl.roeicoach.shared.resources.ov_tempo_hint
import nl.roeicoach.shared.resources.ov_tempo_kmh
import nl.roeicoach.shared.resources.ov_tempo_spm
import nl.roeicoach.shared.resources.ov_tempo_title
import nl.roeicoach.shared.resources.ov_time_hint
import nl.roeicoach.shared.resources.ov_time_selected
import nl.roeicoach.shared.resources.ov_time_title
import nl.roeicoach.shared.resources.ov_web_choose
import nl.roeicoach.shared.resources.ov_web_choose_extra
import nl.roeicoach.shared.resources.ov_web_choose_ref
import nl.roeicoach.shared.resources.ov_web_choose_title
import nl.roeicoach.shared.resources.ov_web_hint
import nl.roeicoach.shared.resources.ov_web_no_others
import nl.roeicoach.shared.resources.ov_web_nodata
import nl.roeicoach.shared.resources.ov_web_ref
import nl.roeicoach.shared.resources.ov_web_ref_self
import nl.roeicoach.shared.resources.ov_web_title
import nl.roeicoach.shared.resources.ov_web_you_mean
import nl.roeicoach.shared.resources.ov_web_you_stroke
import nl.roeicoach.shared.resources.rp_conc_title
import nl.roeicoach.shared.resources.rp_delta_ref
import nl.roeicoach.shared.resources.rp_key_stroke_hint
import nl.roeicoach.shared.resources.rp_key_title
import nl.roeicoach.shared.resources.rp_other_title
import nl.roeicoach.shared.resources.rp_source
import nl.roeicoach.shared.resources.rp_source_hide
import nl.roeicoach.shared.resources.rp_stroke_eligible
import nl.roeicoach.shared.resources.rp_stroke_hipmean
import nl.roeicoach.shared.resources.rp_stroke_in
import nl.roeicoach.shared.resources.rp_stroke_invalid
import nl.roeicoach.shared.resources.rp_stroke_unsure
import nl.roeicoach.shared.resources.rp_strokes_auto
import nl.roeicoach.shared.resources.rp_strokes_auto_btn
import nl.roeicoach.shared.resources.rp_strokes_hint
import nl.roeicoach.shared.resources.rp_strokes_manual
import nl.roeicoach.shared.resources.rp_strokes_title
import nl.roeicoach.shared.resources.rp_warn_none
import nl.roeicoach.shared.resources.seg_legs_extended
import nl.roeicoach.shared.resources.seg_rest
import nl.roeicoach.shared.resources.session_analyse_button
import nl.roeicoach.shared.resources.session_analyse_cancel_msg
import nl.roeicoach.shared.resources.session_analyse_novideo
import nl.roeicoach.shared.resources.session_analyse_title
import nl.roeicoach.shared.resources.session_delete
import nl.roeicoach.shared.resources.session_delete_msg
import nl.roeicoach.shared.resources.session_delete_title
import nl.roeicoach.shared.resources.session_drone_info
import nl.roeicoach.shared.resources.session_drone_prefix
import nl.roeicoach.shared.resources.session_drone_uncertain
import nl.roeicoach.shared.resources.session_erg_label
import nl.roeicoach.shared.resources.session_failed
import nl.roeicoach.shared.resources.session_item_info
import nl.roeicoach.shared.resources.session_item_info_none
import nl.roeicoach.shared.resources.session_loading
import nl.roeicoach.shared.resources.session_pending_short
import nl.roeicoach.shared.resources.session_pending_text
import nl.roeicoach.shared.resources.session_pending_title
import nl.roeicoach.shared.resources.session_rename
import nl.roeicoach.shared.resources.session_rename_hint
import nl.roeicoach.shared.resources.session_rename_short
import nl.roeicoach.shared.resources.session_save
import nl.roeicoach.shared.resources.session_source_gallery
import nl.roeicoach.shared.resources.session_source_live
import nl.roeicoach.shared.resources.session_video_missing
import nl.roeicoach.shared.resources.sessions_delete_all
import nl.roeicoach.shared.resources.sessions_delete_all_confirm
import nl.roeicoach.shared.resources.sessions_delete_all_msg
import nl.roeicoach.shared.resources.sessions_delete_all_title
import nl.roeicoach.shared.resources.sessions_empty
import nl.roeicoach.shared.resources.sessions_intro
import nl.roeicoach.shared.resources.sessions_title

/** Stand 3: lijst met bewaarde analyses en per analyse het overzicht voor het nagesprek. */
@Composable
fun SessionsScreen(vm: SessionsViewModel, gallery: GalleryViewModel, onBack: () -> Unit) {
    val o = vm.current
    var confirmCancel by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    BackHandler {
        when {
            vm.reanalysis != null -> confirmCancel = true
            vm.pendingOpen != null -> vm.pendingOpen = null
            vm.playing -> vm.stopPlaying(gallery)
            o != null || vm.failed -> vm.closeSession()
            else -> onBack()
        }
    }
    // terug verliest nooit werk: tijdens de analyse eerst vragen; afbreken laat de sessie "nog niet geanalyseerd"
    if (confirmCancel && vm.reanalysis != null) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false }, title = { Text(stringResource(Res.string.analysing_cancel_title)) },
            text = { Text(stringResource(Res.string.session_analyse_cancel_msg)) },
            confirmButton = { TextButton(onClick = { confirmCancel = false; vm.cancelAnalysis() }) { Text(stringResource(Res.string.analysing_stop), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text(stringResource(Res.string.analysing_continue)) } },
        )
    }
    vm.analyseMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.analyseMessage = null }, title = { Text(stringResource(Res.string.session_analyse_title)) }, text = { Text(stringResource(msg)) },
            confirmButton = { TextButton(onClick = { vm.analyseMessage = null }) { Text(stringResource(Res.string.ok)) } },
        )
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val state by gallery.state.collectAsState()
            val done = state as? nl.roeicoach.gallery.GalleryState.Done
            when {
                vm.reanalysis != null -> ReanalysisContent(vm.reanalysis!!, onCancel = { confirmCancel = true })
                vm.pendingOpen != null -> PendingContent(vm, vm.pendingOpen!!)
                vm.playing && done != null -> PlayerScreen(done.uri, done.result, gallery.playerFor(done.uri), gallery.insetPlayerFor(done.uri), onClose = { vm.stopPlaying(gallery) }, onReselect = { vm.stopPlaying(gallery) }, vm = gallery)
                vm.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(); Text(stringResource(Res.string.session_loading)) }
                }
                vm.failed -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.session_failed), style = MaterialTheme.typography.titleMedium)
                    nl.roeicoach.ui.AppButton(onClick = vm::closeSession) { Text(stringResource(Res.string.back)) }
                }
                o != null -> Overview(vm, o, gallery)
                else -> SessionList(vm, gallery, onBack)
            }
        }
    }
}

// ---------------------------------------------------------------- lijst

@Composable
private fun SessionList(vm: SessionsViewModel, gallery: GalleryViewModel, onBack: () -> Unit) {
    val list by vm.sessions.collectAsState()
    var renaming by remember { mutableStateOf<SessionEntity?>(null) }
    var deleting by remember { mutableStateOf<SessionEntity?>(null) }
    var deletingAll by remember { mutableStateOf(false) }
    ScreenHeader(stringResource(Res.string.sessions_title), onBack) {
        if (list.isNotEmpty()) TextButton(onClick = { deletingAll = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.sessions_delete_all), color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
    }
    Text(stringResource(Res.string.sessions_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
    if (list.isEmpty()) Text(stringResource(Res.string.sessions_empty), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 24.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(list, key = { it.id }) { s -> SessionRow(vm, gallery, s, onRename = { renaming = s }, onDelete = { deleting = s }) }
    }
    if (deletingAll) AlertDialog(
        onDismissRequest = { deletingAll = false }, title = { Text(stringResource(Res.string.sessions_delete_all_title)) },
        text = { Text(stringResource(Res.string.sessions_delete_all_msg, list.size)) },
        confirmButton = { TextButton(onClick = { vm.deleteAll(); deletingAll = false }) { Text(stringResource(Res.string.sessions_delete_all_confirm), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deletingAll = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    renaming?.let { s -> RenameDialog(s.name ?: "", { renaming = null }) { vm.rename(s.id, it); renaming = null } }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text(stringResource(Res.string.session_delete_title)) },
            text = { Text(stringResource(Res.string.session_delete_msg, s.displayName())) },
            confirmButton = { TextButton(onClick = { vm.delete(s.id); deleting = null }) { Text(stringResource(Res.string.session_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun SessionRow(vm: SessionsViewModel, gallery: GalleryViewModel, s: SessionEntity, onRename: () -> Unit, onDelete: () -> Unit) {
    val thumb = remember(s.id, s.thumbFile) { vm.store.thumbOf(s)?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() } }
    val drone = s.viewMode == nl.roeicoach.data.VIEW_TOP
    Card(
        modifier = Modifier.fillMaxWidth().clickable { if (s.needsAnalysis) vm.pendingOpen = s else if (drone) vm.openDrone(gallery, s.id) else vm.openSession(s.id) }, shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(modifier = Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(width = 96.dp, height = 60.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2F36))) {
                if (thumb != null) Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(s.displayName(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale("nl", "NL")).format(Date(s.createdAt))
                Text("$date · " + stringResource(if (s.source == "live") Res.string.session_source_live else Res.string.session_source_gallery), style = MaterialTheme.typography.bodySmall)
                // opname in de Ergometer-stand: herkenbaar met het apparaat
                if (s.ergKind != null) Text("\uD83D\uDEA3 " + stringResource(Res.string.session_erg_label, s.ergName ?: s.ergKind) + (if (s.ergKind.startsWith("DEMO")) " · " + stringResource(Res.string.erg_demo_label) else ""), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                if (s.needsAnalysis) Text(stringResource(Res.string.session_pending_short), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
                else if (drone) Text(
                    stringResource(Res.string.session_drone_prefix) + " · " + if (s.strokeCount == 0) stringResource(Res.string.session_drone_uncertain) else stringResource(Res.string.session_drone_info, s.strokeCount, String.format(Locale.US, "%.1f", s.meanSpm ?: 0.0).replace('.', ',')),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary,
                ) else Text(
                    if (s.strokeCount == 0) stringResource(Res.string.session_item_info_none)
                    else stringResource(Res.string.session_item_info, s.strokeCount, String.format(Locale.US, "%.1f", s.meanSpm ?: 0.0).replace('.', ','), Math.round(100.0 * s.reliableCount / s.strokeCount).toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                if (s.needsAnalysis) TextButton(onClick = { vm.analyse(s.id) }) { Text(stringResource(Res.string.session_analyse_button), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
                TextButton(onClick = onRename) { Text(stringResource(Res.string.session_rename_short), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
                TextButton(onClick = onDelete) { Text(stringResource(Res.string.session_delete), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(stringResource(Res.string.session_rename)) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(stringResource(Res.string.session_rename_hint)) }) },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(Res.string.session_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun HeightDialog(initial: Int?, onDismiss: () -> Unit, onSave: (Int?) -> Unit) {
    var text by remember { mutableStateOf(initial?.toString() ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(stringResource(Res.string.ov_height)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.ov_height_dialog), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(text, { t -> text = t.filter { it.isDigit() }.take(3) }, singleLine = true, label = { Text(stringResource(Res.string.ov_height_hint)) })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.toIntOrNull()?.takeIf { it in 100..230 }) }) { Text(stringResource(Res.string.session_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

// ---------------------------------------------------------------- overzicht

/** Kaart met afgeronde hoeken, een titel, optioneel een uitleg en een uitklapbare "Bron" met de onderbouwing van wat de kaart toont. */
@Composable
private fun Section(title: String, hint: String? = null, source: List<SourceNote>? = null, content: @Composable () -> Unit) {
    var showSource by remember { mutableStateOf(false) }
    nl.roeicoach.ui.AppCard(title, hint) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
            if (!source.isNullOrEmpty()) {
                TextButton(onClick = { showSource = !showSource }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) {
                    Text(stringResource(if (showSource) Res.string.rp_source_hide else Res.string.rp_source), style = MaterialTheme.typography.labelLarge)
                }
                if (showSource) Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(12.dp)) {
                    source.forEach { n ->
                        Column {
                            Text("${n.ref} · ${n.title}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(n.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun toneColor(t: Tone): Color = when (t) { Tone.Good -> nl.roeicoach.ui.theme.Semantic.OkText; Tone.Warn -> SELECT_COLOR; Tone.Neutral -> MaterialTheme.colorScheme.outline }

@Composable
private fun FigureTile(f: KeyFigure, refLabel: String?, modifier: Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(f.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        if (f.parts != null) {
            Text(
                buildAnnotatedString {
                    f.parts.forEachIndexed { i, (v, c) ->
                        if (i > 0) append("  ")
                        withStyle(SpanStyle(color = c, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)) { append(v) }
                    }
                    withStyle(SpanStyle(fontSize = 13.sp)) { append(" %") }
                },
            )
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(f.value, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 32.sp)
                if (f.unit.isNotEmpty()) Text(" " + f.unit, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        if (f.delta != null && refLabel != null) Text(f.delta + " " + stringResource(Res.string.rp_delta_ref, refLabel), style = MaterialTheme.typography.labelSmall, color = f.deltaVerdict?.let { verdictColor(it) } ?: MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun KeyFiguresCard(vm: SessionsViewModel, model: ReportModel, columns: Int) {
    val ref = vm.reference(vm.refId)
    Section(stringResource(Res.string.rp_key_title), source = model.figureSources) {
        if (model.warning != null) Text(
            model.warning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(12.dp),
        )
        model.figures.chunked(columns).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { f -> FigureTile(f, ref?.label, Modifier.weight(1f).fillMaxHeight()) }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ConclusionsCard(model: ReportModel) {
    Section(stringResource(Res.string.rp_conc_title), source = model.conclusionSources) {
        model.conclusions.forEach { c ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(toneColor(c.tone)))
                Text(
                    buildAnnotatedString {
                        append(c.text)
                        withStyle(SpanStyle(color = Color(0xFF8B929C), fontSize = 11.sp)) { append("  (" + c.ref + ")") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun StrokesCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts) {
    val d = o.derived
    Section(stringResource(Res.string.rp_strokes_title), stringResource(Res.string.rp_strokes_hint)) {
        d.strokes.forEach { s ->
            val inMean = s.index in d.averageIndices
            val on = vm.selectedStroke == s.index
            val status = when {
                inMean -> texts.s(Res.string.rp_stroke_in)
                s.eligible -> texts.s(Res.string.rp_stroke_eligible)
                !s.reliable && s.reasons.isNotEmpty() -> texts.s(Res.string.rp_stroke_unsure, s.reasons.mapNotNull { s.reasonRes(it) }.joinToString(", ") { texts.s(it) }.ifEmpty { texts.s(Res.string.ov_reason_unknown) })
                s.boatSource == nl.roeicoach.core.BoatKind.HipMean.id && s.reliable -> texts.s(Res.string.rp_stroke_hipmean)
                else -> texts.s(Res.string.rp_stroke_invalid)
            }
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (on) Modifier.background(SELECT_COLOR.copy(alpha = 0.14f)) else Modifier)
                    .clickable { vm.selectedStroke = s.index; vm.odMode = OdMode.Selected }.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (inMean) SELECT_COLOR else if (s.eligible) MaterialTheme.colorScheme.outlineVariant else Color.Transparent).then(if (!inMean && !s.eligible) Modifier.background(Color.Transparent) else Modifier))
                Column(modifier = Modifier.weight(1f)) {
                    Text(texts.s(Res.string.rp_key_stroke_hint, s.index + 1) + "  ·  " + texts.num(s.spm, 1) + " spm", style = MaterialTheme.typography.bodyMedium, fontWeight = if (inMean) FontWeight.SemiBold else null)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = inMean, onCheckedChange = { vm.toggleInMean(s.index) }, enabled = s.eligible)
            }
        }
        if (!d.selection.auto) {
            Text(stringResource(Res.string.rp_strokes_manual), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            nl.roeicoach.ui.AppOutlinedButton(onClick = vm::resetSelection) { Text(stringResource(Res.string.rp_strokes_auto_btn)) }
        } else Text(stringResource(Res.string.rp_strokes_auto, nl.roeicoach.core.BEST_STROKE_COUNT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ColumnScope.Overview(vm: SessionsViewModel, o: OpenedSession, gallery: GalleryViewModel) {
    val e = o.entity
    val d = o.derived
    val ctx = LocalContext.current
    val texts = remember(d.torsoMeters, d.torsoFromHeight) { Texts(ctx, d.torsoMeters, d.torsoFromHeight) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var heightDialog by remember { mutableStateOf(false) }
    val videoOk = remember(e.id) { vm.videoAvailable(e) }
    androidx.compose.runtime.LaunchedEffect(e.id) { if (vm.debugReport) { vm.debugReport = false; vm.shareReport(texts) } }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        nl.roeicoach.ui.AppIconButton(nl.roeicoach.gallery.PlayerIcons.ArrowBack, stringResource(Res.string.back), vm::closeSession)
        Column(modifier = Modifier.weight(1f)) {
            Text(e.displayName(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(e.videoName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { renaming = true }) { Text(stringResource(Res.string.session_rename_short), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
        TextButton(onClick = { deleting = true }) { Text(stringResource(Res.string.session_delete), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.error) }
    }
    SelectionBar(vm, o, texts, videoOk, gallery)
    val model = remember(o, vm.selectedStroke, vm.refId, texts) { buildReport(o, vm.selectedStroke?.takeIf { it in d.strokes.indices }, vm.reference(vm.refId), texts) }
    Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (d.strokes.isEmpty()) {
            Text(stringResource(Res.string.ov_nothing), style = MaterialTheme.typography.bodyMedium)
            OtherCard(vm, o, texts) { heightDialog = true }
        } else if (landscape) {
            KeyFiguresCard(vm, model, 5)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ConclusionsCard(model); OdCard(vm, o, texts, 320); TimeCard(vm, o, texts); SeqCard(vm, o, texts)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StrokesCard(vm, o, texts); TempoCard(vm, o); WebCard(vm, o, texts, 330); AnglesCard(vm, o)
                }
            }
            ErgCard(vm, o, gallery, videoOk)
            KpiCard(vm, o, texts); LapsCard(vm, o, texts); OtherCard(vm, o, texts) { heightDialog = true }
        } else {
            KeyFiguresCard(vm, model, 2)
            ConclusionsCard(model)
            StrokesCard(vm, o, texts)
            ErgCard(vm, o, gallery, videoOk)
            TempoCard(vm, o); OdCard(vm, o, texts, 340); TimeCard(vm, o, texts); WebCard(vm, o, texts, 340); KpiCard(vm, o, texts); SeqCard(vm, o, texts); LapsCard(vm, o, texts); AnglesCard(vm, o)
            OtherCard(vm, o, texts) { heightDialog = true }
        }
        if (e.boatType != null) nl.roeicoach.ui.AppButton(onClick = { vm.openCrew(gallery, e.id) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.ov_open_crew, e.boatType ?: "")) }
        nl.roeicoach.ui.AppButton(onClick = { vm.shareReport(texts) }, enabled = !vm.reportBusy && d.strokes.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (vm.reportBusy) Res.string.ov_share_busy else Res.string.ov_share))
        }
        if (vm.reportFailed) Text(stringResource(Res.string.ov_share_failed), color = MaterialTheme.colorScheme.error)
    }
    if (renaming) RenameDialog(e.name ?: "", { renaming = false }) { vm.rename(e.id, it); renaming = false }
    if (heightDialog) HeightDialog(e.riderHeightCm, { heightDialog = false }) { vm.setHeight(e.id, it); heightDialog = false }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false }, title = { Text(stringResource(Res.string.session_delete_title)) },
        text = { Text(stringResource(Res.string.session_delete_msg, e.displayName())) },
        confirmButton = { TextButton(onClick = { vm.delete(e.id); deleting = false }) { Text(stringResource(Res.string.session_delete)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun SelectionBar(vm: SessionsViewModel, o: OpenedSession, texts: Texts, videoOk: Boolean, gallery: GalleryViewModel) {
    val sel = vm.selectedStroke?.takeIf { it in o.derived.strokes.indices }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sel == null) {
            Text(stringResource(Res.string.ov_selected_none), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        } else {
            val st = o.derived.strokes[sel]
            val reasons = st.reasons.mapNotNull { st.reasonRes(it) }.joinToString(", ") { texts.s(it) }
            Box(Modifier.size(12.dp).clip(CircleShape).background(SELECT_COLOR))
            Text(
                if (st.reliable) stringResource(Res.string.ov_selected, sel + 1) else stringResource(Res.string.ov_selected_unsure, sel + 1, reasons.ifEmpty { stringResource(Res.string.ov_reason_unknown) }),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (st.reliable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            nl.roeicoach.ui.AppButton(onClick = { vm.play(gallery, sel) }, enabled = videoOk) { Text(stringResource(Res.string.ov_play)) }
            nl.roeicoach.ui.AppOutlinedButton(onClick = { vm.selectedStroke = null; vm.odMode = OdMode.Mean }) { Text(stringResource(Res.string.ov_clear)) }
        }
    }
    if (sel != null && !videoOk) Text(stringResource(Res.string.session_video_missing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun OtherCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts, onHeight: () -> Unit) {
    val d = o.derived
    val e = o.entity
    val k = d.kpiMean
    @Composable fun row(label: String, value: String) = Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.42f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, modifier = Modifier.weight(0.58f))
    }
    Section(stringResource(Res.string.rp_other_title)) {
        row(stringResource(Res.string.ov_f_strokes), texts.s(Res.string.ov_f_strokes_v, d.strokes.size, d.reliableCount, d.strokes.size - d.reliableCount))
        if (d.meanSpm != null) row(stringResource(Res.string.ov_f_spm), texts.s(Res.string.ov_f_spm_v, texts.num(d.meanSpm), texts.num(d.spmStd ?: 0.0)))
        if (k?.get("rhythm") != null) row(stringResource(Res.string.ov_f_ratio), texts.s(Res.string.ov_f_ratio_v, texts.num(k["rhythm"]!! / 100, 1)))
        val slides = d.strokes.filter { it.reliable }.mapNotNull { it.slideT }
        if (slides.isNotEmpty()) {
            val m = slides.average()
            val sd = if (slides.size > 1) Math.sqrt(slides.sumOf { (it - m) * (it - m) } / (slides.size - 1)) else 0.0
            row(stringResource(Res.string.ov_f_slide), "${texts.num(texts.lenValue(m), 2)} ± ${texts.num(texts.lenValue(sd), 2)} ${texts.lengthUnit()}")
        }
        fun deg(sel: (nl.roeicoach.data.StrokeDerived) -> Double?): String? {
            val v = d.strokes.filter { it.reliable }.mapNotNull(sel)
            if (v.isEmpty()) return null
            val m = v.average()
            val sd = if (v.size > 1) Math.sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1)) else 0.0
            return texts.s(Res.string.ov_f_deg, texts.num(m, 0), texts.num(sd, 0))
        }
        // kniehoeken zijn sinds 0.5.0 uit de kerngetallen (de benen worden alleen nog beoordeeld op de afstand heup-voetenbord); de kolommen blijven in Room
        val speeds = d.strokes.mapNotNull { it.gpsSpeedMps }
        if (speeds.isNotEmpty()) {
            val v = speeds.average()
            row(stringResource(Res.string.ov_f_speed), texts.s(Res.string.ov_f_speed_v, texts.num(v * 3.6), nl.roeicoach.live.GpsMath.splitSec(v)?.let { nl.roeicoach.live.GpsMath.formatSplit(it) } ?: "—"))
        }
        row(stringResource(Res.string.ov_height), if (e.riderHeightCm != null) texts.s(Res.string.ov_height_set, e.riderHeightCm, texts.num(d.torsoMeters, 2)) else stringResource(Res.string.ov_height_none))
        TextButton(onClick = onHeight) { Text(stringResource(Res.string.ov_height_edit)) }
        d.quality?.let { q ->
            val err = q.positionErrorT
            val errTxt = if (texts.meters) texts.num(err * d.torsoMeters * 100, 1) + " cm" else texts.num(err, 3) + " T"
            row(stringResource(Res.string.ov_quality), texts.s(Res.string.ov_quality_v, Math.round(q.torsoPx).toInt(), texts.num(q.fps, 0), errTxt))
        }
        Text(stringResource(Res.string.ov_quality_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun chartStyle(): ChartStyle {
    val u = LocalContext.current.resources.displayMetrics.density
    return if (isSystemInDarkTheme()) ChartStyle.dark(u) else ChartStyle.light(u)
}

@Composable
private fun TempoCard(vm: SessionsViewModel, o: OpenedSession) {
    val d = o.derived
    val st = chartStyle()
    val points = remember(d) { d.strokes.map { TempoPoint(it.index, it.spm, it.reliable, it.gpsSpeedMps?.let { v -> v * 3.6 }) } }
    val hasGps = points.any { it.speedKmh != null }
    val spmL = stringResource(Res.string.ov_tempo_spm)
    val kmhL = stringResource(Res.string.ov_tempo_kmh)
    Section(stringResource(Res.string.ov_tempo_title), stringResource(Res.string.ov_tempo_hint)) {
        Canvas(
            modifier = Modifier.fillMaxWidth().height(190.dp).pointerInput(points, hasGps) {
                detectTapGestures { p ->
                    tempoHit(p.x, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat()), st.u, points.size, hasGps)?.let { i ->
                        vm.selectedStroke = i
                        vm.odMode = OdMode.Selected
                    }
                }
            },
        ) { drawTempo(points, vm.selectedStroke, st, spmL, kmhL, SELECT_COLOR) }
    }
}

@Composable
private fun OdCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts, heightDp: Int) {
    val d = o.derived
    val st = chartStyle()
    val ref = vm.reference(vm.refId)
    val sel = vm.selectedStroke?.takeIf { it in d.strokes.indices }
    val labels = OdLabels(stringResource(Res.string.ov_o_catch), stringResource(Res.string.ov_o_drive), stringResource(Res.string.ov_o_finish), stringResource(Res.string.ov_o_recover), texts.speedUnit())
    val series = ArrayList<OdSeries>()
    val mode = if (vm.odMode == OdMode.Selected && sel == null) OdMode.Mean else vm.odMode
    if (mode == OdMode.All) d.averageIndices.forEach { i -> d.strokes[i].od?.result?.odiagram?.let { series.add(OdSeries(it, 0.35f, 0.5f)) } }
    if (mode == OdMode.Mean || mode == OdMode.All) d.odiagram?.let { series.add(OdSeries(it, 1f, if (mode == OdMode.All) 1.4f else 1f)) }
    if (mode == OdMode.Selected && sel != null) {
        d.odiagram?.let { series.add(OdSeries(it, 0.35f, 0.7f, gray = true)) }
        d.strokes[sel].od?.result?.odiagram?.let { series.add(OdSeries(it, 1f, 1.1f, dashed = !d.strokes[sel].eligible)) }
    }
    if (vm.odShowRef) (ref?.od)?.let { series.add(OdSeries(it, 0.9f, 0.8f, dashed = true)) }
    Section(stringResource(Res.string.ov_o_title), stringResource(Res.string.ov_o_hint), model(o, vm.selectedStroke, ref, texts).conclusionSources.filter { it.ref == "B.1" || it.ref == "B.5" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            FilterChip(mode == OdMode.Mean, { vm.odMode = OdMode.Mean }, { Text(stringResource(Res.string.ov_o_mean)) })
            FilterChip(mode == OdMode.Selected, { vm.odMode = OdMode.Selected }, { Text(stringResource(Res.string.ov_o_selected)) }, enabled = sel != null)
            FilterChip(mode == OdMode.All, { vm.odMode = OdMode.All }, { Text(stringResource(Res.string.ov_o_all)) })
            FilterChip(vm.odShowRef && ref?.od != null, { vm.odShowRef = !vm.odShowRef }, { Text(stringResource(Res.string.ov_o_ref_on)) }, enabled = ref?.od != null)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((name, color) in listOf(stringResource(Res.string.ov_o_handle) to st.handle, texts.groupLabel("legs") to SEG_LEGS, texts.groupLabel("trunk") to SEG_TRUNK, texts.groupLabel("arms") to SEG_ARMS, stringResource(Res.string.seg_rest) to SEG_REST)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Box(Modifier.size(width = 14.dp, height = 3.dp).background(color)); Text(name, style = MaterialTheme.typography.labelMedium) }
            }
        }
        Text(
            when (mode) {
                OdMode.Mean -> stringResource(Res.string.ov_o_legend_mean, d.averageIndices.size, d.averageIndices.joinToString(", ") { "${it + 1}" })
                OdMode.All -> stringResource(Res.string.ov_o_legend_all, d.averageIndices.size)
                OdMode.Selected -> stringResource(Res.string.ov_o_legend_selected, (sel ?: 0) + 1, d.averageIndices.size)
            },
            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
        )
        if (series.isEmpty()) Text(stringResource(if (d.averageIndices.isEmpty()) Res.string.rp_warn_none else Res.string.ov_web_nodata), style = MaterialTheme.typography.bodySmall)
        else Canvas(modifier = Modifier.fillMaxWidth().height(heightDp.dp)) { drawODiagram(series, if (texts.meters) d.torsoMeters else 1.0, labels, st) }
        Text(stringResource(Res.string.ov_o_phase_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (mode == OdMode.Selected && sel != null && !d.strokes[sel].eligible) Text(stringResource(Res.string.ov_o_unsure_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (vm.odShowRef && ref != null) Text(stringResource(Res.string.ov_o_ref_note, ref.label), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun WebCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts, heightDp: Int) {
    val st = chartStyle()
    var pick by remember { mutableStateOf(false) }
    val ref = vm.reference(vm.refId)
    val extras = vm.extraIds.mapNotNull { vm.reference(it) }
    val web = buildWeb(o, vm.selectedStroke, ref, extras, texts, stringResource(Res.string.ov_web_ref_self), stringResource(Res.string.ov_web_you_stroke, (vm.selectedStroke ?: 0) + 1), stringResource(Res.string.ov_web_you_mean))
    val axes = WEB_AXES.map { WebAxisLabel(texts.webLabel(it.id), it.better) }
    Section(stringResource(Res.string.ov_web_title), stringResource(Res.string.ov_web_hint)) {
        if (web == null) Text(stringResource(Res.string.ov_web_nodata), style = MaterialTheme.typography.bodySmall)
        else {
            Canvas(modifier = Modifier.fillMaxWidth().height(heightDp.dp)) { drawWeb(web.series.map { WebSeries(it.values, it.color, it.thick, it.thick) }, axes, st) }
            web.series.forEach { s -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(10.dp).clip(CircleShape).background(s.color)); Text(s.label, style = MaterialTheme.typography.bodySmall) } }
            Text(stringResource(Res.string.ov_web_ref) + ": " + web.refLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        nl.roeicoach.ui.AppOutlinedButton(onClick = { pick = true }) { Text(stringResource(Res.string.ov_web_choose)) }
    }
    if (pick) WebPickDialog(vm, o.entity.id) { pick = false }
}

@Composable
private fun WebPickDialog(vm: SessionsViewModel, currentId: Long, onDismiss: () -> Unit) {
    val others = vm.sessions.collectAsState().value.filter { it.id != currentId && it.kpiMeanJson != null }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(stringResource(Res.string.ov_web_choose_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.ov_web_choose_ref), style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.refId = null }) { RadioButton(vm.refId == null, { vm.refId = null }); Text(stringResource(Res.string.ov_web_ref_self)) }
                others.forEach { s -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.refId = s.id }) { RadioButton(vm.refId == s.id, { vm.refId = s.id }); Text(s.displayName()) } }
                if (others.isEmpty()) Text(stringResource(Res.string.ov_web_no_others), style = MaterialTheme.typography.bodySmall)
                else {
                    Text(stringResource(Res.string.ov_web_choose_extra), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    others.filter { it.id != vm.refId }.forEach { s ->
                        val on = s.id in vm.extraIds
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.extraIds = if (on) vm.extraIds - s.id else vm.extraIds + s.id }) {
                            Checkbox(on, { vm.extraIds = if (on) vm.extraIds - s.id else vm.extraIds + s.id }); Text(s.displayName())
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.ok)) } },
    )
}

private fun verdictColor(v: Verdict): Color = when (v) { Verdict.Good -> nl.roeicoach.ui.theme.Semantic.OkText; Verdict.Bad -> nl.roeicoach.ui.theme.Semantic.Warn; else -> Color(0xFF9AA1AB) }

@Composable
private fun KpiCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts) {
    val sel = vm.selectedStroke
    val ref = vm.reference(vm.refId)
    val rows = buildCompare(o, sel, ref)
    val src = model(o, sel, ref, texts).margins.mapIndexed { i, t -> SourceNote("D.${i + 1}", "", t) }
    Section(stringResource(Res.string.ov_kpi_title), stringResource(Res.string.ov_kpi_note), src) {
        if (rows == null) { Text(stringResource(Res.string.ov_web_nodata), style = MaterialTheme.typography.bodySmall); return@Section }
        val byId = rows.associateBy { it.id }
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(1.6f)
            HeaderCell(if (sel != null) stringResource(Res.string.ov_kpi_you_stroke, sel + 1) else stringResource(Res.string.ov_kpi_you_mean))
            HeaderCell(stringResource(Res.string.ov_kpi_ref))
            HeaderCell(stringResource(Res.string.ov_kpi_diff))
            Box(Modifier.width(22.dp))
        }
        KPI_GROUPS.forEach { (g, ids) ->
            Text(texts.groupLabel(g), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary)
            ids.forEach { id ->
                val r = byId.getValue(id)
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(texts.kpiLabel(id) + unitSuffix(texts, id), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.6f))
                    Cell(texts.value(id, r.value), true); Cell(texts.value(id, r.ref), false)
                    Cell(r.diffPct?.let { (if (it > 0) "+" else "") + String.format(Locale.US, "%.0f", it) + "%" } ?: "—", false)
                    Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(11.dp).clip(CircleShape).background(verdictColor(r.verdict))) }
                }
            }
            Text(texts.groupHelp(g), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
        Text(stringResource(Res.string.ov_indicative_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun unitSuffix(t: Texts, id: String): String {
    val u = t.unit(id)
    return if (u.isEmpty() || u == "%" || id in setOf("spm", "driveSec", "recoverSec")) "" else " ($u)"
}

@Composable private fun androidx.compose.foundation.layout.RowScope.Spacer(w: Float) = Box(Modifier.weight(w))
@Composable private fun androidx.compose.foundation.layout.RowScope.HeaderCell(s: String) = Text(s, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1)
@Composable private fun androidx.compose.foundation.layout.RowScope.Cell(s: String, bold: Boolean) = Text(s, style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.SemiBold else null, modifier = Modifier.weight(1f), textAlign = TextAlign.End)

@Composable
private fun LapsCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts) {
    val d = o.derived
    Section(stringResource(Res.string.ov_laps_title), stringResource(Res.string.ov_laps_hint)) {
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                Box(Modifier.width(150.dp))
                d.strokes.forEach { s ->
                    val on = vm.selectedStroke == s.index
                    Text(
                        if (s.reliable) "${s.index + 1}" else "(${s.index + 1})", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
                        color = if (on) SELECT_COLOR else MaterialTheme.colorScheme.onSurface, fontWeight = if (on) FontWeight.Bold else null,
                        modifier = Modifier.width(54.dp).clickable { vm.selectedStroke = s.index; vm.odMode = OdMode.Selected },
                    )
                }
                Text(stringResource(Res.string.ov_laps_total), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.width(60.dp), fontWeight = FontWeight.Bold)
            }
            KPI_GROUPS.forEach { (g, ids) ->
                Text(texts.groupLabel(g), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                ids.forEach { id ->
                    Row {
                        Text(texts.kpiLabel(id) + unitSuffix(texts, id), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(150.dp), maxLines = 2, fontSize = 11.sp)
                        d.strokes.forEach { s ->
                            val v = s.kpi?.takeIf { it.valid }?.kpis?.get(id)
                            Text(texts.value(id, v), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, modifier = Modifier.width(54.dp), color = if (s.reliable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(texts.value(id, d.kpiMean?.get(id)), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, modifier = Modifier.width(60.dp), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SeqCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts) {
    val d = o.derived
    val c = sequenceCounts(d)
    val src = model(o, vm.selectedStroke, vm.reference(vm.refId), texts).conclusionSources.filter { it.ref == "B.2" || it.ref == "B.3" }
    Section(stringResource(Res.string.ov_seq_title), stringResource(Res.string.ov_seq_hint), src) {
        Text(stringResource(Res.string.ov_seq_summary, c.driveOk, c.driveOk + c.driveEarly, c.recoveryOk, c.recoveryOk + c.recoveryEarly), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        d.strokes.forEach { s ->
            val t = s.timing ?: return@forEach
            val on = vm.selectedStroke == s.index
            Column(
                modifier = Modifier.fillMaxWidth().clickable { vm.selectedStroke = s.index; vm.odMode = OdMode.Selected }.then(if (on) Modifier.background(SELECT_COLOR.copy(alpha = 0.12f)) else Modifier).padding(vertical = 3.dp),
            ) {
                val firm = t.statement == nl.roeicoach.core.SequenceStatement.Firm
                Text(
                    (if (firm) "${s.index + 1}" else "(${s.index + 1})") + "  " + texts.sequenceLines(t).joinToString("  "),
                    style = MaterialTheme.typography.bodySmall, color = if (firm) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (t.statement != nl.roeicoach.core.SequenceStatement.None && t.drivePeakMs.legs != null)
                    Text(texts.s(Res.string.ov_seq_peaks, texts.num(t.drivePeakMs.legs, 0), texts.num(t.drivePeakMs.trunk, 0), texts.num(t.drivePeakMs.arms, 0)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(stringResource(Res.string.ov_seq_unsure_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Ergometer (stap E): bij de PM5 de gemiddelde krachtcurve van de drive met de band p25-p75 (zelfde stijl als de hoekgrafieken), bij een WaterRower het vermogen per haal; daaronder de
 * bevindingen van de combinatie met de video met "toon moment" (de speler springt naar dat moment, met de handmatige schuif verrekend). Alleen bij een opname in de Ergometer-stand.
 */
@Composable
private fun ErgCard(vm: SessionsViewModel, o: OpenedSession, gallery: GalleryViewModel, videoOk: Boolean) {
    val erg = o.result.erg ?: return
    val comb = erg.combined
    val ctx = LocalContext.current
    val st = chartStyle()
    Section(stringResource(Res.string.erg_card_title) + " · " + erg.deviceName + if (erg.isDemo) " (" + stringResource(Res.string.erg_demo_label) + ")" else "") {
        Text(stringResource(Res.string.erg_card_basis, erg.rows.size, erg.rows.count { it.videoIndex != null }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val mean = comb?.meanCurve
        if (erg.sync.mode == nl.roeicoach.core.erg.ErgSyncMode.EXACT) {
            if (mean != null) {
                val curveTitle = stringResource(Res.string.erg_card_curve_title)
                Canvas(Modifier.fillMaxWidth().height(170.dp)) { drawAngle(mean.band, null, null, st, curveTitle, "", "") }
                Text(stringResource(Res.string.erg_card_curve_hint, mean.count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mean.fromDistance) Text(stringResource(Res.string.erg_card_curve_distance), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            } else Text(stringResource(Res.string.erg_card_few, nl.roeicoach.core.erg.ErgCombined.MIN_CURVE_STROKES), style = MaterialTheme.typography.bodySmall)
        } else {
            val powers = erg.rows.map { it.stroke.powerW?.toDouble() ?: 0.0 }
            val bar = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            Text(stringResource(Res.string.erg_card_power_title), style = MaterialTheme.typography.titleSmall)
            Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                if (powers.isEmpty()) return@Canvas
                val mx = maxOf(powers.max(), 1.0).toFloat()
                val w = size.width / powers.size
                powers.forEachIndexed { i, v -> val h = (v.toFloat() / mx) * size.height * 0.95f; drawRect(bar, androidx.compose.ui.geometry.Offset(i * w + w * 0.1f, size.height - h), androidx.compose.ui.geometry.Size(w * 0.8f, h)) }
            }
            comb?.power?.let { p -> Text(stringResource(Res.string.erg_card_power_stats, String.format(Locale.US, "%.0f", p.mean), String.format(Locale.US, "%.0f", p.sd), p.n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(stringResource(Res.string.erg_card_findings), style = MaterialTheme.typography.titleSmall)
        if (comb == null || comb.findings.isEmpty()) Text(stringResource(Res.string.erg_card_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (f in comb?.findings.orEmpty()) {
            val col = when (f.severity) {
                nl.roeicoach.core.erg.ErgSeverity.INFO -> if (isSystemInDarkTheme()) nl.roeicoach.ui.theme.Semantic.NeutralDark else nl.roeicoach.ui.theme.Brand.Muted
                nl.roeicoach.core.erg.ErgSeverity.NOTICE -> nl.roeicoach.ui.theme.Semantic.Caution
                nl.roeicoach.core.erg.ErgSeverity.WARN -> MaterialTheme.colorScheme.error // Semantic.Warn (donker: WarnDark)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(col))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(nl.roeicoach.erg.ErgFindingTexts.text(ctx, f), style = MaterialTheme.typography.bodyMedium)
                    if (f.videoMoments.isNotEmpty() && videoOk) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.erg_show_moment) + ":", style = MaterialTheme.typography.labelLarge)
                        f.videoMoments.take(3).forEachIndexed { i, t ->
                            nl.roeicoach.ui.AppActionChip(onClick = { vm.playAt(gallery, t + (if (erg.sync.mode == nl.roeicoach.core.erg.ErgSyncMode.EXACT) erg.manualOffsetMs / 1000.0 else 0.0)) }, label = "${i + 1}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnglesCard(vm: SessionsViewModel, o: OpenedSession) {
    val st = chartStyle()
    val sel = vm.selectedStroke
    val a = remember(o, sel) { buildAngles(o, sel) } ?: return
    val c = stringResource(Res.string.ang_catch)
    val f = stringResource(Res.string.ang_finish)
    Section(stringResource(Res.string.ov_angles_title), stringResource(Res.string.ov_angles_hint)) {
        val tK = stringResource(Res.string.ang_knee); val tH = stringResource(Res.string.ang_hip)
        Canvas(Modifier.fillMaxWidth().height(130.dp)) { drawAngle(a.knee, a.selKnee, a.finishFrac, st, tK, c, f) }
        Canvas(Modifier.fillMaxWidth().height(130.dp)) { drawAngle(a.hip, a.selHip, a.finishFrac, st, tH, c, f) }
    }
}

@Composable
private fun TimeCard(vm: SessionsViewModel, o: OpenedSession, texts: Texts) {
    val d = o.derived
    val st = chartStyle()
    val profiles = remember(d) { d.averageIndices.mapNotNull { d.strokes[it].phaseProfile } }
    val avg = remember(profiles) { if (profiles.isEmpty()) null else nl.roeicoach.core.averageCycle(profiles, profiles.size - 1, profiles.size) } ?: return
    val sel = vm.selectedStroke?.takeIf { it in d.strokes.indices }?.let { d.strokes[it].phaseProfile }
    val selHandle = sel?.let { p -> List(p.legs.size) { i -> val a = p.legs[i]; val b = p.trunk[i]; val c = p.arms[i]; if (a != null && b != null && c != null) a + b + c + (p.rest.getOrNull(i) ?: 0.0) else null } }
    val c = stringResource(Res.string.ov_o_catch)
    val f = stringResource(Res.string.ov_o_finish)
    val legsExtLabel = stringResource(Res.string.seg_legs_extended)
    Section(stringResource(Res.string.ov_time_title), stringResource(Res.string.ov_time_hint) + if (selHandle != null) " " + stringResource(Res.string.ov_time_selected) else "") {
        Canvas(Modifier.fillMaxWidth().height(200.dp)) { drawTimeCurves(avg.legs, avg.trunk, avg.arms, avg.finishFrac, selHandle, if (texts.meters) d.torsoMeters else 1.0, texts.speedUnit(), st, c, f, avg.rest, avg.legsExtFrac, legsExtLabel) }
    }
}

@Composable
private fun model(o: OpenedSession, sel: Int?, ref: Reference?, texts: Texts): ReportModel = remember(o, sel, ref?.id, texts) { buildReport(o, sel?.takeIf { it in o.derived.strokes.indices }, ref, texts) }


// ---------------------------------------------------------------- analyse achteraf

/** Voortgang van de analyse achteraf (zelfde opzet als de galerij-analyse); het scherm blijft aan zolang ze loopt. */
@Composable
private fun ReanalysisContent(s: Reanalysis, onCancel: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val frac = if (s.total > 0) s.done.toFloat() / s.total else 0f
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(stringResource(Res.string.analysing_title), style = MaterialTheme.typography.headlineSmall)
        androidx.compose.material3.LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(Res.string.analysing_progress, s.done, s.total, (frac * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
        val elapsed = (android.os.SystemClock.elapsedRealtime() - s.startMs) / 1000.0
        if (s.done > 5 && elapsed > 1) {
            val rate = s.done / elapsed
            Text(stringResource(Res.string.analysing_rate, rate.toInt(), ((s.total - s.done) / rate).toInt()), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(Res.string.analysing_keep_open), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        nl.roeicoach.ui.AppOutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.cancel)) }
    }
}

/** Een sessie die nog niet geanalyseerd is: uitleg en de knop "Analyseer" (of de melding dat de video er niet meer is). */
@Composable
private fun PendingContent(vm: SessionsViewModel, s: SessionEntity) {
    val ctx = LocalContext.current
    val available = remember(s.id) { nl.roeicoach.data.SessionReanalysis.videoAvailable(ctx, s) }
    ScreenHeader(s.displayName(), onBack = { vm.pendingOpen = null })
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.session_pending_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(Res.string.session_pending_text), style = MaterialTheme.typography.bodyMedium)
        if (!available) Text(stringResource(Res.string.session_analyse_novideo), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        nl.roeicoach.ui.AppButton(onClick = { vm.analyse(s.id) }, enabled = available, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.session_analyse_button)) }
    }
}
