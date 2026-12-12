package nl.roeicoach.sessions

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.VideoAnalyzer
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.data.AppDatabase
import nl.roeicoach.data.GoldenInput
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionRecorder
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.attachErg
import nl.roeicoach.data.inMemory
import nl.roeicoach.demo.DemoData
import nl.roeicoach.erg.DemoErgLog
import nl.roeicoach.pdf.PdfImage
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
import java.util.zip.GZIPInputStream

/**
 * Proof that the Android PDF did not change when the layout of the report moved to common code (9c-3): the report is laid out on a [RecordingCanvas] (Robolectric has no real
 * `PdfDocument`) and the list of drawing commands (every text, line, rectangle, circle, path and image, with the properties of its `Paint`, plus the Compose chart drawing
 * underneath) is compared with `src/test/resources/pdf-golden/<name>.txt.gz`. Those files were recorded from the old `ReportPdf` (the version of `main` before 9c-3) on the same data, so
 * this also proves that the texts moved to `strings.xml` (crew analysis, appendices) are the same, character for character.
 *
 * The text measurement of Robolectric is replaced by [FakeMetricsPaint] (0.5 x the text size per character), so wrapping and cutting short happen in the test as well.
 * Only unset `Paint` properties are written the same on both sides (an unset style is the default fill).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [FakeMetricsPaint::class])
class ReportPdfGoldenTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var store: SessionStore

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        store = SessionStore(ctx, db, File(tmp.root, "sessions"), File(tmp.root, "sidecars"))
    }

    @After fun tearDown() = db.close()

    private class FakeFrames(override val available: Boolean) : ErgFrameProvider {
        override fun frame(videoSec: Double, maxPx: Int): PdfImage? = if (available) BitmapPdfImage(Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)) else null
    }

    private fun texts(o: OpenedSession) = Texts(o.derived.torsoMeters, o.derived.torsoFromHeight, "test")

    private fun normalise(s: String) = s.replace("style=null", "style=FILL").replace("cap=null", "cap=BUTT").replace("join=null", "join=MITER")

    /** Lays the report out with `body` and compares the commands per page with the golden file. */
    private fun check(name: String, body: (AndroidPdfWriter) -> Unit) {
        val pages = ArrayList<MutableList<String>>()
        body(AndroidPdfWriter { _ -> val l = ArrayList<String>(); pages.add(l); RecordingCanvas(l) })
        val actual = pages.mapIndexed { i, l -> "=== page ${i + 1}\n" + l.joinToString("\n") }.joinToString("\n") + "\n"
        val stream = javaClass.classLoader!!.getResourceAsStream("pdf-golden/$name.txt.gz") ?: error("golden file $name missing")
        val expected = GZIPInputStream(stream).use { it.readBytes().decodeToString() }
        val a = normalise(actual).split("\n")
        val e = normalise(expected).split("\n")
        for (i in 0 until minOf(a.size, e.size)) assertEquals("$name: command ${i + 1}", e[i], a[i])
        assertEquals("$name: number of commands", e.size, a.size)
        assertTrue(pages.isNotEmpty())
    }

    private fun write(w: AndroidPdfWriter, o: OpenedSession, sel: Int?, ref: Reference?, extras: List<Reference>, frames: ErgFrameProvider? = null,
                      crew: nl.roeicoach.analysis.CrewResult? = null, hl: Int? = null, refs: List<CrewReference> = emptyList()) =
        ReportPdf.write(w, o, sel, ref, extras, texts(o), "0.8.1", "<date>", crew, hl, refs, frames)

    @Test fun sessionWithoutReference() = runBlocking {
        val ids = DemoData.seed(store)
        val o = store.open(ids[0])!!
        check("session") { write(it, o, null, null, emptyList()) }
    }

    @Test fun sessionWithSelectedStrokeAndReferences() = runBlocking {
        val ids = DemoData.seed(store)
        val o = store.open(ids[1])!!
        val ref = store.session(ids[0])!!.asReference()
        val ref2 = store.session(ids[2])!!.asReference()
        check("session-selected-reference") { write(it, o, 3, ref, listOf(ref, ref2)) }
    }

    @Test fun ergSessionOfTheDemo() = runBlocking {
        val ids = DemoData.seed(store)
        val o = store.open(ids[2])!!
        check("erg-frames") { write(it, o, null, null, emptyList(), FakeFrames(true)) }
    }

    @Test fun crewReportStrokeAndCrewReference() = runBlocking {
        val ids = DemoData.seed(store)
        val o = store.open(ids[3])!!
        val crew = store.openCrew(ids[3])!!.crew
        check("crew") { write(it, o, null, null, emptyList(), null, crew, null, crew.groups.map { CrewReference.Stroke }) }
        check("crew-highlight-crewref") { write(it, o, null, null, emptyList(), null, crew, 1, crew.groups.map { CrewReference.Crew }) }
    }

    @Test fun ergSessionWithFindingsHasFramesWithSkeletonOrTidyLine() = runBlocking {
        val r = AnalysisResult.compute("Roei-coach-20261202-120000.mp4", GoldenInput.raw("J06"), VideoAnalyzer.PARAMS, AnalysisMode.Offline)
        val settings = SessionSettings(VideoAnalyzer.PARAMS.strokes.method, AnalysisMode.Offline, "CPU", true)
        val id = store.save(r, "content://media/1", SessionRecorder.SOURCE_LIVE, settings)
        val kind = ErgDeviceKind.DEMO_PM5
        val log = DemoErgLog.write(File(tmp.root, "in/erg.jsonl.gz"), kind, store.strokes(id).map { it.catchSec }, 0.25, lateModulo = 3, doubleEvery = 3)
        store.attachErg(id, log, DemoErgLog.SYNTHETIC_CLOCK, kind, "Demo PM5", "demo-fw")
        val o = store.open(id)!!
        check("erg-j06-frames") { write(it, o, null, null, emptyList(), FakeFrames(true)) }
        check("erg-j06-noframes") { write(it, o, null, null, emptyList(), FakeFrames(false)) }
    }
}
