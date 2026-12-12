package nl.roeicoach.sessions

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import nl.roeicoach.BuildConfig
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.pdf.PdfAlign
import nl.roeicoach.pdf.PdfDocumentWriter
import nl.roeicoach.pdf.PdfImage
import nl.roeicoach.pdf.PdfPage
import nl.roeicoach.pdf.PdfPaint
import nl.roeicoach.pdf.PdfPath
import nl.roeicoach.pdf.PdfStyle
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// The Android side of the PDF drawing layer (`nl.roeicoach.pdf`): every call becomes the `Canvas`/`Paint` call the report always made on `android.graphics.pdf.PdfDocument`,
// so the PDF is the same as before the layout moved to common code (guarded by `ReportPdfGoldenTest`, which compares the drawing commands).

/** The `Paint` for a [PdfPaint]: the same flags, colour, width, text size, alignment and typeface as the hand-made paints of the old report code. */
internal fun PdfPaint.toAndroid(): Paint = (if (antiAlias) Paint(Paint.ANTI_ALIAS_FLAG) else Paint()).also { p ->
    p.color = color
    if (alpha >= 0) p.alpha = alpha
    p.style = if (style == PdfStyle.Stroke) Paint.Style.STROKE else Paint.Style.FILL
    p.strokeWidth = strokeWidth
    if (textSize > 0f) {
        p.textSize = textSize
        p.textAlign = when (align) { PdfAlign.Left -> Paint.Align.LEFT; PdfAlign.Center -> Paint.Align.CENTER; PdfAlign.Right -> Paint.Align.RIGHT }
        p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
    if (round) { p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND }
}

/** A video frame as a `Bitmap`. */
class BitmapPdfImage(val bitmap: Bitmap) : PdfImage {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height

    override fun cropScaled(x: Int, y: Int, w: Int, h: Int, maxWidth: Int): PdfImage {
        val src = bitmap
        val crop = Bitmap.createBitmap(src, x, y, w, h)
        val small = if (crop.width > maxWidth) Bitmap.createScaledBitmap(crop, maxWidth, (maxWidth.toFloat() * crop.height / crop.width).toInt().coerceAtLeast(1), true) else crop
        if (small !== crop && crop !== src) crop.recycle()
        val rgb = small.copy(Bitmap.Config.RGB_565, false) ?: small
        if (rgb !== small) small.recycle()
        if (small !== src && rgb !== src) src.recycle()
        return BitmapPdfImage(rgb)
    }
}

class AndroidPdfPage internal constructor(internal val canvas: Canvas, internal val page: PdfDocument.Page?) : PdfPage {
    override fun save() { canvas.save() }
    override fun restore() = canvas.restore()
    override fun translate(dx: Float, dy: Float) = canvas.translate(dx, dy)
    override fun scale(sx: Float, sy: Float) = canvas.scale(sx, sy)
    override fun text(s: String, x: Float, y: Float, p: PdfPaint) = canvas.drawText(s, x, y, p.toAndroid())
    override fun rect(left: Float, top: Float, right: Float, bottom: Float, p: PdfPaint) = canvas.drawRect(left, top, right, bottom, p.toAndroid())
    override fun roundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, p: PdfPaint) = canvas.drawRoundRect(RectF(left, top, right, bottom), rx, ry, p.toAndroid())
    override fun circle(cx: Float, cy: Float, r: Float, p: PdfPaint) = canvas.drawCircle(cx, cy, r, p.toAndroid())
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, p: PdfPaint) = canvas.drawLine(x0, y0, x1, y1, p.toAndroid())
    override fun path(path: PdfPath, p: PdfPaint) {
        val out = android.graphics.Path()
        var i = 0
        for (v in path.verbs) when (v) {
            PdfPath.MOVE -> { out.moveTo(path.coords[i], path.coords[i + 1]); i += 2 }
            PdfPath.LINE -> { out.lineTo(path.coords[i], path.coords[i + 1]); i += 2 }
            else -> out.close()
        }
        canvas.drawPath(out, p.toAndroid())
    }

    override fun chart(x: Float, y: Float, w: Float, h: Float, clip: Boolean, block: DrawScope.() -> Unit) {
        val c = canvas
        c.save()
        c.translate(x, y)
        if (clip) c.clipRect(0f, 0f, w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(c), Size(w, h), block)
        c.restore()
    }

    override fun photo(image: PdfImage, x: Float, y: Float, w: Float, h: Float, overlayX: Float, overlayY: Float, overlayW: Float, overlayH: Float, overlay: DrawScope.() -> Unit) {
        val c = canvas
        val bmp = (image as BitmapPdfImage).bitmap
        c.drawBitmap(bmp, null, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
        c.save()
        c.clipRect(x, y, x + w, y + h)
        c.translate(overlayX, overlayY)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(c), Size(overlayW, overlayH), overlay)
        c.restore()
        bmp.recycle()
    }
}

/**
 * [PdfDocumentWriter] on `android.graphics.pdf.PdfDocument`. With `canvasFor` (tests) the pages are drawn on canvases the caller supplies, without a real document.
 */
class AndroidPdfWriter(private val canvasFor: ((Int) -> Canvas)? = null) : PdfDocumentWriter {
    private val doc = PdfDocument()

    override fun startPage(number: Int): PdfPage {
        if (canvasFor != null) return AndroidPdfPage(canvasFor(number), null)
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PdfDocumentWriter.PAGE_W, PdfDocumentWriter.PAGE_H, number).create())
        return AndroidPdfPage(page.canvas, page)
    }

    override fun finishPage(page: PdfPage) {
        (page as AndroidPdfPage).page?.let { doc.finishPage(it) }
    }

    override fun measureText(text: String, p: PdfPaint): Float = p.toAndroid().measureText(text)
    override fun breakText(text: String, p: PdfPaint, maxWidth: Float): Int = p.toAndroid().breakText(text, true, maxWidth, null)

    fun writeTo(file: File) {
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
    }
}

/** The PDF report of a session (and, with `crew`, of a crew) in a file: the layout of `ReportPdf` on [AndroidPdfWriter]. */
object AndroidReportPdf {
    fun write(
        file: File, o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts, crew: nl.roeicoach.analysis.CrewResult? = null,
        crewHighlight: Int? = null, crewReferences: List<nl.roeicoach.analysis.CrewReference> = emptyList(), ergFrames: ErgFrameProvider? = null,
    ) {
        val writer = AndroidPdfWriter()
        ReportPdf.write(writer, o, selected, ref, extras, texts, BuildConfig.VERSION_NAME, dateText(o.entity.createdAt), crew, crewHighlight, crewReferences, ergFrames)
        writer.writeTo(file)
    }

    /** The long date and short time in Dutch, as in the report header. */
    @Suppress("DEPRECATION")
    fun dateText(createdAt: Long): String = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, Locale("nl", "NL")).format(Date(createdAt))
}
