package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Spiegel van lab/tests/boat.test.ts en legs.test.ts.

private const val W = 1280.0
private const val H = 720.0
private const val FPS = 30

private fun MutableList<Landmark>.put(k: Int, x: Double, y: Double, v: Double = 0.95) { this[k] = Landmark(x / W, y / H, 0.0, v) }

class BoatTest {
    /** Boot met een schommelende voortgang (het heupgemiddelde kan die niet volgen) plus pan; roeier beweegt in bootcoördinaten. */
    private fun surge(t: Double) = 25 * sin((2 * PI * t) / 1.7) - 30 * t

    private fun frames(seconds: Int, boatOk: (Int) -> Boolean = { true }): List<Frame> = (0 until seconds * FPS).map { i ->
        val t = i.toDouble() / FPS
        val s = surge(t)
        val phase = 0.5 - 0.5 * cos((2 * PI * t) / 2.4)
        val hipX = 600 - (50 + 90 * phase) + s
        val pose = blankPose(0.5, 0.5, 0.0)
        pose.put(LM.leftHip, hipX, 420.0)
        pose.put(LM.leftShoulder, hipX, 320.0)
        pose.put(LM.leftKnee, hipX + 60, 400.0, 0.9)
        pose.put(LM.leftAnkle, 600 + s, 500.0, 0.9)
        frameOf(i, t, pose, BoatSample(s, 0.0, boatOk(i), 50))
    }

    @Test fun `alles gemeten - hull-kader dat de echte verplaatsing volgt`() {
        val b = buildBoatFrame(frames(10), 0, Side.Left, W, H, DEFAULT_BOAT_PARAMS.copy(smoothingSigmaSec = 0.01))
        assertEquals(BoatKind.Hull, b.source)
        assertEquals(1.0, b.coverage)
        for (i in listOf(30, 100, 200)) assertEquals(surge(i.toDouble() / FPS), b.offset[i].x, 0.5)
        assertEquals("hull", b.estimate[100].source)
    }

    @Test fun `te weinig dekking - terugval op het heupgemiddelde`() {
        val b = buildBoatFrame(frames(10) { it % 10 == 0 }, 0, Side.Left, W, H)
        assertEquals(BoatKind.HipMean, b.source)
        assertEquals("hipMean", b.estimate[5].source)
        assertFalse(b.measured.any { it })
    }

    @Test fun `geen romp-meting - terugval`() {
        val f = frames(5).map { Frame(it.index, it.timeSec, it.persons, null, null) }
        assertEquals(BoatKind.HipMean, buildBoatFrame(f, 0, Side.Left, W, H).source)
    }

    @Test fun `korte gaten worden overbrugd, lange volgen het heupgemiddelde`() {
        val f = frames(20) { !(it in 100 until 115) && !(it in 300 until 360) }
        val b = buildBoatFrame(f, 0, Side.Left, W, H)
        assertEquals(BoatKind.Hull, b.source)
        assertEquals("hull-interp", b.estimate[107].source)
        assertTrue(b.estimate[107].confidence < b.estimate[50].confidence)
        assertEquals("hipMean-bridge", b.estimate[330].source)
        assertFalse(b.measured[330])
    }

    private val times = List(300) { it.toDouble() / FPS }

    @Test fun `strokeQuality - betrouwbaar bij genoeg gemeten frames en metingen rond catch en finish`() {
        val q = strokeQuality(buildBoatFrame(frames(10), 0, Side.Left, W, H), times, 1.0, 2.0, 3.5)
        assertTrue(q.reliable)
        assertTrue(q.okFraction > 0.99)
    }

    @Test fun `strokeQuality - onzeker bij minder dan 80 procent gemeten frames`() {
        val b = buildBoatFrame(frames(10) { it % 3 != 0 || it < 30 || it > 120 }, 0, Side.Left, W, H)
        val q = strokeQuality(b, times, 1.0, 2.0, 3.5)
        assertTrue(q.okFraction < 0.8)
        assertFalse(q.reliable)
    }

