package nl.roeicoach.erg

import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.phoneNanos
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

// The iOS Bluetooth transport (phase 9c-5): CoreBluetooth lives in Swift (`iosApp/Sources/Ble/SwiftBleBackend.swift`, handed over through [BleBridge] like the pose and orientation bridges);
// this file is the Kotlin side: it turns the bridge into a `LinkCentral`/`LinkPeripheral` (the seam of `Link.kt`) and answers the permission and state questions.
// Only simple types cross the bridge (text, numbers, bytes as hex text), so there is no pointer interop. Everything runs on the main thread: Swift takes the phone time at the moment
// CoreBluetooth reports something (on its own queue), then moves to the main thread and calls these methods.

/** What the Swift side does (CoreBluetooth). Called on the main thread. Numbers are the raw values of `CBManagerAuthorization` and `CBManagerState`. */
interface IosBleBackend {
    /** 0 not determined, 1 restricted, 2 denied, 3 allowed. */
    fun authorization(): Int

    /** State of the central manager: -1 if it does not exist yet, else 0 unknown, 1 resetting, 2 unsupported, 3 unauthorized, 4 powered off, 5 powered on. */
    fun state(): Int

    /** Creates the central manager (the first time that asks the user for permission) and reports to `callbacks`. */
    fun start(callbacks: IosBleCallbacks)
    fun startScan(service: String)
    fun stopScan()

    /** Starts connecting to a device (by the identifier from the scan); false if that cannot be done now (Bluetooth not on, unknown device). */
    fun connect(address: String): Boolean

    /** Disconnects; afterwards nothing of this device is reported any more. */
    fun cancel(address: String)

    /** Starts an operation (`kind` 0 read, 1 write with response, 2 notifications on); false if it cannot start. `valueHex` is the value to write. */
    fun operate(address: String, kind: Int, uuid: String, valueHex: String): Boolean
}

/** What Kotlin hears from the Swift side. Called on the main thread. UUIDs are lower-case 128-bit text. */
interface IosBleCallbacks {
    fun stateChanged(state: Int)
    fun found(address: String, name: String?, rssi: Int)

    /** Services and characteristics of the device are discovered. */
    fun ready(address: String, characteristics: List<String>)

    /** `reason` 0 lost, 1 could not connect, 2 discovery failed; `code` the platform error code (0 for none). `nanos` is the phone time of the event. */
    fun down(address: String, nanos: Long, reason: Int, code: Int)
    fun opDone(address: String, kind: Int, uuid: String, success: Boolean)
    fun value(address: String, uuid: String, valueHex: String, nanos: Long, isRead: Boolean)
}

/** Where the Swift side puts its implementation (`BleBridge.shared.backend = SwiftBleBackend()`). Without it (tests, a build without the bridge) there is no Bluetooth. */
object BleBridge {
    var backend: IosBleBackend? = null
}

/** Timers and clocks on the main thread (the logic thread of the iOS sources). `phoneNanos` is the clock of the camera (`CACurrentMediaTime`), see `PlatformBitsIos`. */
object IosLinkClock : LinkClock {
    override fun nanos(): Long = phoneNanos()
    override fun uptimeMs(): Long = elapsedMs()
    override fun postDelayed(delayMs: Long, block: () -> Unit): () -> Unit {
        var cancelled = false
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMs * 1_000_000L), dispatch_get_main_queue()) { if (!cancelled) block() }
        return { cancelled = true }
    }
}

private fun hexDigit(c: Char): Int = when (c) { in '0'..'9' -> c - '0'; in 'a'..'f' -> c - 'a' + 10; in 'A'..'F' -> c - 'A' + 10; else -> 0 }

private fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { i -> ((hexDigit(s[2 * i]) shl 4) or hexDigit(s[2 * i + 1])).toByte() }

/** The central manager of the app: routes the callbacks of the bridge to the scan and to the peripherals, and knows the permission and state. */
internal object IosBle : IosBleCallbacks {
    private var started = false
    private val links = HashMap<String, IosLinkPeripheral>()
    private var scanListener: LinkScanListener? = null
    private var scanService: String? = null
    private var scanRunning = false
    private var afterPoweredOn: (() -> Unit)? = null

    val backend: IosBleBackend? get() = BleBridge.backend

    /** Creates the central manager if that was not done yet (the first time this asks for the Bluetooth permission). False without a Swift backend. */
    fun ensureStarted(): Boolean {
        val b = backend ?: return false
        if (!started) { started = true; b.start(this) }
        return true
    }

    /**
     * Why Bluetooth is not possible right now, or null. Not-yet-known and not-yet-asked count as possible: scanning then starts the manager (and asks for permission) and reports
     * a block as soon as it is known (see [startScan]), so a first scan needs no separate permission step.
     */
    fun block(): ErgBlock? {
        val b = backend ?: return ErgBlock.NO_BLE
        when (b.authorization()) {
            1, 2 -> return ErgBlock.NO_PERMISSION
            0 -> return null
        }
        ensureStarted()
        return blockOfState(b.state())
    }

