package nl.roeicoach.sessions

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import nl.roeicoach.core.Better
import nl.roeicoach.core.ByPosition
import nl.roeicoach.core.Curve
import nl.roeicoach.core.ODiagram
import nl.roeicoach.core.PhaseBand
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

val SEG_LEGS = Color(0xFF2F80ED)
val SEG_TRUNK = Color(0xFFF2994A)
val SEG_ARMS = Color(0xFFEB5757)
/** "Niet toegewezen": beensnelheid na het strekmoment (dun, neutraal grijs). */
val SEG_REST = Color(0xFF9CA3AF)
val SELECT_COLOR = Color(0xFFFF8A00)
val GPS_COLOR = nl.roeicoach.ui.theme.Semantic.Ok
val SERIES_COLORS = listOf(Color(0xFF7B61FF), Color(0xFF00A6A6), Color(0xFFB0457A), Color(0xFF8D6E63), Color(0xFF5C6BC0))

/** Kleuren en maten voor de getekende grafieken; `u` = pixels per dp (op het scherm de schermdichtheid, in de PDF een vaste waarde). */
class ChartStyle(val grid: Color, val text: Color, val handle: Color, val muted: Color, val u: Float) {
    companion object {
        fun light(u: Float) = ChartStyle(Color(0xFFD8DCE2), Color(0xFF1B1F24), Color(0xFF111111), Color(0xFF8B929C), u)
        fun dark(u: Float) = ChartStyle(Color(0xFF3A4048), Color(0xFFE6E8EB), Color(0xFFF2F2F2), Color(0xFF9AA1AB), u)
    }
}

internal fun DrawScope.label(s: String, x: Float, y: Float, color: Color, sizePx: Float, align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false) {
    drawIntoCanvas { c ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color.toArgb()
        p.textSize = sizePx
        p.textAlign = align
        if (bold) p.typeface = Typeface.DEFAULT_BOLD
        c.nativeCanvas.drawText(s, x, y, p)
    }
}

/** Rond af naar een "mooie" stap voor de as: 1, 2 of 5 maal een tientallige macht. */
internal fun niceStep(range: Double, targetTicks: Int = 5): Double {
    if (range <= 0) return 1.0
    val raw = range / targetTicks
    val mag = Math.pow(10.0, floor(Math.log10(raw)))
    val f = raw / mag
    return (if (f < 1.5) 1.0 else if (f < 3.5) 2.0 else if (f < 7.5) 5.0 else 10.0) * mag
}

internal fun fmtAxis(v: Double): String = if (kotlin.math.abs(v - Math.round(v)) < 1e-9) Math.round(v).toString() else String.format(java.util.Locale.US, "%.1f", v)

// ---------------------------------------------------------------- tempo en snelheid

class TempoPoint(val index: Int, val spm: Double, val reliable: Boolean, val speedKmh: Double?)

/** Plek van het tekenvlak (zonder as-marges), voor het omzetten van tikken naar haalnummers. */
class PlotBox(val left: Float, val top: Float, val width: Float, val height: Float)

fun tempoPlot(size: Size, u: Float, hasGps: Boolean) = PlotBox(34 * u, 8 * u, size.width - 34 * u - (if (hasGps) 34 * u else 10 * u), size.height - 8 * u - 22 * u)