    @Test fun `strokeQuality - onzeker als er rond catch of finish niets gemeten is`() {
        val b = buildBoatFrame(frames(10) { !(it in 26..35) }, 0, Side.Left, W, H)
        val q = strokeQuality(b, times, 1.0, 2.0, 3.5)
        assertFalse(q.nearEvents)
        assertFalse(q.reliable)
    }

    @Test fun `hipMean-kader is nooit betrouwbaar gemarkeerd`() {
        val q = strokeQuality(buildBoatFrame(frames(10) { false }, 0, Side.Left, W, H), times, 1.0, 2.0, 3.5)
        assertFalse(q.reliable)
        assertEquals(BoatKind.HipMean, q.source)
    }

    @Test fun `hipMeanReference - gemiddelde over het venster, null zonder heup`() {
        val f = frames(5)
        val p = f[10].persons[0].smoothed.toMutableList()
        p[LM.leftHip] = Landmark(0.5, 0.5, 0.0, 0.0)
        val g = f.toMutableList()
        g[10] = frameOf(10, f[10].timeSec, p, f[10].boat)
        val r = hipMeanReference(g, 0, Side.Left, W, H, 1.0)
        assertNull(r[10])
        assertNotNull(r[60])
    }

    @Test fun `voet blijft vast in bootcoordinaten ondanks bootbeweging die het heupgemiddelde niet volgt`() {
        val f = frames(20)
        val b = buildBoatFrame(f, 0, Side.Left, W, H)
        val lm = legModel(f, 0, Side.Left, W, H, 0.5, DEFAULT_LEG_PARAMS, emptyList(), b)
        assertEquals(BoatKind.Hull, lm.anchorInfo.boatSource)
        val rel = lm.foot.mapIndexedNotNull { i, p -> if (p != null && i / 30.0 > 2 && i / 30.0 < 18) p.x - b.offset[i].x else null }
        assertTrue(rel.max() - rel.min() < 6)
        assertNotNull(lm.anchorInfo.estimate?.source)
    }

    @Test fun `benenbijdrage in het hull-kader levert betrouwbare profielen`() {
        val f = frames(20)
        val b = buildBoatFrame(f, 0, Side.Left, W, H)
        val cycles = List(6) { k -> Cycle(2.0 + k * 2.4, 2.0 + k * 2.4 + 1.0, 2.0 + (k + 1) * 2.4) }
        val ser = segmentSeries(f, 0, Side.Left, 1, W, H, 0.5, DEFAULT_SEGMENT_PARAMS, b)
        val prof = cycleProfiles(ser, cycles, DEFAULT_SEGMENT_PARAMS, CYCLE_POINTS) { c -> strokeQuality(b, f.map { it.timeSec }, c.catchSec, c.finishSec, c.nextCatchSec) }
        assertTrue(prof[0].quality!!.reliable)
        assertTrue(prof.filter { it.valid }.mapNotNull { it.peakDrivePct[SegmentName.Legs] }.isNotEmpty())
    }
}

class LegsTest {
    private val thigh = 100.0
    private val shank = 90.0

    @Test fun `solveKnee - bereikbaar, segmentlengtes kloppen en de knie ligt omhoog`() {
        val hip = Pt(0.0, 0.0)
        val foot = Pt(150.0, 80.0)
        val (knee, reachable) = solveKnee(hip, foot, thigh, shank).let { it.knee to it.reachable }
        assertTrue(reachable)
        assertEquals(thigh, hypot(knee.x - hip.x, knee.y - hip.y), 1e-6)
        assertEquals(shank, hypot(knee.x - foot.x, knee.y - foot.y), 1e-6)
        val d = (knee.x * 150 + knee.y * 80) / (150.0 * 150 + 80.0 * 80)
        val mirrorY = 2 * d * 80 - knee.y
        assertTrue(knee.y <= mirrorY)
    }

