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
 * Plausibiliteitstoets "één bron" (v0.4.1): alles wat scherm en rapport tonen komt uit dezelfde samenvatting (`SessionDerived`) en hetzelfde rapportmodel. Het aantal
 * betrouwbare halen moet bij de halenlijst passen, de halen van het gemiddelde moeten in aanmerking komen en overal dezelfde zijn, en de kerngetallen, conclusies en
 * bijlagen moeten dezelfde getallen en halen noemen.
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
            val texts = Texts(ctx, d.torsoMeters, d.torsoFromHeight)
            val m = buildReport(o, null, null, texts)
            val tag = "clip $clip"
            // volgorde-uitspraken: alleen bij betrouwbare halen, dus nooit meer beoordeelde halen dan betrouwbare
            val firm = d.strokes.filter { it.timing?.statement == nl.roeicoach.core.SequenceStatement.Firm }
            assertTrue("$tag volgorde-halen ${firm.size} > betrouwbaar ${d.reliableCount}", firm.size <= d.reliableCount)
            assertTrue(tag, firm.all { it.reliable })
            assertTrue(tag, sequenceCounts(d).firm == firm.size)
            val judged = sequenceCounts(d)
            assertTrue(tag, judged.driveOk + judged.driveEarly <= d.reliableCount && judged.recoveryOk + judged.recoveryEarly <= d.reliableCount)
            // betrouwbaar-telling = lijst; in aanmerking => betrouwbaar; gemiddelde => in aanmerking
            assertEquals(tag, d.strokes.count { it.reliable }, d.reliableCount)
            assertTrue(tag, d.strokes.filter { it.eligible }.all { it.reliable })
            assertEquals(tag, d.selection.eligibleIndices, d.strokes.filter { it.eligible }.map { it.index })
            assertTrue(tag, d.averageIndices.all { it in d.selection.eligibleIndices })
            assertTrue(tag, d.averageIndices.size <= nl.roeicoach.core.BEST_STROKE_COUNT)
            // kerngetallen: aantal betrouwbaar en aantal in het gemiddelde
            assertEquals(tag, "${d.reliableCount}/${d.strokes.size}", m.figures.first { it.ref == "A.9" }.value)
            assertEquals(tag, "${d.averageIndices.size}", m.figures.first { it.ref == "A.8" }.value)
            // halenlijst in de bijlage: "ja" precies bij de halen van het gemiddelde
            assertEquals(tag, d.averageIndices.map { it + 1 }, m.strokeRows.filter { it.inMean == texts.s(Res.string.rp_c_in_yes) }.map { it.number })
            // conclusie B.1 noemt dezelfde halen
            if (d.averageIndices.isNotEmpty()) assertTrue(tag, m.conclusions.first { it.ref == "B.1" }.text.contains(d.averageIndices.joinToString(", ") { "${it + 1}" }))
            // gemiddelde = gemiddelde van de kentallen van precies die halen; tegels tonen dat gemiddelde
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
            // elke conclusie en elk kerngetal heeft een bron in de bijlage
            val srcRefs = (m.figureSources + m.conclusionSources).map { it.ref }.toSet()
            assertTrue(tag, m.figures.all { it.ref in srcRefs } && m.conclusions.all { it.ref in srcRefs })
            // stroken met kentallen hebben een O-diagram en omgekeerd (geen halve haal)
            assertTrue(tag, d.strokes.all { (it.kpi?.valid == true) == (it.od?.result?.odiagram != null) })
        }
    }
}
