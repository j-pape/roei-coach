package nl.roeicoach.erg

import kotlinx.coroutines.flow.StateFlow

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

/** Zoekt ergometers (BLE). Android: `BleScanner`; iOS: `NoErgScanner` tot de CoreBluetooth-laag in 9c-5. */
interface ErgScanner {
    val devices: StateFlow<List<ErgDeviceInfo>>

    /** Idle, Scanning, BluetoothOff, NoPermission of Failed(reden). */
    val state: StateFlow<ErgConnState>
    fun start(target: ErgScanTarget, timeoutMs: Long = 15_000)
    fun stop()
}

/** Waarom Bluetooth nu niet kan. */
enum class ErgBlock { NO_BLE, BLUETOOTH_OFF, NO_PERMISSION, LOCATION_OFF }

/**
 * Bluetooth-toestemming en -toestand achter een interface (op Android `ErgPermissions` met de systeemvensters, op iOS een stub: `NO_BLE` met de tekst dat het nog niet kan).
 * `check` geeft null als scannen kan; `request` vraagt de toestemming of vraagt Bluetooth aan te zetten, en roept daarna het aangemelde resultaat aan (dan opnieuw scannen).
 */
interface BluetoothAccess {
    fun check(): ErgBlock?
    fun message(b: ErgBlock): String
    fun request(b: ErgBlock)
}
