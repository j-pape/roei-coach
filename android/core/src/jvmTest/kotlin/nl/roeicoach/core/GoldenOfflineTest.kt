package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * Golden-test van de OFFLINE-modus (opgenomen video, zonder romp-volgen zoals de app): de Kotlin-kern moet op dezelfde invoer dezelfde uitvoer
 * geven als het lab (`offline`-blok in de golden data, zie lab/eval/golden.mjs). De LIVE-modus (causaal, standaardparameters) wordt door
 * `GoldenTest` gedekt; samen dekken ze beide modi.
 */
class GoldenOfflineTest {
    @TestFactory
    fun offline(): List<DynamicContainer> = Golden.CLIPS.map { id ->
        DynamicContainer.dynamicContainer("clip $id (offline)", listOf(DynamicTest.dynamicTest("offline-uitvoer gelijk aan lab") { check(id) }))
    }

    private fun check(id: String) {
        val doc = Golden.load(id)
        val w = doc["video"]["width"].dbl()
        val h = doc["video"]["height"].dbl()
        val base = Golden.params(doc["params"]["base"])
        val mv = base.signals.minVisibility
        val off = doc["offline"]
        val mp = paramsForMode(AnalysisMode.Offline, base)
        // zoals de app: met romp- en bootpunt-metingen (de pixelstap zelf is niet in :core-golden, wel de uitkomst per frame)
        val raw = Golden.rawFrames(doc["input"])
        val tapPoint = Golden.footTap(doc["input"])
        val frames = smoothFrames(raw, mp.analysis.smoothing)

        // smoothing
        val sm = off["smoothed"]
        for (fr in sm["frames"].arr()) {
            val idx = frames.indexOfFirst { it.index == fr["i"].int() }
            fr["persons"].arr().forEachIndexed { k, p ->
                val a = p.arr()
                for (l in 0 until a.size / 2) {
                    assertEquals(a[2 * l].dbl(), frames[idx].persons[k].smoothed[l].x, 1e-6)
                    assertEquals(a[2 * l + 1].dbl(), frames[idx].persons[k].smoothed[l].y, 1e-6)
                }
            }
        }
        fun mk(method: StrokeMethod) = mp.analysis.copy(strokes = mp.analysis.strokes.copy(method = method, cycle = mp.analysis.strokes.cycle.copy(legModel = LegModelKind.Detected)))
        val dHand = derive(frames, VideoSize(w, h), mk(StrokeMethod.Hand))
        val dCycle = derive(frames, VideoSize(w, h), mk(StrokeMethod.Cycle))
        val tr = dHand.tracks[0]
        assertEquals(off["track"]["side"].str(), tr.side.id)
        assertEquals(off["track"]["direction"].int(), tr.direction)
        compareStrokes(dHand.strokes, off["strokes"]["hand"], "$id hand")
        compareStrokes(dCycle.strokes, off["strokes"]["cycle"], "$id cycle")

        // beenmodel en beoordeling met de offline-parameters
        val cycles = dCycle.strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }
        assertEquals(off["cycles"].arr().size, cycles.size)
        val assessed = assessedProfiles(frames, 0, tr.side, tr.direction, w, h, mv, cycles, mp.analysis.boat, mp.segments, mp.legs, tapPoint)
        val lm = assessed.legs
        val T = lm.torsoPx
        assertEquals(off["legs"]["torsoPx"].dbl(), T, 1e-6)
        val ek = off["legs"]["knee"].arr()
        val ef = off["legs"]["foot"].arr()
        for (i in lm.knee.indices) {
            val k = ek[i].ptOrNull()
            val f = ef[i].ptOrNull()
            assertEquals(k == null, lm.knee[i] == null, "$id knee null $i")
            if (k != null) { assertEquals(k.x, lm.knee[i]!!.x, 1e-3 * T); assertEquals(k.y, lm.knee[i]!!.y, 1e-3 * T) }
            if (f != null) { assertEquals(f.x, lm.foot[i]!!.x, 1e-3 * T); assertEquals(f.y, lm.foot[i]!!.y, 1e-3 * T) }
        }
        val es = off["legs"]["strokes"].arr()
        assertEquals(es.size, lm.strokes.size)
        lm.strokes.forEachIndexed { i, s ->
            assertEquals(es[i]["source"].str(), s.source.id, "$id stroke $i source")
            assertEquals(es[i]["uncertain"].bool(), s.uncertain, "$id stroke $i uncertain")
        }
        val ep = off["profiles"].arr()
        assertEquals(ep.size, assessed.profiles.size)
        assessed.profiles.forEachIndexed { i, p ->
            assertEquals(ep[i]["valid"].bool(), p.valid)
            val q = p.quality
            val eq = ep[i]["quality"]
            assertEquals(eq["reliable"].bool(), q!!.reliable, "$id profile $i reliable")
            assertEquals(eq["source"].str(), q.source.id)
        }
    }

    private fun compareStrokes(mine: StrokeResult, exp: kotlinx.serialization.json.JsonElement, label: String) {
        val ec = exp["catches"].arr()
        val ef = exp["finishes"].arr()
        val es = exp["strokes"].arr()
        assertEquals(ec.size, mine.catches.size, "$label catches")
        assertEquals(ef.size, mine.finishes.size, "$label finishes")
        assertEquals(es.size, mine.strokes.size, "$label halen")
        mine.catches.forEachIndexed { i, e -> assertEquals(ec[i]["t"].dbl(), e.timeSec, 1e-6, "$label catch $i") }
        mine.finishes.forEachIndexed { i, e -> assertEquals(ef[i]["t"].dbl(), e.timeSec, 1e-6, "$label finish $i") }
        mine.strokes.forEachIndexed { i, s ->
            assertEquals(es[i]["spm"].dbl(), s.spm, 0.05)
            assertEquals(es[i]["spmRobust"].dbl(), s.spmRobust, 0.05)
            assertEquals(es[i]["tempoEstimated"].bool(), s.tempoEstimated, "$label tempo $i")
            assertEquals(es[i]["rollingSpmRobust"].dbl(), s.rollingSpmRobust, 0.05)
        }
    }

    @Test
    fun edgeShiftFixesFirstStrokeLegsOnJ06() {
        // J06: in LIVE-modus is haal 1 voor het been onzeker (heupgemiddelde aan de rand vertekend); offline niet
        val doc = Golden.load("J06")
        val w = doc["video"]["width"].dbl()
        val h = doc["video"]["height"].dbl()
        val base = Golden.params(doc["params"]["base"])
        val raw = Golden.rawFrames(doc["input"]).map { RawFrame(it.index, it.timeSec, it.persons, it.rois, null) }
        val frames = smoothFrames(raw, base.smoothing)
        val params = Golden.variant(base, StrokeMethod.Cycle, LegModelKind.Detected)
        val d = derive(frames, VideoSize(w, h), params)
        val tr = d.tracks[0]
        val cycles = d.strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }
        fun uncertainFirst(mode: AnalysisMode): Boolean {
            val mp = paramsForMode(mode, base)
            val a = assessedProfiles(frames, 0, tr.side, tr.direction, w, h, base.signals.minVisibility, cycles, mp.analysis.boat, mp.segments, mp.legs)
            return a.legs.strokes.first().uncertain
        }
        assertTrue(uncertainFirst(AnalysisMode.Live), "live: haal 1 onzeker (aanleiding van de coach-observatie)")
        assertTrue(!uncertainFirst(AnalysisMode.Offline), "offline: haal 1 betrouwbaar")
    }

    @Test
    fun slidingMeanMatchesClassicWindowAwayFromEdges() {
        val t = List(100) { it / 10.0 }
        val v = t.map { Math.sin(2 * Math.PI * it / 2.4) }
        val a = slidingMean(t, v, 2.4, false)
        val b = slidingMean(t, v, 2.4, true)
        for (k in 15 until 85) assertEquals(a[k], b[k], 1e-12)
        assertTrue(abs(a[0]) > 0.3)
        assertTrue(abs(b[0]) < 0.06)
        assertEquals(listOf(2.0, 2.0, 2.0), slidingMean(listOf(0.0, 0.5, 1.0), listOf(1.0, 2.0, 3.0), 2.4, true))
    }
}
