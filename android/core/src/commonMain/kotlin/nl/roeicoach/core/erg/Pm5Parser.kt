// Concept2 PM5-parser (stap A): decodeert de Bluetooth-karakteristieken van de PM5 en bouwt er halen (ErgStroke) uit. Alleen Kotlin, geen lab-tweeling.
// Bron: "Concept2 PM Bluetooth Smart Communication Interface Definition", rev 1.30 (2022), tabel 3 (directe karakteristieken) en tabel 4 (multiplexed 0x0080).
// Alles little-endian, tijden in 0,01 s, afstand in 0,1 m, kracht in 0,1 lbf. ONZEKER (niet in rev 1.30) is gemarkeerd: het nieuwe krachtcurve-formaat (0x0043),
// de eenheid van de krachtpunten, de tijdstap van de punten en het exacte moment waarop de PM5 stroke data meldt.
package nl.roeicoach.core.erg

import kotlin.math.abs
import kotlin.math.ln

object Pm5 {
    const val BASE_UUID_SUFFIX = "-43E5-11E4-916C-0800200C9A66"

    /** Volledige UUID van een PM5-service of -karakteristiek: CE06xxxx-43E5-11E4-916C-0800200C9A66. */
    fun uuid(id: Int): String = "CE06" + id.toString(16).padStart(4, '0').uppercase() + BASE_UUID_SUFFIX

    const val ROWING_SERVICE = 0x0030
    const val FIRMWARE_REVISION = 0x0014
    const val GENERAL_STATUS = 0x0031
    const val ADDITIONAL_STATUS_1 = 0x0032
    const val ADDITIONAL_STATUS_2 = 0x0033
    const val SAMPLE_RATE = 0x0034
    const val STROKE_DATA = 0x0035
    const val ADDITIONAL_STROKE_DATA = 0x0036
    const val FORCE_CURVE = 0x003D

    /** ONZEKER: niet in rev 1.30. Eén open-sourcebron (pm5-force-logger) noemt 0x0043 voor het nieuwe krachtcurve-formaat (firmware .062, maart 2026). */
    const val FORCE_CURVE_NEW = 0x0043
    const val MULTIPLEXED = 0x0080
}

/** Firmwaretekst uit 0x0014 (20 bytes), bv. "8200-000468-459.037" -> versie 459, build 37. */
data class Pm5Firmware(val raw: String, val version: Int, val build: Int) {
    /** ONZEKER: het nieuwe krachtcurve-formaat zou vanaf build .062 bestaan. Het bestaan van karakteristiek 0x0043 is het betrouwbaarder teken. */
    val newForceCurvePossible: Boolean get() = build >= 62

    companion object {
        private val re = Regex("""(\d+)\.(\d+)\s*$""")
        fun parse(bytes: ByteArray): Pm5Firmware? {
            // US-ASCII: ongeldige bytes worden U+FFFD, zoals bij de JVM-decoder
            val text = CharArray(bytes.size) { i -> val b = bytes[i].toInt(); if (b in 0..127) b.toChar() else '\uFFFD' }.concatToString().trim { it == '\u0000' || it.isWhitespace() }
            val m = re.find(text) ?: return null
            return Pm5Firmware(text, m.groupValues[1].toIntOrNull() ?: return null, m.groupValues[2].toIntOrNull() ?: return null)
        }
    }
}

/** Welke krachtcurve-karakteristieken je in deze volgorde probeert te abonneren: 0x0043 (nieuw) als aanwezig, anders 0x003D. Zonder lijst: afhankelijk van de firmware. */
object Pm5CurveChoice {
    fun candidates(available: Set<Int>?, firmware: Pm5Firmware?): List<Int> {
        if (available != null) return listOf(Pm5.FORCE_CURVE_NEW, Pm5.FORCE_CURVE).filter { it in available }
        return if (firmware?.newForceCurvePossible == true) listOf(Pm5.FORCE_CURVE_NEW, Pm5.FORCE_CURVE) else listOf(Pm5.FORCE_CURVE)
    }
}

sealed class Pm5Message {
    /** 0x0031 (19 bytes). `dragFactor` null bij 0. */
    data class General(
        val elapsedSec: Double, val distanceM: Double, val workoutType: Int, val intervalType: Int, val workoutState: Int, val rowingState: Int,
        val strokeState: Int, val totalWorkDistanceM: Int, val workoutDurationRaw: Int, val durationType: Int, val dragFactor: Int?,
    ) : Pm5Message()

