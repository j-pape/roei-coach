package nl.roeicoach.gallery

import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewSessionSummary
import nl.roeicoach.core.CrewVerdict
import nl.roeicoach.core.crewSessionSummary
import nl.roeicoach.core.crewVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Consistency between the outcome of the calculation core and the text the coach sees: no firmer words than the data allows. (Robolectric since 9c-3: the texts now come from `strings.xml`.) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrewTextsTest {
    private fun sum(vararg v: Double) = crewSessionSummary(v.toList(), List(v.size) { v.average() })

    @Test
    fun withinMarginTextNeverContainsAFirmWord() {
        val s = sum(-40.0, -35.0, -45.0, -38.0, -42.0, -37.0)
        assertEquals(CrewSessionKind.Within, s.kind)
        val t = CrewTexts.eventLine("catch", s)
        assertTrue(t, t.contains("binnen de meetmarge") && t.contains("voor de slag"))
        assertFalse(t.contains("zit gemiddeld"))
    }

    @Test
    fun firmTextOnlyForAStatementAndPossibleSaysMogelijk() {
        val firm = sum(120.0, 130.0, 110.0, 125.0, 115.0, 135.0, 140.0)
        assertEquals(CrewSessionKind.Statement, firm.kind)
        assertTrue(CrewTexts.eventLine("finish", firm).startsWith("zit gemiddeld ca. 125 ms achter"))
        val possible = crewSessionSummary(listOf(-61.0, -62.0, -63.0, -60.0, -64.0, -65.0))
        assertEquals(CrewSessionKind.Possible, possible.kind)
        assertTrue(CrewTexts.eventLine("catch", possible).contains("mogelijk"))
        assertFalse(CrewTexts.eventLine("catch", possible).contains("zit gemiddeld"))
    }

    @Test
    fun tooFewStrokesGiveNoStatementAndVerdictUncertain() {
        val few = crewSessionSummary(listOf(10.0, 20.0))
        assertTrue(CrewTexts.eventLine("catch", few).contains("te weinig"))
        assertEquals(CrewVerdict.Uncertain, crewVerdict(few, few))
        assertTrue(CrewTexts.eventLine("catch", null as CrewSessionSummary?).contains("te weinig"))
    }

    @Test
    fun consistencyMatchesTheRuleExactlyAndShowsBothSpreads() {
        fun sm(sd: Double) = CrewSessionSummary(8, -30.0, null, CrewSessionKind.Within, sd, sd)
        // catch 42 ms (> 40): not stable, even though the finish (30 ms <= 50) is fine; both spreads are in the text
        val t = CrewTexts.consistencyLine(sm(42.0), sm(30.0))
        assertTrue(t, t.contains("wisselt sterk") && t.contains("catch 42 ms (grens 40)") && t.contains("finish 30 ms (grens 50)"))
        // finish 45 ms (<= 50) and catch 39 ms (<= 40): stable
        assertTrue(CrewTexts.consistencyLine(sm(39.0), sm(45.0)).startsWith("Timing per haal stabiel"))
        // finish 51 ms (> 50): varies
        assertTrue(CrewTexts.consistencyLine(sm(10.0), sm(51.0)).contains("wisselt sterk"))
        assertEquals("Gevolgd: 100% van de video", CrewTexts.coverageShort(1.0))
    }

    @Test
    fun consistencyAndLabels() {
        val stable = crewSessionSummary(listOf(-30.0, -35.0, -25.0, -30.0, -32.0, -28.0))
        assertTrue(CrewTexts.consistencyLine(stable, stable).contains("stabiel"))
        val wild = crewSessionSummary(listOf(40.0, -60.0, 100.0, -30.0, 70.0, -20.0))
        assertTrue(CrewTexts.consistencyLine(wild, stable).contains("wisselt sterk"))
        assertEquals("2 (slag)", CrewTexts.title(0, 2)); assertEquals("1 (boeg)", CrewTexts.title(1, 2)); assertEquals("2", CrewTexts.title(2, 4))
        assertTrue(CrewTexts.coverageLine("boeg", 0.85).contains("85% van de video gevolgd"))
        assertTrue(CrewTexts.LABEL.contains("geen bladmeting"))
    }

    // ---- 5c: body timing, highlighting, reference, sweep rowing
    @Test
    fun segmentCellsAreNeverFirmAndMarkPossibleAndApproximate() {
        val within = crewSessionSummary(listOf(10.0, 20.0, -10.0, 5.0, 0.0, 12.0))
        assertEquals("+8", CrewTexts.segCell(within, false))
        assertEquals("≈+8", CrewTexts.segCell(within, true))
        val possible = nl.roeicoach.core.crewSegmentSummary(listOf(150.0, 160.0, 140.0, 155.0, 145.0, 150.0))
        assertEquals(CrewSessionKind.Possible, possible.kind)
        assertEquals("+150?", CrewTexts.segCell(possible, false))
        assertEquals("—", CrewTexts.segCell(nl.roeicoach.core.crewSegmentSummary(listOf(1.0, 2.0)), false))
        assertEquals("—", CrewTexts.segCell(null, false))
    }

    @Test
    fun highlightKeepsOnlyTheChosenSeatInColour() {
        for (k in 0 until 8) assertEquals(CrewTexts.color(k), CrewTexts.seatColor(k, null))
        assertEquals(CrewTexts.color(3), CrewTexts.seatColor(3, 3))
        assertEquals(CrewTexts.DIM_GRAY, CrewTexts.seatColor(2, 3))
        assertTrue(CrewTexts.seatWidth(3, 3) > CrewTexts.seatWidth(3, null))
        assertTrue(CrewTexts.seatWidth(2, 3) < CrewTexts.seatWidth(2, null))
    }

    @Test
    fun aStatementWithAVaryingTimingIsWordedAsPossible() {
        // median -175 ms (firm: >= 100 ms, interval excludes 0), but the spread per stroke (62 ms) is above the limit of the catch (40 ms): not firm in the text
        val s = crewSessionSummary(listOf(-110.0, -250.0, -170.0, -240.0, -130.0, -175.0, -160.0), List(7) { -175.0 })
        assertEquals(CrewSessionKind.Statement, s.kind)
        assertTrue(s.sdMs!! > 40)
        val t = CrewTexts.eventLine("catch", s)
        assertTrue(t, t.contains("mogelijk") && !t.contains("zit gemiddeld"))
    }

    // ---- 6.1: groups per side
    @Test
    fun sweepUsesTheCoachNumberingAndOneLabelForFarSide() {
        // the coach's seat numbers, everywhere (also sculling): the bow is 1 and the stroke is n
        assertEquals("8 (slag)", CrewTexts.title(0, 8)); assertEquals("7", CrewTexts.title(1, 8)); assertEquals("1 (boeg)", CrewTexts.title(7, 8))
        assertEquals("4 slag", CrewTexts.short(0, 4)); assertEquals("1 boeg", CrewTexts.short(3, 4))
        assertEquals(7, CrewTexts.seatNo(1, 8))
        assertEquals("niet te beoordelen vanaf deze kant", CrewTexts.NOT_ASSESSABLE)
        assertTrue(CrewTexts.ARMS_BIAS_NOTE.contains(CrewTexts.NOT_ASSESSABLE))
        assertTrue(CrewTexts.SWEEP_APPENDIX.contains(CrewTexts.NOT_ASSESSABLE))
        assertTrue(CrewTexts.refExplain(nl.roeicoach.analysis.CrewReference.Stroke, 7).contains("plaats 7"))
        assertTrue(CrewTexts.refExplain(nl.roeicoach.analysis.CrewReference.Stroke).contains("de slag (offset"))
    }
}
