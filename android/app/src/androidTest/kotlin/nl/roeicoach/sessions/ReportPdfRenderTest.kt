package nl.roeicoach.sessions

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionStore
import nl.roeicoach.demo.DemoData
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Not a check but a rendering, for the CI (`android-pdf.yml`): makes the PDF reports of the fake sessions of `DemoData` (the same ones the iOS CI uses) with the real
 * `PdfDocument` on an emulator, and turns every page into a PNG with `PdfRenderer`, so the Android and iOS reports can be compared page by page. Output:
 * `<external files dir>/pdf-demo/<name>.pdf` and `<name>-pNN.png`. The test video is `assets/demo-video.mp4` of this test APK (made by ffmpeg in the workflow: testsrc, no people).
 */
class ReportPdfRenderTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun texts(o: OpenedSession) = Texts(o.derived.torsoMeters, o.derived.torsoFromHeight, nl.roeicoach.BuildConfig.VERSION_NAME)

    @Test fun renderTheDemoReports() = runBlocking {
        val dir = File(app.getExternalFilesDir(null), "pdf-demo").apply { deleteRecursively(); mkdirs() }
        val store = SessionStore(app)
        val ids = DemoData.seed(store)

        val video = File(app.cacheDir, "demo-video.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("demo-video.mp4").use { i -> video.outputStream().use { i.copyTo(it) } }
        val videoUri = Uri.fromFile(video).toString()

        val o0 = store.open(ids[0])!!
        AndroidReportPdf.write(File(dir, "session.pdf"), o0, null, null, emptyList(), texts(o0))
        val o1 = store.open(ids[1])!!
        val ref = store.session(ids[0])!!.asReference()
        AndroidReportPdf.write(File(dir, "session-ref.pdf"), o1, 3, ref, listOf(ref), texts(o1))
        val o2 = store.open(ids[2])!!
        MediaFrameProvider(app, videoUri).let { frames -> try { AndroidReportPdf.write(File(dir, "erg.pdf"), o2, null, null, emptyList(), texts(o2), ergFrames = frames) } finally { frames.close() } }
        val o3 = store.open(ids[3])!!
        val crew = store.openCrew(ids[3])!!.crew
        AndroidReportPdf.write(File(dir, "crew.pdf"), o3, null, null, emptyList(), texts(o3), crew, 0, crew.groups.map { CrewReference.Stroke })
        MediaFrameProvider(app, videoUri).let { frames ->
            try {
                val writer = AndroidPdfWriter()
                layoutFramesDemo(writer, frames, DemoData.analyse("frames", 20.0))
                writer.writeTo(File(dir, "frames.pdf"))
            } finally { frames.close() }
        }

        val pdfs = dir.listFiles { f -> f.name.endsWith(".pdf") }!!.sortedBy { it.name }
        assertTrue("5 PDF files expected, got ${pdfs.map { it.name }}", pdfs.size == 5)
        for (pdf in pdfs) renderPages(pdf)
    }

    /** Every page of [pdf] as `<name>-pNN.png` next to it, at 2x (144 dpi), on a white background. */
    private fun renderPages(pdf: File) {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                assertTrue("${pdf.name} has no pages", renderer.pageCount > 0)
                for (i in 0 until renderer.pageCount) renderer.openPage(i).use { page ->
                    val scale = 2f
                    val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    File(pdf.parentFile, pdf.nameWithoutExtension + "-p%02d.png".format(i + 1)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
    }
}
