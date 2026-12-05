// Drone-modus (fase 5b, bovenaanzicht, EXPERIMENTEEL, alleen skiff): types. Port van lab/src/drone/types.ts.
// Conventies: beeld x rechts / y omlaag (pixels); bootkader u = stuurboord, v = boeg;
// riemhoek volgens Kleshnev: 0 graden = loodrecht op de boot, positief = blad naar achteren, catch = meest negatief, finish = meest positief.
package nl.roeicoach.core.drone

data class Vec2(val x: Double, val y: Double)

/** Stuurboord = rechts kijkend naar de boeg (+1), bakboord = links (-1). */
enum class OarSide(val sign: Int) { PORT(-1), STARBOARD(1) }

/** Grijswaardenbeeld, rij voor rij; `data[y * w + x]` is een ongetekende byte. Het frame mag niet hergebruikt worden na `next()` (de analyse bewaart verwijzingen). */
class GrayFrame(val w: Int, val h: Int, val data: ByteArray) {
    fun at(i: Int): Int = data[i].toInt() and 0xFF
}

data class BoatPose(
    val cx: Double,
    val cy: Double,
    /** Richting naar de boeg in beeld, radialen (atan2(dy, dx), y omlaag). */
    val axisRad: Double,
    val lengthPx: Double,
    val widthPx: Double,
    /** 0..1: zekerheid van de rompdetectie. */
    val quality: Double,
    /** Mediane helderheid van de rompdelen boven het lokale gemiddelde (grijswaarden). */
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
    /** Tijd tot de volgende catch (s), null bij de laatste haal. */
    val periodSec: Double?,
)

/** Hoekreeks van één riem; `angleDeg[i]` is NaN als niet gemeten. */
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
    /** Koers (graden, doorlopend) van de rompas in beeld; NaN als de romp niet betrouwbaar is. */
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
