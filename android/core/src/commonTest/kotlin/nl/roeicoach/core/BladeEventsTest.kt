package nl.roeicoach.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Spiegel van lab/tests/strokeEvents.test.ts, plus de fixture uit lab/eval/blade-fixture.mjs (echte handhoogte van J06, verwachte events uit de lab-implementatie).

private const val FRAME = 1.0 / 30

class BladeEventsTest {
    private fun ev(t: Double) = StrokeEvent(t, 0.0)
    private fun sigmoid(x: Double) = 1 / (1 + kotlin.math.exp(-x))
    private fun handHeight(catchesAt: List<Double>, finishesAt: List<Double>, times: List<Double>) = times.map { t ->
        var h = 0.0
        for (c in catchesAt) h += 0.4 * sigmoid((t - c) / 0.04)
        for (f in finishesAt) h -= 0.4 * sigmoid((t - f) / 0.04)
        h
    }

    @Test fun `fixture J06 komt overeen met de lab-implementatie`() {
        val anchors = StrokeResult(BladeFixture.anchorCatches.map { ev(it) }, BladeFixture.anchorFinishes.map { ev(it) }, emptyList())
        val res = refineStrokeEvents(BladeFixture.times, BladeFixture.handHeight, anchors, DEFAULT_PARAMS.strokes)
        assertEquals(BladeFixture.expectedCatches.size, res.catches.size)
        assertEquals(BladeFixture.expectedFinishes.size, res.finishes.size)
        res.catches.forEachIndexed { i, c -> assertTrue(abs(c.timeSec - BladeFixture.expectedCatches[i]) <= 1e-4, "catch $i: ${c.timeSec} vs ${BladeFixture.expectedCatches[i]}") }
        res.finishes.forEachIndexed { i, f -> assertTrue(abs(f.timeSec - BladeFixture.expectedFinishes[i]) <= 1e-4, "finish $i: ${f.timeSec} vs ${BladeFixture.expectedFinishes[i]}") }
        // en de events zijn echt verplaatst (ruim meer dan een frame t.o.v. het anker)
        assertTrue(abs(res.catches[1].timeSec - BladeFixture.anchorCatches[1]) > 5 * FRAME)
        for (s in res.strokes) assertTrue(s.finishTimeSec > s.catchTimeSec && s.nextCatchTimeSec > s.finishTimeSec)
    }

    @Test fun `zet catch en finish op de grootste stijg- en daalsnelheid`() {
        val t = 2.4
        val trueC = List(5) { 2 + it * t }
        val trueF = trueC.map { it + 0.8 }
        val times = List(16 * 30) { it / 30.0 }
        val hh = handHeight(trueC, trueF, times)
        val anchors = StrokeResult(trueC.map { ev(it + 0.25) }, trueF.map { ev(it + 0.27) }, emptyList())
        val res = refineStrokeEvents(times, hh, anchors, DEFAULT_PARAMS.strokes)
        res.catches.forEachIndexed { i, c -> assertTrue(abs(c.timeSec - trueC[i]) < 0.034) }
        res.finishes.forEachIndexed { i, f -> assertTrue(abs(f.timeSec - trueF[i]) < 0.034) }
        assertEquals(4, res.strokes.size)
        for (s in res.strokes) {
            assertTrue(abs(s.driveDurationSec - 0.8) < 0.05)
            assertTrue(abs(s.recoveryDurationSec - 1.6) < 0.05)
        }
    }

    @Test fun `zonder handhoogte blijven de events ongemoeid`() {
        val anchors = StrokeResult(listOf(ev(2.25), ev(4.65)), listOf(ev(3.07)), emptyList())
        val res = refineStrokeEvents(List(300) { it / 30.0 }, List(300) { null }, anchors, DEFAULT_PARAMS.strokes)
        assertTrue(res === anchors)
    }

    @Test fun `terugval op het anker bij een verstoorde volgorde`() {
        val times = List(16 * 30) { it / 30.0 }
        val h = handHeight(listOf(4.95), listOf(4.7), times)
        val anchors = StrokeResult(listOf(ev(5.0)), listOf(ev(5.2)), emptyList())
        val res = refineStrokeEvents(times, h, anchors, DEFAULT_PARAMS.strokes)
        assertTrue(res.finishes[0].timeSec > res.catches[0].timeSec)
    }

    @Test fun `handHeightSeries is de polshoogte boven de heup in romplengtes`() {
        val pose = List(LANDMARK_COUNT) { Landmark(0.5, 0.5, 0.0, 0.0) }.toMutableList()
        val idx = sideIndices(Side.Left)
        pose[idx.shoulder] = Landmark(0.5, 0.3, 0.0, 0.9) // 0,2 * 720 = 144 px boven de heup
        pose[idx.hip] = Landmark(0.5, 0.5, 0.0, 0.9)
        pose[idx.wrist] = Landmark(0.6, 0.4, 0.0, 0.9) // 72 px boven de heup
        val low = pose.toMutableList().also { it[idx.wrist] = Landmark(0.6, 0.4, 0.0, 0.2) }
        val frames = listOf(Frame(0, 0.0, listOf(PersonFrame(pose, pose))), Frame(1, 0.033, listOf(PersonFrame(low, low))), Frame(2, 0.066, emptyList()))
        val h = handHeightSeries(frames, 0, Side.Left, 1280.0, 720.0, 0.5)
        assertTrue(abs(h[0]!! - 0.5) < 1e-9)
        assertEquals(null, h[1])
        assertEquals(null, h[2])
    }

    @Test fun `standaard blijft HAND_EXTREMA en is de keten dan ongewijzigd`() {
        assertEquals(EventDefinition.HAND_EXTREMA, DEFAULT_PARAMS.strokes.eventDefinition)
        val raw = makeRowerFrames(24.0, 1, durationSec = 20.0)
        val size = VideoSize(1280.0, 720.0)
        val a = analyse(raw, size, DEFAULT_PARAMS).derived.strokes
        val b = analyse(raw, size, DEFAULT_PARAMS.withEventDefinition(EventDefinition.HAND_EXTREMA)).derived.strokes
        assertEquals(a.catches, b.catches)
        assertEquals(a.finishes, b.finishes)
        assertEquals(a.strokes, b.strokes)
    }

    @Test fun `BLADE in de keten geeft geordende halen met hetzelfde tempo en cycle blijft ongemoeid`() {
        val raw = makeRowerFrames(24.0, 1, durationSec = 20.0)
        val size = VideoSize(1280.0, 720.0)
        val a = analyse(raw, size, DEFAULT_PARAMS).derived.strokes
        val b = analyse(raw, size, DEFAULT_PARAMS.withEventDefinition(EventDefinition.BLADE)).derived.strokes
        assertTrue(a.strokes.size > 5)
        assertTrue(b.strokes.size >= a.strokes.size - 1)
        for (s in b.strokes) {
            assertTrue(s.finishTimeSec > s.catchTimeSec && s.nextCatchTimeSec > s.finishTimeSec)
            assertTrue(s.spm > 22 && s.spm < 26)
        }
        val cyc = DEFAULT_PARAMS.copy(strokes = DEFAULT_PARAMS.strokes.copy(method = StrokeMethod.Cycle))
        val c1 = analyse(raw, size, cyc).derived.strokes
        val c2 = analyse(raw, size, cyc.withEventDefinition(EventDefinition.BLADE)).derived.strokes
        assertEquals(c1.catches, c2.catches)
        assertEquals(c1.strokes, c2.strokes)
    }
}
