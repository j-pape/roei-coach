package nl.roeicoach.sessions

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import nl.roeicoach.ui.logInfo
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Typeface
import org.jetbrains.skia.Paint

/**
 * The typeface of the chart labels. `Font(null, size)` (no typeface) drew nothing on iOS, so the face is looked up explicitly: Helvetica (always on iOS; the system font San Francisco is not
 * reachable by family name), then whatever the default font manager offers for no name, then Arial. What was found is written once to the console (`CHART_LABEL_FONT`).
 */
private val labelTypeface: Typeface? by lazy {
    val mgr = FontMgr.default
    val tf = mgr.matchFamilyStyle("Helvetica", FontStyle.NORMAL) ?: mgr.matchFamilyStyle(null, FontStyle.NORMAL) ?: mgr.matchFamilyStyle("Arial", FontStyle.NORMAL)
    logInfo("RoeiCoach", "CHART_LABEL_FONT family=${tf?.familyName} glyphs=${Font(tf, 12f).measureTextWidth("Ag")}")
    tf
}

/** iOS: the same drawing via Skia (Compose's drawing layer on iOS); the sizes and alignment are those of the Android version. Bold = the same letter twice, shifted half a pixel (no separate bold font needed). */
actual fun DrawScope.label(s: String, x: Float, y: Float, color: Color, sizePx: Float, align: LabelAlign, bold: Boolean, glow: Boolean) {
    drawIntoCanvas { c ->
        val font = Font(labelTypeface, sizePx)
        val paint = Paint().apply { this.color = color.toArgb(); isAntiAlias = true }
        val w = font.measureTextWidth(s)
        val left = when (align) { LabelAlign.LEFT -> x; LabelAlign.CENTER -> x - w / 2f; LabelAlign.RIGHT -> x - w }
        if (glow) {
            val halo = Paint().apply { this.color = 0xFFFFFFFF.toInt(); isAntiAlias = true }
            for (dx in listOf(-1.5f, 1.5f)) for (dy in listOf(-1.5f, 1.5f)) c.nativeCanvas.drawString(s, left + dx, y + dy, font, halo)
        }
        c.nativeCanvas.drawString(s, left, y, font, paint)
        if (bold) c.nativeCanvas.drawString(s, left + sizePx * 0.05f, y, font, paint)
    }
}
