// Correspondeert met lab/src/analysis/types.ts
// Rekenkern: pure Kotlin/JVM, geen Android- of MediaPipe-afhankelijkheden. Parameters zijn in Kotlin altijd volledig
// (de TS-functie `withDefaults` voor oude exportbestanden hoort bij het inlezen van JSON, niet bij de kern).
package nl.roeicoach.core

/** Eén landmark: x,y genormaliseerd 0..1 (x naar rechts, y naar beneden), z, zichtbaarheid. */
data class Landmark(val x: Double, val y: Double, val z: Double, val v: Double)

/** 33 landmarks van MediaPipe Pose. */
typealias Pose = List<Landmark>

/** Eén persoon in één frame: ruwe en gladgestreken landmarks. */
class PersonFrame(val raw: Pose, val smoothed: Pose)

/** Uitsnede per persoon-slot (`personIndex` = index in `persons`). */
data class PersonRoi(val personIndex: Int, val roi: Roi)

/** Bootverplaatsing uit het romp-volgen (translatie t.o.v. het eerste frame, volledig-frame-pixels, ruw). Zie hull.ts. */
data class BoatSample(
    val tx: Double,
    val ty: Double,
    /** false = geen betrouwbare meting (waarde = doorgeschoven schatting). */
    val ok: Boolean,
    val inliers: Int,
)

/** Eén geanalyseerd frame. `persons` is leeg als er geen persoon is gevonden. */
class Frame(
    /** Index op het analyseraster: nominale tijd = index / fps. */
    val index: Int,
    /** Werkelijke mediatijd van het getoonde videoframe. */
    val timeSec: Double,
    val persons: List<PersonFrame>,
    val rois: List<PersonRoi>? = null,
    /** Ruwe bootverplaatsing van het romp-volgen; null als dat niet draaide. */
    val boat: BoatSample? = null,
    /** Ruwe bootverplaatsing van het getikte bootpunt (voetenbord of boeg); null zonder tik. */
    val tap: BoatSample? = null,
)

/** Ruwe invoer van de pose-detector voor één frame (nog zonder smoothing). */
class RawFrame(
    val index: Int,
    val timeSec: Double,
    val persons: List<Pose>,
    val rois: List<PersonRoi>? = null,
    val boat: BoatSample? = null,
    val tap: BoatSample? = null,
)

enum class Side(val id: String) {
    Left("left"), Right("right");

    companion object {
        fun of(id: String): Side = entries.first { it.id == id }
    }
}

/** +1 = voeten naar rechts (+x), -1 = naar links. */
typealias Direction = Int

data class OneEuroParams(
    /** Minimale cutoff-frequentie in Hz. Lager = gladder, meer vertraging. */
    val minCutoffHz: Double,
    /** Snelheidscoëfficiënt. Hoger = minder vertraging bij snelle bewegingen. */
    val beta: Double,
    /** Cutoff in Hz voor het filteren van de afgeleide. */
    val dCutoffHz: Double,
    /** Opgenomen video: vooruit én achteruit filteren en middelen (zero-phase). Live: uit (causaal). */
    val twoPass: Boolean = false,
)

data class SignalParams(
    /** Punten onder deze zichtbaarheid worden als ontbrekend (null) behandeld. */
    val minVisibility: Double,
    /** null = 'auto': de zijde met de hoogste gemiddelde zichtbaarheid. */
    val side: Side?,
)

enum class LegModelKind(val id: String) { Detected("detected"), Constrained("constrained") }
enum class StrokeMethod(val id: String) { Hand("hand"), Cycle("cycle") }

/** Parameters van de haaldetectie op basis van heup- en kniehoek (methode 'cycle'). */
data class CycleParams(
    val smoothingSigmaSec: Double,
    val periodWindowSec: Double,
    val periodHopSec: Double,
    val minSpm: Double,
    val maxSpm: Double,
    val minAutocorr: Double,
    val hipWeight: Double,
    val kneeWeight: Double,
    val spacingTolerance: Double,
    val minProminence: Double,
    val maxMissedBeats: Int,
    val catchOffsetSec: Double,
    val wristJumpTorsos: Double,
    val wristBelowKneeTorsos: Double,
    val legModel: LegModelKind,
    val finishWindowStart: Double,
    val finishWindowEnd: Double,
)

data class StrokeParams(
    val method: StrokeMethod,
    val cycle: CycleParams,
    val smoothingSigmaSec: Double,
    val prominenceFraction: Double,
    val minProminence: Double,
    val minStrokeSec: Double,
    val maxStrokeSec: Double,
    val rollingStrokes: Int,
    /** Waar catch en finish op liggen; standaard de handextrema. Zie [EventDefinition]; alleen met [StrokeMethod.Hand]. */
    val eventDefinition: EventDefinition = EventDefinition.HAND_EXTREMA,
)

