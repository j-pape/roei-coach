package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

/** Mirror of lab/tests/crew.test.ts (building blocks, verdicts, synthetic sub-frame test) plus parity with the lab on J06 (stroke seat + bow). */
class CrewTest {
    private val W = 1920.0
    private val H = 1080.0

    // ---- building blocks ----
    private val grid = List(300) { it / 30.0 }
    private fun mkSeat(f: (Double) -> Double) = SeatSignals(grid, grid.map(f), grid.map(f), grid.map(f), 60.0)

    @Test
    fun pearsonAndParabola() {
        assertEquals(0.99838144, pearson(listOf(1.0, 2.0, 3.0, 4.0), listOf(2.0, 4.0, 6.0, 8.5))!!, 1e-6)
        assertNull(pearson(listOf(1.0, 1.0, 1.0), listOf(1.0, 2.0, 3.0)))
        assertEquals(0.0, parabolicPeak(0.8, 1.0, 0.8, 1.0 / 30)!!, 1e-12)
        assertEquals(0.25, parabolicPeak(-(1.25 * 1.25), -(0.25 * 0.25), -(0.75 * 0.75), 1.0)!!, 1e-12)
        assertNull(parabolicPeak(1.0, 1.0, 1.0, 1.0))
    }

    @Test
    fun windowLagFindsPureShiftWithSubFramePrecision() {
        val f = { t: Double -> sin(2 * PI * 0.45 * t) + 0.3 * sin(2 * PI * 0.9 * t + 1) }
        for (d in listOf(0.0, 0.01, 0.017, -0.05, 0.1)) {
            val r = windowLag(mkSeat(f), mkSeat { t -> f(t - d) }, 4.0, 5.0)
            assertNotNull(r.lagSec)
            assertTrue(abs(r.lagSec!! - d) < 0.004, "lag $d: ${r.lagSec}")
            assertTrue(r.peak!! > 0.99)
        }
    }

    @Test
    fun windowLagGivesNullOutsideRecordingForFlatSignalAndOutsideSearchRange() {
        val f = { t: Double -> sin(2 * PI * 0.45 * t) }
        assertNull(windowLag(mkSeat(f), mkSeat(f), -0.5, 0.5).lagSec)
        assertNull(windowLag(mkSeat { 1.0 }, mkSeat(f), 4.0, 5.0).lagSec)
        assertNull(windowLag(mkSeat(f), mkSeat { t -> f(t - 0.45) }, 4.0, 5.0).lagSec)
    }

    @Test
    fun turningTimeParabola() {
        val sig = grid.map { t -> -((t - 5.013) * (t - 5.013)) }
        assertEquals(5.013, turningTime(grid, sig, 4.5, 5.5, true)!!, 1e-6)
        assertNull(turningTime(grid, sig, 4.5, 5.5, false))
        assertNull(turningTime(grid, sig, 5.3, 5.5, true))
    }

    @Test
    fun pairStrokesMatchesOnCatchAndFinish() {
        val ref = listOf(Cycle(1.0, 1.8, 3.0), Cycle(3.0, 3.8, 5.0), Cycle(5.0, 5.8, 7.0))
        val seat = listOf(Cycle(3.1, 3.7, 5.1), Cycle(0.9, 1.9, 3.1), Cycle(5.6, 6.3, 7.0))
        assertEquals(listOf(1, 0, null), pairStrokes(ref, seat))
    }

