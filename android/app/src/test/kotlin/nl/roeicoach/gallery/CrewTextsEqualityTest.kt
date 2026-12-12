package nl.roeicoach.gallery

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.SegMetric
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewSessionSummary
import nl.roeicoach.core.CrewVerdict
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.SegmentName
import nl.roeicoach.data.AppDatabase
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.inMemory
import nl.roeicoach.demo.DemoData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The texts of the crew analysis moved from the code to `strings.xml` in 9c-3. `LegacyCrewTexts` is the old `CrewTexts` (with the hard-coded Dutch texts, copied unchanged); this test compares
 * every constant and every function of the new `CrewTexts` with it, character for character, over a grid of inputs that reaches every branch (far side, unstable timing, group reference, ...).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrewTextsEqualityTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        store = SessionStore(ctx, db, File(tmp.root, "sessions"), File(tmp.root, "sidecars"))
    }

    @After fun tearDown() = db.close()

    @Test fun constantsAreCharacterForCharacterTheSame() {
        val pairs = listOf(
            "LABEL" to (CrewTexts.LABEL to LegacyCrewTexts.LABEL), "NOT_ASSESSABLE" to (CrewTexts.NOT_ASSESSABLE to LegacyCrewTexts.NOT_ASSESSABLE),
            "FAR_LESS_SURE" to (CrewTexts.FAR_LESS_SURE to LegacyCrewTexts.FAR_LESS_SURE), "FAR_ONLY_BODY" to (CrewTexts.FAR_ONLY_BODY to LegacyCrewTexts.FAR_ONLY_BODY),
            "NO_COMPARISON" to (CrewTexts.NO_COMPARISON to LegacyCrewTexts.NO_COMPARISON), "MEDIAN_UNAVAILABLE" to (CrewTexts.MEDIAN_UNAVAILABLE to LegacyCrewTexts.MEDIAN_UNAVAILABLE),
            "GROUP_NOTE" to (CrewTexts.GROUP_NOTE to LegacyCrewTexts.GROUP_NOTE), "FAR_NOTE" to (CrewTexts.FAR_NOTE to LegacyCrewTexts.FAR_NOTE),
            "OUTLIER" to (CrewTexts.OUTLIER to LegacyCrewTexts.OUTLIER), "OUTLIER_MEDIAN" to (CrewTexts.OUTLIER_MEDIAN to LegacyCrewTexts.OUTLIER_MEDIAN),
            "SEGMENT_LABEL" to (CrewTexts.SEGMENT_LABEL to LegacyCrewTexts.SEGMENT_LABEL), "SEGMENT_TITLE" to (CrewTexts.SEGMENT_TITLE to LegacyCrewTexts.SEGMENT_TITLE),
            "SEGMENT_HINT" to (CrewTexts.SEGMENT_HINT to LegacyCrewTexts.SEGMENT_HINT), "SEGMENT_LEGEND" to (CrewTexts.SEGMENT_LEGEND to LegacyCrewTexts.SEGMENT_LEGEND),
            "SWEEP_HINT" to (CrewTexts.SWEEP_HINT to LegacyCrewTexts.SWEEP_HINT), "ARMS_BIAS_NOTE" to (CrewTexts.ARMS_BIAS_NOTE to LegacyCrewTexts.ARMS_BIAS_NOTE),
            "SWEEP_APPENDIX" to (CrewTexts.SWEEP_APPENDIX to LegacyCrewTexts.SWEEP_APPENDIX), "APPENDIX_WHY" to (CrewTexts.APPENDIX_WHY to LegacyCrewTexts.APPENDIX_WHY),
            "APPENDIX_METHOD" to (CrewTexts.APPENDIX_METHOD to LegacyCrewTexts.APPENDIX_METHOD),
        )
        assertEquals(19, pairs.size)
        for ((name, p) in pairs) { assertEquals(name, p.second, p.first); assertTrue(name, p.first.isNotEmpty()) }
    }

    private fun summaries(): List<CrewSessionSummary?> {
        val out = ArrayList<CrewSessionSummary?>()
        out.add(null)
        for (kind in CrewSessionKind.entries) for (ms in listOf(-125.4, -49.5, 0.0, 20.0, 61.5, 140.0)) for (sd in listOf(null, 12.0, 45.0, 52.0, 70.0))
            out.add(CrewSessionSummary(8, ms, null, kind, sd, sd))
        out.add(CrewSessionSummary(3, null, null, CrewSessionKind.Within, 10.0, 10.0))
        return out
    }

    @Test fun eventVerdictConsistencyCoverageAndSegmentCellsAreTheSame() {
        var n = 0
        for (s in summaries()) for (far in listOf(false, true)) for (name in listOf("catch", "finish")) {
            assertEquals("eventLine $name far=$far ${s?.kind} ${s?.medianMs} ${s?.sdMs}", LegacyCrewTexts.eventLine(name, s, far), CrewTexts.eventLine(name, s, far)); n++
        }
        for (v in CrewVerdict.entries) for (far in listOf(false, true)) assertEquals("verdict $v $far", LegacyCrewTexts.verdictLine(v, far), CrewTexts.verdictLine(v, far))
        for (c in summaries().filter { it == null || it.kind != CrewSessionKind.None }) for (f in summaries().filter { it == null || it.kind != CrewSessionKind.None }) {
            assertEquals("consistency", LegacyCrewTexts.consistencyLine(c, f), CrewTexts.consistencyLine(c, f)); n++
        }
        for (fr in listOf(0.0, 0.5, 0.874, 1.0)) {
            assertEquals(LegacyCrewTexts.coverageLine("2 (slag)", fr), CrewTexts.coverageLine("2 (slag)", fr))
            assertEquals(LegacyCrewTexts.coverageShort(fr), CrewTexts.coverageShort(fr))
        }
        val vals = listOf(null, 12.4, -30.6, 100.0)
        for (a in vals) for (b in vals) for (c in vals) for (d in vals) assertEquals("handle", LegacyCrewTexts.handleTimingLine(a, b, c, d), CrewTexts.handleTimingLine(a, b, c, d))
        for (s in summaries()) for (approx in listOf(false, true)) assertEquals("segCell", LegacyCrewTexts.segCell(s, approx), CrewTexts.segCell(s, approx))
        assertTrue(n > 400)
    }

    @Test fun seatNamesReferencesSegmentsAndOarsAreTheSame() {
        for (n in 1..10) for (k in 0 until n) {
            assertEquals("title $k/$n", LegacyCrewTexts.title(k, n), CrewTexts.title(k, n))
            assertEquals("short $k/$n", LegacyCrewTexts.short(k, n), CrewTexts.short(k, n))
        }
        for (r in CrewReference.entries) {
            assertEquals(LegacyCrewTexts.refLabel(r), CrewTexts.refLabel(r))
            for (no in listOf(null, 1, 8)) assertEquals("refExplain $r $no", LegacyCrewTexts.refExplain(r, no), CrewTexts.refExplain(r, no))
        }
        for (sg in SegmentName.entries) assertEquals(LegacyCrewTexts.segName(sg), CrewTexts.segName(sg))
        for (m in SegMetric.entries) assertEquals(LegacyCrewTexts.metricLabel(m), CrewTexts.metricLabel(m))
        for (o in OarSide.entries) assertEquals(LegacyCrewTexts.oarLabel(o), CrewTexts.oarLabel(o))
    }

    @Test fun groupTitlesOfARealCrewAreTheSame() = runBlocking {
        val ids = DemoData.seed(store)
        val crew = store.openCrew(ids[3])!!.crew
        assertTrue(crew.groups.isNotEmpty())
        for (g in crew.groups) assertEquals(LegacyCrewTexts.groupTitle(g, crew), CrewTexts.groupTitle(g, crew))
        for (k in crew.seats.indices) { assertEquals(LegacyCrewTexts.title(crew, k), CrewTexts.title(crew, k)); assertEquals(LegacyCrewTexts.short(crew, k), CrewTexts.short(crew, k)) }
    }
}
