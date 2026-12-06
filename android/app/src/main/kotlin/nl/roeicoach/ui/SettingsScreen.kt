package nl.roeicoach.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.R
import nl.roeicoach.core.TrailMode
import nl.roeicoach.gallery.GalleryViewModel


/** Instellingen: alleen standaardwaarden die al bestonden en verspreid zaten (delegate, lengte, spoor). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(gallery: GalleryViewModel, onBack: () -> Unit, onErgDebug: (() -> Unit)? = null) {
    val settings = AppSettings.get(LocalContext.current)
    BackHandler(onBack = onBack)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(stringResource(R.string.settings_title), onBack)
            Column(modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.settings_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AppCard(stringResource(R.string.settings_analysis)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_gpu), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.settings_gpu_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.useGpu, onCheckedChange = { settings.updateGpu(it); gallery.useGpu = it })
                    }
                    var text by remember { mutableStateOf(if (settings.heightCm > 0) settings.heightCm.toString() else "") }
                    Text(stringResource(R.string.settings_height), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        text, { t -> text = t.filter { it.isDigit() }.take(3); settings.updateHeight(text.toIntOrNull()?.takeIf { it in 100..230 } ?: 0) },
                        singleLine = true, label = { Text(stringResource(R.string.settings_height_field)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(R.string.settings_height_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppCard(stringResource(R.string.settings_display)) {
                    Text(stringResource(R.string.settings_trail), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in TrailMode.entries) AppChip(settings.trail == m, { settings.updateTrail(m) }, stringResource(trailLabelRes(m)))
                    }
                }
                AppCard(stringResource(R.string.settings_live), hint = stringResource(R.string.settings_live_hint)) {}
                AppCard(stringResource(R.string.settings_experimental), hint = stringResource(R.string.settings_blade_events_hint)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_blade_events), modifier = Modifier.weight(1f))
                        Switch(checked = settings.bladeEvents, onCheckedChange = { settings.updateBladeEvents(it) })
                    }
                }
                if (onErgDebug != null) AppCard(stringResource(R.string.settings_erg_debug)) { AppOutlinedButton(onErgDebug) { Text(stringResource(R.string.erg_title)) } }
            }
        }
    }
}
