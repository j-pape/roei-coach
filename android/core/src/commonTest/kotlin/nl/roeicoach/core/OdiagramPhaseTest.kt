package nl.roeicoach.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * O-diagram on J06 (golden input): with the coach strokes the peak order is legs < trunk < arms (in % of the stroke) in every stroke, and the sum of the three segments is the handle.
 * With the detected strokes (hand method) the window is ~0.3 s too late and the order is wrong; the phase calibration fixes that.
 */
class OdiagramPhaseTest {
    private val doc = Golden.load("J06")
    private val width = doc["video"]["width"].dbl()
    private val height = doc["video"]["height"].dbl()
    private val base = Golden.params(doc["params"]["base"])
    private val frames = smoothFrames(Golden.rawFrames(doc["input"]), base.smoothing)
    private val derived = derive(frames, VideoSize(width, height), Golden.variant(base, StrokeMethod.Hand, LegModelKind.Detected))
    private val track = derived.tracks[0]
    private val mv = base.signals.minVisibility
    private val coach = doc["expected"]["scenarios"]["coach"]["cycles"].arr().map { Cycle(it["catchSec"].dbl(), it["finishSec"].dbl(), it["nextCatchSec"].dbl()) }
    private val detected = derived.strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }

    private class Outcome(val valid: List<StrokeKpiResult>, val ordered: Int)

    private fun outcome(cycles: List<Cycle>): Outcome {
        val asr = assessedProfiles(frames, 0, track.side, track.direction, width, height, mv, cycles, base.boat)
        val res = cycles.mapIndexed { k, c -> strokeKpis(asr.series[k], c) }.filter { it.valid }
        val ordered = res.count { it.kpis["legsPeakPos"]!! < it.kpis["trunkPeakPos"]!! && it.kpis["trunkPeakPos"]!! < it.kpis["armsPeakPos"]!! }
        return Outcome(res, ordered)
    }

    @Test
    fun coachWindowsGivePhysiologicalOrderAndSumEqualsHandle() {
        val o = outcome(coach)
        assertTrue(o.valid.size >= 10)
        assertEquals(o.valid.size, o.ordered)
        for (r in o.valid) {
            val od = r.odiagram!!
            for (side in listOf(od.drive, od.recovery)) for (i in side.handle.indices) {
                val h = side.handle[i]; val l = side.legs[i]; val t = side.trunk[i]; val a = side.arms[i]; val rs = side.rest[i] ?: 0.0
                if (h != null && l != null && t != null && a != null) assertEquals(h, l + t + a + rs, 1e-9)
            }
        }
    }

    @Test
    fun detectedWindowsAreShiftedAndCalibrationRestoresTheOrder() {
        val raw = outcome(detected)
        val cal = outcome(detected.map { calibrateCycle(it, PhaseCalibrations.forMethod(StrokeMethod.Hand)) })
        assertTrue(raw.ordered < raw.valid.size - 2, "uncalibrated expected skewed: ${raw.ordered} of ${raw.valid.size}")
        assertTrue(cal.valid.size >= 9)
        assertTrue(cal.ordered >= cal.valid.size - 1, "calibrated ${cal.ordered} of ${cal.valid.size}")
    }
}
