package nl.roeicoach.erg

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ForceCurve
import nl.roeicoach.ui.AppButton
import nl.roeicoach.ui.AppCard
import nl.roeicoach.ui.AppChip
import nl.roeicoach.ui.AppOutlinedButton
import nl.roeicoach.ui.ScreenHeader
import kotlin.math.roundToInt
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_actions
import nl.roeicoach.shared.resources.erg_connect_demo
import nl.roeicoach.shared.resources.erg_counts
import nl.roeicoach.shared.resources.erg_curve
import nl.roeicoach.shared.resources.erg_curve_hint
import nl.roeicoach.shared.resources.erg_device
import nl.roeicoach.shared.resources.erg_disconnect
import nl.roeicoach.shared.resources.erg_drag
import nl.roeicoach.shared.resources.erg_err_bt_off
import nl.roeicoach.shared.resources.erg_err_perm_29
import nl.roeicoach.shared.resources.erg_err_perm_31
import nl.roeicoach.shared.resources.erg_hr
import nl.roeicoach.shared.resources.erg_intro
import nl.roeicoach.shared.resources.erg_no_curve
import nl.roeicoach.shared.resources.erg_no_log
import nl.roeicoach.shared.resources.erg_numbers
import nl.roeicoach.shared.resources.erg_power
import nl.roeicoach.shared.resources.erg_scan
import nl.roeicoach.shared.resources.erg_share_raw
import nl.roeicoach.shared.resources.erg_simulate_loss
import nl.roeicoach.shared.resources.erg_split
import nl.roeicoach.shared.resources.erg_spm
import nl.roeicoach.shared.resources.erg_state_connected
import nl.roeicoach.shared.resources.erg_state_connected_fw
import nl.roeicoach.shared.resources.erg_state_connecting
import nl.roeicoach.shared.resources.erg_state_idle
import nl.roeicoach.shared.resources.erg_state_lost
import nl.roeicoach.shared.resources.erg_state_reconnecting
import nl.roeicoach.shared.resources.erg_state_scanning
import nl.roeicoach.shared.resources.erg_status
import nl.roeicoach.shared.resources.erg_stroke_count
import nl.roeicoach.shared.resources.erg_title
import nl.roeicoach.ui.str

/** Melding bij een toestand, in gewoon Nederlands (teksten in strings.xml). */
fun ergStateText(ctx: android.content.Context, s: ErgConnState): String = when (s) {
    ErgConnState.Idle -> str(Res.string.erg_state_idle)
    ErgConnState.BluetoothOff -> str(Res.string.erg_err_bt_off)
    ErgConnState.NoPermission -> str(if (android.os.Build.VERSION.SDK_INT >= 31) Res.string.erg_err_perm_31 else Res.string.erg_err_perm_29)
    ErgConnState.Scanning -> str(Res.string.erg_state_scanning)
    ErgConnState.Connecting -> str(Res.string.erg_state_connecting)
    is ErgConnState.Connected -> if (s.firmware != null) str(Res.string.erg_state_connected_fw, s.deviceName, s.firmware) else str(Res.string.erg_state_connected, s.deviceName)
    is ErgConnState.Reconnecting -> str(Res.string.erg_state_reconnecting, s.attempt, s.maxAttempts)
    is ErgConnState.Lost -> str(Res.string.erg_state_lost, s.reason)
    is ErgConnState.Failed -> s.reason
}

/** Pace in s per 500 m als m:ss.t. */
fun ergPaceText(sec: Double): String { val t = (sec * 10).roundToInt(); return "%d:%02d.%d".format(t / 600, t / 10 % 60, t % 10) }

