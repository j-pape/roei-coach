// Ergometerlaag (stap A, docs/plan-ergometer.md): gemeenschappelijke typen voor Concept2 PM5 en WaterRower/FTMS. Alleen Kotlin: geen lab-tweeling
// (net als Trail.kt en CrewTrack.kt; zie docs/golden-data.md). Pure Kotlin, geen Android. Alles wat het apparaat niet levert is null; nooit verzinnen.
package nl.roeicoach.core.erg

/** Hoe de apparaatdata aan de video gekoppeld wordt: EXACT = PM5 (kracht-curve begint op een bekend tijdstip), PER_STROKE = alleen haalteller (FTMS). */
enum class ErgSyncMode { EXACT, PER_STROKE }

enum class ErgDeviceKind { PM5, FTMS_ROWER, DEMO_PM5, DEMO_WATERROWER }

/**
 * Wat een apparaat kan leveren. `forceCurve` voor de PM5 is "mogelijk": een PM5v1 of oude firmware heeft geen krachtcurve (de app controleert dat bij het verbinden);
 * `heartRate` idem (alleen met een gekoppelde band). `updateRateHz` is de typische meldingssnelheid van de status (PM5: standaard 500 ms, spec 0x0034; FTMS: gemeten op een WaterRower S4 Comms: berichten om de 1,0 tot 2,0 s, gemiddeld 1,16 s = ca. 0,85 Hz, december 2026, één toestel).
 */
data class ErgCapabilities(
    val forceCurve: Boolean,
    val strokeEvents: Boolean,
    val power: Boolean,
    val strokeRate: Boolean,
    val heartRate: Boolean,
    val splitPace: Boolean,
    val dragFactor: Boolean,
    val updateRateHz: Double,
    val syncMode: ErgSyncMode,
) {
    companion object {
        private val PM5 = ErgCapabilities(true, true, true, true, true, true, true, 2.0, ErgSyncMode.EXACT)
        private val FTMS = ErgCapabilities(false, true, true, true, true, true, false, 0.85, ErgSyncMode.PER_STROKE)
        fun of(kind: ErgDeviceKind): ErgCapabilities = when (kind) {
            ErgDeviceKind.PM5, ErgDeviceKind.DEMO_PM5 -> PM5
            ErgDeviceKind.FTMS_ROWER, ErgDeviceKind.DEMO_WATERROWER -> FTMS
        }
    }
}

/**
 * Een ruw Bluetooth-bericht. `characteristic` is de 16-bit id: bij de PM5 het deel `xxxx` van CE06xxxx-43E5-11E4-916C-0800200C9A66 (bv. 0x0035, 0x0080);
 * bij FTMS 0x2AD1 (Rower Data). `phoneNanos` = `SystemClock.elapsedRealtimeNanos()` bij ontvangst (de app levert die; de kern leest geen klok).
 */
class RawErgPacket(val characteristic: Int, val bytes: ByteArray, val phoneNanos: Long) {
    val phoneSec: Double get() = phoneNanos / 1e9
    override fun equals(other: Any?) = other is RawErgPacket && characteristic == other.characteristic && phoneNanos == other.phoneNanos && bytes.contentEquals(other.bytes)
    override fun hashCode() = (characteristic * 31 + phoneNanos.hashCode()) * 31 + bytes.contentHashCode()
    override fun toString() = "RawErgPacket(0x${characteristic.toString(16)}, ${bytes.size} bytes, t=$phoneNanos)"
}

/** Eenheid van de krachtpunten in de curve. ONZEKER welke de PM5 gebruikt: per haal gekozen tegen de piekkracht uit stroke data (0,1 lbf). */
enum class ForceUnit { LBF, DECI_LBF }

/** Uitkomst van de eenheidscontrole: `confident` = de verhouding curvemaximum / piekkracht paste duidelijk bij één eenheid; anders de laatst bekende (of standaard LBF). */
data class ForceUnitDecision(val unit: ForceUnit, val confident: Boolean, val ratioToPeak: Double?)

/** x-as van een krachtcurve: TIME = gelijke tijdstappen over de drive (klassiek, 0x003D); DISTANCE = gelijke handvatafstand per punt (nieuw formaat, ONZEKER). */
enum class ForceAxis { TIME, DISTANCE }

enum class ForceCurveFormat { CLASSIC_003D, NEW_0043_UNCERTAIN }

/**
 * Krachtcurve van één haal, in newton. `spacing`: bij DISTANCE de afstand tussen punten (m; ONZEKER, ca. 0,0296 m op Model B-D); bij TIME `null`, want de spec geeft
 * de tijdstap niet: aangenomen wordt dat de punten gelijkmatig over de drive liggen (ONZEKER, zie [xs]).
 */
