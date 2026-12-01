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

    @Test fun scullingIsOneGroupWithTheStrokeAsReference() {
        val c = compute(listOf(stroke, bowRaw()))
        assertTrue(!c.sweep)
        assertEquals(1, c.groups.size)
        assertEquals(listOf(0, 1), c.groups[0].seats)
        assertEquals(0, c.groups[0].refSeat)
        assertTrue(!c.groups[0].far)
        assertEquals(0, c.seats[1].group)
        // niets weggelaten voor skullen: kentallen en segmenten bestaan
        assertNotNull(c.seats[1].derived)
        assertEquals(12, c.seats[1].segmentSummaries.size)
        assertEquals("2 (slag)", nl.roeicoach.gallery.CrewTexts.title(c, 0))
    }

    @Test fun sweepSplitsInTwoGroupsAndFarSideKeepsOnlyHipAndTrunk() {
        val bow = bowRaw()
        // J06: richting +1 (voeten rechts, spiegel rechts): de camera ziet bakboord. Starboard-groep (0, 2) hangt aan de afgekeerde kant; bakboord (1) is een groep van één roeier.
        val c = compute(listOf(stroke, bow, bow), listOf(OarSide.Starboard, OarSide.Port, OarSide.Starboard))
        assertTrue(c.sweep)
        assertEquals(listOf(listOf(0, 2), listOf(1)), c.groups.map { it.seats })
        assertEquals(listOf(true, false), c.groups.map { it.far })
        assertEquals(listOf(0, 1), c.groups.map { it.refSeat })
        // een groep van één roeier: geen vergelijking, geen tijdlijn
        assertTrue(!c.groups[1].comparable)
        assertNull(c.timeline(CrewReference.Stroke, 1))
        assertTrue(c.seats[1].strokes.isEmpty())
        // afgekeerd: de timing bestaat (heup en romp) en blijft binnen de meetmarge, nooit stellig; al het andere is niet berekend ("niet te beoordelen vanaf deze kant")
        val far = c.seats[2]
        assertTrue(far.armsBiased && far.farSide)
        assertNotNull(far.catchSummary!!.medianMs)
        assertTrue(abs(far.catchSummary!!.medianMs!!) < 60)
        assertNull(far.derived); assertNull(far.placementMs); assertNull(far.extractionMs)
        assertTrue(far.segments.isEmpty() && far.segmentSummaries.isEmpty())
        assertNull(c.seats[0].derived)
        // de zichtbare groep (alleen plaats 1) heeft de volledige analyse
        assertNotNull(c.seats[1].derived)
        assertEquals("Stuurboord: slag = plaats 3", nl.roeicoach.gallery.CrewTexts.groupTitle(c.groups[0], c))
        assertEquals("Bakboord: slag = plaats 2", nl.roeicoach.gallery.CrewTexts.groupTitle(c.groups[1], c))
    }

    @Test fun sweepFourSeatsComparesWithinTheGroupOnly() {
        val bow = bowRaw()
        // 4-: groepen (0, 2) en (1, 3); plaats 2 t.o.v. plaats 0 (kopie van de slag: offset ca. 0), plaats 3 t.o.v. plaats 1 (boeg-kopieen); nooit tussen de groepen
        val c = compute(listOf(stroke, bow, stroke, bow), nl.roeicoach.core.defaultOarSides(4))
        assertEquals(listOf(listOf(0, 2), listOf(1, 3)), c.groups.map { it.seats })
        assertNull(c.timeline(CrewReference.Stroke, 0)); assertNull(c.timeline(CrewReference.Stroke, 1))
        assertNotNull(c.timeline(CrewReference.Stroke, 2)); assertNotNull(c.timeline(CrewReference.Stroke, 3))
        for (k in listOf(2, 3)) {
            val sum = c.seats[k].catchSummary!!
            assertTrue("plaats $k ${sum.kind} ${sum.medianMs}", sum.kind == CrewSessionKind.Within && abs(sum.medianMs!!) < 15)
        }
        // ploeggemiddelde: geen groep heeft drie roeiers; de referentie valt terug op de slag van de groep
        assertTrue(!c.hasCrewReference)
        assertEquals(c.seats[2].catchSummary, c.timeline(CrewReference.Crew, 2)!!.catchSummary)
        assertNull(c.timeline(CrewReference.Crew, 0))
    }

    @Test fun sweepSixSeatsGiveAGroupMedianPerGroup() {
        val bow = bowRaw()
        val c = compute(listOf(stroke, bow, stroke, bow, bow, stroke), nl.roeicoach.core.defaultOarSides(6))
        assertEquals(listOf(listOf(0, 2, 4), listOf(1, 3, 5)), c.groups.map { it.seats })
        assertTrue(c.groups.all { it.hasMedian })
        for (k in 0 until 6) {
            val t = c.timeline(CrewReference.Crew, k)
            assertNotNull("plaats $k", t)
            // de uitkomsten blijven nooit stellig; afgekeerd (stuurboord, plaatsen 1, 3, 5) hoogstens "mogelijk"
            for (sum in listOfNotNull(t!!.catchSummary, t.finishSummary)) assertTrue(sum.kind != CrewSessionKind.Statement)
        }
        // groep van de bakboordplaatsen 0, 2, 4: 0 en 2 zijn de slag-reeks, 4 de boeg-reeks: de mediaan ligt bij de slag-reeks, dus de boeg wijkt af
        val bowOffset = c.timeline(CrewReference.Stroke, 4)!!.catchSummary!!.medianMs!!
        // (de mediaan per haal laat halen weg waar een plaats niet gemeten is: dichtbij, niet identiek)
        assertEquals(bowOffset, c.timeline(CrewReference.Crew, 4)!!.catchSummary!!.medianMs!!, 15.0)
    }

    @Test fun uniformSweepCrewGivesNoFalseAlarm() {
        // elke plaats is een kopie van de slag (offsets exact 0): geen "mogelijk" of stellig, per plaats noch per segment
        val c = compute(List(4) { stroke }, nl.roeicoach.core.defaultOarSides(4))
        for (k in 2 until 4) {
            val s = c.seats[k]
            assertTrue("plaats $k ${c.verdict(k)}", c.verdict(k) == CrewVerdict.Within || c.verdict(k) == CrewVerdict.Uncertain)
            for ((key, sum) in s.segmentSummaries) assertTrue("plaats $k $key ${sum.kind} ${sum.medianMs}", sum.kind == CrewSessionKind.Within || sum.kind == CrewSessionKind.None)
        }
        for (k in 0 until 4) assertTrue(c.verdict(CrewReference.Crew, k) != CrewVerdict.Possible && c.verdict(CrewReference.Crew, k) != CrewVerdict.Statement)
        assertTrue(!c.strokeDeviatesFromMedian)
        assertTrue(c.groups.none { c.isOutlier(it) })
    }
}
