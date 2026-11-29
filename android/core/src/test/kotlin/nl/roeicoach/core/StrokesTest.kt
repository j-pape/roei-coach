package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

// Spiegel van lab/tests/strokes.test.ts en cycle.test.ts.

private const val FPS = 30
private const val FRAME = 1.0 / FPS
private val CYCLE_PARAMS = DEFAULT_PARAMS.copy(strokes = DEFAULT_PARAMS.strokes.copy(method = StrokeMethod.Cycle))

class StrokesTest {
    @Test fun `haaldetectie op synthetische handsignalen (SPM, seeds)`() {
        for (spm in listOf(18.0, 24.0, 32.0, 40.0)) for (seed in listOf(1.0, 2.0, 3.0)) {
            val sig = makeHandSignal(spm, fps = FPS, seed = seed, noise = 0.01)
            val res = detectStrokes(sig.times, sig.values, DEFAULT_PARAMS.strokes)
            val truth = catchTimes(spm, 30.0)
            val msg = "$spm SPM seed $seed"
            assertTrue(res.catches.size >= truth.size - 2, msg)
            for (c in res.catches) assertTrue(abs(c.timeSec - nearest(c.timeSec, truth)) <= FRAME, msg)
            for (t in truth.filter { it > 1 && it < 28 }) assertTrue(abs(t - nearest(t, res.catches.map { it.timeSec })) <= FRAME, msg)
            assertTrue(res.strokes.size >= truth.size - 3, msg)
            for (s in res.strokes) {
                assertTrue(abs(s.spm - spm) <= 0.5, msg)
                assertTrue(abs(s.rollingSpm - spm) <= 0.5, msg)
                assertTrue(s.finishTimeSec > s.catchTimeSec && s.finishTimeSec < s.nextCatchTimeSec, msg)
                val ratio = s.recoveryDurationSec / s.driveDurationSec
                assertTrue(ratio > 1.6 && ratio < 2.4, msg)
            }
        }
    }

    @Test fun `vindt niets in een stilstaand signaal met alleen ruis`() {
        val times = List(300) { it / FPS.toDouble() }
        val values = List<Double?>(300) { 0.5 + 0.01 * sin(it * 12.9898) }
        val res = detectStrokes(times, values, DEFAULT_PARAMS.strokes)
        assertEquals(0, res.catches.size)
        assertEquals(0, res.strokes.size)
    }

    @Test fun `onderdrukt een dubbele piek binnen de minimale haalduur`() {
        val sig = makeHandSignal(24.0, noise = 0.0, dropped = 0)
        val t = catchTimes(24.0, 30.0)[2]
        val v = sig.values.mapIndexed { i, x -> if (x != null && abs(sig.times[i] - t) < 0.08) x - 0.5 else x }
        val res = detectStrokes(sig.times, v, DEFAULT_PARAMS.strokes)
        assertTrue(res.catches.count { abs(it.timeSec - t) < 0.5 } <= 2)
        for (s in res.strokes) assertTrue(s.durationSec >= 1)
    }

    @Test fun `geen halen bij te weinig data`() {
        assertEquals(0, detectStrokes(listOf(0.0, 1.0), listOf(0.0, 1.0), DEFAULT_PARAMS.strokes).strokes.size)
    }

    @Test fun `volledige keten op een synthetische roeier (beide richtingen)`() {
        for (dir in intArrayOf(1, -1)) for (spm in listOf(18.0, 24.0, 32.0, 40.0)) {
            val out = analyse(makeRowerFrames(spm, dir, durationSec = 20.0), VideoSize(1280.0, 720.0), DEFAULT_PARAMS)
            val track = out.derived.tracks[0]
            val msg = "richting $dir, $spm SPM"
            assertEquals(dir, track.direction, msg)
            assertEquals(Side.Left, track.side, msg)
            val truth = catchTimes(spm, 20.0)
            assertTrue(out.derived.strokes.strokes.size >= truth.size - 3, msg)
            for (s in out.derived.strokes.strokes) assertTrue(abs(s.spm - spm) <= 0.5, msg)
            for (c in out.derived.strokes.catches) assertTrue(abs(c.timeSec - nearest(c.timeSec, truth)) <= 2 * FRAME, msg)
            assertTrue(track.signals.handPosition.filterNotNull().max() > 1, msg)
        }
    }
}

class CycleDetectionTest {
    private fun truthFinishes(spm: Double, durationSec: Double, t0: Double = 0.4): List<Double> {
        val T = 60 / spm
        val out = ArrayList<Double>()
        var c = t0
        while (c < durationSec) {
            var best = c
            var bv = Double.POSITIVE_INFINITY
            var t = c
            while (t < c + T) {
                val v = strokeShape(t, spm, t0)
                if (v < bv - 1e-12) { bv = v; best = t }
                t += 0.002
            }
            out.add(best)
            c += T
        }
        return out
    }

    private fun run(o: CycleOpts): StrokeResult = analyse(makeCycleFrames(o), VideoSize(o.width, o.height), CYCLE_PARAMS).derived.strokes

