// Ergometer layer (step B, docs/plan-ergometer.md): the common contract of all ergometer sources (PM5, WaterRower/FTMS, demos), the connection state and the
// events with phone time. All sources run their bytes through the same parsers from :core (nl.roeicoach.core.erg). No network code.
package nl.roeicoach.erg

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import nl.roeicoach.core.erg.CurveEvent
import nl.roeicoach.core.erg.ErgAnomaly
import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ErgSample
import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.RawErgPacket

sealed class ErgConnState {
    data object Idle : ErgConnState()
    data object BluetoothOff : ErgConnState()
    data object NoPermission : ErgConnState()
    data object Scanning : ErgConnState()
    data object Connecting : ErgConnState()
    data class Connected(val deviceName: String, val firmware: String?) : ErgConnState()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : ErgConnState()
    data class Lost(val reason: String) : ErgConnState()
    data class Failed(val reason: String) : ErgConnState()
}

interface ErgometerSource {
    val kind: ErgDeviceKind
    val state: StateFlow<ErgConnState>

    /** Can change after discovering the services (PM5 without force curve characteristic) and after the first messages (FTMS: fields that really arrive). */
    val capabilities: StateFlow<ErgCapabilities>

    /** Parsed events. Only what arrives after collecting (no replay): start collecting before [connect]. */
    val events: Flow<ErgEvent>

    /** ALL raw messages (all characteristics, including the read-out firmware) with phone time: the source for recalculating. */
    val rawPackets: Flow<RawErgPacket>
    fun connect()
    fun disconnect()

    /** The current (not yet handed over) stroke, for a live display; null for FTMS. */
    fun currentStroke(): ErgStroke?
}

/** Shared outputs of a source: state, capabilities and the two flows. A source calls `onPacket` for every raw message. */
open class ErgHub(val kind: ErgDeviceKind) {
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val _caps = MutableStateFlow(ErgCapabilities.of(kind))
    val capabilities: StateFlow<ErgCapabilities> = _caps.asStateFlow()
    private val _events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 8192)
    private val _raw = MutableSharedFlow<RawErgPacket>(extraBufferCapacity = 8192)
    val events: Flow<ErgEvent> = _events.asSharedFlow()
    val rawPackets: Flow<RawErgPacket> = _raw.asSharedFlow()
    val processor = ErgProcessor(kind)
    private var capBase: ErgCapabilities = ErgCapabilities.of(kind)

    fun setState(s: ErgConnState) { _state.value = s }

    /** Adjusts the base capabilities (e.g. after discovering services). */
    fun updateCapabilityBase(f: (ErgCapabilities) -> ErgCapabilities) { capBase = f(capBase); refreshCaps() }

    fun onPacket(p: RawErgPacket) {
        _raw.tryEmit(p)
        for (e in processor.feed(p)) _events.tryEmit(e)
        refreshCaps()
    }

    fun emit(e: ErgEvent) { _events.tryEmit(e) }

    /** Hands over the current stroke and reports incomplete curves (connection lost, end). */
    fun flush(nowNanos: Long) { for (e in processor.flush(nowNanos)) _events.tryEmit(e) }

    private fun refreshCaps() { val c = processor.capabilities(capBase); if (c != _caps.value) _caps.value = c }
}

/** Base for sources that use an [ErgHub]. */
abstract class HubSource(final override val kind: ErgDeviceKind) : ErgometerSource {
    protected val hub = ErgHub(kind)
    override val state get() = hub.state
    override val capabilities get() = hub.capabilities
    override val events get() = hub.events
    override val rawPackets get() = hub.rawPackets
    override fun currentStroke(): ErgStroke? = hub.processor.currentStroke()
}
