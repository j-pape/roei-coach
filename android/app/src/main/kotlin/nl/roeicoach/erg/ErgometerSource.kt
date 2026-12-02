// Ergometerlaag (stap B, docs/plan-ergometer.md): het gemeenschappelijke contract van alle ergometerbronnen (PM5, WaterRower/FTMS, demo's), de verbindingstoestand en de
// gebeurtenissen met telefoontijd. Alle bronnen laten hun bytes door dezelfde parsers uit :core (nl.roeicoach.core.erg) lopen. Geen netwerkcode.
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

/** Gebeurtenissen van een bron, met de telefoontijd (`elapsedRealtimeNanos`) van het bericht waaruit ze komen. */
sealed class ErgEvent {
    abstract val phoneNanos: Long

    class Sample(val sample: ErgSample) : ErgEvent() { override val phoneNanos get() = sample.phoneNanos }

    /** Een afgeronde haal (PM5: bij de volgende haal of bij het einde; voor de lopende haal: [ErgometerSource.currentStroke]). */
    class Stroke(val stroke: ErgStroke) : ErgEvent() { override val phoneNanos get() = stroke.phoneNanos }
    class CurveDropped(val info: CurveEvent.Dropped) : ErgEvent() { override val phoneNanos get() = info.phoneNanos }
    class Anomaly(val kind: ErgAnomaly, val detail: String, override val phoneNanos: Long) : ErgEvent()

    /** Gat in de data: de verbinding was weg van `fromNanos` tot `phoneNanos` (= toNanos). Halen en curves in dit gat ontbreken. */
    class Gap(val fromNanos: Long, override val phoneNanos: Long, val reason: String) : ErgEvent()
    class Note(override val phoneNanos: Long, val text: String) : ErgEvent()
    class Undecoded(val characteristic: Int, val reason: String, override val phoneNanos: Long) : ErgEvent()
}

interface ErgometerSource {
    val kind: ErgDeviceKind
    val state: StateFlow<ErgConnState>

    /** Kan na het ontdekken van de services veranderen (PM5 zonder krachtcurve-karakteristiek) en na de eerste berichten (FTMS: velden die echt binnenkomen). */
    val capabilities: StateFlow<ErgCapabilities>

    /** Geparste gebeurtenissen. Alleen wat na het verzamelen binnenkomt (geen replay): begin te verzamelen vóór [connect]. */
    val events: Flow<ErgEvent>

    /** ALLE ruwe berichten (alle karakteristieken, ook de uitgelezen firmware) met telefoontijd: de bron voor opnieuw rekenen. */
    val rawPackets: Flow<RawErgPacket>
    fun connect()
    fun disconnect()

    /** De lopende (nog niet afgegeven) haal, voor een live weergave; null bij FTMS. */
    fun currentStroke(): ErgStroke?
}

/** Gedeelde uitgangen van een bron: toestand, mogelijkheden en de twee stromen. Een bron roept `onPacket` aan voor elk ruw bericht. */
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

    /** Past de basismogelijkheden aan (bv. na het ontdekken van services). */
    fun updateCapabilityBase(f: (ErgCapabilities) -> ErgCapabilities) { capBase = f(capBase); refreshCaps() }

    fun onPacket(p: RawErgPacket) {
        _raw.tryEmit(p)
        for (e in processor.feed(p)) _events.tryEmit(e)
        refreshCaps()
    }

    fun emit(e: ErgEvent) { _events.tryEmit(e) }

    /** Geeft de lopende haal af en meldt onvolledige curves (verbinding weg, einde). */
    fun flush(nowNanos: Long) { for (e in processor.flush(nowNanos)) _events.tryEmit(e) }

    private fun refreshCaps() { val c = processor.capabilities(capBase); if (c != _caps.value) _caps.value = c }
}

/** Basis voor bronnen die een [ErgHub] gebruiken. */
abstract class HubSource(final override val kind: ErgDeviceKind) : ErgometerSource {
    protected val hub = ErgHub(kind)
    override val state get() = hub.state
    override val capabilities get() = hub.capabilities
    override val events get() = hub.events
    override val rawPackets get() = hub.rawPackets
    override fun currentStroke(): ErgStroke? = hub.processor.currentStroke()
}
