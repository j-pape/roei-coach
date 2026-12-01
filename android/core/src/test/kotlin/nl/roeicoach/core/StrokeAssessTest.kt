package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Spiegel van lab/tests/strokeAssess.test.ts.

private const val W = 1280.0
private const val H = 720.0
private const val FPS = 30
private const val T = 100.0
private val cycle = Cycle(0.5, 1.5, 3.0)

private fun zeroBoat(n: Int) = BoatFrame(
    BoatKind.Hull, List(n) { Pt(0.0, 0.0) }, List(n) { true }, List(n) { Estimate(Pt(0.0, 0.0), 1.0, "hull") }, 1.0,
)

private class Built(val frames: List<Frame>, val lm: LegModel)

class StrokeAssessTest {
    private fun build(slideT: Double = 1.2, mono: Boolean = true, finishDeg: Double = 170.0, catchDeg: Double = 45.0, ankleJitter: Double = 0.0): Built {
        val n = 4 * FPS
        val frames = ArrayList<Frame>()
        val knee = arrayOfNulls<Pt>(n)
        val foot = arrayOfNulls<Pt>(n)
        fun angAt(t: Double) = if (abs(t - cycle.finishSec) < 0.02) finishDeg else if (abs(t - cycle.catchSec) < 0.02) catchDeg else 90.0
        for (i in 0 until n) {
            val t = i.toDouble() / FPS
            val f = min(1.0, max(0.0, (t - cycle.catchSec) / (cycle.finishSec - cycle.catchSec)))
            var hx = 700 - slideT * T * f
            if (!mono && f > 0 && f < 1) hx += 150 * sin(6 * PI * f)
            val pose = blankPose(0.5, 0.5, 0.0)
            fun put(k: Int, x: Double, y: Double, v: Double = 0.95) { pose[k] = Landmark(x / W, y / H, 0.0, v) }
            put(LM.leftHip, hx, 400.0)
            put(LM.leftShoulder, hx, 400 - T)
            put(LM.leftAnkle, 600 + ankleJitter * T * sin(i * 1.7), 500.0, 0.9)
            frames.add(frameOf(i, t, pose))
            val k = Pt(hx + 50, 450.0)
            val a = angAt(t) * (PI / 180)
            val vx = hx - k.x
            val vy = 400 - k.y
            knee[i] = k
            foot[i] = Pt(k.x + (vx * cos(a) - vy * sin(a)), k.y + (vx * sin(a) + vy * cos(a)))
        }
        val lm = LegModel(
            knee, foot, AnchorInfo(null, null, null, "x", null, BoatKind.Hull), 0.7, 0.6, T,
            Array(n) { BoatKind.Hull }, DoubleArray(n) { 0.9 }, emptyList(), arrayOfNulls(n), 0.0,
        )
        return Built(frames, lm)
    }

    private val kneeOn = DEFAULT_BOAT_PARAMS.copy(finishKneeMinDeg = 150.0, catchKneeMaxDeg = 75.0)
    private fun run(b: Built = build(), p: BoatParams = DEFAULT_BOAT_PARAMS) = strokePlausibility(b.frames, 0, Side.Left, 1, W, H, zeroBoat(b.frames.size), b.lm, cycle, p)

    @Test fun `plausibele slag - geen gefaalde controles`() {
        val r = run()
        assertTrue(r.codes.isEmpty())
        assertTrue(r.metrics.slideT!! > 0.95)
        assertEquals(170.0, r.metrics.finishKneeDeg!!, 0.5)
        assertEquals(45.0, r.metrics.catchKneeDeg!!, 0.5)
    }

    @Test fun `de afzonderlijke controles slaan aan`() {
        assertTrue(CheckCode.SlideShort in run(build(slideT = 0.5)).codes)
        assertTrue(CheckCode.SlideLong in run(build(slideT = 2.4)).codes)
        // knie-controles staan standaard uit (0.5.0), met eigen grenzen werken ze nog
        assertTrue(CheckCode.LegsNotExtended !in run(build(finishDeg = 120.0)).codes)
        assertTrue(CheckCode.CatchTooOpen !in run(build(catchDeg = 120.0)).codes)
        assertTrue(CheckCode.LegsNotExtended in run(build(finishDeg = 120.0), kneeOn).codes)
        assertTrue(CheckCode.CatchTooOpen in run(build(catchDeg = 120.0), kneeOn).codes)
        assertTrue(CheckCode.HipNotMonotonic in run(build(mono = false)).codes)
        val r = run(build(ankleJitter = 1.2))
        assertTrue(CheckCode.AnchorMoves in r.codes)
        assertTrue(r.metrics.ankleSpreadT!! > DEFAULT_BOAT_PARAMS.ankleSpreadMaxT)
    }

