package nl.roeicoach.sessions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.KPI_IDS
import nl.roeicoach.core.meanKpis
import nl.roeicoach.data.GoldenInput
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionAnalytics
import nl.roeicoach.data.SessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.rp_c_in_yes

/**
 * Plausibility test "single source" (v0.4.1): everything the screen and report show comes from the same summary (`SessionDerived`) and the same report model. The number of
 * reliable strokes must match the stroke list, the strokes of the average must be eligible and the same everywhere, and the key figures, conclusions and
 * appendices must name the same numbers and strokes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReportConsistencyTest {
    private fun opened(clip: String): OpenedSession {
        val r = AnalysisResult.compute("$clip.mp4", GoldenInput.raw(clip), VideoAnalyzer.PARAMS, AnalysisMode.Offline)
        val d = SessionAnalytics.derive(r, null)
        val e = SessionEntity(
            createdAt = 0, source = "gallery", videoUri = "u", videoName = "$clip.mp4", videoWidth = 1920, videoHeight = 1080, videoRotation = 0, durationSec = 26.0, fps = 30.0,
            roiX = 0.0, roiY = 0.0, roiW = 1.0, roiH = 1.0, startSec = 0.0, footMode = "none", footTapX = null, footTapY = null, settingsJson = "{}", appVersion = "t", analysisVersion = 3,
            rawFile = "x", thumbFile = null, strokeCount = d.strokes.size, reliableCount = d.reliableCount, meanSpm = d.meanSpm, spmStd = d.spmStd, hasGps = false, torsoPx = null,
            kpiMeanJson = null, kpiSpreadJson = null, odiagramJson = null,
        )
        return OpenedSession(e, r, d)
    }

    @Test fun summaryListAndReportSayTheSame() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (clip in listOf("J06", "J07", "J03")) {
            val o = opened(clip)
            val d = o.derived
            val texts = Texts(d.torsoMeters, d.torsoFromHeight)
            val m = buildReport(o, null, null, texts)
            val tag = "clip $clip"
            // order statements: only for reliable strokes, so never more assessed strokes than reliable ones
            val firm = d.strokes.filter { it.timing?.statement == nl.roeicoach.core.SequenceStatement.Firm }
            assertTrue("$tag order strokes ${firm.size} > reliable ${d.reliableCount}", firm.size <= d.reliableCount)
            assertTrue(tag, firm.all { it.reliable })
            assertTrue(tag, sequenceCounts(d).firm == firm.size)
            val judged = sequenceCounts(d)
            assertTrue(tag, judged.driveOk + judged.driveEarly <= d.reliableCount && judged.recoveryOk + judged.recoveryEarly <= d.reliableCount)
            // reliable count = list; eligible => reliable; average => eligible
            assertEquals(tag, d.strokes.count { it.reliable }, d.reliableCount)
            assertTrue(tag, d.strokes.filter { it.eligible }.all { it.reliable })
            assertEquals(tag, d.selection.eligibleIndices, d.strokes.filter { it.eligible }.map { it.index })
            assertTrue(tag, d.averageIndices.all { it in d.selection.eligibleIndices })
            assertTrue(tag, d.averageIndices.size <= nl.roeicoach.core.BEST_STROKE_COUNT)
            // key figures: number reliable and number in the average
            assertEquals(tag, "${d.reliableCount}/${d.strokes.size}", m.figures.first { it.ref == "A.9" }.value)
            assertEquals(tag, "${d.averageIndices.size}", m.figures.first { it.ref == "A.8" }.value)
            // stroke list in the appendix: "ja" (yes) exactly at the strokes of the average
            assertEquals(tag, d.averageIndices.map { it + 1 }, m.strokeRows.filter { it.inMean == texts.s(Res.string.rp_c_in_yes) }.map { it.number })
            // conclusion B.1 names the same strokes
            if (d.averageIndices.isNotEmpty()) assertTrue(tag, m.conclusions.first { it.ref == "B.1" }.text.contains(d.averageIndices.joinToString(", ") { "${it + 1}" }))
            // average = average of the key figures of exactly those strokes; tiles show that average
            if (d.averageIndices.isNotEmpty()) {
                val re = meanKpis(d.averageIndices.map { d.strokes[it].kpi!!.kpis })
                for (id in KPI_IDS) assertEquals("$tag $id", re[id], d.kpiMean!![id])
                assertEquals(tag, texts.value("driveSec", d.kpiMean!!["driveSec"]), m.figures.first { it.ref == "A.2" }.value)
                assertEquals(tag, texts.value("length", d.kpiMean!!["length"]), m.figures.first { it.ref == "A.5" }.value)
                assertEquals(tag, 100.0, d.kpiMean!!["shareLegs"]!! + d.kpiMean!!["shareTrunk"]!! + d.kpiMean!!["shareArms"]!!, 1e-6)
                assertTrue(tag, d.odiagram != null)
            } else {
                assertTrue(tag, d.kpiMean == null && d.odiagram == null && m.warning != null)
            }
            // every conclusion and every key figure has a source in the appendix
            val srcRefs = (m.figureSources + m.conclusionSources).map { it.ref }.toSet()
            assertTrue(tag, m.figures.all { it.ref in srcRefs } && m.conclusions.all { it.ref in srcRefs })
            // strokes with key figures have an O diagram and vice versa (no half stroke)
            assertTrue(tag, d.strokes.all { (it.kpi?.valid == true) == (it.od?.result?.odiagram != null) })
        }
    }
}