    /** 0x0032 (direct 17 bytes; multiplexed 19 bytes, daar komt `avgPowerW` bij). Hartslag 255 of 0 en pace 0 zijn null. */
    data class Additional1(
        val elapsedSec: Double, val speedMps: Double, val strokeRateSpm: Int?, val heartRate: Int?, val paceSec500: Double?, val avgPaceSec500: Double?,
        val restDistanceM: Int, val restTimeSec: Double, val avgPowerW: Int?, val machineType: Int,
    ) : Pm5Message()

    /** 0x0033 (direct 20 bytes met `avgPowerW`; multiplexed 18 bytes zonder). */
    data class Additional2(
        val elapsedSec: Double, val intervalCount: Int, val avgPowerW: Int?, val totalCalories: Int, val splitAvgPaceSec: Double?, val splitAvgPowerW: Int,
        val splitAvgCaloriesPerHour: Int, val lastSplitTimeSec: Double, val lastSplitDistanceM: Int,
    ) : Pm5Message()

    /** 0x0035 (direct 20 bytes met `workJ`; multiplexed 18 bytes zonder, daar zit de arbeid in 0x0036). Krachten ruw in 0,1 lbf. */
    data class StrokeData(
        val elapsedSec: Double, val distanceM: Double, val driveLengthM: Double, val driveTimeSec: Double, val recoveryTimeSec: Double, val strokeDistanceM: Double,
        val peakForceRaw: Int, val avgForceRaw: Int, val workJ: Double?, val strokeCount: Int,
    ) : Pm5Message()

    /** 0x0036 (direct 15 bytes; multiplexed 17 bytes met `workJ`). */
    data class AdditionalStroke(
        val elapsedSec: Double, val powerW: Int, val caloriesPerHour: Int, val strokeCount: Int, val projectedWorkTimeSec: Int, val projectedWorkDistanceM: Int, val workJ: Double?,
    ) : Pm5Message()

    /**
     * Eén bericht van een krachtcurve (0x003D, of 0x0043 ONZEKER). Byte 0: hoog nibble = totaal aantal berichten voor deze curve, laag nibble = aantal 16-bit punten in dit
     * bericht; byte 1 = volgnummer; daarna de punten als u16 little-endian (LS dan MS). Punten ruw (eenheid: zie [ForceUnit]).
     */
    data class ForceCurvePacket(val characteristic: Int, val totalPackets: Int, val sequence: Int, val points: List<Int>) : Pm5Message()

    data class Firmware(val info: Pm5Firmware?) : Pm5Message()
    data class Unparsed(val characteristic: Int, val reason: String) : Pm5Message()
}

object Pm5Parser {
    private fun hr(v: Int): Int? = if (v == 255 || v == 0) null else v
    private fun pace(v: Int): Double? = if (v == 0 || v == 0xFFFF) null else v / 100.0
    private fun short(id: Int, have: Int, need: Int) = Pm5Message.Unparsed(id, "te kort: $have bytes, minimaal $need")

    /** Decodeert een ruw bericht (ook 0x0080). Onbekende of te korte berichten geven [Pm5Message.Unparsed], nooit een uitzondering. */
    fun decode(p: RawErgPacket): Pm5Message = decode(p.characteristic, p.bytes)

    fun decode(characteristic: Int, b: ByteArray): Pm5Message = when (characteristic) {
        Pm5.MULTIPLEXED -> decodeMultiplexed(b)
        Pm5.FIRMWARE_REVISION -> Pm5Message.Firmware(Pm5Firmware.parse(b))
        Pm5.FORCE_CURVE, Pm5.FORCE_CURVE_NEW -> decodeCurve(characteristic, b)
        Pm5.GENERAL_STATUS, Pm5.ADDITIONAL_STATUS_1, Pm5.ADDITIONAL_STATUS_2, Pm5.STROKE_DATA, Pm5.ADDITIONAL_STROKE_DATA -> decodePayload(characteristic, b, false)
        else -> Pm5Message.Unparsed(characteristic, "niet ondersteund")
    }

