package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sqrt

// Spiegel van lab/tests: oneEuro, geometry (+ frameSignals), direction, estimate.

class OneEuroTest {
    private val P = OneEuroParams(1.0, 0.0, 1.0)

    @Test fun `geeft de eerste waarde ongewijzigd terug`() = assertEquals(3.5, OneEuroFilter(P).filter(3.5, 0.0))

    @Test fun `laat een constante waarde ongemoeid`() {
        val f = OneEuroFilter(P)
        var y = 0.0
        for (i in 0 until 50) y = f.filter(2.0, i / 30.0)
        assertEquals(2.0, y, 1e-10)
    }

    @Test fun `vermindert ruis op een stilstaand signaal sterk`() {
        val r = rng(7.0)
        val f = OneEuroFilter(OneEuroParams(1.0, 0.0, 1.0))
        val noisy = ArrayList<Double>()
        val out = ArrayList<Double>()
        for (i in 0 until 300) {
            val x = 0.5 + 0.02 * gauss(r)
            noisy.add(x)
            out.add(f.filter(x, i / 30.0))
        }
        fun sd(a: List<Double>): Double {
            val m = a.sum() / a.size
            return sqrt(a.sumOf { (it - m) * (it - m) } / a.size)
        }
        assertTrue(sd(out.drop(30)) < 0.5 * sd(noisy.drop(30)))
    }

    @Test fun `volgt een snelle sprong met hogere beta sneller`() {
        fun lag(beta: Double): Double {
            val f = OneEuroFilter(OneEuroParams(1.0, beta, 1.0))
            for (i in 0 until 30) f.filter(0.0, i / 30.0)
            var y = 0.0
            for (i in 30 until 40) y = f.filter(1.0, i / 30.0)
            return 1 - y
        }
        assertTrue(lag(50.0) < lag(0.0))
    }

    @Test fun `negeert een niet-oplopende tijdstap`() {
        val f = OneEuroFilter(P)
        f.filter(1.0, 1.0)
        assertEquals(1.0, f.filter(5.0, 1.0))
    }

    private fun pose(x: Double): Pose = List(33) { Landmark(x, 0.5, 0.0, 0.9) }

    @Test fun `smoothFrames bewaart ruwe waarden en filtert x y z maar niet de zichtbaarheid`() {
        val raw = (0..2).map { RawFrame(it, it / 30.0, listOf(pose(if (it % 2 == 1) 0.6 else 0.4))) }
        val out = smoothFrames(raw, OneEuroParams(1.0, 0.0, 1.0))
        assertEquals(0.6, out[1].persons[0].raw[0].x)
        assertTrue(out[1].persons[0].smoothed[0].x < 0.6)
        assertEquals(0.9, out[1].persons[0].smoothed[0].v)
    }

    @Test fun `smoothFrames start opnieuw na een lange onderbreking zonder persoon`() {
        val raw = listOf(RawFrame(0, 0.0, listOf(pose(0.2))), RawFrame(1, 2.0, listOf(pose(0.8))))
        assertEquals(0.8, smoothFrames(raw, OneEuroParams(1.0, 0.0, 1.0))[1].persons[0].smoothed[0].x)
    }
}

class GeometryTest {
    @Test fun `hoeken`() {
        assertEquals(90.0, angleAt(Pt(1.0, 0.0), Pt(0.0, 0.0), Pt(0.0, 1.0))!!, 1e-10)
        assertEquals(180.0, angleAt(Pt(-1.0, 0.0), Pt(0.0, 0.0), Pt(2.0, 0.0))!!, 1e-10)
        assertEquals(60.0, angleAt(Pt(1.0, 0.0), Pt(0.0, 0.0), Pt(0.5, sqrt(3.0) / 2))!!, 1e-10)
        val a = Pt(3.0, 1.0); val b = Pt(0.0, 0.0); val c = Pt(-1.0, 4.0)
        assertEquals(angleAt(a, b, c)!!, angleAt(c, b, a)!!, 1e-10)
        assertNull(angleAt(Pt(0.0, 0.0), Pt(0.0, 0.0), Pt(1.0, 1.0)))
    }

    @Test fun `romphelling`() {
        val hip = Pt(0.0, 0.0)
        assertEquals(0.0, inclinationFromVertical(hip, Pt(0.0, -1.0), 1)!!, 1e-10)
        assertEquals(45.0, inclinationFromVertical(hip, Pt(1.0, -1.0), 1)!!, 1e-10)
        assertEquals(45.0, inclinationFromVertical(hip, Pt(-1.0, -1.0), -1)!!, 1e-10)
        assertEquals(-45.0, inclinationFromVertical(hip, Pt(-1.0, -1.0), 1)!!, 1e-10)
        assertEquals(90.0, inclinationFromVertical(hip, Pt(2.0, 0.0), 1)!!, 1e-10)
    }

    private fun base(): MutableList<Landmark> = blankPose(0.0, 0.0, 0.9)
    private fun MutableList<Landmark>.put(i: Int, x: Double, y: Double) { this[i] = Landmark(x / 1000, y / 1000, 0.0, 0.9) }

    @Test fun `frameSignals met bekende geometrie, richting +1`() {
        val p = base()
        p.put(LM.leftHip, 500.0, 500.0); p.put(LM.leftShoulder, 500.0, 300.0)
        p.put(LM.leftKnee, 700.0, 500.0); p.put(LM.leftAnkle, 700.0, 700.0)
        p.put(LM.leftElbow, 500.0, 400.0); p.put(LM.leftWrist, 700.0, 400.0)
        val s = frameSignals(p, Side.Left, 1, 1000.0, 1000.0, 0.5)
        assertEquals(90.0, s.kneeAngleDeg!!, 1e-6)
        assertEquals(90.0, s.hipAngleDeg!!, 1e-6)
        assertEquals(0.0, s.trunkInclinationDeg!!, 1e-6)
        assertEquals(90.0, s.elbowAngleDeg!!, 1e-6)
        assertEquals(1.0, s.handPosition!!, 1e-6)
    }

