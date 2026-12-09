package nl.roeicoach.erg

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.Ftms
import nl.roeicoach.core.erg.Pm5
import nl.roeicoach.core.erg.RawErgPacket
import java.util.UUID
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_bad_address
import nl.roeicoach.shared.resources.erg_err_bt_error
import nl.roeicoach.shared.resources.erg_err_cannot_connect
import nl.roeicoach.shared.resources.erg_err_connect_start
import nl.roeicoach.shared.resources.erg_err_discovery
import nl.roeicoach.shared.resources.erg_err_link_lost
import nl.roeicoach.shared.resources.erg_err_no_connect_perm
import nl.roeicoach.shared.resources.erg_err_no_rower_data
import nl.roeicoach.shared.resources.erg_err_not_pm5
import nl.roeicoach.shared.resources.erg_err_pm5_notify
import nl.roeicoach.shared.resources.erg_err_rower_notify
import nl.roeicoach.shared.resources.erg_note_no_curve
import nl.roeicoach.ui.str

/** Hoe vaak en hoe snel opnieuw verbonden wordt na een verbroken verbinding (de WaterRower slaapt in, een PM5 raakt buiten bereik). */
data class ReconnectPolicy(val maxAttempts: Int, val baseDelayMs: Long, val maxDelayMs: Long) {
    fun delayMs(attempt: Int): Long = minOf(maxDelayMs, baseDelayMs * (1L shl minOf(attempt - 1, 10)))
}

/**
 * Gedeelde GATT-kant: verbinden, services ontdekken, één GATT-handeling tegelijk ([GattQueue]), automatisch opnieuw verbinden (begrensd) en gaten markeren. Alle terugmeldingen van Android
 * worden naar de hoofdthread gezet (één thread voor alle logica); de telefoontijd wordt wél meteen in de callback genomen. De subklasse bepaalt welke handelingen er na het ontdekken
 * komen (`setup`) en wat ze met berichten doet. Geen netwerkcode.
 */