    @Test fun `solveKnee - spiegelsymmetrisch, te ver en te dichtbij`() {
        val hip = Pt(0.0, 0.0)
        val a = solveKnee(hip, Pt(120.0, 60.0), thigh, shank).knee
        val b = solveKnee(hip, Pt(-120.0, 60.0), thigh, shank).knee
        assertEquals(a.y, b.y, 1e-9)
        assertEquals(-a.x, b.x, 1e-9)
        val far = solveKnee(hip, Pt(400.0, 0.0), thigh, shank)
        assertFalse(far.reachable)
        assertEquals(thigh, far.knee.x, 1e-6)
        assertEquals(0.0, far.knee.y, 1e-6)
        val near = solveKnee(hip, Pt(3.0, 0.0), thigh, shank)
        assertFalse(near.reachable)
        assertEquals(thigh, hypot(near.knee.x, near.knee.y), 1e-6)
    }

    @Test fun `robustAnchor negeert uitschieters en geeft null bij lege invoer`() {
        val s = ArrayList<Pt>()
        for (i in 0 until 60) s.add(Pt(1 + 0.01 * sin(i.toDouble()), 2 + 0.01 * cos(i.toDouble())))
        s.add(Pt(40.0, -30.0)); s.add(Pt(-25.0, 50.0)); s.add(Pt(10.0, 10.0))
        val a = robustAnchor(s)!!
        assertEquals(1.0, a.x, 0.05)
        assertEquals(2.0, a.y, 0.05)
        assertNull(robustAnchor(emptyList()))
    }

    private fun rowerFrames(direction: Int, seconds: Double = 20.0): MutableList<Frame> {
        val out = ArrayList<Frame>()
        val thighL = 70.0
        val shankL = 65.0
        val foot0 = 600.0
        for (i in 0 until (seconds * 30).toInt()) {
            val t = i / 30.0
            val boat = direction * -40 * t
            val footX = foot0 + boat
            val footY = 500.0
            val phase = 0.5 - 0.5 * cos((2 * PI * t) / 2.4)
            val hipX = footX - direction * (50 + 90 * phase)
            val hipY = 420.0
            val d = hypot(footX - hipX, footY - hipY)
            val dd = min(d, thighL + shankL - 1)
            val a = (thighL * thighL - shankL * shankL + dd * dd) / (2 * dd)
            val h = sqrt(max(0.0, thighL * thighL - a * a))
            val ux = (footX - hipX) / d
            val uy = (footY - hipY) / d
            val kneeX = hipX + ux * a + uy * h
            val kneeY = hipY + uy * a - ux * h
            val knY = min(kneeY, hipY + uy * a + ux * h)
            val pose = blankPose(0.5, 0.5, 0.0)
            for (left in listOf(true, false)) {
                pose.put(if (left) LM.leftHip else LM.rightHip, hipX, hipY)
                pose.put(if (left) LM.leftShoulder else LM.rightShoulder, hipX, hipY - 100)
                pose.put(if (left) LM.leftKnee else LM.rightKnee, kneeX, knY, 0.9)
                pose.put(if (left) LM.leftAnkle else LM.rightAnkle, footX, footY, 0.9)
            }
            out.add(frameOf(i, t, pose))
        }
        return out
    }

    private fun Frame.withPose(p: Pose) = frameOf(index, timeSec, p, boat)

