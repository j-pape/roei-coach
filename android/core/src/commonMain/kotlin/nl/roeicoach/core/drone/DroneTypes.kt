// Drone mode (phase 5b, top view, EXPERIMENTAL, skiff only): types. Port of lab/src/drone/types.ts.
// Conventions: image x right / y down (pixels); boat frame u = starboard, v = bow;
// oar angle according to Kleshnev: 0 degrees = perpendicular to the boat, positive = blade towards the stern, catch = most negative, finish = most positive.
package nl.roeicoach.core.drone

data class Vec2(val x: Double, val y: Double)

/** Starboard = right when looking towards the bow (+1), port = left (-1). */
enum class OarSide(val sign: Int) { PORT(-1), STARBOARD(1) }

/** Grayscale image, row by row; `data[y * w + x]` is an unsigned byte. The frame must not be reused after `next()` (the analysis keeps references). */
class GrayFrame(val w: Int, val h: Int, val data: ByteArray) {
    fun at(i: Int): Int = data[i].toInt() and 0xFF
}

data class BoatPose(
    val cx: Double,
    val cy: Double,
    /** Direction towards the bow in the image, radians (atan2(dy, dx), y down). */
    val axisRad: Double,
    val lengthPx: Double,
    val widthPx: Double,
    /** 0..1: certainty of the hull detection. */
    val quality: Double,
    /** Median brightness of the hull parts above the local mean (gray values). */
    val contrast: Double,
)

enum class Rig { SCULL, SWEEP }

data class DroneConfig(val seats: Int, val rig: Rig, val hullLengthM: Double) {
    companion object {
        val PRESETS: Map<String, DroneConfig> = mapOf(
            "1x" to DroneConfig(1, Rig.SCULL, 8.2),
            "2x" to DroneConfig(2, Rig.SCULL, 10.0),
            "4x" to DroneConfig(4, Rig.SCULL, 12.8),
            "4-" to DroneConfig(4, Rig.SWEEP, 12.7),
            "8+" to DroneConfig(8, Rig.SWEEP, 17.2),
        )
    }
}

data class OarStroke(
    val tCatch: Double,
    val tFinish: Double,
    val catchDeg: Double,
    val finishDeg: Double,
    /** finish - catch (graden). */
    val arcDeg: Double,
    /** Time to the next catch (s), null for the last stroke. */
    val periodSec: Double?,
)

/** Angle series of one oar; `angleDeg[i]` is NaN if not measured. */
class OarTrack(
    val seat: Int,
    val side: OarSide,
    val pivotU: Double,
    val pivotV: Double,
    val angleDeg: DoubleArray,
    val score: DoubleArray,
    val blade: DoubleArray,
    val strokes: List<OarStroke>,
) {
    val coverage: Double get() = if (angleDeg.isEmpty()) 0.0 else angleDeg.count { !it.isNaN() }.toDouble() / angleDeg.size
}

data class SeatTiming(val strokeIndex: Int, val catchMs: Double?, val finishMs: Double?)
data class MeanSd(val mean: Double, val sd: Double)
data class LagStat(val mean: Double, val sd: Double, val n: Int)
data class Symmetry(val rms: Double, val meanDiff: Double, val n: Int)
data class HeadingStats(val meanDeg: Double, val sdDeg: Double, val p2pDeg: Double, val maxRateDegS: Double)

data class SeatSummary(
    val seat: Int,
    val strokes: Int,
    val catchDeg: MeanSd?,
    val finishDeg: MeanSd?,
    val arcDeg: MeanSd?,
    val catchLagMs: LagStat?,
    val finishLagMs: LagStat?,
)

class DroneResult(
    val fps: Double,
    val times: DoubleArray,
    val rig: RigModel,
    val refLengthPx: Double,
    val poses: List<BoatPose>,
    val valid: BooleanArray,
    /** Heading (degrees, continuous) of the hull axis in the image; NaN if the hull is not reliable. */
    val headingDeg: DoubleArray,
    val oars: List<OarTrack>,
    val spm: Double?,
    val spmAuto: Double?,
    val seats: List<SeatSummary>,
    val heading: HeadingStats?,
    val symmetry: List<Symmetry?>,
    val warnings: List<String>,
    val precheck: Precheck,
)