    @Test fun `catches binnen 3 frames en SPM binnen 0,5 voor beide richtingen`() {
        for (direction in intArrayOf(1, -1)) for (spm in listOf(18.0, 24.0, 32.0, 40.0)) {
            val msg = "$spm SPM, richting $direction"
            val o = CycleOpts(spm, direction)
            val out = analyse(makeCycleFrames(o), VideoSize(o.width, o.height), CYCLE_PARAMS)
            assertEquals(direction, out.derived.tracks[0].direction, msg)
            val res = out.derived.strokes
            val truth = catchTimes(spm, 30.0, 0.4)
            assertTrue(res.strokes.size >= truth.size - 3, msg)
            for (c in res.catches) assertTrue(abs(c.timeSec - nearest(c.timeSec, truth)) <= 3 * FRAME, msg)
            for (s in res.strokes) {
                assertTrue(abs(s.spm - spm) <= 0.5, msg)
                assertTrue(s.finishTimeSec > s.catchTimeSec && s.finishTimeSec < s.nextCatchTimeSec, msg)
            }
            val tf = truthFinishes(spm, 30.0)
            for (f in res.finishes) assertTrue(abs(f.timeSec - nearest(f.timeSec, tf)) <= 3 * FRAME, msg)
        }
    }

    @Test fun `robuust voor uitval - gemiste frames, enkel onzichtbaar, een gat zonder persoon`() {
        val res = run(CycleOpts(24.0, 1, dropFraction = 0.05, ankleHidden = listOf(6.0 to 9.0), gaps = listOf(14.0 to 16.5)))
        val truth = catchTimes(24.0, 30.0, 0.4)
        for (t in truth.filter { it < 13 || it > 17.5 }) assertTrue(abs(t - nearest(t, res.catches.map { it.timeSec })) <= 3 * FRAME)
        for (c in res.catches) assertTrue(abs(c.timeSec - nearest(c.timeSec, truth)) <= 4 * FRAME)
        for (s in res.strokes) assertTrue(abs(s.spm - 24) <= 1)
    }

    @Test fun `verwerpt polsen onder de kniehoogte`() {
        val res = run(CycleOpts(28.0, -1, wristOnKnee = listOf(3.0 to 30.0)))
        val tf = truthFinishes(28.0, 30.0)
        assertTrue(res.finishes.size > 8)
        for (f in res.finishes) assertTrue(abs(f.timeSec - nearest(f.timeSec, tf)) <= 4 * FRAME)
    }

    @Test fun `valt terug op het heupmaximum als armen onzichtbaar zijn`() {
        val res = run(CycleOpts(20.0, 1, armsHidden = listOf(0.0 to 30.0)))
        val tf = truthFinishes(20.0, 30.0)
        assertTrue(res.finishes.size > 6)
        for (f in res.finishes) assertTrue(abs(f.timeSec - nearest(f.timeSec, tf)) <= 4 * FRAME)
    }

    @Test fun `catchOffsetSec verschuift de catch-tijden`() {
        val raw = makeCycleFrames(CycleOpts(24.0, 1))
        val size = VideoSize(1280.0, 720.0)
        val a = analyse(raw, size, CYCLE_PARAMS).derived.strokes
        val shifted = CYCLE_PARAMS.copy(strokes = CYCLE_PARAMS.strokes.copy(cycle = CYCLE_PARAMS.strokes.cycle.copy(catchOffsetSec = -0.05)))
        val b = analyse(raw, size, shifted).derived.strokes
        assertEquals(-0.05, b.catches[3].timeSec - a.catches[3].timeSec, 1e-6)
    }

    @Test fun `heupminimum dat later valt wordt gemiddeld met het kniemininimum`() {
        val res = run(CycleOpts(24.0, 1, hipLagSec = 0.06))
        val truth = catchTimes(24.0, 30.0, 0.4)
        val diffs = res.catches.map { it.timeSec - nearest(it.timeSec, truth) }.sorted()
        val med = diffs[floor(diffs.size / 2.0).toInt()]
        assertTrue(med > 0.01 && med < 0.09)
    }

    @Test fun `geen halen bij ruis zonder ritme`() {
        val raw = makeCycleFrames(CycleOpts(24.0, 1, noise = 0.05))
        assertEquals(0, analyse(raw.take(40), VideoSize(1280.0, 720.0), CYCLE_PARAMS).derived.strokes.strokes.size)
    }

    @Test fun `periodeschatting vindt de periode van een scheve reeks, ook met een gat`() {
        val samples = ArrayList<Sample>()
        for (i in 0 until 30 * 20) {
            val t = i / 30.0
            if (t > 8 && t < 10) continue
            samples.add(Sample(t, strokeShape(t, 26.0, 0.3)))
        }
        val est = estimatePeriods(samples, DEFAULT_PARAMS.strokes.cycle)
        assertTrue(est.isNotEmpty())
        for (e in est) assertTrue(abs(60 / e.periodSec - 26) < 0.7)
    }
}
