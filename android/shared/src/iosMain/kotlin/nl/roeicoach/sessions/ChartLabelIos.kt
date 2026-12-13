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

/** Typefaces found per code point that Helvetica lacks (`null` = nothing on the device has it). */
private val fallbackFaces = HashMap<Int, Typeface?>()

/**
 * The typeface for one code point: Helvetica if it has the glyph, otherwise a system font that has it (`FontMgr.matchFamilyStyleCharacter`, which asks CoreText), so symbols such as the
 * triangles next to "Inpik" and "Uitpik" do not come out as an empty box. Writes once per missing code point to the console: `CHART_GLYPH_FALLBACK` (found) or `CHART_GLYPH_MISSING`.
 */
private fun faceFor(cp: Int): Typeface? {
    val base = labelTypeface
    if (base != null && base.getUTF32Glyph(cp).toInt() != 0) return base
    if (fallbackFaces.containsKey(cp)) return fallbackFaces[cp]
    val found = FontMgr.default.matchFamilyStyleCharacter(null, FontStyle.NORMAL, arrayOf("nl", "en"), cp)?.takeIf { it.getUTF32Glyph(cp).toInt() != 0 }
    fallbackFaces[cp] = found
    logInfo("RoeiCoach", (if (found != null) "CHART_GLYPH_FALLBACK" else "CHART_GLYPH_MISSING") + " cp=U+${cp.toString(16).uppercase()} family=${found?.familyName}")
    return found
}

/** Last resort for a code point that no font on the device has: a plain look-alike instead of an empty box. */
private fun lookAlike(cp: Int): String = when (cp) { 0x25C2, 0x25C0 -> "<"; 0x25B8, 0x25B6 -> ">"; 0x25B2 -> "^"; 0x25BC -> "v"; 0x2212 -> "-"; else -> "?" }

/** The advance of a run including trailing spaces (`measureTextWidth` leaves them out, which made "Uitpik " overlap the triangle after it). */
private fun Font.advance(t: String): Float = measureTextWidth(t + "|") - measureTextWidth("|")

private class Run(val text: String, val face: Typeface?)

/** The label cut into runs that each have one typeface that can draw all of it. */
private fun runsOf(s: String): List<Run> {
    val runs = ArrayList<Run>()
    var cur = StringBuilder()
    var curFace: Typeface? = labelTypeface
    var i = 0
    while (i < s.length) {
        val c = s[i]
        val cp = if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00) + 0x10000 else c.code
        val len = if (cp > 0xFFFF) 2 else 1
        var face = faceFor(cp)
        var piece = s.substring(i, i + len)
        if (face == null && cp > 0x7F) { face = labelTypeface; piece = lookAlike(cp) }
        if (face !== curFace && cur.isNotEmpty()) { runs.add(Run(cur.toString(), curFace)); cur = StringBuilder() }
        curFace = face
        cur.append(piece)
        i += len
    }
    if (cur.isNotEmpty()) runs.add(Run(cur.toString(), curFace))
    return runs
}

/** iOS: the same drawing via Skia (Compose's drawing layer on iOS); the sizes and alignment are those of the Android version. Bold = the same letter twice, shifted half a pixel (no separate bold font needed). Symbols missing in Helvetica come from a fallback font per character. */
actual fun DrawScope.label(s: String, x: Float, y: Float, color: Color, sizePx: Float, align: LabelAlign, bold: Boolean, glow: Boolean) {
    drawIntoCanvas { c ->
        val runs = runsOf(s).map { it to Font(it.face, sizePx) }
        val paint = Paint().apply { this.color = color.toArgb(); isAntiAlias = true }
        val w = runs.sumOf { (r, f) -> f.advance(r.text).toDouble() }.toFloat()
        val left = when (align) { LabelAlign.LEFT -> x; LabelAlign.CENTER -> x - w / 2f; LabelAlign.RIGHT -> x - w }
        val halo = if (glow) Paint().apply { this.color = 0xFFFFFFFF.toInt(); isAntiAlias = true } else null
        var px = left
        for ((r, f) in runs) {
            if (halo != null) for (dx in listOf(-1.5f, 1.5f)) for (dy in listOf(-1.5f, 1.5f)) c.nativeCanvas.drawString(r.text, px + dx, y + dy, f, halo)
            c.nativeCanvas.drawString(r.text, px, y, f, paint)
            if (bold) c.nativeCanvas.drawString(r.text, px + sizePx * 0.05f, y, f, paint)
            px += f.advance(r.text)
        }
    }
}
