package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

// Spiegel van lab/tests/segments.test.ts en strokeAssess.test.ts.

private const val W = 1280.0
private const val H = 720.0
private const val FPS = 30
private const val CYCLE = 2.4
private const val DRIVE = 1.0

private fun erf(x: Double): Double {
    val t = 1 / (1 + 0.3275911 * abs(x))
    val y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-x * x)
    return if (x >= 0) y else -y
}

private fun phi(z: Double) = 0.5 * (1 + erf(z / sqrt(2.0)))

private class SegDef(val key: String, val amp: Double, val mu: Double, val sigma: Double)

private val LEGS = SegDef("legs", 60.0, 0.25, 0.12)
private val TRUNK = SegDef("trunk", 50.0, 0.5, 0.12)
private val ARMS = SegDef("arms", 40.0, 0.75, 0.1)

class SegmentsTest {
    private var recoveryMu: Map<String, Double>? = null

    private fun rel(def: SegDef, t: Double): Double {
        val u = t % CYCLE
        if (u < DRIVE) return def.amp * phi((u - def.mu * DRIVE) / def.sigma)
        val r = recoveryMu
        if (r != null) return def.amp * (1 - phi((u - DRIVE - r[def.key]!! * (CYCLE - DRIVE)) / (0.1 * (CYCLE - DRIVE))))
        return def.amp * (1 - (u - DRIVE) / (CYCLE - DRIVE))
    }

    private fun makeFrames(direction: Int, wristKnee: List<Pair<Double, Double>> = emptyList(), seconds: Double = 20.0): List<Frame> =
        (0 until (seconds * FPS).toInt()).map { i ->
            val t = i.toDouble() / FPS
            val boat = direction * -1 * 50 * t + 600
            val sgn = -direction
            val footX = boat
            val hipX = footX + sgn * rel(LEGS, t)
            val shX = hipX + sgn * rel(TRUNK, t)
            val wrX = shX + sgn * rel(ARMS, t)
            val pose = blankPose(0.5, 0.5, 0.0)
            fun put(k: Int, x: Double, y: Double) { pose[k] = Landmark(x / W, y / H, 0.0, 0.95) }
            val gated = wristKnee.any { t >= it.first && t < it.second }
            for (left in listOf(true, false)) {
                put(if (left) LM.leftAnkle else LM.rightAnkle, footX, 480.0)
                put(if (left) LM.leftHip else LM.rightHip, hipX, 400.0)
                put(if (left) LM.leftShoulder else LM.rightShoulder, shX, 300.0)
                put(if (left) LM.leftKnee else LM.rightKnee, hipX - sgn * 120, 400.0)
                put(if (left) LM.leftWrist else LM.rightWrist, if (gated) hipX - sgn * 120 else wrX, if (gated) 520.0 else 320.0)
            }
            frameOf(i, t, pose)
        }

    private fun driveList(seconds: Double): List<Drive> {
        val out = ArrayList<Drive>()
        var c = CYCLE
        while (c + DRIVE < seconds - 0.4) { out.add(Drive(c, c + DRIVE)); c += CYCLE }
        return out
    }

    @Test fun `optelling is handvatsnelheid en piekvolgorde benen rug armen`() {
        for (direction in intArrayOf(1, -1)) {
            val series = segmentSeries(makeFrames(direction), 0, Side.Left, direction, W, H, 0.5)
            val prof = driveProfiles(series, driveList(20.0))
            assertTrue(prof.size > 5)
            for (p in prof) {
                assertTrue(p.valid)
                p.handle.forEachIndexed { i, h -> if (h != null) assertEquals(p.legs[i]!! + p.trunk[i]!! + p.arms[i]!!, h, 1e-9) }
                val l = p.peakPct[SegmentName.Legs]!!; val tr = p.peakPct[SegmentName.Trunk]!!; val a = p.peakPct[SegmentName.Arms]!!
                assertTrue(l > 18 && l < 32); assertTrue(tr > 43 && tr < 57); assertTrue(a > 68 && a < 82)
                assertTrue(l < tr && tr < a)
            }
        }
    }

    @Test fun `snelheden komen overeen met de bekende waarden in torso-lengtes per seconde`() {
        for (direction in intArrayOf(1, -1)) {
            val series = segmentSeries(makeFrames(direction), 0, Side.Left, direction, W, H, 0.5)
            val prof = driveProfiles(series, driveList(20.0))[3]
            fun truth(d: SegDef) = d.amp / ((d.sigma * DRIVE) * sqrt(2 * PI)) / 100
            for ((def, curve) in listOf(LEGS to prof.legs, TRUNK to prof.trunk, ARMS to prof.arms)) {
                val peak = curve.filterNotNull().max()
                assertTrue(peak / truth(def) > 0.75 && peak / truth(def) < 1.1, def.key)
            }
        }
    }

