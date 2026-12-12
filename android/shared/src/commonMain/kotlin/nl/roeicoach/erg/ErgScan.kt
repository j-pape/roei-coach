package nl.roeicoach.erg

import kotlinx.coroutines.flow.StateFlow

/** What is being searched for: PM5 (service CE060000-...) or an FTMS rower (service 0x1826). */
enum class ErgScanTarget { PM5, FTMS }

data class ErgDeviceInfo(val address: String, val name: String, val rssi: Int, val target: ErgScanTarget)

/** Found devices: one row per address, last RSSI and name, strongest signal at the top. Pure (testable). */
class ScanList {
    private val byAddress = LinkedHashMap<String, ErgDeviceInfo>()
    fun update(address: String, name: String?, rssi: Int, target: ErgScanTarget): List<ErgDeviceInfo> {
        val old = byAddress[address]
        // a name that is known once stays (a following advertisement packet sometimes does not have it)
        byAddress[address] = ErgDeviceInfo(address, name?.takeIf { it.isNotBlank() } ?: old?.name ?: address, rssi, target)
        return snapshot()
    }
    fun snapshot(): List<ErgDeviceInfo> = byAddress.values.sortedWith(compareByDescending<ErgDeviceInfo> { it.rssi }.thenBy { it.address })
    fun clear() = byAddress.clear()
}

/** Searches for ergometers (BLE). Android: `BleScanner`; iOS: [LinkErgScanner] on CoreBluetooth. */
interface ErgScanner {
    val devices: StateFlow<List<ErgDeviceInfo>>

    /** Idle, Scanning, BluetoothOff, NoPermission or Failed(reason). */
    val state: StateFlow<ErgConnState>
    fun start(target: ErgScanTarget, timeoutMs: Long = 15_000)
    fun stop()
}

/** Why Bluetooth is not possible right now. */
enum class ErgBlock { NO_BLE, BLUETOOTH_OFF, NO_PERMISSION, LOCATION_OFF }

/**
 * Bluetooth permission and state behind an interface (on Android `ErgPermissions` with the system dialogs, on iOS `IosBluetoothAccess` on CoreBluetooth).
 * `check` returns null if scanning is possible; `request` asks for the permission or asks to turn Bluetooth on, and then calls the registered result (then scan again).
 */
interface BluetoothAccess {
    fun check(): ErgBlock?
    fun message(b: ErgBlock): String
    fun request(b: ErgBlock)

    /** Opens the settings of the app, for when the permission was refused and the system will not ask again (iOS); null if the platform has no such button (Android). */
    val openSettings: (() -> Unit)? get() = null
}
