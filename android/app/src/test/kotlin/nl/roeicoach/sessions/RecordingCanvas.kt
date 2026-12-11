package nl.roeicoach.sessions

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowPaint

/**
 * A [Canvas] that does not draw but writes every call (with the properties of the [Paint] at that moment) to a log. The PDF layout of the report runs on it under
 * Robolectric (which has no real `PdfDocument`); the log is the list of drawing commands of a page, so two implementations of the layout can be compared command by command.
 */
class RecordingCanvas(private val out: MutableList<String>) : Canvas() {
    private fun f(v: Float) = v.toString()
    private fun paint(p: Paint?): String {
        if (p == null) return "paint=null"
        val tf = p.typeface
        return "color=${Integer.toHexString(p.color)} style=${p.style} sw=${f(p.strokeWidth)} ts=${f(p.textSize)} align=${p.textAlign} aa=${p.isAntiAlias} fb=${p.isFilterBitmap} " +
            "cap=${p.strokeCap} join=${p.strokeJoin} fake=${p.isFakeBoldText} tf=${if (tf == null) "null" else "style" + tf.style} fx=${p.pathEffect?.let { it::class.java.simpleName }} sh=${p.shader != null}"
    }
    private fun path(p: Path): String = try {
        val pts = org.robolectric.Shadows.shadowOf(p).points
        pts.joinToString(";") { "${it.type}:${f(it.x)},${f(it.y)}" }
    } catch (_: Throwable) { "?" }

    override fun save(): Int { out.add("save"); return 1 }
    override fun restore() { out.add("restore") }
    override fun translate(dx: Float, dy: Float) { out.add("translate ${f(dx)} ${f(dy)}") }
    override fun scale(sx: Float, sy: Float) { out.add("scale ${f(sx)} ${f(sy)}") }
    override fun rotate(degrees: Float) { out.add("rotate ${f(degrees)}") }
    override fun concat(matrix: Matrix?) { out.add("concat ${matrix?.toShortString()}") }
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean { out.add("clipRect ${f(left)} ${f(top)} ${f(right)} ${f(bottom)}"); return true }
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float, op: Region.Op): Boolean { out.add("clipRect ${f(left)} ${f(top)} ${f(right)} ${f(bottom)} $op"); return true }
    override fun clipRect(rect: RectF): Boolean { out.add("clipRect ${rect.left} ${rect.top} ${rect.right} ${rect.bottom}"); return true }
    override fun clipPath(p: Path): Boolean { out.add("clipPath ${path(p)}"); return true }
    override fun drawText(text: String, x: Float, y: Float, paint: Paint) { out.add("text \"$text\" ${f(x)} ${f(y)} ${paint(paint)}") }
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) { out.add("rect ${f(left)} ${f(top)} ${f(right)} ${f(bottom)} ${paint(paint)}") }
    override fun drawRect(r: RectF, paint: Paint) { out.add("rect ${f(r.left)} ${f(r.top)} ${f(r.right)} ${f(r.bottom)} ${paint(paint)}") }
    override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) { out.add("roundRect ${f(rect.left)} ${f(rect.top)} ${f(rect.right)} ${f(rect.bottom)} ${f(rx)} ${f(ry)} ${paint(paint)}") }
    override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) { out.add("circle ${f(cx)} ${f(cy)} ${f(radius)} ${paint(paint)}") }
    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) { out.add("line ${f(startX)} ${f(startY)} ${f(stopX)} ${f(stopY)} ${paint(paint)}") }
    override fun drawPath(path: Path, paint: Paint) { out.add("path ${path(path)} ${paint(paint)}") }
    override fun drawArc(oval: RectF, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: Paint) { out.add("arc ${oval.toShortString()} $startAngle $sweepAngle $useCenter ${paint(paint)}") }
    override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) { out.add("bitmap ${bitmap.width}x${bitmap.height} ${bitmap.config} src=$src dst=${f(dst.left)},${f(dst.top)},${f(dst.right)},${f(dst.bottom)} ${paint(paint)}") }
    override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) { out.add("bitmap ${bitmap.width}x${bitmap.height} at ${f(left)},${f(top)} ${paint(paint)}") }
    override fun drawPoints(pts: FloatArray, offset: Int, count: Int, paint: Paint) { out.add("points ${pts.toList().subList(offset, offset + count)} ${paint(paint)}") }
    override fun drawColor(color: Int) { out.add("color ${Integer.toHexString(color)}") }
    override fun getWidth(): Int = 595
    override fun getHeight(): Int = 842
}

/**
 * Text measurement for the layout tests: the legacy Robolectric `Paint` measures a text as its length in characters, so nothing would ever wrap. This gives every character
 * a width of 0.5 x the text size (bold 0.55), which makes wrapping and cutting short happen the way they do on a device, and is the same for every implementation.
 */
@Implements(Paint::class)
class FakeMetricsPaint : ShadowPaint() {
    @RealObject lateinit var self: Paint
    private fun w(n: Int) = n * self.textSize * (if (self.typeface?.isBold == true) 0.55f else 0.5f)
    @Implementation override fun measureText(text: String): Float = w(text.length)
    @Implementation protected fun breakText(text: String, measureForwards: Boolean, maxWidth: Float, measuredWidth: FloatArray?): Int {
        val per = w(1)
        val n = minOf(text.length, (maxWidth / per).toInt())
        if (measuredWidth != null && measuredWidth.isNotEmpty()) measuredWidth[0] = n * per
        return n
    }
}