    @Test fun `een pols onder de knie maakt geen nep-armpiek`() {
        val series = segmentSeries(makeFrames(1, listOf(0.0 to 40.0)), 0, Side.Left, 1, W, H, 0.5)
        val prof = driveProfiles(series, driveList(20.0))[2]
        assertTrue(prof.arms.all { it == null })
        assertTrue(prof.legs.any { it != null })
        assertNull(prof.peakPct[SegmentName.Arms])
        assertTrue(prof.valid)
        assertTrue(series.handle.all { it == null })
    }

    @Test fun `drives uit events en gemiddelde van de laatste halen`() {
        val d = drivesFromEvents(listOf(1.0, 4.0, 7.0), listOf(2.0, 5.0, 11.0))
        assertEquals(listOf(1.0 to 2.0, 4.0 to 5.0), d.map { it.catchSec to it.finishSec })
        val prof = driveProfiles(segmentSeries(makeFrames(1), 0, Side.Left, 1, W, H, 0.5), driveList(20.0))
        assertEquals(101, averageProfile(prof, 5, 3)!!.legs.size)
        assertNull(averageProfile(emptyList(), 0, 3))
    }

    private fun cyclesFor(seconds: Double): List<Cycle> {
        val cs = ArrayList<Double>()
        val fs = ArrayList<Double>()
        var c = CYCLE
        while (c + CYCLE < seconds - 0.2) { cs.add(c); fs.add(c + DRIVE); c += CYCLE }
        cs.add(cs.last() + CYCLE)
        return cyclesFromEvents(cs, fs)
    }

    @Test fun `herkent de bekende recover-volgorde armen rug benen`() {
        for (direction in intArrayOf(1, -1)) {
            recoveryMu = mapOf("arms" to 0.2, "trunk" to 0.5, "legs" to 0.8)
            val series = segmentSeries(makeFrames(direction), 0, Side.Left, direction, W, H, 0.5)
            val cycles = cyclesFor(20.0)
            assertTrue(cycles.size > 5)
            val prof = cycleProfiles(series, cycles)
            for (c in prof) {
                assertTrue(c.valid)
                assertEquals(DRIVE / CYCLE, c.finishFrac, 1e-6)
                val iF = jsRound(c.finishFrac * 200)
                assertTrue(c.legs.take(iF).filterNotNull().max() > 0.5)
                assertTrue(c.arms.drop(iF).filterNotNull().min() < -0.2)
                val d = c.peakDrivePct; val r = c.peakRecoveryPct
                assertTrue(d[SegmentName.Legs]!! < d[SegmentName.Trunk]!! && d[SegmentName.Trunk]!! < d[SegmentName.Arms]!!)
                assertTrue(abs(r[SegmentName.Arms]!! - 20) < 10)
                assertTrue(abs(r[SegmentName.Trunk]!! - 50) < 10)
                assertTrue(abs(r[SegmentName.Legs]!! - 80) < 10)
                val sc = sequenceChecks(c)
                assertEquals(DriveCheck.Ok, sc.drive)
                assertEquals(RecoveryCheck.Ok, sc.recovery)
            }
            assertEquals(201, averageCycle(prof, 4, 3)!!.legs.size)
        }
    }

    @Test fun `slide voor de rug in de recover wordt als slideEarly gemeld`() {
        recoveryMu = mapOf("arms" to 0.3, "trunk" to 0.7, "legs" to 0.15)
        val prof = cycleProfiles(segmentSeries(makeFrames(1), 0, Side.Left, 1, W, H, 0.5), cyclesFor(20.0))
        assertTrue(prof.all { sequenceChecks(it).recovery == RecoveryCheck.SlideEarly })
    }

    @Test fun `armen en rug door elkaar in de recover is geen fout`() {
        recoveryMu = mapOf("arms" to 0.5, "trunk" to 0.2, "legs" to 0.85)
        val prof = cycleProfiles(segmentSeries(makeFrames(1), 0, Side.Left, 1, W, H, 0.5), cyclesFor(20.0))
        assertTrue(prof.all { sequenceChecks(it).recovery == RecoveryCheck.Ok })
    }

    @Test fun `cyclesFromEvents negeert te lange of onvolledige cycli`() {
        assertEquals(listOf(Cycle(1.0, 2.0, 3.5)), cyclesFromEvents(listOf(1.0, 3.5, 20.0), listOf(2.0, 4.5)))
        assertEquals(emptyList<Cycle>(), cyclesFromEvents(listOf(1.0), listOf(2.0)))
        assertNotNull(DEFAULT_SEGMENT_PARAMS)
    }
}
