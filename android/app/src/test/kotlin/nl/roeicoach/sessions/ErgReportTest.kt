package nl.roeicoach.sessions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.data.AppDatabase
import nl.roeicoach.data.GoldenInput
import nl.roeicoach.data.SessionRecorder
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.erg.DemoErgLog
import nl.roeicoach.erg.ErgFindingTexts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.rp_erg_frames_missing
import nl.roeicoach.data.inMemory
import nl.roeicoach.data.attachErg

/**
 * Ergometer section of the report (step F): screen and report say the same (same finding texts, same strokes), the table shows only the columns the device provides, the images
 * come via a provider and without video there is a tidy line. The drawing on `PdfDocument` itself does not run under Robolectric (no native PDF layer): that was checked on the emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ErgReportTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore
    private val settings = SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Offline, "CPU", true)
    private lateinit var ctx: Context

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AppDatabase.inMemory(ctx)
        store = SessionStore(ctx, db, File(tmp.root, "sessions"), File(tmp.root, "sidecars").also { it.mkdirs() })
    }

    @After fun tearDown() = db.close()

    private suspend fun saved(kind: ErgDeviceKind, late: Int = 0, dbl: Int = 0, withErg: Boolean = true): Long {
        val r = AnalysisResult.compute("Roei-coach-20261202-120000.mp4", GoldenInput.raw("J06"), VideoAnalyzer.PARAMS, AnalysisMode.Offline)
        val id = store.save(r, "content://media/1", SessionRecorder.SOURCE_LIVE, settings)
        if (withErg) {
            val log = DemoErgLog.write(File(tmp.root, "in/erg.jsonl.gz"), kind, store.strokes(id).map { it.catchSec }, 0.25, lateModulo = late, doubleEvery = dbl)
            store.attachErg(id, log, DemoErgLog.SYNTHETIC_CLOCK, kind, if (kind == ErgDeviceKind.DEMO_PM5) "Demo PM5" else "Demo WaterRower", "demo-fw")
        }
        return id
    }

    private fun texts(o: nl.roeicoach.data.OpenedSession) = Texts(o.derived.torsoMeters, o.derived.torsoFromHeight)

    @Test fun pm5RapportZegtHetzelfdeAlsHetScherm() = runBlocking {
        val o = store.open(saved(ErgDeviceKind.DEMO_PM5, late = 3, dbl = 3))!!
        val erg = o.result.erg!!
        val t = texts(o)
        val m = ErgReport.build(erg, t)
        // the same findings, the same texts, the same order
        assertEquals(erg.combined!!.findings.map { ErgFindingTexts.text(it) }, m.findings.map { it.text })
        assertTrue(m.findings.isNotEmpty())
        // the late-peak text names both median values
        val late = m.findings.first { it.text.contains("piekkracht komt laat") }.text
        assertTrue(late, late.contains("bij die halen mediaan") && late.contains("over alle halen"))
        // table: one row per stroke, the columns the PM5 provides (curve data), no heart rate (the demo gives no heart rate) and an average and SD row
        assertEquals(erg.rows.size, m.rows.size)
        assertTrue(m.columns.containsAll(listOf("split", "W", "spm", "piek N", "drive s")))
        assertFalse(m.columns.contains("hartsl.") && erg.rows.none { it.stroke.heartRate != null })
        assertEquals(m.columns.size, m.rows[0].size); assertEquals(m.columns.size, m.meanRow!!.size); assertEquals(m.columns.size, m.sdRow!!.size)
        assertTrue(m.hasCurves); assertEquals(erg.combined!!.meanCurve!!.count, m.curves.size)
        assertTrue(m.headerLines.any { it.contains("exact, op de krachtcurve") })
        assertTrue(m.title.contains("(demo)"))
        assertTrue(m.basis.contains("${erg.rows.size} halen"))
        // images: 1 to 3 per finding, with stroke number, position in the drive and force
        for (f in m.findings) assertTrue(f.moments.size <= 3)
        val cap = m.findings.first { it.moments.isNotEmpty() }.moments.first().caption
        assertTrue(cap, Regex("haal \\d+, \\d+% van de drive, kracht \\d+ N").matches(cap))
    }

    @Test fun withoutVideoTheProviderIsUnavailableAndThereIsATidyLine() {
        // a video that cannot be opened: no images, no crash; the report says so in one line
        val p = MediaFrameProvider(ctx, "content://bestaat.niet/1")
        assertFalse(p.available)
        assertEquals(null, p.frame(1.0, 480))
        p.close()
        assertEquals("beelden niet beschikbaar: video niet gevonden", Texts(1.0, false).s(Res.string.rp_erg_frames_missing))
    }

    @Test fun waterRowerGivesNoCurvesButDoesGivePowerAndPace() = runBlocking {
        val o = store.open(saved(ErgDeviceKind.DEMO_WATERROWER))!!
        val m = ErgReport.build(o.result.erg!!, texts(o))
        assertFalse(m.hasCurves); assertTrue(m.curves.isEmpty())
        assertTrue(m.columns.containsAll(listOf("W", "split", "spm")))
        assertTrue("no PM5 columns for FTMS: ${m.columns}", m.columns.none { it == "piek N" || it == "drive s" || it == "arbeid J" || it == "drag" })
        assertTrue(m.headerLines.any { it.contains("per haal, ± ca.") })
        assertTrue(m.headerLines.any { it.contains("halen per haal gekoppeld") })
        assertTrue("no offset for FTMS: ${m.headerLines}", m.headerLines.none { it.contains("verschuiving") })
        assertTrue(m.rows.isNotEmpty() && m.meanRow != null)
    }
}