    @Test
    fun mulberryAndBootstrapAreDeterministicAndEqualToTheLab() {
        val r = Mulberry32(12345)
        assertEquals(0.9797282677609473, r.next(), 1e-12)
        assertEquals(0.3067522644996643, r.next(), 1e-12)
        assertEquals(0.484205421525985, r.next(), 1e-12)
        val v = listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0, 70.0)
        val ci = bootstrapMedian(v)!!
        assertTrue(ci.lo < ci.hi)
        assertEquals(ci.lo, bootstrapMedian(v)!!.lo, 0.0)
        assertNull(bootstrapMedian(listOf(1.0)))
    }

    // ---- verdicts ----
    private val turn = { v: Double -> List(6) { v } }

    @Test
    fun verdictsPerStrokeNeverDefinitive() {
        assertEquals(CrewKind.None, crewStatement(CrewStatementInput(null, true)).kind)
        assertEquals(CrewKind.None, crewStatement(CrewStatementInput(200.0, false)).kind)
        assertEquals(CrewKind.Within, crewStatement(CrewStatementInput(49.9, true)).kind)
        assertEquals(CrewKind.Within, crewStatement(CrewStatementInput(-30.0, true)).kind)
        assertEquals(CrewKind.Possible, crewStatement(CrewStatementInput(60.0, true)).kind)
        assertEquals(CrewKind.Possible, crewStatement(CrewStatementInput(-400.0, true)).kind)
    }

    @Test
    fun sessionLevel() {
        assertEquals(CrewSessionKind.None, crewSessionSummary(listOf(80.0, 90.0, 70.0, 85.0)).kind)
        assertEquals(CrewSessionKind.Within, crewSessionSummary(listOf(10.0, -20.0, 30.0, 5.0, -10.0, 20.0)).kind)
        assertEquals(CrewSessionKind.Possible, crewSessionSummary(listOf(-61.0, -62.0, -63.0, -60.0, -64.0, -65.0)).kind)
        assertEquals(CrewSessionKind.Within, crewSessionSummary(listOf(-40.0, -35.0, -45.0, -38.0, -42.0, -37.0)).kind)
        assertEquals(CrewSessionKind.Possible, crewSessionSummary(listOf(80.0, 90.0, 70.0, 85.0, 75.0, 95.0, 60.0), turn(80.0)).kind)
        val firm = listOf(120.0, 130.0, 110.0, 125.0, 115.0, 135.0, 140.0)
        assertEquals(CrewSessionKind.Statement, crewSessionSummary(firm, turn(120.0)).kind)
        assertEquals(CrewSessionKind.Statement, crewSessionSummary(firm.map { -it }, turn(-120.0)).kind)
        assertEquals(CrewSessionKind.Possible, crewSessionSummary(firm).kind)
        assertEquals(CrewSessionKind.Possible, crewSessionSummary(firm, turn(-120.0)).kind)
        assertEquals(CrewSessionKind.Possible, crewSessionSummary(firm, turn(60.0)).kind)
        assertTrue(crewSessionSummary(listOf(150.0, -90.0, 200.0, -120.0, 140.0, 130.0, -100.0, 160.0), turn(150.0)).kind != CrewSessionKind.Statement)
    }

    @Test
    fun verdictIsUncertainWithTooFewStrokesOrTooLargeSpread() {
        val stable = crewSessionSummary(listOf(-30.0, -35.0, -25.0, -30.0, -32.0, -28.0))
        assertEquals(CrewVerdict.Within, crewVerdict(stable, stable))
        val wild = crewSessionSummary(listOf(40.0, -60.0, 100.0, -30.0, 70.0, -20.0))
        assertEquals(CrewVerdict.Uncertain, crewVerdict(wild, stable))
        assertEquals(CrewVerdict.Uncertain, crewVerdict(crewSessionSummary(listOf(1.0, 2.0)), stable))
        assertEquals(CrewVerdict.Uncertain, crewVerdict(null, stable))
    }

    @Test
    fun consistency() {
        val r = crewSessionSummary(listOf(-30.0, -35.0, -25.0, -30.0, -32.0, -28.0))
        assertTrue(r.sdMs!! < 10)
        assertEquals(true, crewStable(r.sdMs, true))
        assertEquals(false, crewStable(80.0, false))
        assertNull(crewStable(null, true))
    }

    // ---- J06: parity with the lab ----
    private class J06(
        val strokeFrames: List<Frame>, val bowFrames: List<Frame>, val boat: BoatFrame, val side: Side, val bowSide: Side, val dir: Int,
        val ref: SeatSignals, val bow: SeatSignals, val cycles: List<Cycle>, val gold: kotlinx.serialization.json.JsonElement,
        val rawStroke: List<RawFrame>, val base: AnalysisParams,
    )

    private fun loadJ06(): J06 {
        val doc = Golden.load("J06")
        val g = Golden.load("J06-crew")
        val base = Golden.params(doc["params"]["base"])
        val raw = Golden.rawFrames(doc["input"])
        val fs = smoothFrames(raw, base.smoothing)
        // the boat is one rigid body: the boat frame (hull tracking) of the stroke seat also applies to the bow
        val rawB = g["bow"]["frames"].arr().mapIndexed { i, f ->
            val a = f["p"].arr()
            RawFrame(f["i"].int(), f["t"].dbl(), if (a.isEmpty()) emptyList() else listOf(List(33) { k -> Landmark(a[3 * k].dbl(), a[3 * k + 1].dbl(), 0.0, a[3 * k + 2].dbl()) }), null, raw[i].boat)
        }
        val fb = smoothFrames(rawB, base.smoothing)
        val tr = derive(fs, VideoSize(W, H), base).tracks[0]
        val boat = buildBoatFrame(fs, 0, tr.side, W, H, base.boat)
        val bowSide = Side.of(g["bow"]["side"].str())
        val dir = g["direction"].int()
        assertEquals(dir, tr.direction)
        val ref = seatSignals(fs, 0, tr.side, tr.direction, W, H, 0.5, boat)
        val bow = seatSignals(fb, 0, bowSide, tr.direction, W, H, 0.5, boat)
        val cycles = g["cycles"].arr().map { Cycle(it["catchSec"].dbl(), it["finishSec"].dbl(), it["nextCatchSec"].dbl()) }
        return J06(fs, fb, boat, tr.side, bowSide, dir, ref, bow, cycles, g, raw, base)
    }

    private fun cmpSig(name: String, exp: kotlinx.serialization.json.JsonElement, got: Sig, tol: Double) {
        val a = exp.arr()
        assertEquals(a.size, got.size, name)
        for (i in a.indices) {
            val e = a[i].dblOrNull()
            val v = got[i]
            if (e == null || v == null) assertEquals(e == null, v == null, "$name[$i] presence") else assertEquals(e, v, tol, "$name[$i]")
        }
    }

    @Test
    fun j06SignalsAndTimingEqualToLab() {
        val j = loadJ06()
        val e = j.gold["expected"]
        for ((nm, s) in listOf("stroke" to j.ref, "bow" to j.bow)) {
            assertEquals(e[nm]["torsoPx"].dbl(), s.torsoPx, 1e-6, "$nm torso")
            cmpSig("$nm slide", e[nm]["slide"], s.slide, 1e-6)
            cmpSig("$nm handle", e[nm]["handle"], s.handle, 1e-6)
            cmpSig("$nm trunk", e[nm]["trunk"], s.trunk, 1e-4)
        }
        val et = e["timing"].arr()
        val em = e["metrics"].arr()
        assertEquals(et.size, j.cycles.size)
        j.cycles.forEachIndexed { k, cy ->
            val t = strokeTiming(j.ref, j.bow, cy)
            for ((nm, ev) in listOf("catch" to t.catch, "finish" to t.finish, "nextCatch" to t.nextCatch)) {
                val x = et[k][nm]
                val w = "stroke seat $k $nm"
                assertEquals(x["centre"].dblOrNull() == null, ev.centreSec == null, "$w centre present")
                x["centre"].dblOrNull()?.let { assertEquals(it, ev.centreSec!!, 1e-6, "$w centre") }
                assertEquals(x["lag"].dblOrNull() == null, ev.lagSec == null, "$w lag present")
                x["lag"].dblOrNull()?.let { assertEquals(it, ev.lagSec!!, 1e-6, "$w lag") }
                x["peak"].dblOrNull()?.let { assertEquals(it, ev.peak!!, 1e-6, "$w peak") }
                assertEquals(x["turn"].dblOrNull() == null, ev.turnSec == null, "$w turning point present")
                x["turn"].dblOrNull()?.let { assertEquals(it, ev.turnSec!!, 1e-6, "$w turning point") }
                assertEquals(x["agree"].bool(), ev.agree, "$w agree")
            }
            val m = crewStrokeMetrics(j.ref, j.bow, t)
            val mm = em[k]
            fun chk(nm: String, v: Double?, tol: Double = 1e-5) {
                val ex = mm[nm].dblOrNull()
                assertEquals(ex == null, v == null, "stroke seat $k $nm present")
                if (ex != null) assertEquals(ex, v!!, tol, "stroke seat $k $nm")
            }
            chk("driveDiffSec", m.driveDiffSec); chk("recoveryDiffSec", m.recoveryDiffSec)
            chk("trunkCatchDeg", m.trunkCatchDeg, 1e-3); chk("trunkFinishDeg", m.trunkFinishDeg, 1e-3)
            chk("trunkCatchDiffDeg", m.trunkCatchDiffDeg, 1e-3); chk("trunkFinishDiffDeg", m.trunkFinishDiffDeg, 1e-3)
            chk("slidePct", m.slidePct, 1e-3)
        }
        val sess = e["session"]
        for (nm in listOf("catch", "finish")) {
            val offs = j.cycles.mapNotNull { strokeTiming(j.ref, j.bow, it) }.mapNotNull { (if (nm == "catch") it.catch else it.finish).lagSec }.map { it * 1000 }
            val turns = j.cycles.map { strokeTiming(j.ref, j.bow, it) }.mapNotNull { (if (nm == "catch") it.catch else it.finish).turnSec }.map { it * 1000 }
            val s = crewSessionSummary(offs, turns)
            assertEquals(sess[nm]["sdMs"].dbl(), s.sdMs!!, 1e-4)
            assertEquals(sess[nm]["n"].int(), s.n)
            assertEquals(sess[nm]["medianMs"].dbl(), s.medianMs!!, 1e-4)
            assertEquals(sess[nm]["ci"]["lo"].dbl(), s.ci!!.lo, 1e-4)
            assertEquals(sess[nm]["ci"]["hi"].dbl(), s.ci.hi, 1e-4)
            assertEquals(sess[nm]["kind"].str(), s.kind.name.lowercase())
        }
    }

    // ---- crew plausibility (J06): same tests as the rest of the plausibility series ----
    @Test
    fun plausibilityCrewJ06() {
        val j = loadJ06()
        val size = VideoSize(W, H)
        val ds = derive(j.strokeFrames, size, j.base)
        val db = derive(j.bowFrames, size, j.base)
        // SPM equal per seat within 0.5 (average over the session; per stroke informational only)
        val spmS = ds.strokes.strokes.map { it.spmRobust }.average()
        val spmB = db.strokes.strokes.map { it.spmRobust }.average()
        assertTrue(abs(spmS - spmB) <= 0.5, "SPM stroke seat $spmS bow $spmB")
        // every stroke of the stroke seat has a partner
        val cal = PhaseCalibrations.forMethod(j.base.strokes.method)
        val cs = ds.strokes.strokes.map { calibrateCycle(Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec), cal) }
        val cb = db.strokes.strokes.map { calibrateCycle(Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec), cal) }
        assertTrue(pairStrokes(cs, cb).all { it != null })
        // no seat swap: the stroke seat is always (direction towards the feet) on the foot side of the bow, and at least 1 T apart
        var both = 0
        for (i in j.strokeFrames.indices) {
            val a = j.strokeFrames[i].persons.firstOrNull()?.smoothed ?: continue
            val b = j.bowFrames[i].persons.firstOrNull()?.smoothed ?: continue
            both++
            assertTrue(j.dir * (a[24].x - b[24].x) * W > 60.0, "swap or too close at frame $i")
        }
        assertTrue(both > 700)
        // offsets within the measurement margin: session verdict "within the measurement margin" for catch and finish, never definitive per stroke
        val t = cs.map { strokeTiming(j.ref, j.bow, it) }
        val sc = crewSessionSummary(t.mapNotNull { it.catch.lagSec }.map { it * 1000 }, t.mapNotNull { it.catch.turnSec }.map { it * 1000 })
        val sf = crewSessionSummary(t.mapNotNull { it.finish.lagSec }.map { it * 1000 }, t.mapNotNull { it.finish.turnSec }.map { it * 1000 })
        assertEquals(CrewVerdict.Within, crewVerdict(sc, sf))
    }

    // ---- synthetic sub-frame test (acceptance criterion 3) ----
    private fun cubic(times: List<Double>, v: List<Double>, t: Double): Double {
        val n = times.size
        if (t <= times[0]) return v[0]
        if (t >= times[n - 1]) return v[n - 1]
        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) { val m = (lo + hi) shr 1; if (times[m] <= t) lo = m else hi = m }
        val u = (t - times[lo]) / (times[hi] - times[lo])
        val p0 = v[maxOf(0, lo - 1)]
        val p1 = v[lo]
        val p2 = v[hi]
        val p3 = v[minOf(n - 1, hi + 1)]
        return 0.5 * (2 * p1 + (-p0 + p2) * u + (2 * p0 - 5 * p1 + 4 * p2 - p3) * u * u + (-p0 + 3 * p1 - 3 * p2 + p3) * u * u * u)
    }

    private fun shifted(j: J06, shiftSec: Double, sigmaPx: Double, seed: Int): List<RawFrame> {
        val raw = j.rawStroke
        val times = raw.map { it.timeSec }
        val rnd = Mulberry32(seed)
        fun gauss(): Double { val a = maxOf(rnd.next(), 1e-12); val b = rnd.next(); return sqrt(-2 * ln(a)) * cos(2 * PI * b) }
        val offX = j.boat.offset.map { it.x }
        val offY = j.boat.offset.map { it.y }
        val sx = List(33) { k -> raw.map { it.persons[0][k].x } }
        val sy = List(33) { k -> raw.map { it.persons[0][k].y } }
        return raw.mapIndexed { i, f ->
            RawFrame(f.index, f.timeSec, listOf(List(33) { k ->
                Landmark(
                    cubic(times, sx[k], times[i] - shiftSec) + (offX[i] - cubic(times, offX, times[i] - shiftSec)) / W + gauss() * sigmaPx / W,
                    cubic(times, sy[k], times[i] - shiftSec) + (offY[i] - cubic(times, offY, times[i] - shiftSec)) / H + gauss() * sigmaPx / H,
                    0.0, f.persons[0][k].v,
                )
            }))
        }
    }

    /** High-frequency measurement noise (px): second difference of the raw x series, median over the trunk parts (see lab test). */
    private fun measuredNoisePx(j: J06): Double {
        val out = ArrayList<Double>()
        for (k in listOf(11, 12, 23, 24, 15, 16)) {
            val d = ArrayList<Double>()
            for (i in 1 until j.rawStroke.size - 1) d.add(((j.rawStroke[i].persons[0][k].x - (j.rawStroke[i - 1].persons[0][k].x + j.rawStroke[i + 1].persons[0][k].x) / 2) * W) / sqrt(1.5))
            val m = d.sum() / d.size
            out.add(sqrt(d.fold(0.0) { a, b -> a + (b - m) * (b - m) } / d.size))
        }
        return crewQuantile(out, 0.5)!!
    }

    @Test
    fun syntheticShiftIsFoundAgain() {
        val j = loadJ06()
        val sigma = measuredNoisePx(j)
        assertTrue(sigma in 0.2..10.0, "noise $sigma")
        for (shiftMs in listOf(0, 10, 17, 33, 50, 100)) {
            val fr = smoothFrames(shifted(j, shiftMs / 1000.0, sigma, 1000 + shiftMs), j.base.smoothing)
            val oth = seatSignals(fr, 0, j.side, j.dir, W, H, 0.5, j.boat)
            for (isCatch in listOf(true, false)) {
                val est = j.cycles.mapNotNull { c -> strokeTiming(j.ref, oth, c).let { if (isCatch) it.catch else it.finish }.lagSec }.map { it * 1000 }
                assertTrue(est.size >= 8, "n=${est.size}")
                val med = crewMedian(est)!!
                val p90 = crewQuantile(est.map { abs(it - shiftMs) }, 0.9)!!
                println("shift $shiftMs ms ${if (isCatch) "catch" else "finish"}: n=${est.size} median ${formatFixed(med, 1)} ms, p90 |error| ${formatFixed(p90, 1)} ms (noise ${formatFixed(sigma, 2)} px)")
                assertTrue(abs(med - shiftMs) <= 15, "shift $shiftMs ${if (isCatch) "catch" else "finish"}: median $med")
            }
        }
    }

    // ---- 5c: segment differences, reference, sweep rowing (mirror of lab/tests/crew.test.ts) ----
    private fun mkTiming(d: Double, driveMs: Double = 800.0) = SequenceTiming(
        driveMs, 1400.0,
        SegmentMs(100 + d, 300.0, 600 + 2 * d), SegmentMs(700.0, 300 - d, null),
        SegmentMs(20.0, 150 + d, 400.0), SegmentMs(500.0, 100.0, 50 + d),
        SequenceVerdict.Ok, SequenceVerdict.Ok, emptyList(), emptyList(), SequenceStatement.Firm,
    )

    @Test
    fun segmentDifferencesOnTheCommonTimeAxis() {
        val r = crewSegmentDiff(mkTiming(0.0), 10.0, mkTiming(10.0), 10.03)
        assertEquals(40.0, r.drivePeak.legs!!, 1e-9)
        assertEquals(30.0, r.drivePeak.trunk!!, 1e-9)
        assertEquals(50.0, r.drivePeak.arms!!, 1e-9)
        assertEquals(30.0, r.driveOnset.legs!!, 1e-9)
        assertEquals(40.0, r.driveOnset.trunk!!, 1e-9)
        assertEquals(40.0, r.recoveryOnset.arms!!, 1e-9)
        assertEquals(20.0, r.recoveryPeak.trunk!!, 1e-9)
        assertNull(r.recoveryPeak.arms)
        assertEquals(100.0, crewSegmentDiff(mkTiming(0.0), 10.0, mkTiming(0.0, 900.0), 10.0).recoveryPeak.legs!!, 1e-9)
    }

    @Test
    fun segmentSummaryIsNeverDefinitive() {
        val v = listOf(150.0, 160.0, 140.0, 155.0, 145.0, 150.0, 148.0, 152.0)
        assertEquals(CrewSessionKind.Statement, crewSessionSummary(v, v).kind)
        assertEquals(CrewSessionKind.Possible, crewSegmentSummary(v).kind)
        assertEquals(CrewSessionKind.Within, crewSegmentSummary(listOf(10.0, 20.0, -10.0, 5.0, 0.0, 12.0)).kind)
        assertEquals(CrewSessionKind.None, crewSegmentSummary(listOf(10.0, 20.0, -10.0)).kind)
    }

    @Test
    fun crewMedianReference() {
        val r = crewMedianReference(listOf(listOf(0.0, 0.0, 0.0), listOf(30.0, 40.0, null), listOf(-10.0, 50.0, 20.0), listOf(10.0, -20.0, 60.0)))
        assertEquals(listOf(listOf(-5.0, -20.0, -20.0), listOf(25.0, 20.0, null), listOf(-15.0, 30.0, 0.0), listOf(5.0, -40.0, 40.0)), r)
        assertEquals(listOf<Double?>(null, null), crewMedianReference(listOf(listOf(0.0, 0.0), listOf(10.0, null)))[1])
    }

    @Test
    fun withoutWristTheBodyDeterminesTheLag() {
        val f = { t: Double -> cos(2 * PI * 0.45 * t) }
        val ref = mkSeat(f)
        val oth = SeatSignals(grid, grid.map { f(it - 0.05) }, grid.map { f(it - 0.2) }, grid.map { f(it - 0.05) }, 60.0)
        val cy = Cycle(4.444, 5.555, 6.666)
        val without = strokeTiming(ref, oth, cy, useHandle = false).catch
        val withH = strokeTiming(ref, oth, cy).catch
        assertTrue(abs(without.lagSec!! - 0.05) < 0.005)
        assertTrue(abs(without.turnSec!! - 0.05) < 0.005)
        assertTrue(abs(withH.lagSec!! - 0.05) > 0.02)
    }

    @Test
    fun sweepRowingSideAndDistortion() {
        assertEquals(OarSide.Port, cameraSide(1)); assertEquals(OarSide.Starboard, cameraSide(-1))
        assertEquals(false, armsBiased(OarSide.Port, 1)); assertEquals(true, armsBiased(OarSide.Starboard, 1))
        assertEquals(true, armsBiased(OarSide.Port, -1)); assertEquals(false, armsBiased(OarSide.Starboard, -1))
        assertEquals(false, armsBiased(OarSide.None, 1)); assertEquals(false, armsBiased(OarSide.None, -1))
        assertEquals(listOf(OarSide.Port, OarSide.Starboard, OarSide.Port, OarSide.Starboard), defaultOarSides(4))
    }

    // ---- 5c: segment differences on real data (J06 stroke seat + bow, parity with the lab) and plausibility ----
    private fun segTimings(j: J06, frames: List<Frame>, side: Side): List<SequenceTiming> {
        val prof = assessedProfiles(frames, 0, side, j.dir, W, H, 0.5, j.cycles, j.base.boat).profiles
        return prof.map { sequenceTiming(it) }
    }

    @Test
    fun j06SegmentDifferencesEqualToLab() {
        val j = loadJ06()
        val ts = segTimings(j, j.strokeFrames, j.side)
        val tb = segTimings(j, j.bowFrames, j.bowSide)
        val exp = j.gold["expected"]["segments"].arr()
        assertEquals(exp.size, j.cycles.size)
        var compared = 0
        j.cycles.forEachIndexed { i, cy ->
            val d = crewSegmentDiff(ts[i], cy.catchSec, tb[i], cy.catchSec)
            for ((nm, sd) in listOf("driveOnset" to d.driveOnset, "drivePeak" to d.drivePeak, "recoveryOnset" to d.recoveryOnset, "recoveryPeak" to d.recoveryPeak)) {
                for (sg in CREW_SEGMENTS) {
                    val e = exp[i][nm][sg.id].dblOrNull()
                    val v = sd[sg]
                    assertEquals(e == null, v == null, "stroke seat $i $nm ${sg.id} present")
                    if (e != null) { assertEquals(e, v!!, 1e-4, "stroke seat $i $nm ${sg.id}"); compared++ }
                }
            }
        }
        assertTrue(compared >= 60, "compared: $compared")
    }

    /**
     * Plausibility of the segment differences on J06 (stroke seat vs bow): every value within half a stroke, the median of every segment event within 250 ms, never a
     * definitive verdict (session at most "possible"), and the crew difference in catch (cross-correlation) and the difference in the legs peak are not absurdly far apart.
     */
    @Test
    fun plausibilitySegmentDifferencesJ06() {
        val j = loadJ06()
        val ts = segTimings(j, j.strokeFrames, j.side)
        val tb = segTimings(j, j.bowFrames, j.bowSide)
        val diffs = j.cycles.mapIndexed { i, cy -> crewSegmentDiff(ts[i], cy.catchSec, tb[i], cy.catchSec) }
        var firmPerStroke = 0
        for (sg in CREW_SEGMENTS) for (pick in listOf<(CrewSegmentDiff) -> SegDiff>({ it.driveOnset }, { it.drivePeak }, { it.recoveryOnset }, { it.recoveryPeak })) {
            val v = diffs.mapNotNull { pick(it)[sg] }
            assertTrue(v.all { abs(it) < 500 }, "value outside half a stroke: ${v.maxOf { abs(it) }}")
            val sum = crewSegmentSummary(v)
            assertTrue(sum.kind != CrewSessionKind.Statement, "definitive at segment level")
            if (sum.n >= CREW_MIN_STROKES) assertTrue(abs(sum.medianMs!!) < 250, "median ${sum.medianMs} for ${sg.id}")
            // never definitive per stroke: the per-stroke verdict only exists as "within" or "possible"
            for (x in v) if (crewStatement(CrewStatementInput(x, true)).kind !in listOf(CrewKind.Within, CrewKind.Possible)) firmPerStroke++
        }
        assertEquals(0, firmPerStroke)
    }

    /**
     * Sweep rowing without false alarm (5c): a crew rowing uniformly (every seat is a copy of the stroke seat, with a small random shift of at most 10 ms and the
     * measured measurement noise; alternating sides, so half of the seats have a distorted arm without wrist in the timing) must not give "possible" or "definitive", in
     * the timing nor per segment. Without wrist (cross-correlation on hip and trunk) the timing must also stay clean.
     */
    @Test
    fun sweepCrewUniformGivesNoFalseAlarm() {
        val j = loadJ06()
        val sigma = measuredNoisePx(j)
        val oar = defaultOarSides(8)
        val tRef = segTimings(j, j.strokeFrames, j.side)
        // 6.1: groups per side; every seat relative to the reference of its own group. Seat 1 (shift 0) is the reference of the second group.
        val groups = crewGroups(oar, 8, j.dir)
        val shifts = listOf(0, 0, 4, -6, 10, -3, 8, -10)
        val frs = shifts.mapIndexed { k, ms -> smoothFrames(shifted(j, ms / 1000.0, sigma, 2000 + k).mapIndexed { i, f -> RawFrame(f.index, f.timeSec, f.persons, null, j.rawStroke[i].boat) }, j.base.smoothing) }
        val sigs = frs.mapIndexed { k, f -> if (k == 0) j.ref else seatSignals(f, 0, j.side, j.dir, W, H, 0.5, j.boat) }
        for (k in 1 until 8) {
            val g = groups.first { k in it.seats }
            if (g.refSeat == k) continue
            val t = j.cycles.map { crewGroupTiming(sigs[g.refSeat], sigs[k], it, g.far) }
            val fr = frs[k]
            for (isCatch in listOf(true, false)) {
                val offs = t.mapNotNull { (if (isCatch) it.catch else it.finish).lagSec }.map { it * 1000 }
                val turns = t.mapNotNull { (if (isCatch) it.catch else it.finish).turnSec }.map { it * 1000 }
                val sum = crewGroupSummary(offs, turns, g.far)
                assertEquals(CrewSessionKind.Within, sum.kind, "seat $k (side ${oar[k]}, facing away=${g.far}) ${if (isCatch) "catch" else "finish"}: ${sum.kind} median ${sum.medianMs}")
                assertTrue(abs(sum.medianMs!! - (shifts[k] - shifts[g.refSeat])) < 15, "seat $k median ${sum.medianMs} vs ${shifts[k]}")
            }
            val tt = segTimings(j, fr, j.side)
            val d = j.cycles.mapIndexed { i, cy -> crewSegmentDiff(tRef[i], cy.catchSec, tt[i], cy.catchSec) }
            for (sg in CREW_SEGMENTS) for (pick in listOf<(CrewSegmentDiff) -> SegDiff>({ it.driveOnset }, { it.drivePeak }, { it.recoveryOnset }, { it.recoveryPeak })) {
                val sum = crewSegmentSummary(d.mapNotNull { pick(it)[sg] })
                assertTrue(sum.kind == CrewSessionKind.Within || sum.kind == CrewSessionKind.None, "seat $k ${sg.id}: ${sum.kind} median ${sum.medianMs}")
            }
        }
    }

    // ---- 6.1: groups per oar side (mirror of lab/tests/crew.test.ts) ----
    private fun grp(oar: List<OarSide>, n: Int, dir: Int) = crewGroups(oar, n, dir).map { Triple(it.oar, it.seats, it.refSeat to it.far) }

    @Test
    fun groupsTwoGroupsEvenOddWithReferenceAtTheBack() {
        assertEquals(
            listOf(Triple(OarSide.Port, listOf(0, 2, 4, 6), 0 to false), Triple(OarSide.Starboard, listOf(1, 3, 5, 7), 1 to true)),
            grp(defaultOarSides(8), 8, 1),
        )
        assertEquals(listOf(true, false), crewGroups(defaultOarSides(8), 8, -1).map { it.far })
        assertEquals(listOf(listOf(0, 2), listOf(1, 3)), crewGroups(defaultOarSides(4), 4, 1).map { it.seats })
    }

    @Test
    fun groupsAfterSideSwapAndWithSculling() {
        val g = crewGroups(listOf(OarSide.Starboard, OarSide.Port, OarSide.Port, OarSide.Starboard), 4, 1)
        assertEquals(listOf(OarSide.Starboard to listOf(0, 3), OarSide.Port to listOf(1, 2)), g.map { it.oar to it.seats })
        assertEquals(listOf(0, 1), g.map { it.refSeat })
        assertEquals(1, crewGroups(listOf(OarSide.Port, OarSide.Port, OarSide.Port, OarSide.Port), 4, 1).size)
        // a short list: the missing seat is sculling and gets its own group
        assertEquals(listOf(OarSide.Port, OarSide.None), crewGroups(listOf(OarSide.Port), 2, 1).map { it.oar })
        for (d in listOf(1, -1)) {
            val s = crewGroups(List(4) { OarSide.None }, 4, d)
            assertEquals(1, s.size); assertEquals(listOf(0, 1, 2, 3), s[0].seats); assertEquals(0, s[0].refSeat); assertEquals(false, s[0].far)
            assertEquals(1, crewGroups(emptyList(), 2, d).size)
        }
    }

    @Test
    fun groupOfOneRowerAndCrewAverageOnlyFromThree() {
        assertEquals(listOf(false, false), crewGroups(defaultOarSides(2), 2, 1).map { it.comparable })
        assertEquals(listOf(true, true), crewGroups(defaultOarSides(4), 4, 1).map { it.comparable })
        assertEquals(listOf(false, false), crewGroups(defaultOarSides(4), 4, 1).map { it.hasMedian })
        assertEquals(listOf(true, true), crewGroups(defaultOarSides(8), 8, 1).map { it.hasMedian })
        assertEquals(false, CrewGroup(OarSide.Port, listOf(0, 2), 0, false).hasMedian)
        assertEquals(true, CrewGroup(OarSide.Port, listOf(0, 2, 4), 0, false).hasMedian)
        val three = listOf(listOf(0.0, 0.0, 0.0), listOf(30.0, 40.0, null), listOf(-10.0, 50.0, 20.0))
        assertEquals(crewMedianReference(three), crewGroupMedianReference(three))
        assertEquals(listOf(listOf<Double?>(null, null, null), listOf<Double?>(null, null, null)), crewGroupMedianReference(listOf(listOf(0.0, 0.0, 0.0), listOf(10.0, 20.0, 30.0))))
    }

    @Test
    fun facingAwaySideOnlyHipAndTrunkAndNeverDefinitive() {
        val f = { t: Double -> cos(2 * PI * 0.45 * t) }
        val ref = mkSeat(f)
        val oth = SeatSignals(grid, grid.map { f(it - 0.05) }, grid.map { f(it - 0.2) }, grid.map { f(it - 0.05) }, 60.0)
        val cy = Cycle(4.444, 5.555, 6.666)
        val far = crewGroupTiming(ref, oth, cy, true).catch
        val near = crewGroupTiming(ref, oth, cy, false).catch
        assertTrue(abs(far.lagSec!! - 0.05) < 0.005)
        assertTrue(abs(far.turnSec!! - 0.05) < 0.005)
        assertTrue(abs(near.lagSec!! - 0.05) > 0.02)
        val bad = SeatSignals(grid, grid.map(f), grid.map { f(it - 0.3) }, grid.map(f), 60.0)
        assertEquals(far.lagSec!!, crewGroupTiming(bad, oth, cy, true).catch.lagSec!!, 1e-9)
        val v = listOf(120.0, 130.0, 110.0, 125.0, 115.0, 135.0, 140.0)
        val turns = v.map { 120.0 }
        assertEquals(CrewSessionKind.Statement, crewGroupSummary(v, turns, false).kind)
        assertEquals(CrewSessionKind.Possible, crewGroupSummary(v, turns, true).kind)
        assertEquals(CrewSessionKind.Possible, crewGroupSummary(v.map { -it }, turns.map { -it }, true).kind)
        assertEquals(CrewSessionKind.Within, crewGroupSummary(listOf(10.0, -20.0, 30.0, 5.0, -10.0, 20.0), emptyList(), true).kind)
        assertEquals(CrewSessionKind.None, crewGroupSummary(listOf(80.0, 90.0, 70.0, 85.0), emptyList(), true).kind)
    }

    /** Parity with the lab: artificial sweep crew from J06 (six seats, even = stroke-seat series, odd = bow series, shifted with the same `sampleAt` shift as the lab). */
    @Test
    fun j06SweepCrewEqualToLab() {
        val j = loadJ06()
        val sw = j.gold["expected"]["sweep"]
        val shifts = sw["shiftsMs"].arr().map { it.dbl() }
        fun shiftSig(sg: Sig, times: List<Double>, dt: Double): Sig = times.map { sampleAt(times, sg, it - dt, 0.2) }
        val sigs = shifts.mapIndexed { k, ms ->
            val s = if (k % 2 == 0) j.ref else j.bow
            SeatSignals(s.times, shiftSig(s.slide, s.times, ms / 1000.0), shiftSig(s.handle, s.times, ms / 1000.0), shiftSig(s.trunk, s.times, ms / 1000.0), s.torsoPx)
        }
        val oar = defaultOarSides(shifts.size)
        assertEquals(sw["oar"].arr().map { it.str() }, oar.map { it.id })
        val groups = crewGroups(oar, shifts.size, j.dir)
        val eg = sw["groups"].arr()
        assertEquals(eg.size, groups.size)
        fun kindOf(k: CrewSessionKind) = k.name.lowercase()
        groups.forEachIndexed { gi, g ->
            val e = eg[gi]
            assertEquals(e["oar"].str(), g.oar.id)
            assertEquals(e["seats"].arr().map { it.int() }, g.seats)
            assertEquals(e["refSeat"].int(), g.refSeat)
            assertEquals(e["far"].bool(), g.far)
            assertEquals(e["hasMedian"].bool(), g.hasMedian)
            assertEquals(e["comparable"].bool(), g.comparable)
            val lags = HashMap<String, MutableList<List<Double?>>>()
            val turns = HashMap<String, MutableList<List<Double?>>>()
            g.seats.forEachIndexed { mi, k ->
                val em = e["members"].arr()[mi]
                assertEquals(em["seat"].int(), k)
                val ref = k == g.refSeat
                assertEquals(em["ref"].bool(), ref)
                val t = if (ref) null else j.cycles.map { crewGroupTiming(sigs[g.refSeat], sigs[k], it, g.far) }
                for (kind in listOf("catch", "finish")) {
                    val l = if (t == null) j.cycles.map { 0.0 } else t.map { (if (kind == "catch") it.catch else it.finish).lagSec?.times(1000) }
                    val tu = if (t == null) j.cycles.map { 0.0 } else t.map { (if (kind == "catch") it.catch else it.finish).turnSec?.times(1000) }
                    lags.getOrPut(kind) { ArrayList() }.add(l)
                    turns.getOrPut(kind) { ArrayList() }.add(tu)
                }
                if (t == null) return@forEachIndexed
                t.forEachIndexed { i, st ->
                    for ((nm, ev) in listOf("catch" to st.catch, "finish" to st.finish)) {
                        val x = em["timing"].arr()[i][nm]
                        val w = "group ${g.oar.id} seat $k stroke $i $nm"
                        assertEquals(x["lag"].dblOrNull() == null, ev.lagSec == null, "$w lag present")
                        x["lag"].dblOrNull()?.let { assertEquals(it, ev.lagSec!!, 1e-6, "$w lag") }
                        assertEquals(x["turn"].dblOrNull() == null, ev.turnSec == null, "$w turning point present")
                        x["turn"].dblOrNull()?.let { assertEquals(it, ev.turnSec!!, 1e-6, "$w turning point") }
                        assertEquals(x["agree"].bool(), ev.agree, "$w agree")
                    }
                }
                for (kind in listOf("catch", "finish")) {
                    val s = crewGroupSummary(lags.getValue(kind).last().filterNotNull(), turns.getValue(kind).last().filterNotNull(), g.far)
                    val es = em["session"][kind]
                    assertEquals(es["n"].int(), s.n); assertEquals(es["medianMs"].dbl(), s.medianMs!!, 1e-4)
                    assertEquals(es["kind"].str(), kindOf(s.kind), "$kind seat $k")
                    assertEquals(es["sdMs"].dbl(), s.sdMs!!, 1e-4)
                    val unc = crewSessionSummary(lags.getValue(kind).last().filterNotNull(), turns.getValue(kind).last().filterNotNull())
                    assertEquals(em["uncappedKinds"][kind].str(), kindOf(unc.kind), "uncapped $kind seat $k")
                    if (g.far) assertTrue(s.kind != CrewSessionKind.Statement)
                }
            }
            if (g.hasMedian) for (kind in listOf("catch", "finish")) {
                val rel = crewGroupMedianReference(lags.getValue(kind))
                val rt = crewGroupMedianReference(turns.getValue(kind))
                g.seats.indices.forEach { mi ->
                    val er = e["median"][kind]["rows"].arr()[mi].arr()
                    er.forEachIndexed { i, v -> assertEquals(v.dblOrNull() == null, rel[mi][i] == null, "median $kind seat ${g.seats[mi]} stroke $i present"); v.dblOrNull()?.let { assertEquals(it, rel[mi][i]!!, 1e-6) } }
                    val s = crewGroupSummary(rel[mi].filterNotNull(), rt[mi].filterNotNull(), g.far)
                    val es = e["median"][kind]["sessions"].arr()[mi]
                    assertEquals(es["kind"].str(), kindOf(s.kind), "median session $kind seat ${g.seats[mi]}")
                    assertEquals(es["n"].int(), s.n)
                }
            }
        }
    }
}
