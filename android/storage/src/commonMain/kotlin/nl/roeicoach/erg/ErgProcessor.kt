package nl.roeicoach.erg

import nl.roeicoach.core.erg.Ftms
import nl.roeicoach.core.erg.FtmsEvent
import nl.roeicoach.core.erg.FtmsRowerSession
import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.Pm5Assembler
import nl.roeicoach.core.erg.Pm5Event
import nl.roeicoach.core.erg.RawErgPacket

/**
 * Zet ruwe berichten om in [ErgEvent]s met de parsers uit :core en houdt bij welke velden werkelijk binnenkomen (voor de mogelijkheden). Puur: geen Android, geen klok.
 * PM5 (en demo): [Pm5Assembler]; FTMS (en demo): [FtmsRowerSession].
 */
class ErgProcessor(val kind: ErgDeviceKind) {
    private val pm5 = if (kind == ErgDeviceKind.PM5 || kind == ErgDeviceKind.DEMO_PM5) Pm5Assembler() else null
    private val ftms = if (pm5 == null) FtmsRowerSession() else null

    private var samples = 0
    private var seenPower = false
    private var seenSpm = false
    private var seenPace = false
    private var seenHr = false
    private var seenCount = false
    private var seenDrag = false

    val firmware: String? get() = pm5?.firmware?.raw

    fun feed(p: RawErgPacket): List<ErgEvent> {
        if (pm5 != null) return pm5.accept(p).map(::map)
        return ftms!!.accept(p).map(::map)
    }

    fun flush(nowNanos: Long): List<ErgEvent> = if (pm5 != null) pm5.flush(nowNanos).map(::map) else ftms!!.flush().map(::map)

    fun currentStroke(): ErgStroke? = pm5?.currentStroke()

    private fun map(e: Pm5Event): ErgEvent = when (e) {
        is Pm5Event.Sample -> { observe(e.sample); ErgEvent.Sample(e.sample) }
        is Pm5Event.Stroke -> ErgEvent.Stroke(e.stroke)
        is Pm5Event.CurveDropped -> ErgEvent.CurveDropped(e.info)
        is Pm5Event.Anomaly -> ErgEvent.Anomaly(e.kind, e.detail, e.phoneNanos)
        is Pm5Event.Undecoded -> ErgEvent.Undecoded(e.characteristic, e.reason, e.phoneNanos)
    }

    private fun map(e: FtmsEvent): ErgEvent = when (e) {
        is FtmsEvent.Sample -> { observe(e.sample); ErgEvent.Sample(e.sample) }
        is FtmsEvent.Stroke -> ErgEvent.Stroke(e.stroke)
        is FtmsEvent.Anomaly -> ErgEvent.Anomaly(e.kind, e.detail, e.phoneNanos)
        is FtmsEvent.Undecoded -> ErgEvent.Undecoded(Ftms.ROWER_DATA, e.reason, e.phoneNanos)
    }

    private fun observe(s: nl.roeicoach.core.erg.ErgSample) {
        samples++
        if (s.powerW != null) seenPower = true
        if (s.strokeRateSpm != null) seenSpm = true
        if (s.paceSec500 != null) seenPace = true
        if (s.heartRate != null) seenHr = true
        if (s.strokeCount != null) seenCount = true
        if (s.dragFactor != null) seenDrag = true
    }

    /**
     * Mogelijkheden gegeven de basis (uit de service-ontdekking) en wat tot nu toe werkelijk binnenkwam. FTMS: pas na het eerste bericht een veld uit als het niet kwam
     * (vermogen, tempo, pace, hartslag, haalteller). PM5: hartslag alleen als er een geldige waarde kwam (255 = geen band) en dragfactor alleen als die kwam.
     */
    fun capabilities(base: ErgCapabilities): ErgCapabilities {
        if (samples == 0) return base
        return if (pm5 == null) base.copy(power = seenPower, strokeRate = seenSpm, splitPace = seenPace, heartRate = seenHr, strokeEvents = seenCount)
        else base.copy(heartRate = seenHr, dragFactor = seenDrag || base.dragFactor && samples < 4)
    }
}