data class ForceCurve(
    val forcesN: List<Double>,
    val xKind: ForceAxis,
    val spacing: Double?,
    val format: ForceCurveFormat,
    val unit: ForceUnitDecision,
) {
    val size: Int get() = forcesN.size
    val peakN: Double? get() = forcesN.maxOrNull()

    /** x-waarden: DISTANCE = i * spacing (m); TIME = gelijkmatig 0..`driveTimeSec` (s, aanname); zonder bekende `driveTimeSec` bij TIME een lege lijst. */
    fun xs(driveTimeSec: Double?): List<Double> = when (xKind) {
        ForceAxis.DISTANCE -> forcesN.indices.map { it * (spacing ?: 0.0) }
        ForceAxis.TIME -> if (driveTimeSec == null || forcesN.size < 2) emptyList() else forcesN.indices.map { it * driveTimeSec / (forcesN.size - 1) }
    }
}

/** Afwijkingen die de parsers melden zonder de data te veranderen. */
enum class ErgAnomaly {
    /** Haalteller sprong meer dan 1 vooruit (gemiste meldingen of halen). */
    COUNT_JUMP,
    COUNT_BACKWARD,
    /** Teller begon opnieuw (nieuwe training); geen fout, wel een markering. */
    COUNT_RESET,
    /** De teller loopt alleen consistent als de twee bytes omgewisseld worden (gemeld door één implementatie, spec zegt Lo/Hi). */
    COUNT_BYTE_ORDER_SUSPECT,
    /** Krachteenheid (lbf / 0,1 lbf) kon niet uit de piekkracht afgeleid worden. */
    CURVE_UNIT_UNSURE,
}

/**
 * Een ogenblikswaarde van het apparaat (status). Alles nullable: het apparaat levert het niet, of het is "geen waarde" (HR 255/0, pace 0/0xFFFF).
 * `deviceElapsedSec` is de tijd op het apparaat (PM5: 0,01 s; FTMS: hele seconden en onbetrouwbaar: nooit gebruiken voor synchronisatie).
 */
data class ErgSample(
    val phoneNanos: Long,
    val deviceElapsedSec: Double? = null,
    val distanceM: Double? = null,
    val speedMps: Double? = null,
    val strokeRateSpm: Double? = null,
    val avgStrokeRateSpm: Double? = null,
    val heartRate: Int? = null,
    val paceSec500: Double? = null,
    val avgPaceSec500: Double? = null,
    val powerW: Int? = null,
    val avgPowerW: Int? = null,
    val dragFactor: Int? = null,
    val strokeCount: Int? = null,
    /** PM5 stroke state (spec Appendix A, 0..4); FTMS: null. */
    val strokeState: Int? = null,
    val resistanceLevel: Int? = null,
    val energyKcal: Int? = null,
    val elapsedSec: Int? = null,
    val remainingSec: Int? = null,
    /** PM5 workout state (spec Appendix A: 1 = workout row, 10 = einde, 11 = terminate, 12 = gelogd); FTMS: null. */
    val workoutState: Int? = null,
)

/**
 * Eén haal. `phoneNanos` = ontvangst van het bericht dat de haal meldde (PM5: einde drive; FTMS: de eerste melding waarin de teller omhoog ging, dus tot één
 * meldinterval na de haal). `pmTimeSec` = PM5-tijd in dat bericht; `driveTimeSec` en de rest komen uit stroke data. Kracht in newton.
 */
data class ErgStroke(
    val phoneNanos: Long,
    val strokeCount: Int? = null,
    val pmTimeSec: Double? = null,
    val driveTimeSec: Double? = null,
    val recoveryTimeSec: Double? = null,
    val driveLengthM: Double? = null,
    val strokeDistanceM: Double? = null,
    val peakForceN: Double? = null,
    val avgForceN: Double? = null,
    val workJ: Double? = null,
    val powerW: Int? = null,
    val splitSec500: Double? = null,
    val spm: Double? = null,
    val heartRate: Int? = null,
    val dragFactor: Int? = null,
    val forceCurve: ForceCurve? = null,
    val anomalies: Set<ErgAnomaly> = emptySet(),
) {
    val phoneSec: Double get() = phoneNanos / 1e9

    /** Begin van de krachtcurve op de PM5-klok: einde drive min drivetijd (ONZEKER: veronderstelt dat `pmTimeSec` het einde van de drive is). */
    val curveStartPmSec: Double? get() = if (pmTimeSec != null && driveTimeSec != null) pmTimeSec - driveTimeSec else null
}

const val LBF_TO_N = 4.4482216

/** Little-endian leeshulpjes (beide protocollen zijn little-endian). */
internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
internal fun ByteArray.u16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)
internal fun ByteArray.u24(i: Int): Int = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16)
internal fun ByteArray.s16(i: Int): Int = u16(i).toShort().toInt()
