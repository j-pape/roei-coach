package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Fase 3, prestatie en kwaliteit van de live-aanpak op de golden data (dezelfde invoer als de app: ruwe landmarks + romp- en bootpunt-metingen):
 *  1. rekentijd van de rekenkern op een glijdend venster (de live-momentopname), per stap;
 *  2. gesimuleerde subsampling van het romp-volgen (elk 2e beeld, met interpolatie van het overgeslagen beeld, zie [fillSkippedBoat])
 *     tegenover de volle rate: betrouwbare halen en terugval van het been. Rapport in build/golden-report/live-window.txt.
 * Let op: dit simuleert alleen de rekenkern (gaten opvullen). Het echte effect op de pixelvolger zelf staat in de README (emulatormeting).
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

    /** Elk `stride`-e beeld krijgt een romp-meting, de rest wordt geïnterpoleerd uit de buren (zoals `HullStep`). */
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
        // slot na de laatste meting: geen meting (de kern overbrugt dat)
        for (i in keep.last() + 1 until raw.size) out[i] = RawFrame(raw[i].index, raw[i].timeSec, raw[i].persons, raw[i].rois, null, raw[i].tap)
        return out
    }

    @Test
    fun windowTimingAndSubsampling() {
        val report = StringBuilder()
        report.appendLine("Live-venster en romp-subsampling (golden J06, J07; kern in LIVE-modus)")
        for (id in listOf("J06", "J07")) {
            val c = load(id)
            // 1. rekentijd op een venster van 8 s (240 beelden), eindigend op verschillende tijden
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
            report.appendLine("$id venster ${win} beelden (8 s): analyse+derive %.1f ms, beoordeling+beenmodel %.1f ms, totaal %.1f ms (gem. over %d vensters, JVM)".format(
                times.map { it.first }.average(), times.map { it.second }.average(), times.map { it.third }.average(), times.size))
            // 2. subsampling
            for (stride in listOf(1, 2, 3)) {
                val r = run(c, subsample(c.raw, stride))
                report.appendLine("$id romp elk ${stride}e beeld: halen ${r.strokes}, betrouwbaar ${r.reliable} (romp ${r.hull}, tap ${r.tap}, heupgem. ${r.hip}), onzeker ${r.unsure}, beenreferentie heupgemiddelde ${"%.0f".format(100 * r.hipMeanLegFrames)}% van de beelden, SPM ${"%.1f".format(r.spm)}")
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
        // een buurmeting die niet ok is maakt ook het opgevulde beeld niet ok
        assertTrue(!fillSkippedBoat(a, BoatSample(14.0, -2.0, false, 0)).ok)
    }
}