    /**
     * 0x0080: byte 0 = id van de gemultiplexte karakteristiek (tabel 4: "the first byte identifies the payload", totale lengte N+1), daarna een payload die van de
     * directe karakteristiek verschilt (0x0032 +avg power, 0x0033 -avg power, 0x0035 -arbeid, 0x0036 +arbeid). De krachtcurve (0x003D) staat NIET in de lijst van
     * multiplexed ids (0x31..0x3C). Let op: de inleiding van de spec zegt "last byte", tabel 4 en de tekst bij 0x0080 "first byte"; hier is de tabel gevolgd (ONZEKER).
     */
    private fun decodeMultiplexed(b: ByteArray): Pm5Message {
        if (b.isEmpty()) return Pm5Message.Unparsed(Pm5.MULTIPLEXED, "leeg")
        val id = b.u8(0)
        val payload = b.copyOfRange(1, b.size)
        return when (id) {
            Pm5.GENERAL_STATUS, Pm5.ADDITIONAL_STATUS_1, Pm5.ADDITIONAL_STATUS_2, Pm5.STROKE_DATA, Pm5.ADDITIONAL_STROKE_DATA -> decodePayload(id, payload, true)
            Pm5.FORCE_CURVE -> Pm5Message.Unparsed(id, "krachtcurve wordt volgens rev 1.30 niet gemultiplexed")
            else -> Pm5Message.Unparsed(id, "multiplexed id niet nodig")
        }
    }

    private fun decodePayload(id: Int, p: ByteArray, mux: Boolean): Pm5Message {
        fun t(i: Int) = p.u24(i) / 100.0
        return when (id) {
            Pm5.GENERAL_STATUS -> {
                if (p.size < 19) return short(id, p.size, 19)
                Pm5Message.General(
                    t(0), p.u24(3) / 10.0, p.u8(6), p.u8(7), p.u8(8), p.u8(9), p.u8(10), p.u24(11), p.u24(14), p.u8(17), p.u8(18).takeIf { it != 0 },
                )
            }
            Pm5.ADDITIONAL_STATUS_1 -> {
                val need = if (mux) 19 else 17
                if (p.size < need) return short(id, p.size, need)
                Pm5Message.Additional1(
                    t(0), p.u16(3) / 1000.0, p.u8(5).takeIf { it != 0 }, hr(p.u8(6)), pace(p.u16(7)), pace(p.u16(9)), p.u16(11), t(13),
                    if (mux) p.u16(16) else null, p.u8(if (mux) 18 else 16),
                )
            }
            Pm5.ADDITIONAL_STATUS_2 -> {
                val need = if (mux) 18 else 20
                if (p.size < need) return short(id, p.size, need)
                // direct: .. count(3) avgPower(4,5) cals(6,7) pace(8,9) power(10,11) cals/h(12,13) splitTime(14..16) splitDist(17..19); mux: zonder avgPower, alles 2 bytes eerder
                val d = if (mux) 0 else 2
                Pm5Message.Additional2(
                    t(0), p.u8(3), if (mux) null else p.u16(4), p.u16(4 + d), pace(p.u16(6 + d)), p.u16(8 + d), p.u16(10 + d), p.u24(12 + d) / 10.0, p.u24(15 + d),
                )
            }
            Pm5.STROKE_DATA -> {
                val need = if (mux) 18 else 20
                if (p.size < need) return short(id, p.size, need)
                Pm5Message.StrokeData(
                    t(0), p.u24(3) / 10.0, p.u8(6) / 100.0, p.u8(7) / 100.0, p.u16(8) / 100.0, p.u16(10) / 100.0, p.u16(12), p.u16(14),
                    if (mux) null else p.u16(16) / 10.0, p.u16(if (mux) 16 else 18),
                )
            }
            Pm5.ADDITIONAL_STROKE_DATA -> {
                val need = if (mux) 17 else 15
                if (p.size < need) return short(id, p.size, need)
                Pm5Message.AdditionalStroke(t(0), p.u16(3), p.u16(5), p.u16(7), p.u24(9), p.u24(12), if (mux) p.u16(15) / 10.0 else null)
            }
            else -> Pm5Message.Unparsed(id, "niet ondersteund")
        }
    }

    private fun decodeCurve(id: Int, b: ByteArray): Pm5Message {
        if (b.size < 2) return short(id, b.size, 2)
        val total = b.u8(0) ushr 4
        val n = b.u8(0) and 0x0F
        if (b.size < 2 + 2 * n) return Pm5Message.Unparsed(id, "krachtcurve-bericht ${b.size} bytes, verwacht ${2 + 2 * n}")
        return Pm5Message.ForceCurvePacket(id, total, b.u8(1), List(n) { b.u16(2 + 2 * it) })
    }
}