    @Test fun `legModel - vast voetpunt in de boot ondanks pan en ruis`() {
        for (direction in intArrayOf(1, -1)) {
            val frames = rowerFrames(direction)
            frames.forEachIndexed { i, f ->
                val p = f.persons[0].smoothed.toMutableList()
                val k = LM.leftAnkle
                val noise = ((i * 7919) % 17 - 8).toDouble()
                p[k] = Landmark(p[k].x + (noise + (if (i % 53 == 0) 200 else 0)) / W, p[k].y + (noise / 2) / H, 0.0, 0.9)
                frames[i] = f.withPose(p)
            }
            val lm = legModel(frames, 0, Side.Left, W, H, 0.5)
            assertNotNull(lm.thighT)
            val rel = lm.foot.mapIndexedNotNull { i, f -> if (f != null && i / 30.0 > 2 && i / 30.0 < 18) f.x - (600 + direction * -40 * (i / 30.0)) else null }
            assertTrue(rel.max() - rel.min() < 25)
            val T = lm.torsoPx
            lm.knee.forEachIndexed { i, k ->
                if (k == null) return@forEachIndexed
                val hp = frames[i].persons[0].smoothed[LM.leftHip]
                val th = hypot(k.x - hp.x * W, k.y - hp.y * H) / T
                assertTrue(abs(th - lm.thighT!!) < 0.25)
            }
        }
    }

    @Test fun `voet en onderbeen blijven aanwezig als de voetdetecties wegvallen`() {
        val full = legModel(rowerFrames(1), 0, Side.Left, W, H, 0.5)
        val gap = rowerFrames(1)
        for (i in 200 until 350) {
            val p = gap[i].persons[0].smoothed.toMutableList()
            p[LM.leftAnkle] = Landmark(0.5, 0.5, 0.0, 0.05)
            p[LM.rightAnkle] = Landmark(0.5, 0.5, 0.0, 0.05)
            gap[i] = gap[i].withPose(p)
        }
        val lm = legModel(gap, 0, Side.Left, W, H, 0.5)
        for (i in 200 until 350) {
            assertNotNull(lm.foot[i]); assertNotNull(lm.knee[i])
            assertTrue(abs(lm.foot[i]!!.x - full.foot[i]!!.x) < 5)
            assertTrue(abs(lm.foot[i]!!.y - full.foot[i]!!.y) < 5)
        }
    }

    @Test fun `een verloren roeier verbergt het been mee`() {
        val frames = rowerFrames(1)
        for (i in 250 until 300) frames[i] = Frame(i, frames[i].timeSec, emptyList())
        val lm = legModel(frames, 0, Side.Left, W, H, 0.5)
        for (i in 250 until 300) { assertNull(lm.foot[i]); assertNull(lm.knee[i]) }
        assertNotNull(lm.foot[249]); assertNotNull(lm.foot[300])
    }

    @Test fun `zonder genoeg punten geen model`() {
        assertTrue(legModel(rowerFrames(1, 0.2), 0, Side.Left, W, H, 0.5).foot.all { it == null })
    }

    // ---- polspoort ----
    private fun wristFrames(n: Int, wristAt: (Int) -> Triple<Double, Double, Double>, elbow: Boolean = false): List<Frame> = (0 until n).map { i ->
        val pose = blankPose(0.5, 0.5, 0.95)
        pose[LM.leftShoulder] = Landmark(0.5, 0.3, 0.0, 0.95)
        pose[LM.leftHip] = Landmark(0.5, 0.3 + 100 / H, 0.0, 0.95)
        pose[LM.leftKnee] = Landmark(0.6, 0.55, 0.0, 0.95)
        if (elbow) pose[LM.leftElbow] = Landmark(0.55, 0.62, 0.0, 0.95)
        val (x, y, v) = wristAt(i)
        pose[LM.leftWrist] = Landmark(x, y, 0.0, v)
        frameOf(i, i / 30.0, pose)
    }

    @Test fun `polspoort - handen dicht bij de knie blijven geldig, sprong en pols onder de knie niet`() {
        assertTrue(wristPlausible(wristFrames(30, { Triple(0.6, 0.54, 0.95) }), 0, Side.Left, W, H, 0.5).all { it })
        val ok = wristPlausible(wristFrames(30, { i -> if (i == 10) Triple(0.9, 0.3, 0.95) else Triple(0.6, 0.5, 0.95) }), 0, Side.Left, W, H, 0.5)
        assertFalse(ok[10])
        assertTrue(ok[9] && ok[11] && ok[5])
        assertTrue(wristPlausible(wristFrames(30, { Triple(0.6, 0.7, 0.95) }), 0, Side.Left, W, H, 0.5).none { it })
    }