/** Instellingen van het bootkader (romp-volgen met terugvallen). */
data class BoatParams(
    val smoothingSigmaSec: Double,
    val minCoverage: Double,
    val maxBridgeSec: Double,
    val minStrokeOkFraction: Double,
    val nearEventFrames: Int,
    val anchorWindowSec: Double,
    val slideMinT: Double,
    val slideMaxT: Double,
    val finishKneeMinDeg: Double,
    val catchKneeMaxDeg: Double,
    val monotonicMin: Double,
    val ankleSpreadMaxT: Double,
    val minAnkleFrames: Int,
    /** Heupgemiddelde-kader met naar binnen geschoven randvensters (opgenomen video), zie `slidingMean`. */
    val edgeShift: Boolean = false,
    /** Voetenbordcontrole op de spreiding van het gevolgde bootpunt zelf in plaats van de enkel (terugval: enkel). */
    val footPointSpread: Boolean = true,
)

data class AnalysisParams(
    val boat: BoatParams,
    val smoothing: OneEuroParams,
    val signals: SignalParams,
    val strokes: StrokeParams,
)

/** Afgeleide signalen, één waarde per frame; null = niet te bepalen. */
class Signals(
    val kneeAngleDeg: List<Double?>,
    val hipAngleDeg: List<Double?>,
    val trunkInclinationDeg: List<Double?>,
    val elbowAngleDeg: List<Double?>,
    /** Hand ten opzichte van heup langs de bootas, in torso-lengtes; + = naar de voeten. */
    val handPosition: List<Double?>,
)

class Track(
    val personIndex: Int,
    val side: Side,
    val sideScores: SideScores,
    val direction: Direction,
    val directionConfidence: Double,
    val signals: Signals,
)

data class StrokeEvent(
    val timeSec: Double,
    /** Waarde van het gebruikte signaal op dat moment (NaN als onbekend). */
    val value: Double,
)

data class Stroke(
    val index: Int,
    val catchTimeSec: Double,
    val finishTimeSec: Double,
    val nextCatchTimeSec: Double,
    /** Catch tot volgende catch (s). */
    val durationSec: Double,
    val driveDurationSec: Double,
    val recoveryDurationSec: Double,
    val spm: Double,
    /** Gemiddelde SPM over de laatste `rollingStrokes` halen, inclusief deze. */
    val rollingSpm: Double,
    /** Robuuste SPM (§3b): catch-interval-SPM als die binnen `TEMPO_TOLERANCE` van de lokale autocorrelatieperiode ligt, anders de periode-SPM (zie Tempo.kt). */
    val spmRobust: Double = spm,
    /** Voor deze haal is de periode-SPM gebruikt (tempo geschat). */
    val tempoEstimated: Boolean = false,
    /** Voortschrijdende SPM (harmonisch over de laatste `rollingStrokes` aaneensluitende halen) van `spmRobust`. */
    val rollingSpmRobust: Double = rollingSpm,
)

class StrokeResult(
    val catches: List<StrokeEvent>,
    val finishes: List<StrokeEvent>,
    val strokes: List<Stroke>,
)

val DEFAULT_BOAT_PARAMS = BoatParams(
    smoothingSigmaSec = 0.2,
    minCoverage = 0.5,
    maxBridgeSec = 1.0,
    minStrokeOkFraction = 0.8,
    nearEventFrames = 3,
    anchorWindowSec = 4.0,
    slideMinT = 0.8,
    slideMaxT = 1.7,
    // knie-controles staan sinds 0.5.0 uit (niet-bindende waarden): de benen worden alleen beoordeeld op de afstand heup-voetenbord (slideShort/slideLong)
    finishKneeMinDeg = 0.0,
    catchKneeMaxDeg = 180.0,
    monotonicMin = 0.8,
    ankleSpreadMaxT = 0.8,
    minAnkleFrames = 10,
)

val DEFAULT_PARAMS = AnalysisParams(
    boat = DEFAULT_BOAT_PARAMS,
    smoothing = OneEuroParams(minCutoffHz = 1.5, beta = 20.0, dCutoffHz = 1.0),
    signals = SignalParams(minVisibility = 0.5, side = null),
    strokes = StrokeParams(
        method = StrokeMethod.Hand,
        cycle = CycleParams(
            smoothingSigmaSec = 0.05,
            periodWindowSec = 12.0,
            periodHopSec = 3.0,
            minSpm = 14.0,
            maxSpm = 50.0,
            minAutocorr = 0.3,
            hipWeight = 1.0,
            kneeWeight = 1.0,
            spacingTolerance = 0.3,
            minProminence = 0.2,
            maxMissedBeats = 2,
            catchOffsetSec = 0.0,
            wristJumpTorsos = 0.5,
            wristBelowKneeTorsos = 0.15,
            legModel = LegModelKind.Detected,
            finishWindowStart = 0.15,
            finishWindowEnd = 0.7,
        ),
        smoothingSigmaSec = 0.04,
        prominenceFraction = 0.3,
        minProminence = 0.15,
        minStrokeSec = 1.0,
        maxStrokeSec = 6.0,
        rollingStrokes = 3,
    ),
)