    @Test fun `een stilstaand voetpunt in de boot geeft geen anchorMoves, ook als de boot beweegt`() {
        val b = build()
        val n = b.frames.size
        val offset = List(n) { Pt(3.0 * it, 0.0) }
        val frames = b.frames.mapIndexed { i, f ->
            val p = f.persons[0].smoothed.toMutableList()
            p[LM.leftAnkle] = Landmark((600 + 3.0 * i) / W, 500 / H, 0.0, 0.9)
            frameOf(i, f.timeSec, p)
        }
        val boat = BoatFrame(BoatKind.Hull, offset, List(n) { true }, List(n) { Estimate(Pt(0.0, 0.0), 1.0, "hull") }, 1.0)
        assertFalse(CheckCode.AnchorMoves in strokePlausibility(frames, 0, Side.Left, 1, W, H, boat, b.lm, cycle).codes)
    }

    @Test fun `een onzekere enkel wordt niet beoordeeld`() {
        val b = build(ankleJitter = 1.5)
        val frames = b.frames.mapIndexed { i, f ->
            val p = f.persons[0].smoothed.toMutableList()
            p[LM.leftAnkle] = p[LM.leftAnkle].copy(v = 0.2)
            frameOf(i, f.timeSec, p)
        }
        assertNull(strokePlausibility(frames, 0, Side.Left, 1, W, H, zeroBoat(frames.size), b.lm, cycle).metrics.ankleSpreadT)
    }

    // ---- keuze tussen hull-kader en heupgemiddelde ----
    private fun mk(boatTx: (Double) -> Double, slide: Double = 1.2): List<Frame> = (0 until 30 * FPS).map { i ->
        val t = i.toDouble() / FPS
        val period = 2.4
        val ph = (t % period) / period
        val f = if (ph < 0.4) ph / 0.4 else 1 - (ph - 0.4) / 0.6
        val hx = 700 - slide * T * f
        val pose = blankPose(0.5, 0.5, 0.0)
        fun put(k: Int, x: Double, y: Double, v: Double = 0.95) { pose[k] = Landmark(x / W, y / H, 0.0, v) }
        put(LM.leftHip, hx, 400.0); put(LM.leftShoulder, hx, 400 - T); put(LM.leftKnee, hx + 50, 450.0)
        put(LM.leftAnkle, 600.0, 500.0, 0.9); put(LM.leftWrist, hx - 80, 380.0)
        frameOf(i, t, pose, BoatSample(boatTx(t), 0.0, true, 60))
    }

    private val cycles = List(8) { k -> Cycle((k + 1) * 2.4, (k + 1) * 2.4 + 0.96, (k + 2) * 2.4) }
    private val loose = DEFAULT_BOAT_PARAMS.copy(finishKneeMinDeg = 0.0, catchKneeMaxDeg = 180.0)

    @Test fun `hull-kader dat de heup volgt - heupgemiddelde-kader neemt over`() {
        val frames = mk(boatTx = { t -> val ph = (t % 2.4) / 2.4; val f = if (ph < 0.4) ph / 0.4 else 1 - (ph - 0.4) / 0.6; -1.2 * T * f })
        val r = assessedProfiles(frames, 0, Side.Left, 1, W, H, 0.5, cycles, loose)
        assertEquals(BoatKind.Hull, r.boat.source)
        val q = r.profiles[2].quality!!
        assertTrue("slideShort" in q.hullChecks!!)
        assertEquals(BoatKind.HipMean, q.source)
        assertTrue(q.reliable)
    }

    @Test fun `hull faalt en het heupgemiddelde ook - slag onzeker`() {
        val q = assessedProfiles(mk({ 0.0 }, 0.3), 0, Side.Left, 1, W, H, 0.5, cycles, loose).profiles[2].quality!!
        assertEquals(BoatKind.Hull, q.source)
        assertFalse(q.reliable)
        assertTrue("slideShort" in q.checks!!)
    }

    @Test fun `betrouwbaar hull-kader - slagen blijven hull en betrouwbaar`() {
        val q = assessedProfiles(mk({ 0.0 }), 0, Side.Left, 1, W, H, 0.5, cycles, loose).profiles[3].quality!!
        assertEquals(emptyList<String>(), q.hullChecks)
        assertEquals(BoatKind.Hull, q.source)
        assertTrue(q.reliable)
    }
}
