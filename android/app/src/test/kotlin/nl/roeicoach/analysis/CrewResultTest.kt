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
 * Crew result (5c) on J06: stroke from golden/J06.json, bow from golden/J06-crew.json (same boat frame). Tests the reference (stroke / crew average), the segment differences,
 * sweep rowing (side per seat, wrist left out of the timing) and that a uniform sweep crew gives no false alarm.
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
        // never a firm statement per stroke
        for (r in s.strokes) for (st in listOf(r.catchStatement, r.finishStatement)) assertTrue(st.kind == CrewKind.None || st.kind == CrewKind.Within || st.kind == CrewKind.Possible)
        // two seats: no crew average, the reference falls back to the stroke
        assertTrue(!c.hasCrewReference)
        assertNull(c.timeline(CrewReference.Stroke, 0))
        assertEquals(c.seats[1].catchSummary, c.timeline(CrewReference.Crew, 1)!!.catchSummary)
        // J06: the verdict is "within the measurement margin" (as in the earlier measurement)
        assertEquals(CrewVerdict.Within, c.verdict(1))
    }

    @Test fun crewMedianMakesTheStrokeDeviationVisible() {
        // seats 1 and 2 are the same bow (offset approx. -35 ms relative to the stroke): the crew median is at the bows and the stroke deviates from it by +35 ms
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
        // here too never firmer than "within the measurement margin" at approx. 35 ms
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
        // nothing left out for sculling: key figures and segments exist
        assertNotNull(c.seats[1].derived)
        assertEquals(12, c.seats[1].segmentSummaries.size)
        assertEquals("2 (slag)", nl.roeicoach.gallery.CrewTexts.title(c, 0))
    }

    @Test fun sweepSplitsInTwoGroupsAndFarSideKeepsOnlyHipAndTrunk() {
        val bow = bowRaw()
        // J06: direction +1 (feet right, mirror right): the camera sees port. Starboard group (0, 2) is on the far side; port (1) is a group of one rower.
        val c = compute(listOf(stroke, bow, bow), listOf(OarSide.Starboard, OarSide.Port, OarSide.Starboard))
        assertTrue(c.sweep)
        assertEquals(listOf(listOf(0, 2), listOf(1)), c.groups.map { it.seats })
        assertEquals(listOf(true, false), c.groups.map { it.far })
        assertEquals(listOf(0, 1), c.groups.map { it.refSeat })
        // a group of one rower: no comparison, no timeline
        assertTrue(!c.groups[1].comparable)
        assertNull(c.timeline(CrewReference.Stroke, 1))
        assertTrue(c.seats[1].strokes.isEmpty())
        // far side: the timing exists (hip and trunk) and stays within the measurement margin, never firm; everything else is not computed ("cannot be assessed from this side")
        val far = c.seats[2]
        assertTrue(far.armsBiased && far.farSide)
        assertNotNull(far.catchSummary!!.medianMs)
        assertTrue(abs(far.catchSummary!!.medianMs!!) < 60)
        assertNull(far.derived); assertNull(far.placementMs); assertNull(far.extractionMs)
        assertTrue(far.segments.isEmpty() && far.segmentSummaries.isEmpty())
        assertNull(c.seats[0].derived)
        // the visible group (seat 1 only) has the full analysis
        assertNotNull(c.seats[1].derived)
        assertEquals("Stuurboord: slag = plaats 3", nl.roeicoach.gallery.CrewTexts.groupTitle(c.groups[0], c))
        assertEquals("Bakboord: slag = plaats 2", nl.roeicoach.gallery.CrewTexts.groupTitle(c.groups[1], c))
    }

    @Test fun sweepFourSeatsComparesWithinTheGroupOnly() {
        val bow = bowRaw()
        // 4-: groups (0, 2) and (1, 3); seat 2 relative to seat 0 (copy of the stroke: offset approx. 0), seat 3 relative to seat 1 (bow copies); never between the groups
        val c = compute(listOf(stroke, bow, stroke, bow), nl.roeicoach.core.defaultOarSides(4))
        assertEquals(listOf(listOf(0, 2), listOf(1, 3)), c.groups.map { it.seats })
        assertNull(c.timeline(CrewReference.Stroke, 0)); assertNull(c.timeline(CrewReference.Stroke, 1))
        assertNotNull(c.timeline(CrewReference.Stroke, 2)); assertNotNull(c.timeline(CrewReference.Stroke, 3))
        for (k in listOf(2, 3)) {
            val sum = c.seats[k].catchSummary!!
            assertTrue("seat $k ${sum.kind} ${sum.medianMs}", sum.kind == CrewSessionKind.Within && abs(sum.medianMs!!) < 15)
        }
        // crew average: no group has three rowers; the reference falls back to the group's stroke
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
            assertNotNull("seat $k", t)
            // the outcomes are never firm; far side (starboard, seats 1, 3, 5) at most "possible"
            for (sum in listOfNotNull(t!!.catchSummary, t.finishSummary)) assertTrue(sum.kind != CrewSessionKind.Statement)
        }
        // group of the port seats 0, 2, 4: 0 and 2 are the stroke series, 4 the bow series: the median is at the stroke series, so the bow deviates
        val bowOffset = c.timeline(CrewReference.Stroke, 4)!!.catchSummary!!.medianMs!!
        // (the median per stroke drops strokes where a seat was not measured: close, not identical)
        assertEquals(bowOffset, c.timeline(CrewReference.Crew, 4)!!.catchSummary!!.medianMs!!, 15.0)
    }

    @Test fun uniformSweepCrewGivesNoFalseAlarm() {
        // every seat is a copy of the stroke (offsets exactly 0): no "possible" or firm, neither per seat nor per segment
        val c = compute(List(4) { stroke }, nl.roeicoach.core.defaultOarSides(4))
        for (k in 2 until 4) {
            val s = c.seats[k]
            assertTrue("seat $k ${c.verdict(k)}", c.verdict(k) == CrewVerdict.Within || c.verdict(k) == CrewVerdict.Uncertain)
            for ((key, sum) in s.segmentSummaries) assertTrue("seat $k $key ${sum.kind} ${sum.medianMs}", sum.kind == CrewSessionKind.Within || sum.kind == CrewSessionKind.None)
        }
        for (k in 0 until 4) assertTrue(c.verdict(CrewReference.Crew, k) != CrewVerdict.Possible && c.verdict(CrewReference.Crew, k) != CrewVerdict.Statement)
        assertTrue(!c.strokeDeviatesFromMedian)
        assertTrue(c.groups.none { c.isOutlier(it) })
    }
}
