package nl.roeicoach.ui.theme

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * Het merkteken (roeier bij de vangst, huisstijl variatie A) getekend op een [Canvas], voor PDF-rapporten.
 * Zelfde geometrie als shared/src/commonMain/composeResources/drawable/logo_merk.xml en docs/huisstijl/roeier-merk.svg (viewBox 18..90 = de tegel).
 */
object BrandMark {
    private const val NAVY = 0xFF0B2A4A.toInt()
    private const val BLUE = 0xFF2872C4.toInt()
    private const val CYAN = 0xFF5CC8FF.toInt()
    private val SEGMENTS = listOf(
        floatArrayOf(52f, 39f, 38f, 67f, 15.6f), floatArrayOf(38f, 67f, 61f, 51f, 13f), floatArrayOf(61f, 51f, 66f, 74f, 10.4f),
        floatArrayOf(52f, 39f, 67f, 45f, 9.1f), floatArrayOf(67f, 45f, 82f, 52f, 7.8f),
    )
    private val BONES = listOf(
        floatArrayOf(52f, 39f, 38f, 67f), floatArrayOf(38f, 67f, 61f, 51f), floatArrayOf(61f, 51f, 66f, 74f),
        floatArrayOf(52f, 39f, 67f, 45f), floatArrayOf(67f, 45f, 82f, 52f), floatArrayOf(58f, 27f, 52f, 39f),
    )
    private val JOINTS = listOf(floatArrayOf(58f, 27f, 3.51f), floatArrayOf(52f, 39f, 2.6f), floatArrayOf(38f, 67f, 2.6f), floatArrayOf(61f, 51f, 2.6f), floatArrayOf(66f, 74f, 2.6f), floatArrayOf(67f, 45f, 2.6f), floatArrayOf(82f, 52f, 2.6f))

    private fun p(style: Paint.Style, color: Int, width: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = style; this.color = color; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    /** Tekent de tegel met roeier met de linkerbovenhoek op (x, y) en zijde `size`. */
    fun draw(c: Canvas, x: Float, y: Float, size: Float) {
        c.save()
        c.translate(x, y)
        c.scale(size / 72f, size / 72f)
        c.drawRoundRect(RectF(0f, 0f, 72f, 72f), 16f, 16f, p(Paint.Style.FILL, NAVY))
        c.translate(-18f, -18f)
        c.translate(54f, 54f); c.scale(0.86f, 0.86f); c.translate(-51f, -55.5f)
        c.drawLine(26f, 82f, 76f, 82f, p(Paint.Style.STROKE, CYAN, 2.6f).apply { alpha = 230 })
        for (s in SEGMENTS) c.drawLine(s[0], s[1], s[2], s[3], p(Paint.Style.STROKE, BLUE, s[4]))
        c.drawCircle(58f, 27f, 8.45f, p(Paint.Style.FILL, BLUE))
        for (b in BONES) c.drawLine(b[0], b[1], b[2], b[3], p(Paint.Style.STROKE, 0xFFFFFFFF.toInt(), 2.1f))
        for (j in JOINTS) {
            c.drawCircle(j[0], j[1], j[2], p(Paint.Style.FILL, CYAN))
            c.drawCircle(j[0], j[1], j[2], p(Paint.Style.STROKE, NAVY, 0.78f))
        }
        c.restore()
    }
}
