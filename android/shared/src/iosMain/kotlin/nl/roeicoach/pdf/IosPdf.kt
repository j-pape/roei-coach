package nl.roeicoach.pdf

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.Foundation.NSString
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIBezierPath
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsBeginPDFContextToFile
import platform.UIKit.UIGraphicsBeginPDFPageWithInfo
import platform.UIKit.UIGraphicsEndPDFContext
import platform.UIKit.UIGraphicsGetCurrentContext
import platform.UIKit.UIImage
import platform.UIKit.drawAtPoint
import platform.UIKit.sizeWithAttributes
import kotlin.math.ceil

// The iOS side of the PDF drawing layer (`PdfDraw.kt`). The page is a CoreGraphics PDF context (`UIGraphicsBeginPDFContextToFile`, UIKit coordinates: origin top-left, y down) in which text is
// drawn with UIKit (vector text in the system font), and lines, rectangles, circles and paths as vector shapes with `UIBezierPath`. What Compose draws (the charts of the screens, the
// skeleton over a video frame) cannot be played into a CoreGraphics context: Skiko on iOS has no PDF backend (`org.jetbrains.skia.Document` is not in the klib), and a Compose `Canvas` has to be backed by
// Skia. Those parts are drawn on an `ImageBitmap` at 4x (288 dpi) and placed on the page as an image.

/** Resolution of the Compose drawings in the PDF: pixels per point. */
private const val RASTER_SCALE = 4f

/** A video frame as a Compose `ImageBitmap`. */
class ComposePdfImage(val bitmap: ImageBitmap) : PdfImage {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height

    override fun cropScaled(x: Int, y: Int, w: Int, h: Int, maxWidth: Int): PdfImage {
        val outW = if (w > maxWidth) maxWidth else w
        val outH = if (w > maxWidth) (maxWidth.toFloat() * h / w).toInt().coerceAtLeast(1) else h
        val out = ImageBitmap(outW, outH)
        Canvas(out).drawImageRect(bitmap, IntOffset(x, y), IntSize(w, h), IntOffset(0, 0), IntSize(outW, outH), highQuality())
        return ComposePdfImage(out)
    }
}

private fun highQuality() = Paint().apply { filterQuality = FilterQuality.High; isAntiAlias = true }

private fun uiColor(color: Int, alpha: Int = -1): UIColor {
    val a = if (alpha >= 0) alpha else (color ushr 24) and 0xFF
    return UIColor.colorWithRed(((color shr 16) and 0xFF) / 255.0, ((color shr 8) and 0xFF) / 255.0, (color and 0xFF) / 255.0, a / 255.0)
}

private fun font(p: PdfPaint): UIFont = if (p.bold) UIFont.boldSystemFontOfSize(p.textSize.toDouble()) else UIFont.systemFontOfSize(p.textSize.toDouble())

private fun attributes(p: PdfPaint): Map<Any?, Any?> = mapOf<Any?, Any?>(NSFontAttributeName to font(p), NSForegroundColorAttributeName to uiColor(p.color, p.alpha))

@OptIn(ExperimentalForeignApi::class)
private fun textWidth(s: String, p: PdfPaint): Float = (s as NSString).sizeWithAttributes(attributes(p)).useContents { width }.toFloat()