/** SPM per haal (stip: betrouwbaar gevuld, onzeker open en grijs) en, als er GPS is, de snelheid in km/u op de rechter as. */
fun DrawScope.drawTempo(points: List<TempoPoint>, selected: Int?, st: ChartStyle, spmLabel: String, kmhLabel: String, accent: Color) {
    val hasGps = points.any { it.speedKmh != null }
    val box = tempoPlot(size, st.u, hasGps)
    val ts = 10 * st.u
    if (points.isEmpty()) return
    val spms = points.map { it.spm }
    val lo = floor(spms.min() - 1).coerceAtLeast(0.0)
    val hi = ceil(spms.max() + 1)
    val step = niceStep(hi - lo, 4)
    val y0 = floor(lo / step) * step
    val y1 = ceil(hi / step) * step
    fun yOf(v: Double) = box.top + box.height * (1 - ((v - y0) / (y1 - y0)).toFloat())
    val n = points.size
    fun xOf(i: Int) = box.left + (if (n == 1) box.width / 2 else box.width * (i + 0.5f) / n)
    var g = y0
    while (g <= y1 + 1e-9) {
        drawLine(st.grid, Offset(box.left, yOf(g)), Offset(box.left + box.width, yOf(g)), 1f)
        label(fmtAxis(g), box.left - 4 * st.u, yOf(g) + ts / 3, st.muted, ts, Paint.Align.RIGHT)
        g += step
    }
    label(spmLabel, 2 * st.u, box.top + ts, st.muted, ts)
    val labelEvery = max(1, ceil(n / 12.0).toInt())
    points.forEachIndexed { i, p -> if (i % labelEvery == 0) label((p.index + 1).toString(), xOf(i), box.top + box.height + 14 * st.u, st.muted, ts, Paint.Align.CENTER) }
    // GPS-snelheid
    if (hasGps) {
        val sp = points.mapNotNull { it.speedKmh }
        val slo = floor(sp.min() - 1).coerceAtLeast(0.0)
        val shi = ceil(sp.max() + 1)
        fun ys(v: Double) = box.top + box.height * (1 - ((v - slo) / (shi - slo)).toFloat())
        val path = Path()
        var open = false
        points.forEachIndexed { i, p ->
            val v = p.speedKmh
            if (v == null) { open = false; return@forEachIndexed }
            if (!open) { path.moveTo(xOf(i), ys(v)); open = true } else path.lineTo(xOf(i), ys(v))
        }
        drawPath(path, GPS_COLOR, style = Stroke(1.5f * st.u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * st.u, 4 * st.u))))
        label(fmtAxis(slo), box.left + box.width + 4 * st.u, box.top + box.height + ts / 3, GPS_COLOR, ts)
        label(fmtAxis(shi), box.left + box.width + 4 * st.u, box.top + ts, GPS_COLOR, ts)
        label(kmhLabel, box.left + box.width + 4 * st.u, box.top + box.height / 2, GPS_COLOR, ts)
    }
    // lijn en stippen
    val line = Path()
    points.forEachIndexed { i, p -> if (i == 0) line.moveTo(xOf(i), yOf(p.spm)) else line.lineTo(xOf(i), yOf(p.spm)) }
    drawPath(line, st.muted, style = Stroke(1.2f * st.u))
    points.forEachIndexed { i, p ->
        val c = Offset(xOf(i), yOf(p.spm))
        val sel = p.index == selected
        if (sel) drawCircle(accent, 8 * st.u, c, style = Stroke(2.5f * st.u))
        if (p.reliable) drawCircle(if (sel) accent else Color(0xFF2F80ED), 4.5f * st.u, c)
        else drawCircle(st.muted, 4.5f * st.u, c, style = Stroke(1.8f * st.u))
    }
}

/** Welke haal ligt het dichtst bij een tik (x in pixels van het tekenvlak)? */
fun tempoHit(x: Float, size: Size, u: Float, n: Int, hasGps: Boolean): Int? {
    if (n == 0) return null
    val box = tempoPlot(size, u, hasGps)
    val i = (((x - box.left) / box.width) * n - 0.5f).let { Math.round(it) }.coerceIn(0, n - 1)
    return i
}

// ---------------------------------------------------------------- O-diagram

/**
 * `tint` = één kleur voor alle curven (ploegvergelijking: de plaatskleur, 5c); `only` = alleen die curve (0 handvat, 1 benen, 2 rug, 3 armen), zodat twee plaatsen in
 * hun eigen kleur te onderscheiden blijven.
 */
class OdSeries(val od: ODiagram, val alpha: Float, val widthScale: Float, val dashed: Boolean = false, val gray: Boolean = false, val tint: Color? = null, val only: Int? = null)

class OdLabels(val catchLabel: String, val driveLabel: String, val finishLabel: String, val recoverLabel: String, val unit: String)

private fun curveColor(kind: Int, st: ChartStyle, gray: Boolean): Color = if (gray) st.muted else when (kind) { 0 -> st.handle; 1 -> SEG_LEGS; 2 -> SEG_TRUNK; 3 -> SEG_ARMS; else -> SEG_REST }

