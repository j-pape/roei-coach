@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package nl.roeicoach.erg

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_after_share
import nl.roeicoach.shared.resources.erg_connect_demo
import nl.roeicoach.shared.resources.erg_continue
import nl.roeicoach.shared.resources.erg_demo_hint
import nl.roeicoach.shared.resources.erg_demo_label
import nl.roeicoach.shared.resources.erg_device
import nl.roeicoach.shared.resources.erg_disclaimer
import nl.roeicoach.shared.resources.erg_name_hint
import nl.roeicoach.shared.resources.erg_no_log
import nl.roeicoach.shared.resources.erg_open_settings
import nl.roeicoach.shared.resources.erg_pick_intro
import nl.roeicoach.shared.resources.erg_scan
import nl.roeicoach.shared.resources.erg_screen_title
import nl.roeicoach.shared.resources.erg_sounds
import nl.roeicoach.shared.resources.erg_sounds_hint
import nl.roeicoach.shared.resources.erg_status
import nl.roeicoach.shared.resources.home_unavailable
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppCard
import nl.roeicoach.ui.AppChip
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.ScreenHeader
import nl.roeicoach.ui.str
import org.jetbrains.compose.resources.stringResource

/**
 * Ergometer mode: (a) choose a device and connect, then (b) the Live camera: tap the rower (as in Live) and fill in a name, (c) record (video and Bluetooth at the same time),
 * (d) stop and (e) to the analysis. The camera and recording logic is that of Live and stays in :app (`camera`; on iOS `null` until 9c-4: then "Verder" is disabled);
 * gps is off. `bluetooth` gives the permission and state of the platform.
 */
@Composable
fun ErgScreen(
    erg: ErgViewModel, settings: AppSettings, bluetooth: @Composable (onResult: () -> Unit) -> BluetoothAccess,
    camera: (@Composable (onBack: () -> Unit, onAnalysis: (Long?) -> Unit) -> Unit)?, onBack: () -> Unit, onAnalysis: (Long?) -> Unit,
) {
    erg.sessionMode = true
    var cameraOpen by remember { mutableStateOf(erg.autoCamera) }
    val leave = { erg.disconnect(); onBack() }
    if (cameraOpen && camera != null) {
        camera({ cameraOpen = false }, { id -> erg.disconnect(); cameraOpen = false; onAnalysis(id) })
    } else {
        BackHandler(onBack = leave)
        ErgConnectStage(erg, settings, bluetooth, onBack = leave, onContinue = if (camera != null) ({ cameraOpen = true }) else null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErgConnectStage(vm: ErgViewModel, settings: AppSettings, bluetooth: @Composable (onResult: () -> Unit) -> BluetoothAccess, onBack: () -> Unit, onContinue: (() -> Unit)?) {
    // the demos are only for those who switched them on: if the setting is off (again), a leftover demo choice goes back to the PM5
    LaunchedEffect(settings.showDemoErgs) { if (!settings.showDemoErgs && vm.isDemo) { vm.disconnect(); vm.choice = ErgChoice.PM5 } }
    val state by vm.state.collectAsState()
    val scanState by vm.scanState.collectAsState()
    val devices by vm.scanner.devices.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    val access = bluetooth { vm.scan() }
    val noPermission = remember(access) { access.message(ErgBlock.NO_PERMISSION) }

    fun startScan() {
        when (val block = access.check()) {
            null -> { message = null; vm.scan() }
            ErgBlock.NO_PERMISSION, ErgBlock.BLUETOOTH_OFF -> { message = access.message(block); access.request(block) }
            else -> message = access.message(block)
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
                        for (c in ErgChoice.available(settings.showDemoErgs)) AppChip(vm.choice == c, { vm.disconnect(); vm.choice = c }, if (c.demo) c.label + " (" + stringResource(Res.string.erg_demo_label) + ")" else c.label)
                    }
                    if (vm.isDemo) {
                        Text(stringResource(Res.string.erg_demo_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppButton({ vm.connect(null) }) { Text(stringResource(Res.string.erg_connect_demo)) }
                    } else {
                        AppButton({ startScan() }) { Text(stringResource(Res.string.erg_scan)) }
                        if (scanState != ErgConnState.Idle) Text(ergStateText(scanState, noPermission), style = MaterialTheme.typography.bodySmall)
                        val settingsAction = access.openSettings
                        if (settingsAction != null && (scanState is ErgConnState.NoPermission || state is ErgConnState.NoPermission)) {
                            AppOutlinedButton({ settingsAction() }) { Text(stringResource(Res.string.erg_open_settings)) }
                        }
                        for (d in devices) AppOutlinedButton({ vm.connect(d) }, Modifier.fillMaxWidth()) { Text("${d.name}  (${d.rssi} dBm)") }
                    }
                    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                }
                AppCard(stringResource(Res.string.erg_status)) {
                    Text(ergStateText(state, noPermission), style = MaterialTheme.typography.bodyLarge)
                    if (state is ErgConnState.Failed || state is ErgConnState.Lost || state is ErgConnState.BluetoothOff || state is ErgConnState.NoPermission) {
                        Text(ergStateText(state, noPermission), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.erg_sounds), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = settings.ergSounds, onCheckedChange = { settings.updateErgSounds(it) })
                    }
                    Text(stringResource(Res.string.erg_sounds_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        vm.rowerName, { vm.rowerName = it.take(60) }, singleLine = true, label = { Text(stringResource(Res.string.erg_name_hint)) }, modifier = Modifier.fillMaxWidth(),
                    )
                    AppButton({ onContinue?.invoke() }, enabled = onContinue != null && state is ErgConnState.Connected) { Text(stringResource(Res.string.erg_continue)) }
                    if (onContinue == null) Text(stringResource(Res.string.home_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AppOutlinedButton({ vm.shareableLog()?.let { vm.host.shareLog(it) } ?: run { message = str(Res.string.erg_no_log) } }, enabled = state is ErgConnState.Connected) { Text(stringResource(Res.string.erg_after_share)) }
                }
            }
        }
    }
}