/**
 * Tijdelijk testscherm (alleen debug-build, via Instellingen of `--es debug_erg ...`): apparaat kiezen, verbinden, status, live getallen en bij de PM5 de laatste krachtcurve.
 * Toont alleen wat de mogelijkheden van het apparaat zeggen. De knop "Ruwe data delen" gebruikt [ErgShare] en komt ook in de echte Ergometer-stand.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ErgDebugScreen(vm: ErgViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = { vm.disconnect(); onBack() })
    val state by vm.state.collectAsState()
    val scanState by vm.scanState.collectAsState()
    val devices by vm.scanner.devices.collectAsState()
    val caps by vm.capabilities.collectAsState()
    val live by vm.live.collectAsState()
    val logFile by vm.logFile.collectAsState()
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
            ScreenHeader(stringResource(Res.string.erg_title), { vm.disconnect(); onBack() })
            Column(modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.erg_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AppCard(stringResource(Res.string.erg_device)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in ErgChoice.entries) AppChip(vm.choice == c, { vm.disconnect(); vm.choice = c }, c.label)
                    }
                    if (vm.isDemo) {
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
                    Text(stringResource(Res.string.erg_counts, live.rawPackets, live.strokes, live.curvesDropped, live.gaps, live.anomalies), style = MaterialTheme.typography.bodySmall)
                    live.lastNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    caps?.let { Text(capsText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                caps?.let { c ->
                    AppCard(stringResource(Res.string.erg_numbers)) {
                        if (c.splitPace) NumberRow(stringResource(Res.string.erg_split), live.paceSec500?.let { ergPaceText(it) + " /500 m" })
                        if (c.power) NumberRow(stringResource(Res.string.erg_power), live.powerW?.let { "$it W" })
                        if (c.strokeRate) NumberRow(stringResource(Res.string.erg_spm), live.spm?.let { "%.1f".format(it) })
                        if (c.heartRate) NumberRow(stringResource(Res.string.erg_hr), live.heartRate?.let { "$it" })
                        if (c.dragFactor) NumberRow(stringResource(Res.string.erg_drag), live.dragFactor?.let { "$it" })
                        if (c.strokeEvents) NumberRow(stringResource(Res.string.erg_stroke_count), live.strokeCount?.let { "$it" })
                    }
                    if (c.forceCurve) AppCard(stringResource(Res.string.erg_curve), hint = stringResource(Res.string.erg_curve_hint)) { ForceCurveLine(live.curve) }
                }
                AppCard(stringResource(Res.string.erg_actions)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton({ vm.disconnect() }, enabled = state !is ErgConnState.Idle) { Text(stringResource(Res.string.erg_disconnect)) }
                        if (vm.isDemo) AppOutlinedButton({ vm.simulateLoss() }, enabled = state is ErgConnState.Connected) { Text(stringResource(Res.string.erg_simulate_loss)) }
                        AppOutlinedButton({ vm.shareableLog()?.let { ErgShare.share(ctx, it) } ?: run { message = str(Res.string.erg_no_log) } }) {
                            Text(stringResource(Res.string.erg_share_raw))
                        }
                    }
                    logFile?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

private fun capsText(c: ErgCapabilities): String =
    "Mogelijkheden: " + listOf("krachtcurve" to c.forceCurve, "halen" to c.strokeEvents, "vermogen" to c.power, "tempo" to c.strokeRate, "hartslag" to c.heartRate, "split" to c.splitPace, "dragfactor" to c.dragFactor)
        .filter { it.second }.joinToString(", ") { it.first } + "; ${c.updateRateHz} Hz; synchronisatie ${c.syncMode}"

@Composable
private fun NumberRow(label: String, value: String?) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value ?: "-", style = MaterialTheme.typography.titleMedium)
    }
}

/** De laatste krachtcurve als eenvoudige lijn (newton tegen punt-index; de x-as van een tijdcurve is gelijkmatig over de drive aangenomen). */
@Composable
private fun ForceCurveLine(curve: ForceCurve?) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    if (curve == null || curve.size < 2) { Text(stringResource(Res.string.erg_no_curve), style = MaterialTheme.typography.bodySmall); return }
    Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
        val maxN = maxOf(curve.peakN ?: 1.0, 1.0).toFloat()
        val w = size.width
        val h = size.height
        drawLine(grid, Offset(0f, h), Offset(w, h))
        val p = Path()
        curve.forcesN.forEachIndexed { i, f ->
            val x = w * i / (curve.size - 1)
            val y = h - (f.toFloat() / maxN) * (h * 0.92f)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, line, style = Stroke(width = 3.dp.toPx()))
    }
    Text("piek ${curve.peakN?.roundToInt()} N, ${curve.size} punten, ${curve.xKind}, eenheid ${curve.unit.unit}${if (curve.unit.confident) "" else " (onzeker)"}", style = MaterialTheme.typography.bodySmall)
}
