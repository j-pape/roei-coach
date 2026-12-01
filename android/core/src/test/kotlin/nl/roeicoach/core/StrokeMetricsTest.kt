package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Spiegel van lab/tests/strokeMetrics.test.ts en sequence.test.ts: dezelfde synthetische sinusbaan met analytische verwachtingen. */
class StrokeMetricsTest {
    private val fps = 30
    private val dr = 1.0
    private val rc = 1.5
    private val amp = mapOf(SegmentName.Legs to 0.5, SegmentName.Trunk to 0.3, SegmentName.Arms to 0.2)

    private class Synth(val series: SegmentSeries, val cycles: List<Cycle>)

    private fun synth(cycles: Int, recoverDrift: Double = 0.0, shift: Map<SegmentName, Double> = emptyMap()): Synth {
        val per = dr + rc
        val n = Math.round(per * cycles * fps).toInt()
        val times = List(n) { it.toDouble() / fps }
        fun v(s: SegmentName, t: Double): Double {
            val u = t % per
            val sh = shift[s] ?: 0.0
            if (u < dr) {
                val uu = minOf(maxOf(u - sh, 0.0), dr)
                return amp[s]!! * sin(PI * uu / dr)
            }
            val w = u - dr
            return -amp[s]!! * dr / rc * sin(PI * w / rc) + recoverDrift * amp[s]!!
        }
        val legs = times.map { v(SegmentName.Legs, it) }
        val trunk = times.map { v(SegmentName.Trunk, it) }
        val arms = times.map { v(SegmentName.Arms, it) }
        val handle = times.indices.map { legs[it] + trunk[it] + arms[it] }
        val cs = (0 until cycles - 1).map { Cycle(it * per, it * per + dr, (it + 1) * per) }
        return Synth(SegmentSeries(times, legs, trunk, arms, handle, 60.0, times.map { false }), cs)
    }

    private fun near(expected: Double, actual: Double?, tol: Double) {
        assertNotNull(actual)
        assertTrue(kotlin.math.abs(expected - actual!!) <= tol, "verwacht $expected +- $tol, kreeg $actual")
    }

    @Test
    fun analyticSineStroke() {
        val s = synth(4)
        val r = strokeKpis(s.series, s.cycles[1])
        assertTrue(r.valid)
        assertTrue(r.drift!! < 0.05)
        val k = r.kpis
        near(2 * dr / PI, k["length"], 0.01)
        near(1.0, k["peakSpeed"], 0.01)
        near(50.0, k["peakPos"], 0.5)
        near(24.0, k["spm"], 1e-6)
        near(150.0, k["rhythm"], 1e-6)
        near(14.3, k["pressureBuild"], 0.5)
        near(71.8, k["pressureDecay"], 0.5)
        near(50.0, k["shareLegs"], 0.1)
        near(30.0, k["shareTrunk"], 0.1)
        near(20.0, k["shareArms"], 0.1)
        near(0.5, k["legsPeak"], 0.01)
        near(37.9, k["catchAfter"], 0.5)
        near(37.9, k["catchBefore"], 0.5)
        near(37.9, k["catchAll"], 0.5)
        near(37.9, k["finishAfter"], 0.5)
        near(37.9, k["finishBefore"], 0.5)
        val od = r.odiagram!!
        assertEquals(101, od.drive.handle.size)
        near(1.0, od.drive.handle[50], 0.1)
        near(-(dr / rc), od.recovery.handle[50], 0.1)
    }

    @Test
    fun rejectsBadStrokes() {
        val a = synth(4)
        val gaps = SegmentSeries(a.series.times, a.series.legs.mapIndexed { i, v -> if (i in 71..99) null else v }, a.series.trunk, a.series.arms, a.series.handle, 60.0, a.series.armsDerived)
        assertEquals(KpiInvalidReason.Coverage, strokeKpis(gaps, a.cycles[1]).reason)
        val d = synth(4, recoverDrift = 0.5)
        assertEquals(KpiInvalidReason.Drift, strokeKpis(d.series, d.cycles[1]).reason)
        assertEquals(KpiInvalidReason.Duration, strokeKpis(a.series, Cycle(0.0, 0.1, 1.0)).reason)
        val tiny = SegmentSeries(a.series.times, a.series.legs.map { it!! * 0.1 }, a.series.trunk.map { it!! * 0.1 }, a.series.arms.map { it!! * 0.1 }, a.series.handle, 60.0, a.series.armsDerived)
        assertEquals(KpiInvalidReason.Length, strokeKpis(tiny, a.cycles[1]).reason)
    }

