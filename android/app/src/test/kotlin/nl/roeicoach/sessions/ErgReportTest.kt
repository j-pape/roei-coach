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
 * Ergometer-sectie van het rapport (stap F): scherm en rapport zeggen hetzelfde (zelfde bevindingsteksten, zelfde halen), de tabel toont alleen de kolommen die het apparaat levert, de beelden
 * komen via een aanbieder en zonder video staat er een nette regel. Het tekenen op `PdfDocument` zelf draait niet onder Robolectric (geen native PDF-laag): dat is op de emulator bekeken.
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

    private fun texts(o: nl.roeicoach.data.OpenedSession) = Texts(ctx, o.derived.torsoMeters, o.derived.torsoFromHeight)

    @Test fun pm5RapportZegtHetzelfdeAlsHetScherm() = runBlocking {
        val o = store.open(saved(ErgDeviceKind.DEMO_PM5, late = 3, dbl = 3))!!
        val erg = o.result.erg!!
        val t = texts(o)
        val m = ErgReport.build(erg, t)
        // dezelfde bevindingen, dezelfde teksten, dezelfde volgorde
        assertEquals(erg.combined!!.findings.map { ErgFindingTexts.text(ctx, it) }, m.findings.map { it.text })
        assertTrue(m.findings.isNotEmpty())
        // de late-piektekst noemt beide mediane waarden
        val late = m.findings.first { it.text.contains("piekkracht komt laat") }.text
        assertTrue(late, late.contains("bij die halen mediaan") && late.contains("over alle halen"))
        // tabel: een rij per haal, de kolommen die de PM5 levert (curve-gegevens), geen hartslag (de demo geeft geen hartslag) en een gemiddelde- en SD-rij
        assertEquals(erg.rows.size, m.rows.size)
        assertTrue(m.columns.containsAll(listOf("split", "W", "spm", "piek N", "drive s")))
        assertFalse(m.columns.contains("hartsl.") && erg.rows.none { it.stroke.heartRate != null })
        assertEquals(m.columns.size, m.rows[0].size); assertEquals(m.columns.size, m.meanRow!!.size); assertEquals(m.columns.size, m.sdRow!!.size)
        assertTrue(m.hasCurves); assertEquals(erg.combined!!.meanCurve!!.count, m.curves.size)
        assertTrue(m.headerLines.any { it.contains("exact, op de krachtcurve") })
        assertTrue(m.title.contains("(demo)"))
        assertTrue(m.basis.contains("${erg.rows.size} halen"))
        // beelden: 1 tot 3 per bevinding, met haalnummer, plaats in de drive en kracht
        for (f in m.findings) assertTrue(f.moments.size <= 3)
        val cap = m.findings.first { it.moments.isNotEmpty() }.moments.first().caption
        assertTrue(cap, Regex("haal \\d+, \\d+% van de drive, kracht \\d+ N").matches(cap))
    }

    @Test fun zonderVideoIsDeAanbiederNietBeschikbaarEnStaatErEenNetteRegel() {
        // een video die niet te openen is: geen beelden, geen crash; het rapport zegt het in een regel
        val p = MediaFrameProvider(ctx, "content://bestaat.niet/1")
        assertFalse(p.available)
        assertEquals(null, p.frame(1.0, 480))
        p.close()
        assertEquals("beelden niet beschikbaar: video niet gevonden", Texts(ctx, 1.0, false).s(Res.string.rp_erg_frames_missing))
    }

    @Test fun waterRowerGeeftGeenCurvesMaarWelVermogenEnTempo() = runBlocking {
        val o = store.open(saved(ErgDeviceKind.DEMO_WATERROWER))!!
        val m = ErgReport.build(o.result.erg!!, texts(o))
        assertFalse(m.hasCurves); assertTrue(m.curves.isEmpty())
        assertTrue(m.columns.containsAll(listOf("W", "split", "spm")))
        assertTrue("geen PM5-kolommen bij FTMS: ${m.columns}", m.columns.none { it == "piek N" || it == "drive s" || it == "arbeid J" || it == "drag" })
        assertTrue(m.headerLines.any { it.contains("per haal, ± ca.") })
        assertTrue(m.headerLines.any { it.contains("halen per haal gekoppeld") })
        assertTrue("geen verschuiving bij FTMS: ${m.headerLines}", m.headerLines.none { it.contains("verschuiving") })
        assertTrue(m.rows.isNotEmpty() && m.meanRow != null)
    }
}
