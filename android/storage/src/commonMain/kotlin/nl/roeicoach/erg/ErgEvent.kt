package nl.roeicoach.erg

import nl.roeicoach.core.erg.CurveEvent
import nl.roeicoach.core.erg.ErgAnomaly
import nl.roeicoach.core.erg.ErgSample
import nl.roeicoach.core.erg.ErgStroke

/** Events of a source, with the phone time (`elapsedRealtimeNanos`) of the message they come from. */
sealed class ErgEvent {
    abstract val phoneNanos: Long

    class Sample(val sample: ErgSample) : ErgEvent() { override val phoneNanos get() = sample.phoneNanos }

    /** A completed stroke (PM5: at the next stroke or at the end; for the current stroke: [ErgometerSource.currentStroke]). */
    class Stroke(val stroke: ErgStroke) : ErgEvent() { override val phoneNanos get() = stroke.phoneNanos }
    class CurveDropped(val info: CurveEvent.Dropped) : ErgEvent() { override val phoneNanos get() = info.phoneNanos }
    class Anomaly(val kind: ErgAnomaly, val detail: String, override val phoneNanos: Long) : ErgEvent()

    /** Gap in the data: the connection was gone from `fromNanos` to `phoneNanos` (= toNanos). Strokes and curves in this gap are missing. */
    class Gap(val fromNanos: Long, override val phoneNanos: Long, val reason: String) : ErgEvent()
    class Note(override val phoneNanos: Long, val text: String) : ErgEvent()
    class Undecoded(val characteristic: Int, val reason: String, override val phoneNanos: Long) : ErgEvent()
}