/** Een compleet samengestelde curve, nog in ruwe punten. */
class RawCurve(val characteristic: Int, val points: List<Int>, val firstPhoneNanos: Long, val lastPhoneNanos: Long, val packets: Int)

enum class CurveDropReason { MISSING_PACKETS, STALE, MALFORMED }

sealed class CurveEvent {
    class Complete(val curve: RawCurve) : CurveEvent()
    class Dropped(val characteristic: Int, val reason: CurveDropReason, val expectedPackets: Int, val receivedSequences: List<Int>, val phoneNanos: Long) : CurveEvent()
}

/**
 * Zet de berichten van één krachtcurve weer in elkaar. De volgnummers zijn niet vast als beginnend bij 0 of 1 gedocumenteerd: een curve is compleet als
 * het aantal verschillende volgnummers gelijk is aan het totaal en ze aaneensluiten. Volgorde van aankomst maakt niet uit. Een onvolledige curve wordt
 * weggegooid (en gemeld) zodra een nieuwe curve begint (zelfde volgnummer nogmaals, ander totaal, of te lange pauze) of bij `expire`/`flush`.
 */
class ForceCurveAssembler(val characteristic: Int, private val maxGapNanos: Long = 1_500_000_000L) {
    private var total = 0
    private val parts = HashMap<Int, List<Int>>() // geen TreeMap in common: waar de volgorde telt, sorteren we op sleutel
    private var firstNanos = 0L
    private var lastNanos = 0L

    val hasPending: Boolean get() = parts.isNotEmpty()

    fun accept(totalPackets: Int, sequence: Int, points: List<Int>, phoneNanos: Long): List<CurveEvent> {
        val out = ArrayList<CurveEvent>()
        if (parts.isNotEmpty()) {
            val stale = phoneNanos - lastNanos > maxGapNanos
            if (stale || sequence in parts || totalPackets != total) out += drop(if (stale) CurveDropReason.STALE else CurveDropReason.MISSING_PACKETS, phoneNanos)
        }
        if (totalPackets == 0) {
            out += CurveEvent.Dropped(characteristic, CurveDropReason.MALFORMED, 0, listOf(sequence), phoneNanos)
            return out
        }
        if (parts.isEmpty()) { total = totalPackets; firstNanos = phoneNanos }
        parts[sequence] = points
        lastNanos = phoneNanos
        if (parts.size == total) {
            if (parts.keys.max() - parts.keys.min() == total - 1) {
                out += CurveEvent.Complete(RawCurve(characteristic, parts.entries.sortedBy { it.key }.flatMap { it.value }, firstNanos, lastNanos, total))
                parts.clear()
            } else out += drop(CurveDropReason.MALFORMED, phoneNanos)
        } else if (parts.size > total) out += drop(CurveDropReason.MALFORMED, phoneNanos)
        return out
    }

    /** Gooit een onvolledige curve weg als het laatste bericht te lang geleden is. */
    fun expire(nowNanos: Long): List<CurveEvent> =
        if (parts.isNotEmpty() && nowNanos - lastNanos > maxGapNanos) listOf(drop(CurveDropReason.STALE, nowNanos)) else emptyList()

    fun flush(nowNanos: Long): List<CurveEvent> = if (parts.isNotEmpty()) listOf(drop(CurveDropReason.MISSING_PACKETS, nowNanos)) else emptyList()

    private fun drop(reason: CurveDropReason, now: Long): CurveEvent {
        val e = CurveEvent.Dropped(characteristic, reason, total, parts.keys.sorted(), now)
        parts.clear()
        return e
    }
}

/**
 * Controle op de haalteller (u16): +1 is normaal, gelijk blijft dezelfde haal. Een sprong, achteruit of een omgewisselde byte-volgorde (waarbij de teller wel
 * consistent is als je de bytes omwisselt: één implementatie meldt dat de PM5 MSB/LSB verwisselt, de spec zegt Lo/Hi) wordt als afwijking gemeld.
 * Er wordt niets aangepast. Het wisselt 16-bit over: 65535 -> 0 is +1.
 */
class StrokeCountCheck {
    private var last: Int? = null

    /** Aantal keer dat de omgewisselde lezing beter paste dan de gewone. */
    var swappedHits = 0
        private set