    @Test
    fun summariesWebAndCompare() {
        val s = synth(4)
        val base = strokeKpis(s.series, s.cycles[1]).kpis
        fun mk(vararg over: Pair<String, Double?>): Kpis = base + over
        assertEquals(2.0, meanKpis(listOf(mk("length" to 1.0), mk("length" to 3.0), mk("length" to null)))["length"])
        near(sqrt(2.0), spreadKpis(listOf(mk("length" to 1.0), mk("length" to 3.0)))["length"], 1e-9)
        assertNull(spreadKpis(listOf(mk("length" to 1.0)))["length"])
        assertNull(meanKpis(emptyList())["length"])
        val od = strokeKpis(s.series, s.cycles[1]).odiagram!!
        near(od.drive.handle[50]!!, meanODiagram(listOf(od, od))!!.drive.handle[50], 1e-9)
        assertNull(meanODiagram(emptyList()))
        val w = webValues(mk("length" to 1.1, "recoverSec" to null), mk("length" to 1.0))
        assertEquals(10, w.size)
        near(110.0, w[0], 1e-9)
        assertNull(w[WEB_AXES.indexOfFirst { it.id == "recoverSec" }])
        val rows = compareKpis(
            mk("length" to 1.5, "driveSec" to 1.5, "spm" to 30.0, "recoverSec" to 1.52),
            mk("length" to 1.0, "driveSec" to 1.0, "spm" to 24.0, "recoverSec" to 1.5),
        ).associateBy { it.id }
        assertEquals(Verdict.Good, rows["length"]!!.verdict)
        assertEquals(Verdict.Bad, rows["driveSec"]!!.verdict)
        assertEquals(Verdict.Bad, rows["spm"]!!.verdict)
        assertEquals(Verdict.Neutral, rows["recoverSec"]!!.verdict)
        near(50.0, rows["length"]!!.diffPct, 1e-9)
        assertEquals(Verdict.Unknown, compareKpis(mk("length" to null), mk("length" to 1.0)).first { it.id == "length" }.verdict)
    }

    @Test
    fun placementAndExtractionTimeMatchTheSineTrack() {
        val s = synth(4)
        val r = strokeKpis(s.series, s.cycles[1])
        val place = dr * Math.acos(1 - 0.05 * Math.PI / dr) / Math.PI * 1000
        val extract = rc * Math.acos(1 - 0.05 * Math.PI / dr) / Math.PI * 1000
        assertTrue(r.valid)
        assertTrue(abs(r.kpis["placementMs"]!! - place) < 3, "plaatsing ${r.kpis["placementMs"]} vs $place")
        assertTrue(abs(r.kpis["extractionMs"]!! - extract) < 3, "uitdraai ${r.kpis["extractionMs"]} vs $extract")
    }

    @Test
    fun unitsAndAngles() {
        near(0.5162, torsoMetersFromHeight(1.78), 1e-4)
        assertEquals(1.0, kpiInMeters("length", 2.0, 0.5))
        assertEquals(140.0, kpiInMeters("rhythm", 140.0, 0.5))
        assertNull(kpiInMeters("length", null, 0.5))
        near(2.0 / 60, sessionQuality(60.0, 30.0).positionErrorT, 1e-9)
        assertEquals(35, KPI_IDS.size)
        assertEquals(3.0, percentile(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 0.5))
        near(1.75, percentile(listOf(1.0, 2.0, 3.0, 4.0), 0.25), 1e-9)
        val times = List(100) { it / 10.0 }
        assertEquals(listOf(1.0, 1.5, 2.0, 2.5, 3.0), phaseCurve(times, times, Cycle(1.0, 2.0, 3.0), 5).map { Math.round(it!! * 1e9) / 1e9 })
        assertNull(phaseCurve(times, times, Cycle(9.0, 9.5, 10.5), 3)[2])
        val b = phaseBand(listOf(listOf(1.0, 2.0), listOf(2.0, null), listOf(3.0, 4.0), listOf(4.0, 6.0)))
        near(2.5, b.p50[0], 1e-9); near(1.75, b.p25[0], 1e-9); near(3.25, b.p75[0], 1e-9); near(4.0, b.p50[1], 1e-9)
        assertNull(phaseBand(listOf(listOf(1.0), listOf(2.0))).p50[0])
    }

    @Test
    fun calibrationShiftsTheWindowEarlier() {
        val c = calibrateCycle(Cycle(10.0, 11.0, 12.5), PhaseCalibrations.HAND)
        near(9.71, c.catchSec, 1e-9); near(10.71, c.finishSec, 1e-9); near(12.21, c.nextCatchSec, 1e-9)
        near(10.74, calibrateCycle(Cycle(10.0, 11.0, 12.5), PhaseCalibrations.CYCLE).finishSec, 1e-9)
        assertEquals(PhaseCalibrations.HAND, PhaseCalibrations.forMethod(StrokeMethod.Hand))
    }

    // ---- volgorde en timing ----

