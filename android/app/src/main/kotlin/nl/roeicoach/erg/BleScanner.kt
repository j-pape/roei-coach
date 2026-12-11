package nl.roeicoach.erg

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.roeicoach.core.erg.Ftms
import nl.roeicoach.core.erg.Pm5
import java.util.UUID
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_scan_failed
import nl.roeicoach.ui.str

object ErgUuids {
    val PM5_BASE: UUID = UUID.fromString(Pm5.uuid(0x0000))
    val FTMS_SERVICE: UUID = shortToUuid(Ftms.SERVICE)
    val PM5_ROWING_SERVICE: UUID = UUID.fromString(Pm5.uuid(Pm5.ROWING_SERVICE))
    fun pm5(id: Int): UUID = UUID.fromString(Pm5.uuid(id))
    fun shortToUuid(id: Int): UUID = UUID.fromString("0000" + id.toString(16).padStart(4, '0') + "-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = shortToUuid(0x2902)

    /** 16-bit id of a characteristic: `xxxx` from CE06xxxx-43E5-... (PM5) or from 0000xxxx-0000-1000-8000-00805f9b34fb (standard). */
    fun shortId(u: UUID): Int = ((u.mostSignificantBits ushr 32) and 0xFFFF).toInt()
}

/** BLE scan with a filter on the service UUID and a timeout. Scanning only; connecting is done by the source. */
@SuppressLint("MissingPermission")
class BleScanner(private val context: Context) : ErgScanner {
    private val handler = Handler(Looper.getMainLooper())
    private val list = ScanList()
    private val _devices = MutableStateFlow<List<ErgDeviceInfo>>(emptyList())
    override val devices: StateFlow<List<ErgDeviceInfo>> = _devices
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)

    /** Idle, Scanning, BluetoothOff, NoPermission or Failed(reason). */
    override val state: StateFlow<ErgConnState> = _state
    private var callback: ScanCallback? = null
    private var target = ErgScanTarget.PM5
    private val stopRunnable = Runnable { stop() }

    override fun start(target: ErgScanTarget, timeoutMs: Long) {
        stop()
        this.target = target
        list.clear(); _devices.value = emptyList()
        when (ErgPermissions.check(context)) {
            ErgBlock.BLUETOOTH_OFF -> { _state.value = ErgConnState.BluetoothOff; return }
            ErgBlock.NO_PERMISSION -> { _state.value = ErgConnState.NoPermission; return }
            ErgBlock.LOCATION_OFF -> { _state.value = ErgConnState.Failed(ErgPermissions.message(context, ErgBlock.LOCATION_OFF)); return }
            ErgBlock.NO_BLE -> { _state.value = ErgConnState.Failed(ErgPermissions.message(context, ErgBlock.NO_BLE)); return }
            null -> {}
        }
        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner
        if (scanner == null) { _state.value = ErgConnState.BluetoothOff; return }
        // PM5: the base UUID is in the scan response; FTMS: the service 0x1826 is in the advertisement packet
        val uuid = if (target == ErgScanTarget.PM5) ErgUuids.PM5_BASE else ErgUuids.FTMS_SERVICE
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(uuid)).build()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                _devices.value = list.update(result.device.address, name, result.rssi, this@BleScanner.target)
            }
            override fun onScanFailed(errorCode: Int) { _state.value = ErgConnState.Failed(str(Res.string.erg_err_scan_failed, errorCode)); callback = null }
        }
        callback = cb
        try {
            scanner.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            _state.value = ErgConnState.Scanning
            handler.postDelayed(stopRunnable, timeoutMs)
        } catch (e: SecurityException) {
            callback = null; _state.value = ErgConnState.NoPermission
        }
    }

    override fun stop() {
        handler.removeCallbacks(stopRunnable)
        val cb = callback ?: run { if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle; return }
        callback = null
        try { (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle
    }
}
