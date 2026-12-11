package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Phase 3, performance and quality of the live approach on the golden data (same input as the app: raw landmarks + hull and boat point measurements):
 *  1. computation time of the calculation core on a sliding window (the live snapshot), per step;
 *  2. simulated subsampling of the hull tracking (every 2nd frame, with interpolation of the skipped frame, see [fillSkippedBoat])
 *     versus the full rate: reliable strokes and fallback of the leg. Report in build/golden-report/live-window.txt.
 * Note: this only simulates the calculation core (filling gaps). The real effect on the pixel tracker itself is in the README (emulator measurement).
 */
class LiveWindowBenchTest {
    private class Clip(val id: String, val raw: List<RawFrame>, val w: Double, val h: Double, val params: ModeParams, val tap: Pt?)

    private fun load(id: String): Clip {
        val doc = Golden.load(id)
        val base = Golden.params(doc["params"]["base"])
        return Clip(id, Golden.rawFrames(doc["input"]), doc["video"]["width"].dbl(), doc["video"]["height"].dbl(), paramsForMode(AnalysisMode.Live, base), Golden.footTap(doc["input"]))
    }

    private class Run(val strokes: Int, val reliable: Int, val hull: Int, val tap: Int, val hip: Int, val unsure: Int, val hipMeanLegFrames: Double, val spm: Double)

    private fun run(c: Clip, raw: List<RawFrame>): Run {
        val size = VideoSize(c.w, c.h)
        val a = analyse(raw, size, c.params.analysis)
        val track = a.derived.tracks[0]
        val cycles = a.derived.strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }
        val mv = c.params.analysis.signals.minVisibility
        val asm = assessedProfiles(a.frames, 0, track.side, track.direction, c.w, c.h, mv, cycles, c.params.analysis.boat, c.params.segments, c.params.legs, c.tap)
        val q = asm.profiles.mapNotNull { it.quality }
        val refs = asm.legs.ref.filterNotNull()
        return Run(
            a.derived.strokes.strokes.size, q.count { it.reliable }, q.count { it.reliable && it.source == BoatKind.Hull }, q.count { it.reliable && it.source == BoatKind.Tap },
            q.count { it.reliable && it.source == BoatKind.HipMean }, q.count { !it.reliable },
            if (refs.isEmpty()) 0.0 else refs.count { it == BoatKind.HipMean }.toDouble() / refs.size,
            a.derived.strokes.strokes.map { it.rollingSpmRobust }.average(),
        )
    }

    /** Every `stride`-th frame gets a hull measurement, the rest is interpolated from the neighbours (like `HullStep`). */
    private fun subsample(raw: List<RawFrame>, stride: Int): List<RawFrame> {
        if (stride <= 1) return raw
        val keep = raw.indices.filter { it % stride == 0 }
        val out = raw.toMutableList()
        for (k in 0 until keep.size - 1) {
            val a = keep[k]; val b = keep[k + 1]
            val sa = raw[a].boat; val sb = raw[b].boat
            for (i in a until b) {
                val f = raw[i]
                val s = if (i == a) sa else if (sa != null && sb != null) fillSkippedBoat(sa, sb) else null
                out[i] = RawFrame(f.index, f.timeSec, f.persons, f.rois, s, f.tap)
            }
        }
        // slot after the last measurement: no measurement (the core bridges that)
        for (i in keep.last() + 1 until raw.size) out[i] = RawFrame(raw[i].index, raw[i].timeSec, raw[i].persons, raw[i].rois, null, raw[i].tap)
        return out
    }

    @Test
    fun windowTimingAndSubsampling() {
        val report = StringBuilder()
        report.appendLine("Live window and hull subsampling (golden J06, J07; core in LIVE mode)")
        for (id in listOf("J06", "J07")) {
            val c = load(id)
            // 1. computation time on a window of 8 s (240 frames), ending at different times
            val win = 240
            val times = ArrayList<Triple<Double, Double, Double>>()
            repeat(3) { warm ->
                var end = win
                while (end <= c.raw.size) {
                    val w = c.raw.subList(end - win, end)
                    val size = VideoSize(c.w, c.h)
                    val t0 = System.nanoTime()
                    val a = analyse(w, size, c.params.analysis)
                    val t1 = System.nanoTime()
                    val track = a.derived.tracks[0]
                    val cycles = a.derived.strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }
                    if (cycles.isNotEmpty()) assessedProfiles(a.frames, 0, track.side, track.direction, c.w, c.h, c.params.analysis.signals.minVisibility, cycles, c.params.analysis.boat, c.params.segments, c.params.legs, null)
                    val t2 = System.nanoTime()
                    if (warm == 2) times.add(Triple((t1 - t0) / 1e6, (t2 - t1) / 1e6, (t2 - t0) / 1e6))
                    end += 60
                }
            }
            report.appendLine("$id window ${win} frames (8 s): analysis+derive %.1f ms, assessment+leg model %.1f ms, total %.1f ms (avg over %d windows, JVM)".format(
                times.map { it.first }.average(), times.map { it.second }.average(), times.map { it.third }.average(), times.size))
            // 2. subsampling
            for (stride in listOf(1, 2, 3)) {
                val r = run(c, subsample(c.raw, stride))
                report.appendLine("$id hull every ${stride}th frame: strokes ${r.strokes}, reliable ${r.reliable} (hull ${r.hull}, tap ${r.tap}, hip mean ${r.hip}), uncertain ${r.unsure}, leg reference hip mean ${"%.0f".format(100 * r.hipMeanLegFrames)}% of the frames, SPM ${"%.1f".format(r.spm)}")
            }
        }
        File("build/golden-report").mkdirs()
        File("build/golden-report/live-window.txt").writeText(report.toString())
        println(report)
        assertTrue(report.isNotEmpty())
    }

    @Test
    fun fillSkippedBoatInterpolatesAndKeepsOk() {
        val a = BoatSample(10.0, -4.0, true, 30)
        val b = BoatSample(14.0, -2.0, true, 20)
        val m = fillSkippedBoat(a, b)
        assertTrue(m.ok)
        assertEquals(12.0, m.tx, 1e-12)
        assertEquals(-3.0, m.ty, 1e-12)
        assertEquals(20, m.inliers)
        // a neighbouring measurement that is not ok also makes the filled frame not ok
        assertTrue(!fillSkippedBoat(a, BoatSample(14.0, -2.0, false, 0)).ok)
    }
}