    @Test fun `gespiegeld beeld met richting -1 geeft dezelfde waarden`() {
        val p = base()
        p.put(LM.leftHip, 500.0, 500.0); p.put(LM.leftShoulder, 500.0, 300.0)
        p.put(LM.leftKnee, 300.0, 500.0); p.put(LM.leftAnkle, 300.0, 700.0)
        p.put(LM.leftElbow, 500.0, 400.0); p.put(LM.leftWrist, 300.0, 400.0)
        val s = frameSignals(p, Side.Left, -1, 1000.0, 1000.0, 0.5)
        assertEquals(90.0, s.kneeAngleDeg!!, 1e-6)
        assertEquals(1.0, s.handPosition!!, 1e-6)
    }

    @Test fun `punten onder de zichtbaarheidsdrempel geven null`() {
        val p = base()
        p.put(LM.leftHip, 500.0, 500.0); p.put(LM.leftShoulder, 500.0, 300.0)
        p[LM.leftWrist] = Landmark(0.7, 0.4, 0.0, 0.2)
        val s = frameSignals(p, Side.Left, 1, 1000.0, 1000.0, 0.5)
        assertNull(s.handPosition)
        assertEquals(0.0, s.trunkInclinationDeg!!, 1e-6)
    }

    @Test fun `houdt rekening met de beeldverhouding`() {
        val p = base()
        p[LM.leftHip] = Landmark(0.5, 0.5, 0.0, 0.9)
        p[LM.leftShoulder] = Landmark(0.5, 0.3, 0.0, 0.9)
        p[LM.leftWrist] = Landmark(0.6, 0.4, 0.0, 0.9)
        assertEquals(1.0, frameSignals(p, Side.Left, 1, 2000.0, 1000.0, 0.5).handPosition!!, 1e-6)
    }
}

class DirectionTest {
    @Test fun `herkent de richting in beide kanten`() {
        for (dir in intArrayOf(1, -1)) {
            val frames = smoothFrames(makeRowerFrames(24.0, dir, durationSec = 10.0), DEFAULT_PARAMS.smoothing)
            val r = detectDirection(frames, 1280.0, 0.5)
            assertEquals(dir, r.direction)
            assertTrue(r.confidence > 0.95)
        }
    }

    @Test fun `confidence 0 zonder bruikbare punten`() {
        val r = detectDirection(emptyList(), 1280.0, 0.5)
        assertEquals(1, r.direction)
        assertEquals(0.0, r.confidence)
    }

    @Test fun `kiest de zijde met de hoogste zichtbaarheid`() {
        val frames = smoothFrames(makeRowerFrames(24.0, 1, durationSec = 3.0), DEFAULT_PARAMS.smoothing)
        val scores = sideVisibilityScores(frames)
        assertTrue(scores.left > scores.right)
        assertEquals(Side.Left, pickSide(scores))
        assertEquals(Side.Right, pickSide(SideScores(0.4, 0.8)))
    }
}

class EstimateTest {
    private val o = pointFuse(1.0)
    private fun c(x: Double?, conf: Double, src: String) = Candidate(x?.let { Pt(it, 0.0) }, conf, src)

    @Test fun `kiest de eerste bruikbare en meldt de bron`() {
        val r = fuse(listOf(Candidate<Pt>(null, 0.9, "a"), Candidate(Pt(1.0, 2.0), 0.5, "b")), o)!!
        assertEquals("b", r.source)
        assertEquals(Pt(1.0, 2.0), r.value)
        assertEquals(0.5, r.confidence, 1e-9)
    }

    @Test fun `combineert eensgezinde schatters vertrouwensgewogen met hoger vertrouwen`() {
        val r = fuse(listOf(c(0.0, 0.6, "a"), c(0.5, 0.3, "b")), o)!!
        assertEquals("a+b", r.source)
        assertEquals((0.0 * 0.6 + 0.5 * 0.3) / 0.9, r.value.x, 1e-9)
        assertTrue(r.confidence > 0.6)
    }

    @Test fun `verlaagt het vertrouwen bij onenigheid en onDisagree kan de winnaar wisselen`() {
        val a = c(0.0, 0.8, "a")
        val b = c(5.0, 0.5, "b")
        val r1 = fuse(listOf(a, b), pointFuse(1.0, disagreementPenalty = 0.5))!!
        assertEquals("a (oneens: b)", r1.source)
        assertEquals(0.4, r1.confidence, 1e-9)
        val r2 = fuse(listOf(a, b), pointFuse(1.0, onDisagree = { _, others -> others[0] }))!!
        assertEquals("b (oneens: a)", r2.source)
        assertEquals(5.0, r2.value.x)
    }

    @Test fun `valt terug in prioriteit en geeft null zonder kandidaten`() {
        assertNull(fuse(listOf(Candidate<Pt>(null, 1.0, "a")), o))
        val opts = FuseOptions<Pt>(o.agree, o.blend, minConfidence = 0.3)
        assertEquals("b", fuse(listOf(c(1.0, 0.1, "a"), c(1.0, 0.4, "b")), opts)!!.source)
        assertNotNull(PI)
    }
}
