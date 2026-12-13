package nl.roeicoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.core.TrailMode
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_title
import nl.roeicoach.shared.resources.settings_analysis
import nl.roeicoach.shared.resources.settings_blade_events
import nl.roeicoach.shared.resources.settings_blade_events_hint
import nl.roeicoach.shared.resources.settings_display
import nl.roeicoach.shared.resources.settings_demo_ergs
import nl.roeicoach.shared.resources.settings_demo_ergs_hint
import nl.roeicoach.shared.resources.settings_erg
import nl.roeicoach.shared.resources.settings_erg_debug
import nl.roeicoach.shared.resources.settings_experimental
import nl.roeicoach.shared.resources.settings_gpu
import nl.roeicoach.shared.resources.settings_gpu_hint
import nl.roeicoach.shared.resources.settings_height
import nl.roeicoach.shared.resources.settings_height_field
import nl.roeicoach.shared.resources.settings_height_hint
import nl.roeicoach.shared.resources.settings_intro
import nl.roeicoach.shared.resources.settings_live
import nl.roeicoach.shared.resources.settings_live_hint
import nl.roeicoach.shared.resources.settings_title
import nl.roeicoach.shared.resources.settings_trail


/** Settings (`onUseGpuChanged`: the caller adjusts running analyses; `onErgDebug` only in debug builds): only default values that already existed and were scattered around (delegate, length, tracking). */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(settings: AppSettings, onBack: () -> Unit, onUseGpuChanged: (Boolean) -> Unit = {}, onErgDebug: (() -> Unit)? = null) {
    BackHandler(onBack = onBack)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(stringResource(Res.string.settings_title), onBack)
            Column(modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.settings_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AppCard(stringResource(Res.string.settings_analysis)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(Res.string.settings_gpu), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(Res.string.settings_gpu_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.useGpu, onCheckedChange = { settings.updateGpu(it); onUseGpuChanged(it) })
                    }
                    var text by remember { mutableStateOf(if (settings.heightCm > 0) settings.heightCm.toString() else "") }
                    Text(stringResource(Res.string.settings_height), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        text, { t -> text = t.filter { it.isDigit() }.take(3); settings.updateHeight(text.toIntOrNull()?.takeIf { it in 100..230 } ?: 0) },
                        singleLine = true, label = { Text(stringResource(Res.string.settings_height_field)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(Res.string.settings_height_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppCard(stringResource(Res.string.settings_display)) {
                    Text(stringResource(Res.string.settings_trail), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in TrailMode.entries) AppChip(settings.trail == m, { settings.updateTrail(m) }, trailLabel(m))
                    }
                }
                AppCard(stringResource(Res.string.settings_erg), hint = stringResource(Res.string.settings_demo_ergs_hint)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(Res.string.settings_demo_ergs), modifier = Modifier.weight(1f))
                        Switch(checked = settings.showDemoErgs, onCheckedChange = { settings.updateShowDemoErgs(it) })
                    }
                }
                AppCard(stringResource(Res.string.settings_live), hint = stringResource(Res.string.settings_live_hint)) {}
                AppCard(stringResource(Res.string.settings_experimental), hint = stringResource(Res.string.settings_blade_events_hint)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(Res.string.settings_blade_events), modifier = Modifier.weight(1f))
                        Switch(checked = settings.bladeEvents, onCheckedChange = { settings.updateBladeEvents(it) })
                    }
                }
                if (onErgDebug != null) AppCard(stringResource(Res.string.settings_erg_debug)) { AppOutlinedButton(onErgDebug) { Text(stringResource(Res.string.erg_title)) } }
            }
        }
    }
}
