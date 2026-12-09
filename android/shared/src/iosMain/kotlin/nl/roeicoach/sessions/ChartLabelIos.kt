package nl.roeicoach.sessions

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Typeface

private val regularFace: Typeface? by lazy { Typeface.makeFromName(null, FontStyle.NORMAL) }
private val boldFace: Typeface? by lazy { Typeface.makeFromName(null, FontStyle.BOLD) }

/** iOS: dezelfde tekening via Skia (de tekenlaag van Compose op iOS); de maten en uitlijning zijn die van de Android-versie. */
actual fun DrawScope.label(s: String, x: Float, y: Float, color: Color, sizePx: Float, align: LabelAlign, bold: Boolean, glow: Boolean) {
    drawIntoCanvas { c ->
        val font = Font(if (bold) boldFace else regularFace, sizePx)
        val paint = Paint().apply { this.color = color.toArgb(); isAntiAlias = true }
        val w = font.measureTextWidth(s)
        val left = when (align) { LabelAlign.LEFT -> x; LabelAlign.CENTER -> x - w / 2f; LabelAlign.RIGHT -> x - w }
        if (glow) {
            val halo = Paint().apply { this.color = 0xFFFFFFFF.toInt(); isAntiAlias = true }
            for (dx in listOf(-1.5f, 1.5f)) for (dy in listOf(-1.5f, 1.5f)) c.nativeCanvas.drawString(s, left + dx, y + dy, font, halo)
        }
        c.nativeCanvas.drawString(s, left, y, font, paint)
    }
}
