package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.CrewKind
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewVerdict
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.RawFrame
import nl.roeicoach.data.GoldenInput
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Ploeguitkomst (5c) op J06: slag uit golden/J06.json, boeg uit golden/J06-crew.json (hetzelfde bootkader). Toetst de referentie (slag / ploeggemiddelde), de segmentverschillen,
 * het boordroeien (kant per plaats, pols weg uit de timing) en dat een uniforme boordploeg geen vals alarm geeft.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrewResultTest {
    private val stroke = GoldenInput.raw("J06")

    private fun bowRaw(): RawExtraction {
        val text = CrewResultTest::class.java.getResourceAsStream("/golden/J06-crew.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val fa = JSONObject(text).getJSONObject("bow").getJSONArray("frames")
        val frames = stroke.frames.mapIndexed { i, f ->
            val a = fa.getJSONObject(i).getJSONArray("p")
            val persons = if (a.length() == 0) emptyList() else listOf(List(33) { k -> Landmark(a.getDouble(3 * k), a.getDouble(3 * k + 1), 0.0, a.getDouble(3 * k + 2)) })
            RawFrame(f.index, f.timeSec, persons, null, f.boat, null)
        }
        return RawExtraction(stroke.video, stroke.fps, frames, stroke.initialRoi, 1, frames.size, 0.0, stroke.decodedWidth, stroke.decodedHeight, 0, 0, 0, 0, stroke.timing, null)
    }

    private fun compute(seats: List<RawExtraction>, oar: List<OarSide> = emptyList()): CrewResult {
        val craw = CrewRaw(seats, IntArray(seats.size), IntArray(seats.size), -1)
        return CrewResult.compute("J06", craw, VideoAnalyzer.PARAMS, AnalysisMode.Offline, oar)
    }

    @Test fun twoSeatsGiveSegmentSummariesAndNeverFirmStatements() {
        val c = compute(listOf(stroke, bowRaw()))
        assertEquals(2, c.seats.size)
        val s = c.seats[1]
        assertNotNull(s.derived)
        assertEquals(12, s.segmentSummaries.size)
        for ((k, sum) in s.segmentSummaries) assertTrue("$k ${sum.kind}", sum.kind != CrewSessionKind.Statement)
        // per haal nooit stellig
        for (r in s.strokes) for (st in listOf(r.catchStatement, r.finishStatement)) assertTrue(st.kind == CrewKind.None || st.kind == CrewKind.Within || st.kind == CrewKind.Possible)
        // twee plaatsen: geen ploeggemiddelde, de referentie valt terug op de slag
        assertTrue(!c.hasCrewReference)
        assertNull(c.timeline(CrewReference.Stroke, 0))
        assertEquals(c.seats[1].catchSummary, c.timeline(CrewReference.Crew, 1)!!.catchSummary)
        // J06: het oordeel is "binnen de meetmarge" (zoals in de eerdere meting)
        assertEquals(CrewVerdict.Within, c.verdict(1))
    }

    @Test fun crewMedianMakesTheStrokeDeviationVisible() {
        // plaats 1 en 2 zijn dezelfde boeg (offset ca. -35 ms t.o.v. de slag): de ploegmediaan ligt bij de boegen en de slag wijkt er +35 ms van af
        val bow = bowRaw()
        val c = compute(listOf(stroke, bow, bow))
        assertTrue(c.hasCrewReference)
        val st = c.timeline(CrewReference.Crew, 0)!!
        val b = c.timeline(CrewReference.Crew, 1)!!
        assertNotNull(st.catchSummary!!.medianMs)
        val ref = c.seats[1].catchSummary!!.medianMs!!
        assertEquals(-ref, st.catchSummary!!.medianMs!!, 1e-6)
        assertEquals(0.0, b.catchSummary!!.medianMs!!, 1e-6)
        assertEquals(b.catchSummary!!.medianMs, c.timeline(CrewReference.Crew, 2)!!.catchSummary!!.medianMs)
        // ook hier nooit stelliger dan "binnen de meetmarge" bij ca. 35 ms
        assertTrue(st.catchRows.all { it.kind != CrewKind.Possible || abs(it.offsetMs!!) >= 50 })
    }

    @Test fun sweepSeatsFlagBiasedArmsAndKeepTheTimingDefined() {
        val bow = bowRaw()
        // richting -1 (J06: roeiers kijken naar links): de camera ziet stuurboord; bakboord = riem aan de van de camera afgekeerde kant = vertekende arm
        val c = compute(listOf(stroke, bow, bow), listOf(OarSide.Starboard, OarSide.Port, OarSide.Starboard))
        assertTrue(c.seats.map { it.armsBiased } == c.seats.map { nl.roeicoach.core.armsBiased(it.oar, c.stroke.result.track!!.direction) })
        // met een vertekende arm bij plaats 1 telt de pols niet mee: de timing bestaat nog (heup en romp) en blijft binnen de meetmarge
        assertNotNull(c.seats[1].catchSummary!!.medianMs)
        assertTrue(abs(c.seats[1].catchSummary!!.medianMs!!) < 60)
    }

    @Test fun uniformSweepCrewGivesNoFalseAlarm() {
        // elke plaats is een kopie van de slag (offsets exact 0): geen "mogelijk" of stellig, per plaats noch per segment
        val c = compute(List(4) { stroke }, nl.roeicoach.core.defaultOarSides(4))
        for (k in 1 until 4) {
            val s = c.seats[k]
            assertTrue("plaats $k ${c.verdict(k)}", c.verdict(k) == CrewVerdict.Within || c.verdict(k) == CrewVerdict.Uncertain)
            for ((key, sum) in s.segmentSummaries) assertTrue("plaats $k $key ${sum.kind} ${sum.medianMs}", sum.kind == CrewSessionKind.Within || sum.kind == CrewSessionKind.None)
        }
        for (k in 0 until 4) assertTrue(c.verdict(CrewReference.Crew, k) != CrewVerdict.Possible && c.verdict(CrewReference.Crew, k) != CrewVerdict.Statement)
        assertTrue(!c.strokeDeviatesFromMedian)
    }
}
