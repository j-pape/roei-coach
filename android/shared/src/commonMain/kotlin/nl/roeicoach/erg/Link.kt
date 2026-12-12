// The seam between the Bluetooth transport of a platform and the ergometer sources (phase 9c-5). Android keeps its own proven stack (`BleGattSource`, `GattQueue`);
// iOS runs `LinkErgSource` on a `LinkPeripheral` (CoreBluetooth through a Swift bridge). The transport only delivers raw characteristic bytes with a phone time,
// everything after that (parsing in :core, events, state, reconnecting) is common code that is tested with a fake peripheral.
package nl.roeicoach.erg

import nl.roeicoach.core.erg.Ftms
import nl.roeicoach.core.erg.Pm5

/** UUIDs as lower-case 128-bit text (`0000xxxx-0000-1000-8000-00805f9b34fb` for 16-bit ids), the one form that is used across the seam. */
object LinkUuids {
    private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"
    val PM5_BASE: String = Pm5.uuid(0x0000).lowercase()
    val FTMS_SERVICE: String = short(Ftms.SERVICE)
    fun pm5(id: Int): String = Pm5.uuid(id).lowercase()
    fun short(id: Int): String = "0000" + id.toString(16).padStart(4, '0') + BASE_SUFFIX

    /** Normalises what a platform calls a UUID (the short forms `2AD1` and `00002AD1`, any case) to the 128-bit lower-case text. */
    fun normalize(u: String): String {
        val s = u.trim().lowercase()
        return when (s.length) {
            4 -> "0000$s$BASE_SUFFIX"
            8 -> "$s$BASE_SUFFIX"
            else -> s
        }
    }

    /** 16-bit id of a characteristic: `xxxx` from ce06xxxx-43e5-... (PM5) or from 0000xxxx-0000-1000-8000-00805f9b34fb (standard); the same as `ErgUuids.shortId` on Android. */
    fun shortId(u: String): Int = u.substring(4, 8).toInt(16)
}

enum class LinkOpKind { READ, WRITE, NOTIFY }

/** One operation on the device. One at a time ([LinkQueue]), exactly like the Android `GattOp`. */
sealed class LinkOp {
    abstract val uuid: String
    abstract val kind: LinkOpKind
    abstract val label: String

    data class Read(override val uuid: String) : LinkOp() { override val kind get() = LinkOpKind.READ; override val label get() = "lezen $uuid" }
    class Write(override val uuid: String, val value: ByteArray) : LinkOp() { override val kind get() = LinkOpKind.WRITE; override val label get() = "schrijven $uuid" }

    /** Turns on notifications (or indications) of a characteristic. */
    data class Notify(override val uuid: String) : LinkOp() { override val kind get() = LinkOpKind.NOTIFY; override val label get() = "meldingen $uuid" }
}

/** Why a link is down, as the transport knows it. */
sealed class LinkDown {
    /** Disconnected (by the device, by going out of range, by Bluetooth being switched off). `code` is the platform error, 0 for none. */
    data class Lost(val code: Int = 0) : LinkDown()

    /** Connecting did not work or took too long. */
    data class CannotConnect(val code: Int = 0) : LinkDown()

    /** Discovering the services failed. */
    data class Discovery(val code: Int) : LinkDown()
}

/** What a peripheral reports. All calls arrive on the logic thread (the main thread on iOS); the phone times (`nanos`) were taken at the moment the platform reported it. */
interface LinkListener {
    /** The link is up and the services are discovered; `has` tells whether a characteristic exists. */
    fun onReady(has: (String) -> Boolean)
    fun onDown(nanos: Long, why: LinkDown)
    fun onOpDone(kind: LinkOpKind, uuid: String, success: Boolean)

    /** A read result (`isRead`) or a notification. `value` is a private copy. */
    fun onValue(uuid: String, value: ByteArray, nanos: Long, isRead: Boolean)
}

/** One device. After [close] it never calls the listener again. */
interface LinkPeripheral {
    /** Starts connecting and then discovering the services; false if it could not even start. Reports [LinkListener.onReady] or [LinkListener.onDown]. */
    fun open(listener: LinkListener): Boolean

    /** Starts an operation; false if it could not start. The result arrives in [LinkListener.onOpDone]. */
    fun start(op: LinkOp): Boolean

    /** Disconnects and releases everything. Safe to call more than once. */
    fun close()
}

/** Clock and timers of the logic thread. */
interface LinkClock {
    /** The phone clock that times erg messages (the same clock as the camera, see `phoneNanos`). */
    fun nanos(): Long

    /** Monotonic milliseconds, for timeouts. */
    fun uptimeMs(): Long

    /** Runs `block` once on the logic thread after `delayMs`; the returned function cancels it. */
    fun postDelayed(delayMs: Long, block: () -> Unit): () -> Unit
}

/** What scanning reports. All calls arrive on the logic thread. */
interface LinkScanListener {
    fun onResult(address: String, name: String?, rssi: Int)

    /** Scanning is not possible (and will not start by itself): Bluetooth off, no permission or no Bluetooth. */
    fun onBlocked(block: ErgBlock)
    fun onFailed(code: Int)
}

/** Scanning with a filter on one service, like `BleScanner`. If Bluetooth is not ready yet (just switched on or asked for permission) it starts as soon as it is. */
interface LinkCentral {
    fun startScan(serviceUuid: String, listener: LinkScanListener)
    fun stopScan()
}