    @Test fun `pols via de onderarm - identiteitstoets en terugval`() {
        val gate = DEFAULT_WRIST_GATE.copy(forearmCheck = true)
        val f = wristFrames(40, { Triple(0.6, 0.62, 0.95) }, elbow = true)
        assertTrue(wristPlausible(f, 0, Side.Left, W, H, 0.5).none { it })
        assertTrue(wristPlausible(f, 0, Side.Left, W, H, 0.5, gate).all { it })
        val far = wristFrames(40, { i -> if (i in 10 until 20) Triple(0.95, 0.62, 0.95) else Triple(0.6, 0.62, 0.95) }, elbow = true)
        val ok = wristPlausible(far, 0, Side.Left, W, H, 0.5, gate)
        assertTrue(ok.subList(10, 20).none { it })
        assertTrue(ok[5] && ok[25])
        val gapF = wristFrames(40, { i -> if (i in 10 until 14) Triple(0.6, 0.62, 0.1) else Triple(0.6, 0.62, 0.95) }, elbow = true)
        val wt = wristTrack(gapF, 0, Side.Left, W, H, 0.5, gate)
        assertEquals(WristSource.Measured, wt.source[5])
        assertEquals(WristSource.Forearm, wt.source[11])
        assertEquals(0.6 * W, wt.pos[11]!!.x, 0.5)
        assertEquals(0.62 * H, wt.pos[11]!!.y, 0.5)
        val long = wristFrames(40, { i -> if (i >= 5) Triple(0.6, 0.62, 0.1) else Triple(0.6, 0.62, 0.95) }, elbow = true)
        assertNull(wristTrack(long, 0, Side.Left, W, H, 0.5, gate).pos[35])
    }

    @Test fun `clampReach - harde grenzen voor de heup-voet-afstand`() {
        val hip = Pt(0.0, 0.0)
        val far = clampReach(hip, Pt(300.0, 400.0), 20.0, 100.0, Pt(0.0, 1.0))
        assertTrue(far.clamped)
        assertEquals(100.0, hypot(far.foot.x, far.foot.y), 1e-9)
        assertEquals(300.0 / 400, far.foot.x / far.foot.y, 1e-9)
        val near = clampReach(hip, Pt(3.0, 4.0), 40.0, 100.0, Pt(0.0, 1.0))
        assertEquals(40.0, hypot(near.foot.x, near.foot.y), 1e-9)
        assertEquals(Pt(40.0, 0.0), clampReach(hip, Pt(0.0, 0.0), 40.0, 100.0, Pt(1.0, 0.0)).foot)
        val ok = clampReach(hip, Pt(30.0, 40.0), 20.0, 100.0, Pt(0.0, 1.0))
        assertFalse(ok.clamped)
        assertEquals(Pt(30.0, 40.0), ok.foot)
    }

    @Test fun `slewLimit beperkt een sprong tot de maximale snelheid`() {
        val out = slewLimit(listOf(0.0, 1.0, 2.0, 3.0, 4.0), listOf(Pt(0.0, 0.0), Pt(0.1, 0.0), Pt(5.0, 0.0), Pt(5.0, 0.0), null), Pt(0.0, 0.0), 0.3)
        assertEquals(0.1, out[1]!!.x, 1e-9)
        assertEquals(0.4, out[2]!!.x, 1e-9)
        assertEquals(0.7, out[3]!!.x, 1e-9)
        assertNull(out[4])
    }

