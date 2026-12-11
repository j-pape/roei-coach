// Corresponds to lab/src/analysis/types.ts
// Calculation core: pure Kotlin/JVM, no Android or MediaPipe dependencies. Parameters in Kotlin are always complete
// (the TS function `withDefaults` for old export files belongs to JSON import, not to the core).
package nl.roeicoach.core

/** One landmark: x,y normalised 0..1 (x to the right, y downward), z, visibility. */
data class Landmark(val x: Double, val y: Double, val z: Double, val v: Double)

/** 33 landmarks of MediaPipe Pose. */
typealias Pose = List<Landmark>

/** One person in one frame: raw and smoothed landmarks. */
class PersonFrame(val raw: Pose, val smoothed: Pose)

/** Crop per person slot (`personIndex` = index in `persons`). */
data class PersonRoi(val personIndex: Int, val roi: Roi)

/** Boat displacement from hull tracking (translation relative to the first frame, full-frame pixels, raw). See hull.ts. */
data class BoatSample(
    val tx: Double,
    val ty: Double,
    /** false = no reliable measurement (value = carried-forward estimate). */
    val ok: Boolean,
    val inliers: Int,
)

/** One analysed frame. `persons` is empty if no person was found. */
class Frame(
    /** Index on the analysis grid: nominal time = index / fps. */
    val index: Int,
    /** Actual media time of the displayed video frame. */
    val timeSec: Double,
    val persons: List<PersonFrame>,
    val rois: List<PersonRoi>? = null,
    /** Raw boat displacement from hull tracking; null if it was not running. */
    val boat: BoatSample? = null,
    /** Raw boat displacement of the tapped boat point (foot stretcher or bow); null without a tap. */
    val tap: BoatSample? = null,
)

/** Raw input from the pose detector for one frame (still without smoothing). */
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

/** +1 = feet to the right (+x), -1 = to the left. */
typealias Direction = Int

data class OneEuroParams(
    /** Minimum cutoff frequency in Hz. Lower = smoother, more lag. */
    val minCutoffHz: Double,
    /** Speed coefficient. Higher = less lag on fast movements. */
    val beta: Double,
    /** Cutoff in Hz for filtering the derivative. */
    val dCutoffHz: Double,
    /** Recorded video: filter forward and backward and average (zero-phase). Live: off (causal). */
    val twoPass: Boolean = false,
)

data class SignalParams(
    /** Points below this visibility are treated as missing (null). */
    val minVisibility: Double,
    /** null = 'auto': the side with the highest mean visibility. */
    val side: Side?,
)

enum class LegModelKind(val id: String) { Detected("detected"), Constrained("constrained") }
enum class StrokeMethod(val id: String) { Hand("hand"), Cycle("cycle") }

/** Parameters of stroke detection based on hip and knee angle (method 'cycle'). */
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
    /** Where catch and finish are placed; default the hand extrema. See [EventDefinition]; only with [StrokeMethod.Hand]. */
    val eventDefinition: EventDefinition = EventDefinition.HAND_EXTREMA,
)

/** Settings of the boat frame (hull tracking with fallbacks). */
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
    /** Hip-mean frame with inward-shifted edge windows (recorded video), see `slidingMean`. */
    val edgeShift: Boolean = false,
    /** Foot stretcher check on the spread of the tracked boat point itself instead of the ankle (fallback: ankle). */
    val footPointSpread: Boolean = true,
)

data class AnalysisParams(
    val boat: BoatParams,
    val smoothing: OneEuroParams,
    val signals: SignalParams,
    val strokes: StrokeParams,
)

/** Derived signals, one value per frame; null = cannot be determined. */
class Signals(
    val kneeAngleDeg: List<Double?>,
    val hipAngleDeg: List<Double?>,
    val trunkInclinationDeg: List<Double?>,
    val elbowAngleDeg: List<Double?>,
    /** Hand relative to hip along the boat axis, in torso lengths; + = toward the feet. */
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
    /** Value of the signal used at that moment (NaN if unknown). */
    val value: Double,
)

data class Stroke(
    val index: Int,
    val catchTimeSec: Double,
    val finishTimeSec: Double,
    val nextCatchTimeSec: Double,
    /** Catch to next catch (s). */
    val durationSec: Double,
    val driveDurationSec: Double,
    val recoveryDurationSec: Double,
    val spm: Double,
    /** Mean SPM over the last `rollingStrokes` strokes, including this one. */
    val rollingSpm: Double,
    /** Robust SPM (§3b): catch-interval SPM if it is within `TEMPO_TOLERANCE` of the local autocorrelation period, otherwise the period SPM (see Tempo.kt). */
    val spmRobust: Double = spm,
    /** The period SPM was used for this stroke (tempo estimated). */
    val tempoEstimated: Boolean = false,
    /** Rolling SPM (harmonic over the last `rollingStrokes` consecutive strokes) of `spmRobust`. */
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
    // knee checks have been off since 0.5.0 (non-binding values): the legs are only assessed on the hip-foot stretcher distance (slideShort/slideLong)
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
