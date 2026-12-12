package nl.roeicoach.sessions

import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.gallery.LegMode
import nl.roeicoach.gallery.drawSkeleton
import nl.roeicoach.pdf.PdfDocumentWriter
import nl.roeicoach.pdf.PdfPaint

/**
 * Only for the CI renderings of the report on iOS and Android (9c-3): one page with three still frames of a test video, each cropped around the skeleton of the fake analysis [res]
 * (the same crop as the ergometer section of the report) with the skeleton drawn over it. It shows, side by side on both platforms, that taking a frame at an exact time, rotating,
 * cropping, scaling and drawing the skeleton over it work.
 */
fun layoutFramesDemo(writer: PdfDocumentWriter, frames: ErgFrameProvider, res: AnalysisResult) {
    val page = writer.startPage(1)
    page.text("Frames van de demovideo met skelet (exact tijdstip, uitsnede rond het skelet)", 36f, 40f, PdfPaint(0xFF12202E.toInt(), textSize = 10f))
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
}