/** Draws the pixels of [bmp] (ARGB, not premultiplied, as `readPixels` returns them) in the box (x, y, w, h) of the current PDF page. */
@OptIn(ExperimentalForeignApi::class)
internal fun drawBitmapOnPage(bmp: ImageBitmap, x: Float, y: Float, w: Float, h: Float) {
    val iw = bmp.width
    val ih = bmp.height
    val px = IntArray(iw * ih)
    bmp.readPixels(px)
    // CoreGraphics bitmap contexts want premultiplied alpha
    for (i in px.indices) {
        val v = px[i]
        val a = v ushr 24
        if (a == 255) continue
        px[i] = if (a == 0) 0 else (a shl 24) or ((((v shr 16) and 0xFF) * a / 255) shl 16) or ((((v shr 8) and 0xFF) * a / 255) shl 8) or ((v and 0xFF) * a / 255)
    }
    px.usePinned { pinned ->
        val space = CGColorSpaceCreateDeviceRGB()
        val ctx = CGBitmapContextCreate(pinned.addressOf(0), iw.convert(), ih.convert(), 8.convert(), (iw * 4).convert(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little)
        val cg = CGBitmapContextCreateImage(ctx)
        if (cg != null) {
            UIImage.imageWithCGImage(cg).drawInRect(CGRectMake(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble()))
            CGImageRelease(cg)
        }
        CGContextRelease(ctx)
        CGColorSpaceRelease(space)
    }
}

@OptIn(ExperimentalForeignApi::class)
class IosPdfPage internal constructor() : PdfPage {
    private fun applyPaint(path: UIBezierPath, p: PdfPaint) {
        path.lineWidth = p.strokeWidth.toDouble()
        if (p.round) { path.lineCapStyle = CGLineCap.kCGLineCapRound; path.lineJoinStyle = CGLineJoin.kCGLineJoinRound }
        if (p.style == PdfStyle.Stroke) { uiColor(p.color, p.alpha).setStroke(); path.stroke() } else { uiColor(p.color, p.alpha).setFill(); path.fill() }
    }

    override fun save() { CGContextSaveGState(UIGraphicsGetCurrentContext()) }
    override fun restore() { CGContextRestoreGState(UIGraphicsGetCurrentContext()) }
    override fun translate(dx: Float, dy: Float) { CGContextTranslateCTM(UIGraphicsGetCurrentContext(), dx.toDouble(), dy.toDouble()) }
    override fun scale(sx: Float, sy: Float) { CGContextScaleCTM(UIGraphicsGetCurrentContext(), sx.toDouble(), sy.toDouble()) }

    override fun text(s: String, x: Float, y: Float, p: PdfPaint) {
        if (s.isEmpty()) return
        val f = font(p)
        val width = textWidth(s, p)
        val left = when (p.align) { PdfAlign.Left -> x; PdfAlign.Center -> x - width / 2f; PdfAlign.Right -> x - width }
        // `y` is the baseline; UIKit draws from the top of the line, `ascender` above the baseline
        (s as NSString).drawAtPoint(CGPointMake(left.toDouble(), (y - f.ascender).toDouble()), attributes(p))
    }

    override fun rect(left: Float, top: Float, right: Float, bottom: Float, p: PdfPaint) =
        applyPaint(UIBezierPath.bezierPathWithRect(CGRectMake(left.toDouble(), top.toDouble(), (right - left).toDouble(), (bottom - top).toDouble())), p)

    override fun roundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, p: PdfPaint) =
        applyPaint(UIBezierPath.bezierPathWithRoundedRect(CGRectMake(left.toDouble(), top.toDouble(), (right - left).toDouble(), (bottom - top).toDouble()), rx.toDouble()), p)

    override fun circle(cx: Float, cy: Float, r: Float, p: PdfPaint) =
        applyPaint(UIBezierPath.bezierPathWithOvalInRect(CGRectMake((cx - r).toDouble(), (cy - r).toDouble(), (2 * r).toDouble(), (2 * r).toDouble())), p)

    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, p: PdfPaint) {
        val path = UIBezierPath()
        path.moveToPoint(CGPointMake(x0.toDouble(), y0.toDouble()))
        path.addLineToPoint(CGPointMake(x1.toDouble(), y1.toDouble()))
        path.lineWidth = p.strokeWidth.toDouble()
        if (p.round) { path.lineCapStyle = CGLineCap.kCGLineCapRound; path.lineJoinStyle = CGLineJoin.kCGLineJoinRound }
        uiColor(p.color, p.alpha).setStroke()
        path.stroke()
    }

    override fun path(path: PdfPath, p: PdfPaint) {
        val out = UIBezierPath()
        var i = 0
        for (v in path.verbs) when (v) {
            PdfPath.MOVE -> { out.moveToPoint(CGPointMake(path.coords[i].toDouble(), path.coords[i + 1].toDouble())); i += 2 }
            PdfPath.LINE -> { out.addLineToPoint(CGPointMake(path.coords[i].toDouble(), path.coords[i + 1].toDouble())); i += 2 }
            else -> out.closePath()
        }
        applyPaint(out, p)
    }

    override fun chart(x: Float, y: Float, w: Float, h: Float, clip: Boolean, block: DrawScope.() -> Unit) {
        // without clipping the drawing may extend a little beyond the area (axis labels): leave room for that
        val margin = if (clip) 0f else 12f
        val bw = ceil((w + 2 * margin) * RASTER_SCALE).toInt().coerceAtLeast(1)
        val bh = ceil((h + 2 * margin) * RASTER_SCALE).toInt().coerceAtLeast(1)
        val bmp = ImageBitmap(bw, bh)
        val canvas = Canvas(bmp)
        canvas.scale(RASTER_SCALE, RASTER_SCALE)
        canvas.translate(margin, margin)
        if (clip) canvas.clipRect(0f, 0f, w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(w, h), block)
        drawBitmapOnPage(bmp, x - margin, y - margin, bw / RASTER_SCALE, bh / RASTER_SCALE)
    }

    override fun photo(image: PdfImage, x: Float, y: Float, w: Float, h: Float, overlayX: Float, overlayY: Float, overlayW: Float, overlayH: Float, overlay: DrawScope.() -> Unit) {
        val bw = ceil(w * RASTER_SCALE).toInt().coerceAtLeast(1)
        val bh = ceil(h * RASTER_SCALE).toInt().coerceAtLeast(1)
        val src = (image as ComposePdfImage).bitmap
        val bmp = ImageBitmap(bw, bh)
        val canvas = Canvas(bmp)
        canvas.drawImageRect(src, IntOffset(0, 0), IntSize(src.width, src.height), IntOffset(0, 0), IntSize(bw, bh), highQuality())
        // the overlay in page points, shifted so that only what falls inside the box shows
        canvas.scale(RASTER_SCALE, RASTER_SCALE)
        canvas.clipRect(0f, 0f, w, h)
        canvas.translate(overlayX - x, overlayY - y)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(overlayW, overlayH), overlay)
        drawBitmapOnPage(bmp, x, y, bw / RASTER_SCALE, bh / RASTER_SCALE)
    }
}