    private val points = 201
    private val c0 = 10.0
    private val f0 = 11.0
    private val n0 = 12.5
    private val frac = (f0 - c0) / (n0 - c0)
    private val iF = jsRound(frac * (points - 1))

    private fun profile(drive: List<Double?>, rec: List<Double?>, armsDerived: Double = 0.0, reliable: Boolean = true, valid: Boolean = true, source: BoatKind = BoatKind.Hull): CycleProfile {
        val names = SegmentName.entries
        fun bump(i: Int, centre: Double, w: Double, sign: Double) = sign * Math.exp(-((i - centre) * (i - centre)) / (2 * w * w))
        val curves = names.indices.map { k ->
            List<Double?>(points) { i ->
                var v = 0.0
                drive[k]?.let { v += bump(i, it / 100 * iF, 8.0, 1.0) }
                rec[k]?.let { v += bump(i, iF + it / 100 * (points - 1 - iF), 10.0, -0.6) }
                v
            }
        }
        return CycleProfile(
            0, c0, f0, n0, frac, curves[0], curves[1], curves[2],
            mapOf(SegmentName.Legs to drive[0], SegmentName.Trunk to drive[1], SegmentName.Arms to drive[2]),
            mapOf(SegmentName.Legs to rec[0], SegmentName.Trunk to rec[1], SegmentName.Arms to rec[2]),
            valid, armsDerived, StrokeQuality(1.0, true, reliable, source),
        )
    }

    @Test
    fun sequenceTimingRules() {
        val good = sequenceTiming(profile(listOf(25.0, 50.0, 75.0), listOf(80.0, 50.0, 20.0)))
        near(1000.0, good.driveMs, 1.0); near(1500.0, good.recoveryMs, 1.0)
        assertEquals(SequenceVerdict.Ok, good.drive); assertEquals(SequenceVerdict.Ok, good.recovery); assertEquals(SequenceStatement.Firm, good.statement)
        near(250.0, good.drivePeakMs.legs, 1.0); near(300.0, good.recoveryPeakMs.arms, 1.0); near(1200.0, good.recoveryPeakMs.legs, 1.0)
        assertTrue(good.driveOnsetMs.legs!! < good.drivePeakMs.legs!!)
        val trunk = sequenceTiming(profile(listOf(40.0, 32.0, 75.0), listOf(80.0, 50.0, 20.0)))
        assertEquals(SequenceVerdict.Early, trunk.drive)
        assertEquals(listOf(SequenceFindingKind.TrunkBeforeLegs), trunk.driveFindings.map { it.kind })
        near(80.0, trunk.driveFindings[0].leadMs, 1.0)
        assertFalse(trunk.driveFindings[0].firm) // 80 ms: alleen "mogelijk"
        assertTrue(sequenceTiming(profile(listOf(40.0, 60.0, 30.0), listOf(80.0, 50.0, 20.0))).driveFindings[0].firm) // 100 ms
        assertEquals(listOf(SequenceFindingKind.ArmsBeforeLegs), sequenceTiming(profile(listOf(40.0, 60.0, 30.0), listOf(80.0, 50.0, 20.0))).driveFindings.map { it.kind })
        assertEquals(SequenceVerdict.Ok, sequenceTiming(profile(listOf(40.0, 38.0, 75.0), listOf(80.0, 50.0, 20.0))).drive) // 20 ms: binnen de marge
        val slide = sequenceTiming(profile(listOf(25.0, 50.0, 75.0), listOf(20.0, 50.0, 80.0)))
        assertEquals(SequenceVerdict.Early, slide.recovery)
        assertEquals(2, slide.recoveryFindings.size)
        val unknown = sequenceTiming(profile(listOf(25.0, null, 75.0), listOf(null, null, null)))
        assertEquals(SequenceStatement.None, unknown.statement); assertNull(unknown.driveOnsetMs.trunk)
        assertEquals(SequenceStatement.Tentative, sequenceTiming(profile(listOf(25.0, 50.0, 75.0), listOf(80.0, 50.0, 20.0), reliable = false)).statement)
        val derived = sequenceTiming(profile(listOf(40.0, 60.0, 30.0), listOf(80.0, 50.0, 20.0), armsDerived = 0.8))
        assertEquals(SequenceStatement.Tentative, derived.statement); assertTrue(derived.driveFindings.isEmpty())
        assertEquals(SequenceStatement.None, sequenceTiming(profile(listOf(25.0, 50.0, 75.0), listOf(80.0, 50.0, 20.0), valid = false)).statement)
        assertEquals(SequenceStatement.Tentative, sequenceTiming(profile(listOf(25.0, 50.0, 75.0), listOf(80.0, 50.0, 20.0), source = BoatKind.HipMean)).statement)
        assertFalse(DEFAULT_SEQUENCE_PARAMS.marginMs != 50.0)
    }
}
