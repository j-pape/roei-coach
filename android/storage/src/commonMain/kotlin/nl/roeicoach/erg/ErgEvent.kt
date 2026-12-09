package nl.roeicoach.erg

import nl.roeicoach.core.erg.CurveEvent
import nl.roeicoach.core.erg.ErgAnomaly
import nl.roeicoach.core.erg.ErgSample
import nl.roeicoach.core.erg.ErgStroke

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