    // ---- onmogelijk been door een fout bootkader ----
    private fun wrongFrames(seconds: Int, wrongSwing: Boolean): List<Frame> = (0 until seconds * FPS).map { i ->
        val t = i.toDouble() / FPS
        val pan = -30 * t
        val phase = 0.5 - 0.5 * cos((2 * PI * t) / 2.4)
        val hipX = 600 - (50 + 90 * phase) + pan
        val pose = blankPose(0.5, 0.5, 0.0)
        pose.put(LM.leftHip, hipX, 420.0)
        pose.put(LM.leftShoulder, hipX, 320.0)
        pose.put(LM.leftKnee, hipX + 60 + 40 * phase, 400 + 40 * phase, 0.9)
        pose.put(LM.leftAnkle, 600 + pan, 500.0, 0.9)
        val tx = if (wrongSwing) pan + 2 * 90 * phase else pan
        frameOf(i, t, pose, BoatSample(tx, 0.0, true, 50))
    }

    private val catches = List(8) { 2 + it * 2.4 }

    @Test fun `goed kader - hull blijft de bron, geen terugval`() {
        val f = wrongFrames(20, false)
        val lm = legModel(f, 0, Side.Left, W, H, 0.5, DEFAULT_LEG_PARAMS, catches, buildBoatFrame(f, 0, Side.Left, W, H))
        assertTrue(lm.strokes.all { it.source == BoatKind.Hull && !it.uncertain })
        assertEquals(0, lm.ref.count { it == BoatKind.HipMean })
        assertTrue(lm.clampedFraction < 0.05)
    }

    @Test fun `fout kader - terugval op het heupgemiddelde, voet nooit bij de heup of buiten bereik`() {
        val f = wrongFrames(20, true)
        val b = buildBoatFrame(f, 0, Side.Left, W, H)
        val lm = legModel(f, 0, Side.Left, W, H, 0.5, DEFAULT_LEG_PARAMS, catches, b)
        val leg = (lm.thighT!! + lm.shankT!!) * lm.torsoPx
        assertTrue(lm.strokes.count { it.source == BoatKind.HipMean } >= 5)
        var minD = Double.POSITIVE_INFINITY
        var maxD = 0.0
        lm.foot.forEachIndexed { i, ft ->
            if (ft == null) return@forEachIndexed
            val hp = f[i].persons[0].smoothed[LM.leftHip]
            val d = hypot(ft.x - hp.x * W, ft.y - hp.y * H)
            minD = min(minD, d); maxD = max(maxD, d)
        }
        assertTrue(minD >= DEFAULT_LEG_PARAMS.minReachFrac * leg - 1e-6)
        assertTrue(maxD <= DEFAULT_LEG_PARAMS.maxReachFactor * leg + 1e-6)
        val rel = lm.foot.mapIndexedNotNull { i, ft -> if (ft != null && i / FPS.toDouble() > 4 && i / FPS.toDouble() < 18) ft.x + 30 * (i / FPS.toDouble()) else null }
        assertTrue(rel.max() - rel.min() < 0.5 * lm.torsoPx)
        val noFb = legModel(f, 0, Side.Left, W, H, 0.5, DEFAULT_LEG_PARAMS, catches, b, false)
        assertTrue(noFb.strokes.all { it.source == BoatKind.Hull })
    }

    @Test fun `assessedProfiles meldt per slag dat het voetanker op de terugval draait`() {
        val cycles = catches.dropLast(1).mapIndexed { k, c -> Cycle(c, c + 1, catches[k + 1]) }
        val r = assessedProfiles(wrongFrames(20, true), 0, Side.Left, 1, W, H, 0.5, cycles)
        assertTrue(r.legs.strokes.isNotEmpty())
        assertTrue(r.profiles.count { it.quality?.legs?.source == BoatKind.HipMean } >= 4)
        val good = assessedProfiles(wrongFrames(20, false), 0, Side.Left, 1, W, H, 0.5, cycles)
        assertTrue(good.profiles.all { it.quality?.legs?.source != BoatKind.HipMean })
    }
}
