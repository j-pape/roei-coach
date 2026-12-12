package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_bt_error
import nl.roeicoach.shared.resources.erg_err_cannot_connect
import nl.roeicoach.shared.resources.erg_err_connect_start
import nl.roeicoach.shared.resources.erg_err_discovery
import nl.roeicoach.shared.resources.erg_err_link_lost
import nl.roeicoach.shared.resources.erg_err_pm5_notify
import nl.roeicoach.shared.resources.erg_err_rower_notify
import nl.roeicoach.shared.resources.erg_note_no_curve
import nl.roeicoach.ui.str

/** How often and how quickly to reconnect after a lost connection (the WaterRower falls asleep, a PM5 goes out of range). Same numbers and formula as the Android `ReconnectPolicy`. */
data class LinkReconnectPolicy(val maxAttempts: Int, val baseDelayMs: Long, val maxDelayMs: Long) {
    fun delayMs(attempt: Int): Long = minOf(maxDelayMs, baseDelayMs * (1L shl minOf(attempt - 1, 10)))

    companion object {
        val PM5 = LinkReconnectPolicy(maxAttempts = 6, baseDelayMs = 1000, maxDelayMs = 8000)
        val FTMS = LinkReconnectPolicy(maxAttempts = 12, baseDelayMs = 2000, maxDelayMs = 10_000)
    }
}

/**
 * The common twin of the Android `BleGattSource`: connecting, discovering services, one operation at a time ([LinkQueue]), automatic reconnecting (bounded) and marking gaps, on a
 * [LinkPeripheral]. All calls come in on one thread (the logic thread of the platform); the phone time is taken by the transport at the moment of the platform callback. The subclass decides which
 * operations follow after discovery (`setup`) and what it does with messages. No network code.
 *
 * Differences with Android, all because CoreBluetooth differs: (1) a connection attempt in CoreBluetooth never times out by itself (a sleeping WaterRower is waited for forever), so
 * `connectTimeoutMs` ends an attempt that has not produced discovered services in time and the normal reconnect rules apply; (2) there is no connection priority to request.
 * `precheck` returns the state to report instead of connecting (Bluetooth off, no permission), or null.
 */
abstract class LinkErgSource(
    private val peripheral: LinkPeripheral,
    private val clock: LinkClock,
    protected val deviceName: String,
    kind: ErgDeviceKind,
    private val policy: LinkReconnectPolicy,
    private val precheck: () -> ErgConnState? = { null },
    private val connectTimeoutMs: Long = 20_000,
) : HubSource(kind) {
    private var wanted = false
    private var attempt = 0
    private var everConnected = false
    private var lostAtNanos: Long? = null
    private var firmware: String? = null
    private var generation = 0
    private var opened = false
    private var cancelTicker: (() -> Unit)? = null
    private var cancelReconnect: (() -> Unit)? = null
    private var cancelWatchdog: (() -> Unit)? = null

    private val queue = LinkQueue(
        start = { op -> opened && peripheral.start(op) }, timeoutMs = 5000,
        onFailed = { op, why -> hub.emit(ErgEvent.Note(nanos(), "GATT ${op.label}: $why")); onOpFailed(op) },
        onDrained = { onSetupDone() },
    )

    protected fun nanos() = clock.nanos()

    /** Operations after discovering the services; `has` tells whether a characteristic exists. Also sets the capabilities. */
    protected abstract fun setup(has: (String) -> Boolean): List<LinkOp>

    /** An operation failed: critical? Then the subclass calls [fail]. */
    protected open fun onOpFailed(op: LinkOp) {}

    /** A read or notified value (already recorded as a raw message). */
    protected open fun onValue(uuid: String, value: ByteArray, isRead: Boolean) {}

    protected fun setFirmware(text: String?) { firmware = text; val s = hub.state.value; if (s is ErgConnState.Connected) hub.setState(s.copy(firmware = text)) }
    protected fun note(text: String) = hub.emit(ErgEvent.Note(nanos(), text))

    protected fun fail(reason: String) {
        hub.setState(ErgConnState.Failed(reason))
        teardown(); wanted = false
        cancelTimers()
    }

    override fun connect() {
        if (wanted) return
        val block = precheck()
        if (block != null) { hub.setState(block); return }
        wanted = true; attempt = 0; everConnected = false; lostAtNanos = null
        hub.setState(ErgConnState.Connecting)
        open()
        scheduleTick()
    }

    override fun disconnect() {
        wanted = false
        cancelTimers()
        hub.flush(nanos())
        teardown()
        hub.setState(ErgConnState.Idle)
    }

    private fun scheduleTick() {
        cancelTicker = clock.postDelayed(1000) { queue.tick(clock.uptimeMs()); if (wanted) scheduleTick() }
    }

    private fun cancelTimers() {
        cancelTicker?.invoke(); cancelTicker = null
        cancelReconnect?.invoke(); cancelReconnect = null
        cancelWatchdog?.invoke(); cancelWatchdog = null
    }

    private fun open() {
        val g = ++generation
        val listener = object : LinkListener {
            override fun onReady(has: (String) -> Boolean) { if (g == generation) linkReady(has) }
            override fun onDown(nanos: Long, why: LinkDown) { if (g == generation) linkDown(nanos, why) }
            override fun onOpDone(kind: LinkOpKind, uuid: String, success: Boolean) { if (g == generation) queue.complete(kind, uuid, success, clock.uptimeMs()) }
            override fun onValue(uuid: String, value: ByteArray, nanos: Long, isRead: Boolean) {
                if (g != generation) return
                val copy = value.copyOf()
                hub.onPacket(RawErgPacket(LinkUuids.shortId(uuid), copy, nanos))
                this@LinkErgSource.onValue(uuid, copy, isRead)
            }
        }
        opened = true
        if (!peripheral.open(listener)) { opened = false; onLinkDown(nanos(), str(Res.string.erg_err_connect_start)); return }
        cancelWatchdog?.invoke()
        cancelWatchdog = clock.postDelayed(connectTimeoutMs) {
            if (g == generation && wanted && !ready) onLinkDown(nanos(), str(Res.string.erg_err_link_lost))
        }
    }

    private var ready = false

    private fun teardown() {
        queue.clear()
        generation++ // from now on nothing of the old connection is accepted any more
        ready = false
        if (opened) { opened = false; peripheral.close() }
    }

    private fun linkReady(has: (String) -> Boolean) {
        cancelWatchdog?.invoke(); cancelWatchdog = null
        ready = true
        val ops = setup(has)
        if (!wanted) return
        if (ops.isEmpty()) onSetupDone() else queue.enqueueAll(ops, clock.uptimeMs())
    }

    private fun linkDown(t: Long, why: LinkDown) {
        val text = when (why) {
            is LinkDown.Lost -> if (why.code == 0) str(Res.string.erg_err_link_lost) else str(Res.string.erg_err_bt_error, why.code)
            is LinkDown.CannotConnect -> if (why.code == 0) str(Res.string.erg_err_link_lost) else str(Res.string.erg_err_bt_error, why.code)
            is LinkDown.Discovery -> str(Res.string.erg_err_discovery, why.code)
        }
        onLinkDown(t, text)
    }

    /** Connection lost or failed: finish what is pending, retry (bounded) or give up. */
    private fun onLinkDown(t: Long, why: String) {
        if (!wanted) return
        if (everConnected && lostAtNanos == null) lostAtNanos = t
        hub.flush(t)
        teardown()
        cancelWatchdog?.invoke(); cancelWatchdog = null
        if (attempt >= policy.maxAttempts) {
            wanted = false
            cancelTimers()
            hub.setState(if (everConnected) ErgConnState.Lost(why) else ErgConnState.Failed(str(Res.string.erg_err_cannot_connect, deviceName, why)))
            return
        }
        attempt++
        hub.setState(ErgConnState.Reconnecting(attempt, policy.maxAttempts))
        cancelReconnect = clock.postDelayed(policy.delayMs(attempt)) { cancelReconnect = null; if (wanted) open() }
    }

    private fun onSetupDone() {
        if (!wanted || !opened) return
        attempt = 0
        everConnected = true
        hub.setState(ErgConnState.Connected(deviceName, firmware))
        lostAtNanos?.let { hub.emit(ErgEvent.Gap(it, nanos(), "verbinding verbroken en hersteld")); lostAtNanos = null } // Gap text only goes to the log
    }
}