    private fun blockOfState(state: Int): ErgBlock? = when (state) {
        2 -> ErgBlock.NO_BLE
        3 -> ErgBlock.NO_PERMISSION
        4 -> ErgBlock.BLUETOOTH_OFF
        else -> null
    }

    /** Calls `action` once, the next time Bluetooth is on (the screen then scans again). */
    fun whenPoweredOn(action: () -> Unit) { afterPoweredOn = action }

    fun startScan(service: String, listener: LinkScanListener) {
        stopScan()
        scanListener = listener
        scanService = service
        if (!ensureStarted()) { fireBlocked(ErgBlock.NO_BLE); return }
        evaluateScan()
    }

    fun stopScan() {
        if (scanRunning) { scanRunning = false; backend?.stopScan() }
        scanListener = null
        scanService = null
    }

    private fun fireBlocked(block: ErgBlock) {
        val l = scanListener
        scanListener = null; scanService = null
        l?.onBlocked(block)
    }

    /** Starts the pending scan when Bluetooth is on, reports a block, or keeps waiting while the state is not known yet. */
    private fun evaluateScan() {
        val b = backend ?: return
        val service = scanService ?: return
        if (scanRunning) return
        val auth = b.authorization()
        if (auth == 1 || auth == 2) { fireBlocked(ErgBlock.NO_PERMISSION); return }
        val st = b.state()
        if (st == 5) { scanRunning = true; b.startScan(service); return }
        blockOfState(st)?.let { fireBlocked(it) }
    }

    fun register(address: String, p: IosLinkPeripheral) { links[address] = p }
    fun unregister(address: String, p: IosLinkPeripheral) { if (links[address] === p) links.remove(address) }

    // ---- IosBleCallbacks (from Swift, on the main thread) ----
    override fun stateChanged(state: Int) {
        logInfo("RoeiCoach", "BLE_STATE $state")
        if (state == 5) afterPoweredOn?.let { afterPoweredOn = null; it() }
        if (scanRunning && state != 5) { scanRunning = false } // the scan ended with Bluetooth
        evaluateScan()
    }

    override fun found(address: String, name: String?, rssi: Int) { scanListener?.onResult(address, name, rssi) }
    override fun ready(address: String, characteristics: List<String>) { links[address]?.ready(characteristics.toSet()) }
    override fun down(address: String, nanos: Long, reason: Int, code: Int) { links[address]?.down(nanos, reason, code) }
    override fun opDone(address: String, kind: Int, uuid: String, success: Boolean) { links[address]?.opDone(kind, uuid, success) }
    override fun value(address: String, uuid: String, valueHex: String, nanos: Long, isRead: Boolean) { links[address]?.value(uuid, unhex(valueHex), nanos, isRead) }
}

/** The scan (and nothing else) of the central manager. */
object IosLinkCentral : LinkCentral {
    override fun startScan(serviceUuid: String, listener: LinkScanListener) = IosBle.startScan(serviceUuid, listener)
    override fun stopScan() = IosBle.stopScan()
}

/** One device on the bridge. `address` is the identifier that CoreBluetooth gave in the scan (`CBPeripheral.identifier`). */
class IosLinkPeripheral(private val address: String) : LinkPeripheral {
    private var listener: LinkListener? = null

    override fun open(listener: LinkListener): Boolean {
        val b = IosBle.backend ?: return false
        if (!IosBle.ensureStarted()) return false
        this.listener = listener
        IosBle.register(address, this)
        if (!b.connect(address)) { IosBle.unregister(address, this); this.listener = null; return false }
        return true
    }

    override fun start(op: LinkOp): Boolean {
        val b = IosBle.backend ?: return false
        val kind = when (op) { is LinkOp.Read -> 0; is LinkOp.Write -> 1; is LinkOp.Notify -> 2 }
        val hex = if (op is LinkOp.Write) ErgLogLines.hex(op.value) else ""
        return b.operate(address, kind, op.uuid, hex)
    }

    override fun close() {
        listener = null
        IosBle.unregister(address, this)
        IosBle.backend?.cancel(address)
    }

    internal fun ready(chars: Set<String>) { listener?.onReady { it in chars } }
    internal fun down(nanos: Long, reason: Int, code: Int) {
        listener?.onDown(nanos, when (reason) { 2 -> LinkDown.Discovery(code); 1 -> LinkDown.CannotConnect(code); else -> LinkDown.Lost(code) })
    }
    internal fun opDone(kind: Int, uuid: String, success: Boolean) {
        listener?.onOpDone(when (kind) { 0 -> LinkOpKind.READ; 1 -> LinkOpKind.WRITE; else -> LinkOpKind.NOTIFY }, uuid, success)
    }
    internal fun value(uuid: String, value: ByteArray, nanos: Long, isRead: Boolean) { listener?.onValue(uuid, value, nanos, isRead) }
}