/** Vijfde curve (kind 4) = niet toegewezen: de beensnelheid na het strekmoment, dun grijs; alleen waar de segmentcurven samen getoond worden (geen `only`). */
private fun ByPosition.curves() = if (rest.isNotEmpty()) listOf(handle, legs, trunk, arms, rest) else listOf(handle, legs, trunk, arms)

/** Vorm van de lus: (positie, snelheid) langs de drive en terug langs de recover, als één gesloten pad per curve; null-waarden breken het pad. */
internal fun odPath(drive: Curve, recovery: Curve, x0: Float, w: Float, yOf: (Double) -> Float): Path {
    val p = Path()
    var open = false
    fun add(g: Int, v: Double?) {
        if (v == null) { open = false; return }
        val x = x0 + w * g / 100f
        if (!open) { p.moveTo(x, yOf(v)); open = true } else p.lineTo(x, yOf(v))
    }
    for (g in 0 until drive.size) add(g, drive[g])
    for (g in recovery.size - 1 downTo 0) add(g, recovery[g])
    if (open) p.close()
    return p
}

/** O-diagram: x = plek van het handvat in de haal (0% catch, 100% finish), y = snelheid; drive boven de nul, recover eronder. Zwart = handvat, blauw benen, oranje rug, rood armen. */
fun DrawScope.drawODiagram(series: List<OdSeries>, scale: Double, labels: OdLabels, st: ChartStyle) {
    val ts = 10 * st.u
    // de eenheid staat boven de as (niet in de ruimte van de aslabels, waar hij met het bovenste label botste op de kleine plaatsgrafieken in de pdf)
    val box = PlotBox(34 * st.u, 6 * st.u + ts, size.width - 34 * st.u - 8 * st.u, size.height - 6 * st.u - ts - 34 * st.u)
    var ymax = 0.0
    var ymin = 0.0
    for (s in series) for (b in listOf(s.od.drive, s.od.recovery)) b.curves().forEachIndexed { kind, c -> if (s.only == null || s.only == kind) for (v in c) if (v != null) { ymax = max(ymax, v * scale); ymin = min(ymin, v * scale) } }
    if (ymax <= 0.0) ymax = 1.0
    if (ymin >= 0.0) ymin = -1.0
    val step = niceStep(ymax - ymin, 6)
    val top = ceil(ymax * 1.2 / step) * step
    val bottom = floor(ymin * 1.2 / step) * step
    fun yOf(v: Double) = box.top + box.height * (1 - ((v * scale - bottom) / (top - bottom)).toFloat())
    var g = bottom
    var lastLabelY = Float.NaN
    while (g <= top + 1e-9) {
        val y = box.top + box.height * (1 - ((g - bottom) / (top - bottom)).toFloat())
        drawLine(if (kotlin.math.abs(g) < 1e-9) st.muted else st.grid, Offset(box.left, y), Offset(box.left + box.width, y), if (kotlin.math.abs(g) < 1e-9) 1.5f else 1f)
        // geen aslabels boven op elkaar op lage grafieken: een label alleen als er genoeg ruimte ten opzichte van het vorige is
        if (lastLabelY.isNaN() || kotlin.math.abs(y - lastLabelY) >= ts * 1.2f) { label(fmtAxis(g), box.left - 4 * st.u, y + ts / 3, st.muted, ts, Paint.Align.RIGHT); lastLabelY = y }
        g += step
    }
    for (k in 0..5) {
        val x = box.left + box.width * k / 5f
        drawLine(st.grid, Offset(x, box.top), Offset(x, box.top + box.height), 1f)
        label("${k * 20}%", x, box.top + box.height + 14 * st.u, st.muted, ts, if (k == 5) Paint.Align.RIGHT else Paint.Align.CENTER)
    }
    label(labels.unit, 2 * st.u, box.top - 3 * st.u, st.muted, ts)
    // Inpik en Uitpik buiten de lussen: onder de as, bij 0% en 100%
    label("◂ " + labels.catchLabel, box.left, box.top + box.height + 28 * st.u, st.text, ts, Paint.Align.LEFT, bold = true)
    label(labels.finishLabel + " ▸", box.left + box.width, box.top + box.height + 28 * st.u, st.text, ts, Paint.Align.RIGHT, bold = true)
    label(labels.driveLabel, box.left + box.width * 0.5f, box.top + ts + 2 * st.u, st.muted, ts, Paint.Align.CENTER, bold = true)
    label(labels.recoverLabel, box.left + box.width * 0.5f, box.top + box.height - 4 * st.u, st.muted, ts, Paint.Align.CENTER, bold = true)
    for (s in series) {
        val widths = floatArrayOf(2.2f, 1.8f, 1.8f, 1.8f, 1.2f)
        for (kind in s.od.drive.curves().indices) {
            if (s.only != null && s.only != kind) continue
            if (kind == 4 && (s.only != null || s.tint != null || s.od.drive.rest.all { it == null || kotlin.math.abs(it) < 1e-9 })) continue
            val path = odPath(s.od.drive.curves()[kind], s.od.recovery.curves()[kind], box.left, box.width) { yOf(it) }
            drawPath(
                path, (if (kind == 4) curveColor(kind, st, s.gray) else s.tint ?: curveColor(kind, st, s.gray)).copy(alpha = if (kind == 4) s.alpha * 0.7f else s.alpha),
                style = Stroke(widths[kind] * s.widthScale * st.u, pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(7 * st.u, 5 * st.u)) else null),
            )
        }
    }
}

