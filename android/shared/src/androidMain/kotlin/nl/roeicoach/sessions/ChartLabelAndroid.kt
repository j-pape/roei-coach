package nl.roeicoach.sessions

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** Android: dezelfde `Paint`-tekening als vóór 9b-6; werkt ook op het canvas van het pdf-rapport (`nativeCanvas` is dan het pdf-canvas). */
actual fun DrawScope.label(s: String, x: Float, y: Float, color: Color, sizePx: Float, align: LabelAlign, bold: Boolean, glow: Boolean) {
    drawIntoCanvas { c ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color.toArgb()
        p.textSize = sizePx
        p.textAlign = when (align) { LabelAlign.LEFT -> Paint.Align.LEFT; LabelAlign.CENTER -> Paint.Align.CENTER; LabelAlign.RIGHT -> Paint.Align.RIGHT }
        if (bold) { if (glow) p.isFakeBoldText = true else p.typeface = Typeface.DEFAULT_BOLD }
        if (glow) p.setShadowLayer(3f, 0f, 0f, android.graphics.Color.WHITE)
        c.nativeCanvas.drawText(s, x, y, p)
    }
}
