package nl.roeicoach.shared

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.appSupportDir
import nl.roeicoach.demo.DemoData
import nl.roeicoach.gallery.LegMode
import nl.roeicoach.gallery.drawSkeleton
import nl.roeicoach.pdf.IosPdfWriter
import nl.roeicoach.pdf.PdfPaint
import nl.roeicoach.sessions.ErgReport
import nl.roeicoach.sessions.IosFrameProvider
import nl.roeicoach.sessions.IosReportPdf
import nl.roeicoach.sessions.Texts
import nl.roeicoach.sessions.asReference
import nl.roeicoach.ui.elapsedMs
import nl.roeicoach.ui.logInfo
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber

/**
 * CI only (`-screen pdf -demo YES [-demovideo YES]`): writes the PDF reports of the fake sessions to `<Application Support>/pdf-demo/` and reports each file on the console as
 * `PDF_DEMO name=<file> bytes=<size> ms=<time>`; the workflow turns the pages into PNG images and keeps them with the screenshots.
 * - `session.pdf`: the first fake session without a reference; `session-ref.pdf`: the second with the first as reference and stroke 3 selected;
 * - `erg.pdf`: the erg session (frames from `demo-video.mp4` if `-demovideo YES`), `crew.pdf`: the crew report with the first seat highlighted;
 * - `frames.pdf`: three still frames of the demo video (`AVAssetImageGenerator`, exact time) cropped around the stick figure with the skeleton over them, as in the erg section.
 */
@OptIn(ExperimentalForeignApi::class)
suspend fun writeDemoPdfs(store: SessionStore, ids: List<Long>, demoVideo: String?, version: String) {
    val dir = appSupportDir().toString() + "/pdf-demo"
    NSFileManager.defaultManager.createDirectoryAtPath(dir, true, null, null)
    fun report(name: String, body: (String) -> Unit) {
        val path = "$dir/$name"
        val t0 = elapsedMs()
        body(path)
        val bytes = (NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get("NSFileSize") as? NSNumber)?.longValue ?: -1L
        logInfo("RoeiCoach", "PDF_DEMO name=$name bytes=$bytes ms=${elapsedMs() - t0}")
    }
    fun texts(o: nl.roeicoach.data.OpenedSession) = Texts(o.derived.torsoMeters, o.derived.torsoFromHeight, version)

    val o0 = store.open(ids[0])!!
    report("session.pdf") { IosReportPdf.write(it, o0, null, null, emptyList(), texts(o0)) }
    val o1 = store.open(ids[1])!!
    val ref = store.session(ids[0])!!.asReference()
    report("session-ref.pdf") { IosReportPdf.write(it, o1, 3, ref, listOf(ref), texts(o1)) }
    val o2 = store.open(ids[2])!!
    report("erg.pdf") { IosReportPdf.write(it, o2, null, null, emptyList(), texts(o2), ergFrames = demoVideo?.let { v -> IosFrameProvider(v) }) }
    val o3 = store.open(ids[3])!!
    val crew = store.openCrew(ids[3])!!.crew
    report("crew.pdf") { IosReportPdf.write(it, o3, null, null, emptyList(), texts(o3), crew, 0, crew.groups.map { CrewReference.Stroke }) }
    if (demoVideo != null) report("frames.pdf") { writeFramesDemo(it, demoVideo) }
}

/** One page with three cropped frames of the demo video and the skeleton of the fake analysis over them (the erg section of the report does the same for its findings). */
private fun writeFramesDemo(path: String, video: String) {
    val res = DemoData.analyse("frames", 20.0)
    val frames = IosFrameProvider(video)
    val writer = IosPdfWriter(path)
    try {
        val page = writer.startPage(1)
        page.text("Frames van de demovideo met skelet (AVAssetImageGenerator, exact tijdstip)", 36f, 40f, PdfPaint(0xFF12202E.toInt(), textSize = 10f))
        for ((i, t) in listOf(2.0, 5.0, 12.5).withIndex()) {
            val src = frames.frame(t, 1280)
            val x = 36f + i * 180f
            if (src == null) { page.text("geen beeld bij $t s", x, 80f, PdfPaint(0xFFB00020.toInt(), textSize = 8f)); continue }
            val r = ErgReport.cropRect(res, t, src.width, src.height)
            val fw = src.width
            val fh = src.height
            val shot = src.cropScaled(r[0], r[1], r[2], r[3], 360)
            val sc = minOf(170f / shot.width, 125f / shot.height)
            val pw = shot.width * sc
            val ph = shot.height * sc
            val ds = pw / r[2]
            page.photo(shot, x, 60f, pw, ph, x - r[0] * ds, 60f - r[1] * ds, fw * ds, fh * ds) { drawSkeleton(res, t, LegMode.Hybrid, null, false, false) }
            page.text("t = $t s, uitsnede ${r[2]} x ${r[3]} van $fw x $fh", x, 60f + ph + 10f, PdfPaint(0xFF6B7280.toInt(), textSize = 7f))
        }
        writer.finishPage(page)
    } finally {
        writer.close()
    }
}