/**
 * [PdfDocumentWriter] on a CoreGraphics PDF context that writes to the file [path] (A4 pages). Call [close] when the last page is finished; only one writer can be open at a time
 * (UIKit has one current PDF context per thread).
 */
@OptIn(ExperimentalForeignApi::class)
class IosPdfWriter(path: String) : PdfDocumentWriter {
    private val bounds = CGRectMake(0.0, 0.0, PdfDocumentWriter.PAGE_W.toDouble(), PdfDocumentWriter.PAGE_H.toDouble())
    private var open = false

    init {
        check(UIGraphicsBeginPDFContextToFile(path, bounds, null)) { "Cannot create the PDF file $path" }
        open = true
    }

    override fun startPage(number: Int): PdfPage {
        UIGraphicsBeginPDFPageWithInfo(bounds, null)
        return IosPdfPage()
    }

    override fun finishPage(page: PdfPage) {}

    override fun measureText(text: String, p: PdfPaint): Float = if (text.isEmpty()) 0f else textWidth(text, p)

    override fun breakText(text: String, p: PdfPaint, maxWidth: Float): Int {
        if (text.isEmpty()) return 0
        if (textWidth(text, p) <= maxWidth) return text.length
        var lo = 0 // this many characters fit
        var hi = text.length // this many do not
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (textWidth(text.substring(0, mid), p) <= maxWidth) lo = mid else hi = mid
        }
        return lo
    }

    fun close() {
        if (open) { UIGraphicsEndPDFContext(); open = false }
    }
}