@SuppressLint("MissingPermission")
abstract class BleGattSource(
    protected val context: Context,
    protected val address: String,
    protected val deviceName: String,
    kind: ErgDeviceKind,
    private val policy: ReconnectPolicy,
) : HubSource(kind) {
    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var wanted = false
    private var attempt = 0
    private var everConnected = false
    private var lostAtNanos: Long? = null
    private var firmware: String? = null

    private val queue = GattQueue(
        start = ::startOp, timeoutMs = 5000,
        onFailed = { op, why -> hub.emit(ErgEvent.Note(nanos(), "GATT ${op.label}: $why")); onOpFailed(op) },
        onDrained = { onSetupDone() },
    )
    private val ticker = object : Runnable { override fun run() { queue.tick(SystemClock.uptimeMillis()); if (wanted) handler.postDelayed(this, 1000) } }

    protected fun nanos() = SystemClock.elapsedRealtimeNanos()

    /** Handelingen na het ontdekken van de services; `has` zegt of een karakteristiek bestaat. Zet ook de mogelijkheden. */
    protected abstract fun setup(has: (UUID) -> Boolean): List<GattOp>

    /** Een handeling is mislukt: kritiek? Dan roept de subklasse [fail] aan. */
    protected open fun onOpFailed(op: GattOp) {}

    /** Een gelezen of gemelde waarde (al als ruw bericht vastgelegd). */
    protected open fun onValue(uuid: UUID, value: ByteArray, isRead: Boolean) {}

    protected fun setFirmware(text: String?) { firmware = text; val s = hub.state.value; if (s is ErgConnState.Connected) hub.setState(s.copy(firmware = text)) }
    protected fun note(text: String) = hub.emit(ErgEvent.Note(nanos(), text))

    protected fun fail(reason: String) {
        hub.setState(ErgConnState.Failed(reason))
        teardown(); wanted = false
    }

    override fun connect() {
        if (wanted) return
        val block = ErgPermissions.check(context)
        if (block != null) { hub.setState(ErgPermissions.toState(context, block)); return }
        wanted = true; attempt = 0; everConnected = false; lostAtNanos = null
        hub.setState(ErgConnState.Connecting)
        open()
        handler.postDelayed(ticker, 1000)
    }

    override fun disconnect() {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        hub.flush(nanos())
        teardown()
        hub.setState(ErgConnState.Idle)
    }

    private fun open() {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val device: BluetoothDevice = try { adapter.getRemoteDevice(address) } catch (e: IllegalArgumentException) { fail(str(Res.string.erg_err_bad_address)); return }
        gatt = try {
            if (Build.VERSION.SDK_INT >= 26) device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) else device.connectGatt(context, false, callback)
        } catch (e: SecurityException) { fail(str(Res.string.erg_err_no_connect_perm)); return }
        if (gatt == null) onLinkDown(nanos(), str(Res.string.erg_err_connect_start))
    }

    private fun teardown() {
        queue.clear()
        gatt?.let { try { it.disconnect() } catch (_: Exception) {}; try { it.close() } catch (_: Exception) {} }
        gatt = null
    }

    /** Verbinding weg of niet gelukt: afronden wat er ligt, opnieuw proberen (begrensd) of opgeven. */
    private fun onLinkDown(t: Long, why: String) {
        if (!wanted) return
        if (everConnected && lostAtNanos == null) lostAtNanos = t
        hub.flush(t)
        teardown()
        if (attempt >= policy.maxAttempts) {
            wanted = false
            hub.setState(if (everConnected) ErgConnState.Lost(why) else ErgConnState.Failed(str(Res.string.erg_err_cannot_connect, deviceName, why)))
            return
        }
        attempt++
        hub.setState(ErgConnState.Reconnecting(attempt, policy.maxAttempts))
        handler.postDelayed({ if (wanted) open() }, policy.delayMs(attempt))
    }

    private fun onSetupDone() {
        if (!wanted || gatt == null) return
        attempt = 0
        everConnected = true
        hub.setState(ErgConnState.Connected(deviceName, firmware))
        lostAtNanos?.let { hub.emit(ErgEvent.Gap(it, nanos(), "verbinding verbroken en hersteld")); lostAtNanos = null } // Gap-tekst gaat alleen naar de log
    }

    private fun startOp(op: GattOp): Boolean {
        val g = gatt ?: return false
        val ch = findChar(g, op.uuid) ?: return false
        return when (op) {
            is GattOp.Read -> g.readCharacteristic(ch)
            is GattOp.Write -> if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(ch, op.value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") run { ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; ch.value = op.value; g.writeCharacteristic(ch) }
            is GattOp.Notify -> {
                val cccd = ch.getDescriptor(ErgUuids.CCCD) ?: return false
                if (!g.setCharacteristicNotification(ch, true)) return false
                val v = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(cccd, v) == BluetoothStatusCodes.SUCCESS
                else @Suppress("DEPRECATION") run { cccd.value = v; g.writeDescriptor(cccd) }
            }
        }
    }

    private fun findChar(g: BluetoothGatt, uuid: UUID): BluetoothGattCharacteristic? {
        for (s in g.services) s.getCharacteristic(uuid)?.let { return it }
        return null
    }

    private fun packet(uuid: UUID, value: ByteArray, t: Long) = RawErgPacket(ErgUuids.shortId(uuid), value.copyOf(), t)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            val t = SystemClock.elapsedRealtimeNanos()
            handler.post {
                if (g !== gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    // PM5 en ComModule vragen dit zelf ook; hoge prioriteit = korte verbindingsinterval = minder jitter op de telefoontijd
                    g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    onLinkDown(t, if (status == 0) str(Res.string.erg_err_link_lost) else str(Res.string.erg_err_bt_error, status))
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { onLinkDown(nanos(), str(Res.string.erg_err_discovery, status)); return@post }
                val ops = setup { u -> findChar(g, u) != null }
                if (!wanted) return@post
                if (ops.isEmpty()) onSetupDone() else queue.enqueueAll(ops, SystemClock.uptimeMillis())
            }
        }

        @Deprecated("API 33 heeft een variant met waarde")
        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION") readDone(g, ch.uuid, ch.value ?: ByteArray(0), status, SystemClock.elapsedRealtimeNanos())
        }

        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
            readDone(g, ch.uuid, value, status, SystemClock.elapsedRealtimeNanos())

        private fun readDone(g: BluetoothGatt, uuid: UUID, value: ByteArray, status: Int, t: Long) {
            val copy = value.copyOf()
            handler.post {
                if (g !== gatt) return@post
                val ok = status == BluetoothGatt.GATT_SUCCESS
                if (ok) { hub.onPacket(packet(uuid, copy, t)); onValue(uuid, copy, true) }
                queue.complete(GattOp.Read::class.java, uuid, ok, SystemClock.uptimeMillis())
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            val u = ch.uuid
            handler.post { if (g === gatt) queue.complete(GattOp.Write::class.java, u, status == BluetoothGatt.GATT_SUCCESS, SystemClock.uptimeMillis()) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            val u = d.characteristic.uuid
            handler.post { if (g === gatt) queue.complete(GattOp.Notify::class.java, u, status == BluetoothGatt.GATT_SUCCESS, SystemClock.uptimeMillis()) }
        }

        @Deprecated("API 33 heeft een variant met waarde")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") changed(g, ch.uuid, ch.value ?: ByteArray(0), SystemClock.elapsedRealtimeNanos())
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) =
            changed(g, ch.uuid, value, SystemClock.elapsedRealtimeNanos())

        private fun changed(g: BluetoothGatt, uuid: UUID, value: ByteArray, t: Long) {
            val copy = value.copyOf()
            handler.post { if (g === gatt) { hub.onPacket(packet(uuid, copy, t)); onValue(uuid, copy, false) } }
        }
    }
}

/**
 * Concept2 PM5. Na de ontdekking: firmware lezen (0x0014), uitleesfrequentie op 250 ms (0x0034 = 2, terugleze ter controle) en meldingen op 0x0080 (alle statussen en stroke data
 * gemultiplexed) plus de krachtcurve op 0x003D en/of 0x0043 voor zover aanwezig (0x0043 is onzeker, zie docs). Zonder een van die twee: `forceCurve = false`.
 */
