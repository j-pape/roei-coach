package nl.roeicoach.pdf

import androidx.compose.ui.graphics.drawscope.DrawScope

// The small drawing layer under the PDF report (phase 9c-3). The layout of the report (`ReportPdf`) is written once in common code against these interfaces; Android implements them with
// `PdfDocument`/`Canvas`/`Paint` (the same calls the report always made), iOS with CoreGraphics and UIKit text. Units are PDF points (1/72 inch), origin top-left, y downwards.

enum class PdfAlign { Left, Center, Right }

enum class PdfStyle { Fill, Stroke }

/**
 * What a `Paint` is for the report: colour as ARGB, fill or stroke with a line width, text size (> 0 for text), bold, alignment (for text: the x of the text is the left edge,
 * the centre or the right edge), anti-aliasing and round line caps and joins (the brand mark). Text is always the system sans-serif font (Roboto on Android, San Francisco on iOS).
 */
class PdfPaint(
    val color: Int,
    val style: PdfStyle = PdfStyle.Fill,
    val strokeWidth: Float = 0f,
    val textSize: Float = 0f,
    val bold: Boolean = false,
    val align: PdfAlign = PdfAlign.Left,
    val antiAlias: Boolean = true,
    val round: Boolean = false,
    /** 0..255 to replace the alpha of [color] (like `Paint.setAlpha`); -1 = keep it. */
    val alpha: Int = -1,
)

/** A path of straight segments (the report only needs polylines and triangles). */
class PdfPath {
    /** Verbs: [MOVE], [LINE] or [CLOSE]; for MOVE and LINE the next two numbers of [coords] are x and y. */
    val verbs = ArrayList<Int>()
    val coords = ArrayList<Float>()
    fun moveTo(x: Float, y: Float) { verbs.add(MOVE); coords.add(x); coords.add(y) }
    fun lineTo(x: Float, y: Float) { verbs.add(LINE); coords.add(x); coords.add(y) }
    fun close() { verbs.add(CLOSE) }

    companion object {
        const val MOVE = 0
        const val LINE = 1
        const val CLOSE = 2
    }
}

/** Text measurement; the layout (wrapping, heights of blocks) depends on it, so it comes from the same font as the drawing. */
interface PdfMetrics {
    fun measureText(text: String, p: PdfPaint): Float

    /** The number of characters of [text] (from the start) that fit in [maxWidth] (like `Paint.breakText`). */
    fun breakText(text: String, p: PdfPaint, maxWidth: Float): Int
}

/** A still image for the report (a video frame). */
interface PdfImage {
    val width: Int
    val height: Int

    /** Crops the rectangle (x, y, w, h) and scales the result down to at most [maxWidth] wide; the platform may reduce the colour depth for a smaller file. Releases this image. */
    fun cropScaled(x: Int, y: Int, w: Int, h: Int, maxWidth: Int): PdfImage
}

interface PdfPage {
    fun save()
    fun restore()
    fun translate(dx: Float, dy: Float)
    fun scale(sx: Float, sy: Float)

    /** Text with its baseline at [y]; [x] is the left edge, centre or right edge, depending on the alignment of [p]. */
    fun text(s: String, x: Float, y: Float, p: PdfPaint)
    fun rect(left: Float, top: Float, right: Float, bottom: Float, p: PdfPaint)
    fun roundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, p: PdfPaint)
    fun circle(cx: Float, cy: Float, r: Float, p: PdfPaint)

    /** A line with the width and colour of [p] (whatever its style). */
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, p: PdfPaint)
    fun path(path: PdfPath, p: PdfPaint)

    /** Compose drawing (the charts of the screens) in the area (x, y, w, h), origin at (x, y), optionally clipped to the area. */
    fun chart(x: Float, y: Float, w: Float, h: Float, clip: Boolean, block: DrawScope.() -> Unit)

    /**
     * An image in the box (x, y, w, h) with a Compose drawing over it (the skeleton): the drawing area has size ([overlayW], [overlayH]) and its origin is at ([overlayX], [overlayY]) on the page;
     * only what falls inside the box is visible. Releases the image afterwards.
     */
    fun photo(image: PdfImage, x: Float, y: Float, w: Float, h: Float, overlayX: Float, overlayY: Float, overlayW: Float, overlayH: Float, overlay: DrawScope.() -> Unit)
}

interface PdfDocumentWriter : PdfMetrics {
    /** Starts page [number] (counting from 1), A4 portrait: [PAGE_W] x [PAGE_H] points. */
    fun startPage(number: Int): PdfPage
    fun finishPage(page: PdfPage)

    companion object {
        const val PAGE_W = 595
        const val PAGE_H = 842
    }
}

/**
 * The brand mark (rower at the catch, house style variation A) on a PDF page, for the reports. Same geometry as `drawable/logo_merk.xml` and `docs/huisstijl/roeier-merk.svg`
 * (viewBox 18..90 = the tile), with its top-left corner at (x, y) and side [size].
 */
fun drawBrandMark(c: PdfPage, x: Float, y: Float, size: Float) {
    val navy = 0xFF0B2A4A.toInt()
    val blue = 0xFF2872C4.toInt()
    val cyan = 0xFF5CC8FF.toInt()
    fun p(style: PdfStyle, color: Int, width: Float = 0f) = PdfPaint(color, style, width, round = true)
    c.save()
    c.translate(x, y)
    c.scale(size / 72f, size / 72f)
    c.roundRect(0f, 0f, 72f, 72f, 16f, 16f, p(PdfStyle.Fill, navy))
    c.translate(-18f, -18f)
    c.translate(54f, 54f); c.scale(0.86f, 0.86f); c.translate(-51f, -55.5f)
    c.line(26f, 82f, 76f, 82f, PdfPaint(cyan, PdfStyle.Stroke, 2.6f, round = true, alpha = 230))
    for (s in SEGMENTS) c.line(s[0], s[1], s[2], s[3], p(PdfStyle.Stroke, blue, s[4]))
    c.circle(58f, 27f, 8.45f, p(PdfStyle.Fill, blue))
    for (b in BONES) c.line(b[0], b[1], b[2], b[3], p(PdfStyle.Stroke, 0xFFFFFFFF.toInt(), 2.1f))
    for (j in JOINTS) {
        c.circle(j[0], j[1], j[2], p(PdfStyle.Fill, cyan))
        c.circle(j[0], j[1], j[2], p(PdfStyle.Stroke, navy, 0.78f))
    }
    c.restore()
}

private val SEGMENTS = listOf(
    floatArrayOf(52f, 39f, 38f, 67f, 15.6f), floatArrayOf(38f, 67f, 61f, 51f, 13f), floatArrayOf(61f, 51f, 66f, 74f, 10.4f),
    floatArrayOf(52f, 39f, 67f, 45f, 9.1f), floatArrayOf(67f, 45f, 82f, 52f, 7.8f),
)
private val BONES = listOf(
    floatArrayOf(52f, 39f, 38f, 67f), floatArrayOf(38f, 67f, 61f, 51f), floatArrayOf(61f, 51f, 66f, 74f),
    floatArrayOf(52f, 39f, 67f, 45f), floatArrayOf(67f, 45f, 82f, 52f), floatArrayOf(58f, 27f, 52f, 39f),
)
private val JOINTS = listOf(floatArrayOf(58f, 27f, 3.51f), floatArrayOf(52f, 39f, 2.6f), floatArrayOf(38f, 67f, 2.6f), floatArrayOf(61f, 51f, 2.6f), floatArrayOf(66f, 74f, 2.6f), floatArrayOf(67f, 45f, 2.6f), floatArrayOf(82f, 52f, 2.6f))
