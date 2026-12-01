package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * O-diagram op J06 (golden-invoer): met de coach-halen is de piekvolgorde benen < rug < armen (in % van de haal) in elke haal, en de som van de drie segmenten is het handvat.
 * Met de gedetecteerde halen (handmethode) ligt het venster ~0,3 s te laat en klopt de volgorde niet; de fasecalibratie herstelt dat.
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
        assertTrue(raw.ordered < raw.valid.size - 2, "ongecalibreerd verwacht scheef: ${raw.ordered} van ${raw.valid.size}")
        assertTrue(cal.valid.size >= 9)
        assertTrue(cal.ordered >= cal.valid.size - 1, "gecalibreerd ${cal.ordered} van ${cal.valid.size}")
    }
}
