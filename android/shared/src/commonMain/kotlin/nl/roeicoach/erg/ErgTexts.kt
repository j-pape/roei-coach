package nl.roeicoach.erg

import kotlin.math.roundToInt
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_bt_off
import nl.roeicoach.shared.resources.erg_state_connected
import nl.roeicoach.shared.resources.erg_state_connected_fw
import nl.roeicoach.shared.resources.erg_state_connecting
import nl.roeicoach.shared.resources.erg_state_idle
import nl.roeicoach.shared.resources.erg_state_lost
import nl.roeicoach.shared.resources.erg_state_reconnecting
import nl.roeicoach.shared.resources.erg_state_scanning
import nl.roeicoach.ui.str

/** Melding bij een toestand, in gewoon Nederlands (teksten in strings.xml). `noPermissionText` komt van het platform (de tekst hangt af van de Android-versie). */
fun ergStateText(s: ErgConnState, noPermissionText: String): String = when (s) {
    ErgConnState.Idle -> str(Res.string.erg_state_idle)
    ErgConnState.BluetoothOff -> str(Res.string.erg_err_bt_off)
    ErgConnState.NoPermission -> noPermissionText
    ErgConnState.Scanning -> str(Res.string.erg_state_scanning)
    ErgConnState.Connecting -> str(Res.string.erg_state_connecting)
    is ErgConnState.Connected -> if (s.firmware != null) str(Res.string.erg_state_connected_fw, s.deviceName, s.firmware) else str(Res.string.erg_state_connected, s.deviceName)
    is ErgConnState.Reconnecting -> str(Res.string.erg_state_reconnecting, s.attempt, s.maxAttempts)
    is ErgConnState.Lost -> str(Res.string.erg_state_lost, s.reason)
    is ErgConnState.Failed -> s.reason
}

/** Pace in s per 500 m als m:ss.t. */
fun ergPaceText(sec: Double): String {
    val t = (sec * 10).roundToInt()
    return (t / 600).toString() + ":" + (t / 10 % 60).toString().padStart(2, '0') + "." + (t % 10)
}
