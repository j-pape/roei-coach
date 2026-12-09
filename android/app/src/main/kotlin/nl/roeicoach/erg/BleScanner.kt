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

/** Wat er gezocht wordt: PM5 (service CE060000-...) of een FTMS-roeier (service 0x1826). */
enum class ErgScanTarget { PM5, FTMS }

data class ErgDeviceInfo(val address: String, val name: String, val rssi: Int, val target: ErgScanTarget)

/** Gevonden apparaten: één regel per adres, laatste RSSI en naam, sterkste signaal bovenaan. Puur (testbaar). */
class ScanList {
    private val byAddress = LinkedHashMap<String, ErgDeviceInfo>()
    fun update(address: String, name: String?, rssi: Int, target: ErgScanTarget): List<ErgDeviceInfo> {
        val old = byAddress[address]
        // een naam die eenmaal bekend is blijft staan (een volgend advertentiepakket heeft hem soms niet)
        byAddress[address] = ErgDeviceInfo(address, name?.takeIf { it.isNotBlank() } ?: old?.name ?: address, rssi, target)
        return snapshot()
    }
    fun snapshot(): List<ErgDeviceInfo> = byAddress.values.sortedWith(compareByDescending<ErgDeviceInfo> { it.rssi }.thenBy { it.address })
    fun clear() = byAddress.clear()
}

object ErgUuids {
    val PM5_BASE: UUID = UUID.fromString(Pm5.uuid(0x0000))
    val FTMS_SERVICE: UUID = shortToUuid(Ftms.SERVICE)
    val PM5_ROWING_SERVICE: UUID = UUID.fromString(Pm5.uuid(Pm5.ROWING_SERVICE))
    fun pm5(id: Int): UUID = UUID.fromString(Pm5.uuid(id))
    fun shortToUuid(id: Int): UUID = UUID.fromString("0000" + id.toString(16).padStart(4, '0') + "-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = shortToUuid(0x2902)

    /** 16-bit id van een karakteristiek: `xxxx` uit CE06xxxx-43E5-... (PM5) of uit 0000xxxx-0000-1000-8000-00805f9b34fb (standaard). */
    fun shortId(u: UUID): Int = ((u.mostSignificantBits ushr 32) and 0xFFFF).toInt()
}

/** BLE-scan met een filter op de service-UUID en een time-out. Alleen zoeken; verbinden doet de bron. */
@SuppressLint("MissingPermission")
class BleScanner(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val list = ScanList()
    private val _devices = MutableStateFlow<List<ErgDeviceInfo>>(emptyList())
    val devices: StateFlow<List<ErgDeviceInfo>> = _devices
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)

    /** Idle, Scanning, BluetoothOff, NoPermission of Failed(reden). */
    val state: StateFlow<ErgConnState> = _state
    private var callback: ScanCallback? = null
    private var target = ErgScanTarget.PM5
    private val stopRunnable = Runnable { stop() }

    fun start(target: ErgScanTarget, timeoutMs: Long = 15_000) {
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
        // PM5: de basis-UUID staat in het scan response; FTMS: de service 0x1826 staat in het advertentiepakket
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

    fun stop() {
        handler.removeCallbacks(stopRunnable)
        val cb = callback ?: run { if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle; return }
        callback = null
        try { (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle
    }
}
