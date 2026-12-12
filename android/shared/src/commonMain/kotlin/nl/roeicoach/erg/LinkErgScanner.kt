package nl.roeicoach.erg

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_scan_failed
import nl.roeicoach.ui.str

/**
 * Scanning for ergometers on a [LinkCentral], the common twin of the Android `BleScanner`: the same service filters (PM5: the base UUID `CE060000-...`, in the scan response;
 * FTMS: service 0x1826, in the advertisement), one list row per address with the strongest signal at the top ([ScanList]) and a stop after `timeoutMs`. Scanning only; connecting is done by the source.
 */
class LinkErgScanner(private val central: LinkCentral, private val clock: LinkClock, private val message: (ErgBlock) -> String) : ErgScanner {
    private val list = ScanList()
    private val _devices = MutableStateFlow<List<ErgDeviceInfo>>(emptyList())
    override val devices: StateFlow<List<ErgDeviceInfo>> = _devices
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)

    /** Idle, Scanning, BluetoothOff, NoPermission or Failed(reason). */
    override val state: StateFlow<ErgConnState> = _state
    private var target = ErgScanTarget.PM5
    private var cancelTimeout: (() -> Unit)? = null
    private var scanning = false

    override fun start(target: ErgScanTarget, timeoutMs: Long) {
        stop()
        this.target = target
        list.clear(); _devices.value = emptyList()
        val uuid = if (target == ErgScanTarget.PM5) LinkUuids.PM5_BASE else LinkUuids.FTMS_SERVICE
        scanning = true
        _state.value = ErgConnState.Scanning
        cancelTimeout = clock.postDelayed(timeoutMs) { stop() }
        central.startScan(uuid, object : LinkScanListener {
            override fun onResult(address: String, name: String?, rssi: Int) {
                if (scanning) _devices.value = list.update(address, name, rssi, this@LinkErgScanner.target)
            }

            override fun onBlocked(block: ErgBlock) {
                if (!scanning) return
                endScan()
                _state.value = when (block) {
                    ErgBlock.BLUETOOTH_OFF -> ErgConnState.BluetoothOff
                    ErgBlock.NO_PERMISSION -> ErgConnState.NoPermission
                    else -> ErgConnState.Failed(message(block))
                }
            }

            override fun onFailed(code: Int) {
                if (!scanning) return
                endScan()
                _state.value = ErgConnState.Failed(str(Res.string.erg_err_scan_failed, code))
            }
        })
    }

    override fun stop() {
        val was = scanning
        endScan()
        if (was && _state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle
    }

    private fun endScan() {
        cancelTimeout?.invoke(); cancelTimeout = null
        if (scanning) { scanning = false; central.stopScan() }
    }
}