// ---------------------------------------------------------------- web

class WebAxisLabel(val text: String, val better: Better)
class WebSeries(val values: List<Double?>, val color: Color, val thick: Boolean, val fill: Boolean)

private const val WEB_MIN = 50.0
private const val WEB_MAX = 150.0

/** Web (radar): elke as is een kental als % van de referentie (100% = de middelste ring); een pijl bij de naam geeft aan welke kant beter is. */
fun DrawScope.drawWeb(series: List<WebSeries>, axes: List<WebAxisLabel>, st: ChartStyle) {
    val n = axes.size
    val ts = 10 * st.u
    val cx = size.width / 2
    val cy = size.height / 2
    val r = min(size.width / 2 - 62 * st.u, size.height / 2 - 30 * st.u)
    fun pt(i: Int, pct: Double): Offset {
        val a = -PI / 2 + 2 * PI * i / n
        val f = ((pct.coerceIn(WEB_MIN, WEB_MAX) - WEB_MIN) / (WEB_MAX - WEB_MIN)).toFloat()
        return Offset(cx + (r * f * cos(a)).toFloat(), cy + (r * f * sin(a)).toFloat())
    }
    for (ring in listOf(50.0, 75.0, 100.0, 125.0, 150.0)) {
        val p = Path()
        for (i in 0 until n) { val o = pt(i, ring); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
        p.close()
        drawPath(p, if (ring == 100.0) st.muted else st.grid, style = Stroke(if (ring == 100.0) 1.6f * st.u else 1f))
        val o = pt(0, ring)
        label("${ring.toInt()}%", o.x + 3 * st.u, o.y + ts / 3, st.muted, ts * 0.85f)
    }
    for (i in 0 until n) {
        drawLine(st.grid, Offset(cx, cy), pt(i, WEB_MAX), 1f)
        val a = -PI / 2 + 2 * PI * i / n
        val lx = cx + ((r + 8 * st.u) * cos(a)).toFloat()
        val ly = cy + ((r + 8 * st.u) * sin(a)).toFloat() + ts / 3
        val arrow = when (axes[i].better) { Better.Up -> "↑"; Better.Down -> "↓"; Better.Equal -> "=" }
        val align = if (cos(a) > 0.3) Paint.Align.LEFT else if (cos(a) < -0.3) Paint.Align.RIGHT else Paint.Align.CENTER
        label(axes[i].text + arrow, lx, if (sin(a) < -0.5) ly - 4 * st.u else if (sin(a) > 0.5) ly + 6 * st.u else ly, st.text, ts, align)
    }
    for (s in series) {
        val path = Path()
        var started = false
        val pts = ArrayList<Offset>()
        for (i in 0 until n) {
            val v = s.values.getOrNull(i)
            if (v == null) continue
            val o = pt(i, v)
            pts.add(o)
            if (!started) { path.moveTo(o.x, o.y); started = true } else path.lineTo(o.x, o.y)
        }
        if (pts.size >= 3 && s.values.none { it == null }) path.close()
        if (s.fill && pts.size >= 3) drawPath(path, s.color.copy(alpha = 0.18f))
        drawPath(path, s.color, style = Stroke((if (s.thick) 3f else 1.6f) * st.u))
        for (o in pts) drawCircle(s.color, (if (s.thick) 4f else 2.5f) * st.u, o)
    }
}

// ---------------------------------------------------------------- hoeken

/** Hoek in de tijd van catch tot volgende catch: band p25..p75 met mediaan, de gekozen haal als oranje lijn en de gemiddelde finish als stippellijn. */
fun DrawScope.drawAngle(band: PhaseBand, selected: Curve?, finishFrac: Double?, st: ChartStyle, title: String, catchLabel: String, finishLabel: String) {
    val ts = 10 * st.u
    val box = PlotBox(30 * st.u, 14 * st.u, size.width - 30 * st.u - 6 * st.u, size.height - 14 * st.u - 18 * st.u)
    val all = (band.p25 + band.p75 + (selected ?: emptyList())).filterNotNull()
    if (all.isEmpty()) { label(title, 2 * st.u, ts, st.muted, ts); return }
    val lo0 = all.min(); val hi0 = all.max()
    val step = niceStep(hi0 - lo0, 4)
    val lo = floor(lo0 / step) * step
    val hi = ceil(hi0 / step) * step
    fun yOf(v: Double) = box.top + box.height * (1 - ((v - lo) / (hi - lo)).toFloat())
    val m = band.p50.size
    fun xOf(i: Int) = box.left + box.width * i / (m - 1).toFloat()
    var g = lo
    while (g <= hi + 1e-9) {
        drawLine(st.grid, Offset(box.left, yOf(g)), Offset(box.left + box.width, yOf(g)), 1f)
        label(fmtAxis(g), box.left - 4 * st.u, yOf(g) + ts / 3, st.muted, ts, Paint.Align.RIGHT)
        g += step
    }
    label(title, 2 * st.u, ts, st.text, ts, bold = true)
    label("0%", box.left, box.top + box.height + 13 * st.u, st.muted, ts, Paint.Align.CENTER)
    label("100%", box.left + box.width, box.top + box.height + 13 * st.u, st.muted, ts, Paint.Align.CENTER)
    if (finishFrac != null) {
        val fx = box.left + box.width * finishFrac.toFloat()
        drawLine(st.muted, Offset(fx, box.top), Offset(fx, box.top + box.height), 1.2f * st.u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * st.u, 4 * st.u)))
        label(finishLabel, fx + 2 * st.u, box.top + box.height - 3 * st.u, st.muted, ts * 0.9f)
    }
    label(catchLabel, box.left + 2 * st.u, box.top + box.height - 3 * st.u, st.muted, ts * 0.9f)
    // band
    val up = Path(); var open = false
    val seg = ArrayList<Int>()
    fun flush() {
        if (seg.size >= 2) {
            val pp = Path()
            seg.forEachIndexed { k, i -> val o = Offset(xOf(i), yOf(band.p75[i]!!)); if (k == 0) pp.moveTo(o.x, o.y) else pp.lineTo(o.x, o.y) }
            for (i in seg.reversed()) pp.lineTo(xOf(i), yOf(band.p25[i]!!))
            pp.close()
            drawPath(pp, st.muted.copy(alpha = 0.28f))
        }
        seg.clear()
    }
    for (i in 0 until m) { if (band.p25[i] != null && band.p75[i] != null) seg.add(i) else flush() }
    flush()
    up.reset(); open = false
    for (i in 0 until m) {
        val v = band.p50[i]
        if (v == null) { open = false; continue }
        if (!open) { up.moveTo(xOf(i), yOf(v)); open = true } else up.lineTo(xOf(i), yOf(v))
    }
    drawPath(up, st.text.copy(alpha = 0.8f), style = Stroke(1.6f * st.u))
    if (selected != null) {
        val sp = Path(); var o2 = false
        for (i in 0 until m) {
            val v = selected.getOrNull(i)
            if (v == null) { o2 = false; continue }
            if (!o2) { sp.moveTo(xOf(i), yOf(v)); o2 = true } else sp.lineTo(xOf(i), yOf(v))
        }
        drawPath(sp, SELECT_COLOR, style = Stroke(2.2f * st.u))
    }
}