    fun check(count: Int): ErgAnomaly? {
        val prev = last
        last = count
        if (prev == null) return null
        var d = count - prev
        if (d < 0 && prev >= 0xFF00 && count < 0x100) d += 0x10000
        if (d == 0 || d == 1) return null
        val sd = swap(count) - swap(prev)
        if (count != swap(count) && (sd == 0 || sd == 1)) { swappedHits++; return ErgAnomaly.COUNT_BYTE_ORDER_SUSPECT }
        return when {
            d > 1 -> ErgAnomaly.COUNT_JUMP
            count <= 1 -> ErgAnomaly.COUNT_RESET
            else -> ErgAnomaly.COUNT_BACKWARD
        }
    }

    companion object {
        fun swap(v: Int) = ((v and 0xFF) shl 8) or ((v ushr 8) and 0xFF)
    }
}

enum class CountByteOrder { SPEC_LO_HI, SWAPPED }

sealed class Pm5Event {
    class Sample(val sample: ErgSample) : Pm5Event()
    class Stroke(val stroke: ErgStroke) : Pm5Event()
    class CurveDropped(val info: CurveEvent.Dropped) : Pm5Event()
    class Anomaly(val kind: ErgAnomaly, val detail: String, val phoneNanos: Long) : Pm5Event()
    class Undecoded(val characteristic: Int, val reason: String, val phoneNanos: Long) : Pm5Event()
}

/**
 * Stroke-assembler voor de PM5: leest ruwe berichten (direct en 0x0080) en levert samples, halen en meldingen. Deterministisch; de klok komt uit de berichten.
 *
 * Halen: de PM5 meldt stroke data (0x0035) aan het einde van de drive en nogmaals aan het einde van de recovery (aanname, ONZEKER; de tijden en `strokeCount`
 * in beide berichten kunnen verschillen). Een haal wordt dus per haalteller opgebouwd: het eerste bericht met een nieuw getal start de haal (`phoneNanos` en
 * `pmTimeSec` van dat bericht), latere berichten met hetzelfde getal vullen aan (recovery, afstand). De haal wordt afgegeven zodra een nieuw getal verschijnt
 * of bij [flush]; [currentStroke] geeft de lopende haal voor een live weergave. 0x0036 (vermogen, arbeid) en de krachtcurve (geen teller erin!) worden aan de lopende
 * haal gekoppeld; een curve die vóór zijn stroke data aankomt, wacht op de volgende haal. Nieuw formaat (0x0043) gaat voor op 0x003D als beide komen.
 */