class Pm5Source(context: Context, address: String, name: String) :
    BleGattSource(context, address, name, ErgDeviceKind.PM5, ReconnectPolicy(maxAttempts = 6, baseDelayMs = 1000, maxDelayMs = 8000)) {
    private val rateChar = ErgUuids.pm5(Pm5.SAMPLE_RATE)
    private val fwChar = ErgUuids.pm5(Pm5.FIRMWARE_REVISION)
    private val mux = ErgUuids.pm5(Pm5.MULTIPLEXED)

    override fun setup(has: (UUID) -> Boolean): List<GattOp> {
        val plan = ErgSetup.pm5(has)
        hub.updateCapabilityBase { it.copy(forceCurve = plan.forceCurve) }
        plan.error?.let { fail(str(it.res)); return emptyList() }
        if (plan.noCurve) note(str(Res.string.erg_note_no_curve))
        return plan.ops
    }

    override fun onOpFailed(op: GattOp) {
        if (op is GattOp.Notify && op.uuid == mux) fail(str(Res.string.erg_err_pm5_notify))
    }

    override fun onValue(uuid: UUID, value: ByteArray, isRead: Boolean) {
        when (uuid) {
            fwChar -> setFirmware(hub.processor.firmware ?: String(value, Charsets.US_ASCII).trim { it == '\u0000' || it.isWhitespace() })
            rateChar -> if (isRead) note("uitleesfrequentie PM5 teruggelezen: ${value.firstOrNull()?.toInt() ?: -1} (gevraagd 2 = 250 ms)") // logtekst
        }
    }
}

/** WaterRower (ComModule) of een andere FTMS-roeier: alleen meldingen op Rower Data (0x2AD1). Er wordt NOOIT iets naar het Control Point (of een andere karakteristiek) geschreven. */
// TODO(stap C, na test met een echte S4): voor het opnieuw verbinden met een slapende WaterRower kan connectGatt(autoConnect = true) beter werken dan de eigen herhaling met autoConnect = false.
class FtmsRowerSource(context: Context, address: String, name: String) :
    BleGattSource(context, address, name, ErgDeviceKind.FTMS_ROWER, ReconnectPolicy(maxAttempts = 12, baseDelayMs = 2000, maxDelayMs = 10_000)) {
    override fun setup(has: (UUID) -> Boolean): List<GattOp> {
        val plan = ErgSetup.ftms(has)
        plan.error?.let { fail(str(it.res)); return emptyList() }
        return plan.ops
    }

    override fun onOpFailed(op: GattOp) { if (op is GattOp.Notify) fail(str(Res.string.erg_err_rower_notify)) }
}

/** Wat er na het ontdekken van de services gebeurt, als lijst handelingen (puur, testbaar). */
enum class SetupError(val res: org.jetbrains.compose.resources.StringResource) { NOT_PM5(Res.string.erg_err_not_pm5), NO_ROWER_DATA(Res.string.erg_err_no_rower_data) }

class SetupPlan(val ops: List<GattOp>, val forceCurve: Boolean = false, val error: SetupError? = null, val noCurve: Boolean = false)

object ErgSetup {
    private val rateChar = ErgUuids.pm5(Pm5.SAMPLE_RATE)
    private val fwChar = ErgUuids.pm5(Pm5.FIRMWARE_REVISION)
    private val mux = ErgUuids.pm5(Pm5.MULTIPLEXED)
    private val rower = ErgUuids.shortToUuid(Ftms.ROWER_DATA)

    /** PM5: firmware lezen, uitleesfrequentie 250 ms (0x0034 = 2) schrijven en terugleze, meldingen op 0x0080 en op de krachtcurve (0x003D en/of 0x0043) voor zover aanwezig. */
    fun pm5(has: (UUID) -> Boolean): SetupPlan {
        val c3d = has(ErgUuids.pm5(Pm5.FORCE_CURVE))
        val c43 = has(ErgUuids.pm5(Pm5.FORCE_CURVE_NEW))
        if (!has(mux)) return SetupPlan(emptyList(), c3d || c43, error = SetupError.NOT_PM5)
        val ops = ArrayList<GattOp>()
        if (has(fwChar)) ops += GattOp.Read(fwChar)
        if (has(rateChar)) { ops += GattOp.Write(rateChar, byteArrayOf(2)); ops += GattOp.Read(rateChar) }
        ops += GattOp.Notify(mux)
        if (c3d) ops += GattOp.Notify(ErgUuids.pm5(Pm5.FORCE_CURVE))
        if (c43) ops += GattOp.Notify(ErgUuids.pm5(Pm5.FORCE_CURVE_NEW))
        return SetupPlan(ops, c3d || c43, noCurve = !c3d && !c43)
    }

    /** FTMS: alleen meldingen op Rower Data; nooit een schrijfactie. */
    fun ftms(has: (UUID) -> Boolean): SetupPlan =
        if (!has(rower)) SetupPlan(emptyList(), error = SetupError.NO_ROWER_DATA) else SetupPlan(listOf(GattOp.Notify(rower)))
}