// ---------------------------------------------------------------- snelheden in de tijd

/** Gemiddelde snelheden (T/s) van benen, rug en armen en hun som (handvat) van catch tot volgende catch op `n` punten; de stippellijn is de finish. */
fun DrawScope.drawTimeCurves(legs: Curve, trunk: Curve, arms: Curve, finishFrac: Double, selectedHandle: Curve?, scale: Double, unit: String, st: ChartStyle, catchLabel: String, finishLabel: String, rest: Curve? = null, legsExtFrac: Double? = null, legsExtLabel: String? = null) {
    val ts = 10 * st.u
    val box = PlotBox(34 * st.u, 8 * st.u + ts, size.width - 34 * st.u - 8 * st.u, size.height - 8 * st.u - ts - 22 * st.u)
    val m = legs.size
    if (m < 2) return
    val handle: Curve = List(m) { i -> val a = legs[i]; val b = trunk[i]; val c = arms[i]; if (a != null && b != null && c != null) a + b + c + (rest?.getOrNull(i) ?: 0.0) else null }
    val all = (legs + trunk + arms + handle + (rest ?: emptyList()) + (selectedHandle ?: emptyList())).filterNotNull().map { it * scale }
    if (all.isEmpty()) return
    val step = niceStep(all.max() - all.min(), 5)
    val top = ceil(all.max() / step) * step
    val bottom = floor(all.min() / step) * step
    fun yOf(v: Double) = box.top + box.height * (1 - (((v * scale) - bottom) / (top - bottom)).toFloat())
    fun xOf(i: Int) = box.left + box.width * i / (m - 1).toFloat()
    var g = bottom
    var lastLabelY = Float.NaN
    while (g <= top + 1e-9) {
        val y = box.top + box.height * (1 - ((g - bottom) / (top - bottom)).toFloat())
        drawLine(if (kotlin.math.abs(g) < 1e-9) st.muted else st.grid, Offset(box.left, y), Offset(box.left + box.width, y), if (kotlin.math.abs(g) < 1e-9) 1.5f else 1f)
        // geen aslabels boven op elkaar op lage grafieken: een label alleen als er genoeg ruimte ten opzichte van het vorige is
        if (lastLabelY.isNaN() || kotlin.math.abs(y - lastLabelY) >= ts * 1.2f) { label(fmtAxis(g), box.left - 4 * st.u, y + ts / 3, st.muted, ts, Paint.Align.RIGHT); lastLabelY = y }
        g += step
    }
    label(unit, 2 * st.u, box.top - 3 * st.u, st.muted, ts)
    val fx = box.left + box.width * finishFrac.toFloat()
    drawLine(st.muted, Offset(fx, box.top), Offset(fx, box.top + box.height), 1.2f * st.u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * st.u, 4 * st.u)))
    label(catchLabel, box.left, box.top + box.height + 15 * st.u, st.text, ts, Paint.Align.LEFT, bold = true)
    label(finishLabel, fx, box.top + box.height + 15 * st.u, st.text, ts, Paint.Align.CENTER, bold = true)
    fun line(c: Curve, color: Color, w: Float) {
        val p = Path(); var open = false
        for (i in 0 until m) { val v = c[i]; if (v == null) { open = false; continue }; if (!open) { p.moveTo(xOf(i), yOf(v)); open = true } else p.lineTo(xOf(i), yOf(v)) }
        drawPath(p, color, style = Stroke(w * st.u))
    }
    line(handle, st.handle, 2.2f); line(legs, SEG_LEGS, 1.8f); line(trunk, SEG_TRUNK, 1.8f); line(arms, SEG_ARMS, 1.8f)
    if (rest != null && rest.any { it != null && kotlin.math.abs(it) > 1e-9 }) line(rest, SEG_REST.copy(alpha = 0.8f), 1.2f)
    // benen gestrekt: gestippelde marker op het gemiddelde strekmoment (tijd, als fractie van de haal)
    if (legsExtFrac != null) {
        val ex = box.left + box.width * legsExtFrac.toFloat()
        drawLine(st.text, Offset(ex, box.top), Offset(ex, box.top + box.height), 1.2f * st.u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * st.u, 3 * st.u)))
        if (legsExtLabel != null) label(legsExtLabel, ex, box.top + ts, st.text, ts, Paint.Align.CENTER)
    }
    if (selectedHandle != null) line(selectedHandle, SELECT_COLOR, 2.4f)
}