class Pm5Assembler(
    private val countByteOrder: CountByteOrder = CountByteOrder.SPEC_LO_HI,
    private val maxCurveDelayNanos: Long = 5_000_000_000L,
    curveGapNanos: Long = 1_500_000_000L,
) {
    private class Pending(val count: Int, val pmTime: Double, val phoneNanos: Long, val spm: Double?, val hr: Int?, val pace: Double?, val drag: Int?) {
        val anomalies = LinkedHashSet<ErgAnomaly>()
        var driveTime = 0.0
        var recovery = 0.0
        var driveLength = 0.0
        var strokeDistance = 0.0
        var peakRaw = 0
        var avgRaw = 0
        var workJ: Double? = null
        var power: Int? = null
        var curve: RawCurve? = null
    }

    private val curves = mapOf(Pm5.FORCE_CURVE to ForceCurveAssembler(Pm5.FORCE_CURVE, curveGapNanos), Pm5.FORCE_CURVE_NEW to ForceCurveAssembler(Pm5.FORCE_CURVE_NEW, curveGapNanos))
    private val countCheck = StrokeCountCheck()
    private val additional = LinkedHashMap<Int, Pm5Message.AdditionalStroke>()
    private var pending: Pending? = null
    private var held: RawCurve? = null
    private var lastUnit: ForceUnit? = null
    private var spm: Double? = null
    private var hr: Int? = null
    private var pace: Double? = null
    private var drag: Int? = null

    var firmware: Pm5Firmware? = null
        private set

    /** Heeft een curve in het nieuwe formaat (0x0043) gestuurd: dan worden klassieke curves genegeerd. */
    var newFormatSeen = false
        private set

    /** Aantal keren dat de haalteller beter paste met omgewisselde bytes (>= 3 is een sterk teken; zet dan `countByteOrder = SWAPPED`). */
    val swappedCountHits: Int get() = countCheck.swappedHits

    fun accept(p: RawErgPacket): List<Pm5Event> {
        val out = ArrayList<Pm5Event>()
        for (c in curves.values) for (e in c.expire(p.phoneNanos)) if (e is CurveEvent.Dropped) out += Pm5Event.CurveDropped(e)
        when (val m = Pm5Parser.decode(p)) {
            is Pm5Message.General -> {
                drag = m.dragFactor
                out += Pm5Event.Sample(ErgSample(p.phoneNanos, deviceElapsedSec = m.elapsedSec, distanceM = m.distanceM, dragFactor = m.dragFactor, strokeState = m.strokeState, workoutState = m.workoutState))
            }
            is Pm5Message.Additional1 -> {
                spm = m.strokeRateSpm?.toDouble(); hr = m.heartRate; pace = m.paceSec500
                out += Pm5Event.Sample(
                    ErgSample(p.phoneNanos, deviceElapsedSec = m.elapsedSec, speedMps = m.speedMps, strokeRateSpm = spm, heartRate = hr, paceSec500 = m.paceSec500, avgPaceSec500 = m.avgPaceSec500, avgPowerW = m.avgPowerW),
                )
            }
            is Pm5Message.Additional2 -> out += Pm5Event.Sample(ErgSample(p.phoneNanos, deviceElapsedSec = m.elapsedSec, avgPowerW = m.avgPowerW))
            is Pm5Message.StrokeData -> onStroke(m, p, out)
            is Pm5Message.AdditionalStroke -> onAdditional(m, p, out)
            is Pm5Message.ForceCurvePacket -> {
                val a = curves.getValue(m.characteristic)
                for (e in a.accept(m.totalPackets, m.sequence, m.points, p.phoneNanos)) when (e) {
                    is CurveEvent.Dropped -> out += Pm5Event.CurveDropped(e)
                    is CurveEvent.Complete -> onCurve(e.curve)
                }
            }
            is Pm5Message.Firmware -> firmware = m.info
            is Pm5Message.Unparsed -> out += Pm5Event.Undecoded(m.characteristic, m.reason, p.phoneNanos)
        }
        return out
    }

    /** Geeft de lopende haal af en meldt onvolledige curves (einde van de opname). */
    fun flush(nowNanos: Long): List<Pm5Event> {
        val out = ArrayList<Pm5Event>()
        for (c in curves.values) for (e in c.flush(nowNanos)) if (e is CurveEvent.Dropped) out += Pm5Event.CurveDropped(e)
        pending?.let { out += Pm5Event.Stroke(build(it, true)) }
        pending = null
        return out
    }

    /** De lopende (nog niet afgegeven) haal, voor een live weergave. */
    fun currentStroke(): ErgStroke? = pending?.let { build(it, false) }

    private fun countOf(raw: Int) = if (countByteOrder == CountByteOrder.SWAPPED) StrokeCountCheck.swap(raw) else raw

    private fun onStroke(m: Pm5Message.StrokeData, p: RawErgPacket, out: MutableList<Pm5Event>) {
        val c = countOf(m.strokeCount)
        // vóór de eerste haal meldt de PM5 nullen: geen haal
        if (c == 0 && m.driveTimeSec == 0.0 && m.peakForceRaw == 0) return
        var pend = pending
        if (pend == null || pend.count != c) {
            val anomaly = countCheck.check(c)
            if (pend != null) out += Pm5Event.Stroke(build(pend, true))
            pend = Pending(c, m.elapsedSec, p.phoneNanos, spm, hr, pace, drag)
            if (anomaly != null) {
                pend.anomalies += anomaly
                out += Pm5Event.Anomaly(anomaly, "haalteller $c na ${lastCount ?: "?"}", p.phoneNanos)
            }
            lastCount = c
            pending = pend
            additional[c]?.let { applyAdditional(pend, it) }
            held?.let { h -> held = null; onCurve(h) }
        }
        pend.driveTime = m.driveTimeSec
        pend.recovery = m.recoveryTimeSec
        pend.driveLength = m.driveLengthM
        pend.strokeDistance = m.strokeDistanceM
        pend.peakRaw = m.peakForceRaw
        pend.avgRaw = m.avgForceRaw
        m.workJ?.let { pend.workJ = it }
    }

    private var lastCount: Int? = null

    private fun applyAdditional(pend: Pending, a: Pm5Message.AdditionalStroke) {
        pend.power = a.powerW
        a.workJ?.let { pend.workJ = it }
    }

    private fun onAdditional(m: Pm5Message.AdditionalStroke, p: RawErgPacket, out: MutableList<Pm5Event>) {
        val c = countOf(m.strokeCount)
        additional[c] = m
        while (additional.size > 4) additional.remove(additional.keys.first())
        pending?.takeIf { it.count == c }?.let { applyAdditional(it, m) }
        out += Pm5Event.Sample(ErgSample(p.phoneNanos, deviceElapsedSec = m.elapsedSec, powerW = m.powerW, strokeCount = c))
    }

    private fun onCurve(raw: RawCurve) {
        if (raw.points.isEmpty()) return
        if (raw.characteristic == Pm5.FORCE_CURVE_NEW) newFormatSeen = true
        val pend = pending
        if (pend == null || raw.lastPhoneNanos - pend.phoneNanos > maxCurveDelayNanos) { held = raw; return }
        val cur = pend.curve
        when {
            cur == null -> pend.curve = raw
            cur.characteristic == raw.characteristic -> held = raw
            raw.characteristic == Pm5.FORCE_CURVE_NEW -> pend.curve = raw
            // klassiek bericht naast een nieuwe curve: negeren
        }
    }

    private fun build(p: Pending, commit: Boolean): ErgStroke {
        val anomalies = LinkedHashSet(p.anomalies)
        val curve = p.curve?.let { toCurve(it, p.peakRaw, commit) }
        if (curve != null && !curve.unit.confident) anomalies += ErgAnomaly.CURVE_UNIT_UNSURE
        return ErgStroke(
            phoneNanos = p.phoneNanos, strokeCount = p.count, pmTimeSec = p.pmTime, driveTimeSec = p.driveTime, recoveryTimeSec = p.recovery, driveLengthM = p.driveLength,
            strokeDistanceM = p.strokeDistance, peakForceN = p.peakRaw * 0.1 * LBF_TO_N, avgForceN = p.avgRaw * 0.1 * LBF_TO_N, workJ = p.workJ, powerW = p.power,
            splitSec500 = p.pace, spm = p.spm, heartRate = p.hr, dragFactor = p.drag, forceCurve = curve, anomalies = anomalies,
        )
    }

    private fun toCurve(raw: RawCurve, peakRaw: Int, commit: Boolean): ForceCurve {
        val decision = ForceUnitCheck.decide(raw.points.max(), peakRaw, lastUnit)
        if (commit && decision.confident) lastUnit = decision.unit
        val k = if (decision.unit == ForceUnit.LBF) LBF_TO_N else 0.1 * LBF_TO_N
        val newFmt = raw.characteristic == Pm5.FORCE_CURVE_NEW
        return ForceCurve(
            forcesN = raw.points.map { it * k },
            xKind = if (newFmt) ForceAxis.DISTANCE else ForceAxis.TIME,
            spacing = if (newFmt) NEW_CURVE_SPACING_M else null,
            format = if (newFmt) ForceCurveFormat.NEW_0043_UNCERTAIN else ForceCurveFormat.CLASSIC_003D,
            unit = decision,
        )
    }

    companion object {
        /** ONZEKER (één bron): ca. 2,96 cm handvatafstand per punt op Model B-D. */
        const val NEW_CURVE_SPACING_M = 0.0296
    }
}

/**
 * Kiest per haal de eenheid van de krachtpunten: ONZEKER of de curve in lbf of in 0,1 lbf komt. Stroke data geeft de piekkracht in 0,1 lbf. Het curvemaximum
 * hoort bij dezelfde piek: verhouding ca. 0,1 (curve in lbf) of ca. 1 (curve in 0,1 lbf). De eenheid met de kleinste log-afstand wint; zekerheid als die
 * binnen een factor 1,8 ligt. Anders: de laatst zekere eenheid, of lbf.
 */
object ForceUnitCheck {
    fun decide(curveMaxRaw: Int, peakRaw: Int, last: ForceUnit?): ForceUnitDecision {
        if (curveMaxRaw <= 0 || peakRaw <= 0) return ForceUnitDecision(last ?: ForceUnit.LBF, false, null)
        val ratio = curveMaxRaw.toDouble() / peakRaw
        val dLbf = abs(ln(ratio / 0.1))
        val dDeci = abs(ln(ratio))
        val unit = if (dLbf <= dDeci) ForceUnit.LBF else ForceUnit.DECI_LBF
        val confident = minOf(dLbf, dDeci) <= ln(1.8)
        return ForceUnitDecision(if (confident) unit else last ?: unit, confident, ratio)
    }
}