/**
 * Concept2 PM5, the same steps as the Android `Pm5Source`: read firmware (0x0014), set the read-out rate to 250 ms (0x0034 = 2, read back to verify) and notifications on 0x0080
 * (all statuses and stroke data multiplexed) plus the force curve on 0x003D and/or 0x0043 where present (0x0043 is uncertain, see docs). Without either of those two: `forceCurve = false`.
 */
class Pm5LinkSource(peripheral: LinkPeripheral, clock: LinkClock, name: String, precheck: () -> ErgConnState? = { null }, connectTimeoutMs: Long = 20_000) :
    LinkErgSource(peripheral, clock, name, ErgDeviceKind.PM5, LinkReconnectPolicy.PM5, precheck, connectTimeoutMs) {
    override fun setup(has: (String) -> Boolean): List<LinkOp> {
        val plan = LinkSetup.pm5(has)
        hub.updateCapabilityBase { it.copy(forceCurve = plan.forceCurve) }
        plan.error?.let { fail(str(it.res)); return emptyList() }
        if (plan.noCurve) note(str(Res.string.erg_note_no_curve))
        return plan.ops
    }

    override fun onOpFailed(op: LinkOp) {
        if (op is LinkOp.Notify && op.uuid == LinkSetup.mux) fail(str(Res.string.erg_err_pm5_notify))
    }

    override fun onValue(uuid: String, value: ByteArray, isRead: Boolean) {
        when (uuid) {
            LinkSetup.firmware -> setFirmware(hub.processor.firmware ?: value.decodeToString().trim { it == '\u0000' || it.isWhitespace() })
            LinkSetup.sampleRate -> if (isRead) note("uitleesfrequentie PM5 teruggelezen: ${value.firstOrNull()?.toInt() ?: -1} (gevraagd 2 = 250 ms)") // log text
        }
    }
}

/** WaterRower (ComModule) or another FTMS rower: notifications on Rower Data (0x2AD1) only. NOTHING is EVER written to the Control Point (or any other characteristic). */
class FtmsLinkSource(peripheral: LinkPeripheral, clock: LinkClock, name: String, precheck: () -> ErgConnState? = { null }, connectTimeoutMs: Long = 20_000) :
    LinkErgSource(peripheral, clock, name, ErgDeviceKind.FTMS_ROWER, LinkReconnectPolicy.FTMS, precheck, connectTimeoutMs) {
    override fun setup(has: (String) -> Boolean): List<LinkOp> {
        val plan = LinkSetup.ftms(has)
        plan.error?.let { fail(str(it.res)); return emptyList() }
        return plan.ops
    }

    override fun onOpFailed(op: LinkOp) { if (op is LinkOp.Notify) fail(str(Res.string.erg_err_rower_notify)) }
}
