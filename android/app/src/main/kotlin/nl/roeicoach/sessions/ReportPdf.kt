package nl.roeicoach.sessions

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.Verdict
import nl.roeicoach.core.SequenceStatement
import nl.roeicoach.core.WEB_AXES
import nl.roeicoach.core.webValues
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.gallery.drawSkeleton
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_card_curve_hint
import nl.roeicoach.shared.resources.erg_card_curve_title
import nl.roeicoach.shared.resources.erg_card_none
import nl.roeicoach.shared.resources.erg_card_power_stats
import nl.roeicoach.shared.resources.erg_card_power_title
import nl.roeicoach.shared.resources.erg_panel_title
import nl.roeicoach.shared.resources.ov_indicative_note
import nl.roeicoach.shared.resources.ov_kpi_diff
import nl.roeicoach.shared.resources.ov_kpi_note
import nl.roeicoach.shared.resources.ov_kpi_ref
import nl.roeicoach.shared.resources.ov_kpi_title
import nl.roeicoach.shared.resources.ov_kpi_you_mean
import nl.roeicoach.shared.resources.ov_kpi_you_stroke
import nl.roeicoach.shared.resources.ov_laps_hint
import nl.roeicoach.shared.resources.ov_laps_title
import nl.roeicoach.shared.resources.ov_laps_total
import nl.roeicoach.shared.resources.ov_o_catch
import nl.roeicoach.shared.resources.ov_o_drive
import nl.roeicoach.shared.resources.ov_o_finish
import nl.roeicoach.shared.resources.ov_o_handle
import nl.roeicoach.shared.resources.ov_o_hint
import nl.roeicoach.shared.resources.ov_o_legend_mean
import nl.roeicoach.shared.resources.ov_o_legend_selected
import nl.roeicoach.shared.resources.ov_o_phase_note
import nl.roeicoach.shared.resources.ov_o_recover
import nl.roeicoach.shared.resources.ov_o_ref_note
import nl.roeicoach.shared.resources.ov_o_title
import nl.roeicoach.shared.resources.ov_seq_summary
import nl.roeicoach.shared.resources.ov_seq_title
import nl.roeicoach.shared.resources.ov_seq_unsure_note
import nl.roeicoach.shared.resources.ov_tempo_kmh
import nl.roeicoach.shared.resources.ov_tempo_spm
import nl.roeicoach.shared.resources.ov_tempo_title
import nl.roeicoach.shared.resources.ov_web_hint
import nl.roeicoach.shared.resources.ov_web_nodata
import nl.roeicoach.shared.resources.ov_web_ref
import nl.roeicoach.shared.resources.ov_web_ref_self
import nl.roeicoach.shared.resources.ov_web_title
import nl.roeicoach.shared.resources.ov_web_you_mean
import nl.roeicoach.shared.resources.ov_web_you_stroke
import nl.roeicoach.shared.resources.rep_generated
import nl.roeicoach.shared.resources.rep_title
import nl.roeicoach.shared.resources.rep_video
import nl.roeicoach.shared.resources.rp_ap_a
import nl.roeicoach.shared.resources.rp_ap_b
import nl.roeicoach.shared.resources.rp_ap_c
import nl.roeicoach.shared.resources.rp_ap_d
import nl.roeicoach.shared.resources.rp_ap_e
import nl.roeicoach.shared.resources.rp_ap_intro
import nl.roeicoach.shared.resources.rp_ap_title
import nl.roeicoach.shared.resources.rp_c_note
import nl.roeicoach.shared.resources.rp_conc_title
import nl.roeicoach.shared.resources.rp_delta_ref
import nl.roeicoach.shared.resources.rp_erg_curves_title
import nl.roeicoach.shared.resources.rp_erg_findings_title
import nl.roeicoach.shared.resources.rp_erg_frame_failed
import nl.roeicoach.shared.resources.rp_erg_frames_hint
import nl.roeicoach.shared.resources.rp_erg_frames_missing
import nl.roeicoach.shared.resources.rp_erg_overlay_hint
import nl.roeicoach.shared.resources.rp_erg_row_mean
import nl.roeicoach.shared.resources.rp_erg_row_sd
import nl.roeicoach.shared.resources.rp_key_title
import nl.roeicoach.shared.resources.rp_page
import nl.roeicoach.shared.resources.rp_see
import nl.roeicoach.shared.resources.rp_stroke_eligible
import nl.roeicoach.shared.resources.rp_stroke_in
import nl.roeicoach.shared.resources.rp_strokes_auto
import nl.roeicoach.shared.resources.rp_strokes_manual
import nl.roeicoach.shared.resources.rp_strokes_title
import nl.roeicoach.shared.resources.rp_tempo_pdf_hint
import nl.roeicoach.shared.resources.seg_rest

/**
 * PDF-rapport van een sessie (A4 staand, meerdere pagina's): kerngetallen en conclusies in gekaderde blokken met afgeronde hoeken, daarna tempo en halenlijst,
 * O-diagram, web, kentallen en haaloverzicht, en achteraan de bijlagen met de bron en onderbouwing van elk kerngetal en elke conclusie (A.n, B.n, C, D, E).
 * Gebruikt dezelfde tekenfuncties als het scherm (`drawTempo`, `drawODiagram`, `drawWeb`) op het canvas van de PDF, altijd in lichte kleuren.
 */
object ReportPdf {
    private const val W = 595
    private const val H = 842
    private const val M = 36f
    private const val PAD = 12f
    private const val BOTTOM = H - 40f
    private val st = ChartStyle.light(1.15f)
    private const val INK = 0xFF12202E.toInt()
    private const val GRAY = 0xFF6B7280.toInt()
    private const val CARD_FILL = 0xFFF7F8FA.toInt()
    private const val CARD_LINE = 0xFFD8DCE2.toInt()
    private const val TILE_FILL = 0xFFFFFFFF.toInt()

    private class Page(val doc: PdfDocument, val number: Int) {
        val page: PdfDocument.Page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
        val c: Canvas get() = page.canvas
        var y = M
        fun finish() = doc.finishPage(page)
    }

    private class Ctx(val doc: PdfDocument, val texts: Texts, val o: OpenedSession) {
        var pg = Page(doc, 1)
        fun next(): Page { pg.finish(); pg = Page(doc, pg.number + 1); pageHeader(this); return pg }
        /** Zorgt dat er `h` ruimte over is op de pagina; anders een nieuwe pagina. */
        fun ensure(h: Float) { if (pg.y + h > BOTTOM) next() }
    }

    private fun paint(size: Float, bold: Boolean = false, color: Int = INK, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; textAlign = align; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun lines(text: String, width: Float, p: Paint): List<String> {
        val out = ArrayList<String>()
        for (line in text.split("\n")) {
            var rest = line
            if (rest.isEmpty()) { out.add(""); continue }
            while (rest.isNotEmpty()) {
                val n = p.breakText(rest, true, width, null).coerceAtLeast(1)
                var cut = n
                if (n < rest.length) { val sp = rest.lastIndexOf(' ', n); if (sp > 0) cut = sp }
                out.add(rest.substring(0, cut).trim())
                rest = rest.substring(cut).trim()
            }
        }
        return out
    }

    private fun textH(text: String, width: Float, p: Paint) = lines(text, width, p).size * p.textSize * 1.3f

    /** Tekent een alinea met regelafbreking; geeft de nieuwe y terug. */
    private fun para(c: Canvas, text: String, x: Float, y0: Float, width: Float, p: Paint): Float {
        var y = y0
        for (l in lines(text, width, p)) { if (l.isNotEmpty()) c.drawText(l, x, y + p.textSize, p); y += p.textSize * 1.3f }
        return y
    }

    private fun chart(c: Canvas, x: Float, y: Float, w: Float, h: Float, clip: Boolean = true, block: DrawScope.() -> Unit) {
        c.save()
        c.translate(x, y)
        if (clip) c.clipRect(0f, 0f, w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(c), Size(w, h), block)
        c.restore()
    }

    private fun roundRect(c: Canvas, x: Float, y: Float, w: Float, h: Float, fill: Int, line: Int?, r: Float = 8f) {
        c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill; style = Paint.Style.FILL })
        if (line != null) c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; style = Paint.Style.STROKE; strokeWidth = 0.8f })
    }

    /** Kaart met titel; `contentH` is de hoogte van de inhoud. Geeft (x, y, breedte) van de inhoud terug en zet de pagina-y onder de kaart. */
    private fun card(ctx: Ctx, title: String, contentH: Float): Triple<Float, Float, Float> {
        val total = PAD + 16f + contentH + PAD
        ctx.ensure(total)
        val pg = ctx.pg
        val w = W - 2 * M
        roundRect(pg.c, M, pg.y, w, total, CARD_FILL, CARD_LINE)
        pg.c.drawText(title, M + PAD, pg.y + PAD + 11f, paint(11.5f, true))
        val top = pg.y + PAD + 18f
        pg.y += total + 10f
        return Triple(M + PAD, top, w - 2 * PAD)
    }

    private fun pageHeader(ctx: Ctx) {
        val pg = ctx.pg
        if (pg.number > 1) {
            pg.c.drawText(ctx.o.entity.displayName(), M, pg.y + 8f, paint(8f, false, GRAY))
            pg.c.drawText(ctx.texts.s(Res.string.rp_page, pg.number), W - M, pg.y + 8f, paint(8f, false, GRAY, Paint.Align.RIGHT))
            pg.y += 22f
        }
        pg.c.drawText(ctx.texts.s(Res.string.rep_generated, BuildConfig.VERSION_NAME), M, H - 20f, paint(7.5f, false, 0xFF9AA1AB.toInt()))
    }

    private fun verdictInt(v: Verdict?) = when (v) { Verdict.Good -> nl.roeicoach.ui.theme.Semantic.OkText.toArgb(); Verdict.Bad -> nl.roeicoach.ui.theme.Semantic.Warn.toArgb(); else -> 0xFF9AA1AB.toInt() }

    fun write(
        file: File, o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts, crew: nl.roeicoach.analysis.CrewResult? = null,
        /** Ploeg (5c): de uitgelichte plaats (volle kleur, dikke lijn; de rest grijs en dun) en de referentie van tijdlijn en samenvatting. */
        crewHighlight: Int? = null, crewReferences: List<nl.roeicoach.analysis.CrewReference> = emptyList(),
        /** Stilstaande beelden voor de ergometer-sectie (alleen bij een sessie met ergometer); null = de video is niet beschikbaar. */
        ergFrames: ErgFrameProvider? = null,
    ) {
        val doc = PdfDocument()
        val ctx = Ctx(doc, texts, o)
        val d = o.derived
        val e = o.entity
        val sel = selected?.takeIf { it in d.strokes.indices }
        val model = buildReport(o, sel, ref, texts)
        val bodyW = W - 2 * M

        // ---- 1: titel, kerngetallen, conclusies
        pageHeader(ctx)
        var pg = ctx.pg
        nl.roeicoach.ui.theme.BrandMark.draw(pg.c, W - M - 26f, pg.y - 2f, 26f)
        pg.c.drawText(texts.s(Res.string.rep_title), M, pg.y + 20f, paint(22f, true, 0xFF0B5CAD.toInt()))
        pg.y += 30f
        pg.c.drawText(e.displayName(), M, pg.y + 13f, paint(13f, true))
        pg.y += 19f
        val date = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, Locale("nl", "NL")).format(Date(e.createdAt))
        pg.c.drawText("$date  ·  " + texts.s(Res.string.rep_video, e.videoName), M, pg.y + 9f, paint(9f, false, GRAY))
        pg.y += 22f
        run {
            val cols = 3
            val gap = 8f
            val tileH = 54f
            val innerW = bodyW - 2 * PAD
            val tileW = (innerW - gap * (cols - 1)) / cols
            val warnH = model.warning?.let { textH(it, innerW - 16f, paint(9f)) + 14f } ?: 0f
            val rows = (model.figures.size + cols - 1) / cols
            val (x, y0, _) = card(ctx, texts.s(Res.string.rp_key_title), warnH + (if (warnH > 0) 8f else 0f) + rows * tileH + (rows - 1) * gap)
            pg = ctx.pg
            var y = y0
            val warning = model.warning
            if (warning != null) {
                roundRect(pg.c, x, y, innerW, warnH, 0xFFFDECEC.toInt(), nl.roeicoach.ui.theme.Semantic.Warn.toArgb(), 6f)
                para(pg.c, warning, x + 8f, y + 7f, innerW - 16f, paint(9f, false, 0xFF8A1C1C.toInt()))
                y += warnH + 8f
            }
            model.figures.forEachIndexed { i, f ->
                val tx = x + (i % cols) * (tileW + gap)
                val ty = y + (i / cols) * (tileH + gap)
                roundRect(pg.c, tx, ty, tileW, tileH, TILE_FILL, CARD_LINE, 6f)
                val label = f.label.let { l -> if (paint(7.5f).measureText(l) > tileW - 12f) l.substring(0, paint(7.5f).breakText(l, true, tileW - 18f, null)) + "…" else l }
                pg.c.drawText(label, tx + 8f, ty + 12f, paint(7.5f, false, GRAY))
                if (f.parts != null) {
                    var px = tx + 8f
                    for ((v, col) in f.parts) {
                        val pp = paint(17f, true, col.toArgb())
                        pg.c.drawText(v, px, ty + 33f, pp); px += pp.measureText(v) + 9f
                    }
                    pg.c.drawText("%", px - 4f, ty + 33f, paint(8f, false, GRAY))
                } else {
                    val vp = paint(19f, true)
                    pg.c.drawText(f.value, tx + 8f, ty + 34f, vp)
                    if (f.unit.isNotEmpty()) pg.c.drawText(f.unit, tx + 8f + vp.measureText(f.value) + 3f, ty + 34f, paint(8f, false, GRAY))
                }
                if (f.delta != null && ref != null) pg.c.drawText(f.delta + " " + texts.s(Res.string.rp_delta_ref, ref.label), tx + 8f, ty + 47f, paint(7f, false, verdictInt(f.deltaVerdict)))
                else pg.c.drawText(f.ref, tx + tileW - 6f, ty + 12f, paint(6.5f, false, 0xFF9AA1AB.toInt(), Paint.Align.RIGHT))
            }
        }
        run {
            val innerW = bodyW - 2 * PAD - 14f
            val pc = paint(9.5f)
            val texts2 = model.conclusions.map { it.text + " (" + texts.s(Res.string.rp_see, it.ref) + ")" }
            val h = texts2.sumOf { (textH(it, innerW, pc) + 5f).toDouble() }.toFloat()
            val (x, y0, _) = card(ctx, texts.s(Res.string.rp_conc_title), if (model.conclusions.isEmpty()) 12f else h)
            pg = ctx.pg
            var y = y0
            model.conclusions.forEachIndexed { i, c ->
                val col = when (c.tone) { Tone.Good -> nl.roeicoach.ui.theme.Semantic.OkText.toArgb(); Tone.Warn -> 0xFFFF8A00.toInt(); Tone.Neutral -> 0xFF9AA1AB.toInt() }
                pg.c.drawCircle(x + 4f, y + 6.5f, 3.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
                y = para(pg.c, texts2[i], x + 14f, y, innerW, pc) + 5f
            }
        }
        pg.c.drawText(texts.s(Res.string.ov_indicative_note), M, minOf(pg.y + 8f, BOTTOM + 14f), paint(7.5f, false, GRAY))

        // ---- 2: tempo, halen en volgorde
        pg = ctx.next()
        run {
            val (x, y, w) = card(ctx, texts.s(Res.string.ov_tempo_title), 168f + textH(texts.s(Res.string.rp_tempo_pdf_hint), bodyW - 2 * PAD, paint(8f)))
            val points = d.strokes.map { TempoPoint(it.index, it.spm, it.eligible || it.reliable, it.gpsSpeedMps?.let { v -> v * 3.6 }) }
            chart(ctx.pg.c, x, y, w, 160f) { drawTempo(points, sel, st, texts.s(Res.string.ov_tempo_spm), texts.s(Res.string.ov_tempo_kmh), SELECT_COLOR) }
            para(ctx.pg.c, texts.s(Res.string.rp_tempo_pdf_hint), x, y + 166f, w, paint(8f, false, GRAY))
        }
        run {
            val rowH = 14f
            val (x, y0, w) = card(ctx, texts.s(Res.string.rp_strokes_title), d.strokes.size * rowH + 14f)
            val pc = ctx.pg.c
            d.strokes.forEachIndexed { i, s ->
                val y = y0 + i * rowH
                val inMean = s.index in d.averageIndices
                pc.drawCircle(x + 5f, y + 6f, 3.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (inMean) 0xFFFF8A00.toInt() else if (s.eligible) 0xFFB8BEC8.toInt() else 0xFFE5E7EB.toInt() })
                pc.drawText("${s.index + 1}", x + 14f, y + 9f, paint(8.5f, true))
                pc.drawText(texts.num(s.spm, 1) + " spm", x + 34f, y + 9f, paint(8.5f))
                val note = model.strokeRows[i].let { r -> if (inMean) texts.s(Res.string.rp_stroke_in) else if (s.eligible) texts.s(Res.string.rp_stroke_eligible) else r.note }
                val np = paint(8f, false, if (inMean) INK else GRAY)
                val shown = if (np.measureText(note) > w - 100f) note.substring(0, np.breakText(note, true, w - 110f, null)) + "…" else note
                pc.drawText(shown, x + 90f, y + 9f, np)
            }
            pc.drawText((if (d.selection.auto) texts.s(Res.string.rp_strokes_auto, nl.roeicoach.core.BEST_STROKE_COUNT) else texts.s(Res.string.rp_strokes_manual)), x, y0 + d.strokes.size * rowH + 10f, paint(7.5f, false, GRAY))
        }
        run {
            val cn = sequenceCounts(d)
            val pc = paint(8.5f)
            val items = d.strokes.mapNotNull { s -> s.timing?.let { t -> Triple(s, t, (if (t.statement == SequenceStatement.Firm) "${s.index + 1}" else "(${s.index + 1})") + "  " + texts.sequenceLines(t).joinToString("  ")) } }
            val w0 = bodyW - 2 * PAD
            val h = textH(texts.s(Res.string.ov_seq_summary, cn.driveOk, cn.driveOk + cn.driveEarly, cn.recoveryOk, cn.recoveryOk + cn.recoveryEarly), w0, paint(9f, true)) + 4f + items.sumOf { (textH(it.third, w0, pc) + 2f).toDouble() }.toFloat() + textH(texts.s(Res.string.ov_seq_unsure_note), w0, paint(7.5f)) + 4f
            val (x, y0, w) = card(ctx, texts.s(Res.string.ov_seq_title), h)
            var y = para(ctx.pg.c, texts.s(Res.string.ov_seq_summary, cn.driveOk, cn.driveOk + cn.driveEarly, cn.recoveryOk, cn.recoveryOk + cn.recoveryEarly), x, y0, w, paint(9f, true)) + 4f
            for ((s, t, line) in items) y = para(ctx.pg.c, line, x, y, w, paint(8.5f, false, if (t.statement == SequenceStatement.Firm) INK else GRAY)) + 2f
            para(ctx.pg.c, texts.s(Res.string.ov_seq_unsure_note), x, y + 2f, w, paint(7.5f, false, GRAY))
        }

        // ---- 3: O-diagram
        pg = ctx.next()
        run {
            val labels = OdLabels(texts.s(Res.string.ov_o_catch), texts.s(Res.string.ov_o_drive), texts.s(Res.string.ov_o_finish), texts.s(Res.string.ov_o_recover), texts.speedUnit())
            val series = ArrayList<OdSeries>()
            if (sel == null) d.averageIndices.forEach { i -> d.strokes[i].od?.result?.odiagram?.let { series.add(OdSeries(it, 0.3f, 0.5f)) } }
            d.odiagram?.let { series.add(OdSeries(it, if (sel == null) 1f else 0.35f, if (sel == null) 1.4f else 0.7f, gray = sel != null)) }
            if (sel != null) d.strokes[sel].od?.result?.odiagram?.let { series.add(OdSeries(it, 1f, 1.1f, dashed = !d.strokes[sel].eligible)) }
            ref?.od?.let { series.add(OdSeries(it, 0.9f, 0.8f, dashed = true)) }
            val w0 = bodyW - 2 * PAD
            val legend = if (sel == null) texts.s(Res.string.ov_o_legend_mean, d.averageIndices.size, d.averageIndices.joinToString(", ") { "${it + 1}" }) else texts.s(Res.string.ov_o_legend_selected, sel + 1, d.averageIndices.size)
            val hint = texts.s(Res.string.ov_o_hint)
            val note = texts.s(Res.string.ov_o_phase_note) + " (" + texts.s(Res.string.rp_see, "B.5") + ")"
            val hHint = textH(hint, w0, paint(8.5f, false, GRAY))
            val hLegend = textH(legend, w0, paint(9f, true))
            val hNote = textH(note, w0, paint(8f, false, GRAY)) + (if (ref != null) 14f else 0f)
            val chartH = 440f
            val (x, y0, w) = card(ctx, texts.s(Res.string.ov_o_title), hHint + 6f + chartH + 6f + 16f + hLegend + hNote + (if (model.warning != null) 20f else 0f))
            var y = para(ctx.pg.c, hint, x, y0, w, paint(8.5f, false, GRAY)) + 6f
            if (series.isEmpty()) ctx.pg.c.drawText(texts.s(Res.string.ov_web_nodata), x, y + 12f, paint(10f))
            else chart(ctx.pg.c, x, y, w, chartH) { drawODiagram(series, if (texts.meters) d.torsoMeters else 1.0, labels, st) }
            y += chartH + 6f
            var lx = x
            for ((label, col) in listOf(texts.s(Res.string.ov_o_handle) to st.handle, texts.groupLabel("legs") to SEG_LEGS, texts.groupLabel("trunk") to SEG_TRUNK, texts.groupLabel("arms") to SEG_ARMS, texts.s(Res.string.seg_rest) to SEG_REST)) {
                ctx.pg.c.drawRect(lx, y + 2f, lx + 14f, y + 6f, Paint().apply { color = col.toArgb() })
                ctx.pg.c.drawText(label, lx + 18f, y + 8f, paint(9f)); lx += 90f
            }
            y += 16f
            y = para(ctx.pg.c, legend, x, y, w, paint(9f, true))
            y = para(ctx.pg.c, note, x, y, w, paint(8f, false, GRAY))
            if (ref != null) para(ctx.pg.c, texts.s(Res.string.ov_o_ref_note, ref.label), x, y + 2f, w, paint(9f))
        }

        // ---- 4: web
        pg = ctx.next()
        run {
            val web = buildWeb(o, sel, ref, extras, texts, texts.s(Res.string.ov_web_ref_self), texts.s(Res.string.ov_web_you_stroke, (sel ?: 0) + 1), texts.s(Res.string.ov_web_you_mean))
            val w0 = bodyW - 2 * PAD
            val hint = texts.s(Res.string.ov_web_hint)
            val hH = textH(hint, w0, paint(8.5f, false, GRAY))
            val (x, y0, w) = card(ctx, texts.s(Res.string.ov_web_title), hH + 8f + 420f + (web?.series?.size ?: 0) * 14f + 20f)
            var y = para(ctx.pg.c, hint, x, y0, w, paint(8.5f, false, GRAY)) + 8f
            if (web != null) {
                val axes = WEB_AXES.map { WebAxisLabel(texts.webLabel(it.id), it.better) }
                chart(ctx.pg.c, x, y, w, 410f) { drawWeb(web.series.map { WebSeries(it.values, it.color, it.thick, it.thick) }, axes, st) }
                y += 418f
                for (s in web.series) {
                    ctx.pg.c.drawCircle(x + 5f, y + 5f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color.toArgb() })
                    ctx.pg.c.drawText(s.label, x + 14f, y + 8f, paint(9.5f)); y += 14f
                }
                ctx.pg.c.drawText(texts.s(Res.string.ov_web_ref) + ": " + web.refLabel, x, y + 9f, paint(9.5f, true))
            } else ctx.pg.c.drawText(texts.s(Res.string.ov_web_nodata), x, y + 10f, paint(10f))
        }

        // ---- 5: kentallen
        pg = ctx.next()
        run {
            val rows = buildCompare(o, sel, ref)
            val groupsH = KPI_GROUPS.sumOf { (_, ids) -> 14 + ids.size * 11.5 + 3 }.toFloat()
            val noteH = textH(texts.s(Res.string.ov_kpi_note), bodyW - 2 * PAD, paint(7.5f)) + textH(texts.s(Res.string.ov_indicative_note), bodyW - 2 * PAD, paint(7.5f)) + 8f
            val (x, y0, w) = card(ctx, texts.s(Res.string.ov_kpi_title), if (rows == null) 14f else 16f + groupsH + noteH)
            val c = ctx.pg.c
            if (rows == null) c.drawText(texts.s(Res.string.ov_web_nodata), x, y0 + 10f, paint(10f))
            else {
                var y = y0
                val byId = rows.associateBy { it.id }
                val cx = floatArrayOf(x + w - 200f, x + w - 135f, x + w - 70f, x + w - 14f)
                c.drawText(if (sel != null) texts.s(Res.string.ov_kpi_you_stroke, sel + 1) else texts.s(Res.string.ov_kpi_you_mean), cx[0] + 56f, y + 9f, paint(8.5f, true, 0xFF4B5563.toInt(), Paint.Align.RIGHT))
                c.drawText(texts.s(Res.string.ov_kpi_ref), cx[1] + 56f, y + 9f, paint(8.5f, true, 0xFF4B5563.toInt(), Paint.Align.RIGHT))
                c.drawText(texts.s(Res.string.ov_kpi_diff), cx[2] + 50f, y + 9f, paint(8.5f, true, 0xFF4B5563.toInt(), Paint.Align.RIGHT))
                y += 16f
                for ((g, ids) in KPI_GROUPS) {
                    c.drawText(texts.groupLabel(g), x, y + 9f, paint(9f, true, 0xFF2F80ED.toInt())); y += 14f
                    for (id in ids) {
                        val r = byId.getValue(id)
                        c.drawText(texts.kpiLabel(id) + unitSuffixPdf(texts, id), x, y + 8f, paint(8.5f))
                        c.drawText(texts.value(id, r.value), cx[0] + 56f, y + 8f, paint(8.5f, true, INK, Paint.Align.RIGHT))
                        c.drawText(texts.value(id, r.ref), cx[1] + 56f, y + 8f, paint(8.5f, false, INK, Paint.Align.RIGHT))
                        c.drawText(r.diffPct?.let { (if (it > 0) "+" else "") + String.format(Locale.US, "%.0f", it) + "%" } ?: "—", cx[2] + 50f, y + 8f, paint(8.5f, false, INK, Paint.Align.RIGHT))
                        c.drawCircle(cx[3] + 2f, y + 5.5f, 3.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = verdictInt(r.verdict) })
                        y += 11.5f
                    }
                    y += 3f
                }
                y = para(c, texts.s(Res.string.ov_kpi_note), x, y + 2f, w, paint(7.5f, false, GRAY))
                para(c, texts.s(Res.string.ov_indicative_note), x, y, w, paint(7.5f, false, GRAY))
            }
        }

        // ---- 6: haaloverzicht
        pg = ctx.next()
        run {
            val maxCols = 13
            val shown = d.strokes.take(maxCols)
            val labelW = 140f
            val groupsH = KPI_GROUPS.sumOf { (_, ids) -> 11 + ids.size * 10.5 }.toFloat()
            val note = texts.s(Res.string.ov_laps_hint) + " " + texts.s(Res.string.ov_indicative_note)
            val (x, y0, w) = card(ctx, texts.s(Res.string.ov_laps_title), 14f + groupsH + textH(note, bodyW - 2 * PAD, paint(7.5f)) + 6f)
            val c = ctx.pg.c
            val colW = ((w - labelW) / (shown.size + 1)).coerceAtMost(40f)
            fun colRight(i: Int) = x + labelW + colW * (i + 1)
            var y = y0
            shown.forEachIndexed { i, s -> c.drawText(if (s.index in d.averageIndices) "${s.index + 1}*" else if (s.reliable) "${s.index + 1}" else "(${s.index + 1})", colRight(i), y + 9f, paint(8f, true, 0xFF4B5563.toInt(), Paint.Align.RIGHT)) }
            c.drawText(texts.s(Res.string.ov_laps_total), colRight(shown.size), y + 9f, paint(8f, true, INK, Paint.Align.RIGHT))
            y += 14f
            for ((g, ids) in KPI_GROUPS) {
                c.drawText(texts.groupLabel(g), x, y + 9f, paint(8.5f, true, 0xFF2F80ED.toInt())); y += 11f
                for (id in ids) {
                    c.drawText(texts.kpiLabel(id) + unitSuffixPdf(texts, id), x, y + 8f, paint(7.5f))
                    shown.forEachIndexed { i, s ->
                        c.drawText(texts.value(id, s.kpi?.takeIf { it.valid }?.kpis?.get(id)), colRight(i), y + 8f, paint(7.5f, false, if (s.index in d.averageIndices) INK else 0xFF9AA1AB.toInt(), Paint.Align.RIGHT))
                    }
                    c.drawText(texts.value(id, d.kpiMean?.get(id)), colRight(shown.size), y + 8f, paint(7.5f, true, INK, Paint.Align.RIGHT))
                    y += 10.5f
                }
            }
            para(c, "* " + texts.s(Res.string.rp_stroke_in) + ". " + note, x, y + 4f, w, paint(7.5f, false, GRAY))
        }

        // ---- ploeg (fase 5a): oordeel per plaats, tijdlijn per haal
        if (crew != null) crewSection(ctx, crew, crewHighlight?.takeIf { it in crew.seats.indices }, crew.groups.indices.map { gi -> if (crew.groups[gi].hasMedian) crewReferences.getOrElse(gi) { nl.roeicoach.analysis.CrewReference.Stroke } else nl.roeicoach.analysis.CrewReference.Stroke })

        // ---- ergometer (stap F): na de techniek-secties, vóór de bijlagen; alleen bij een sessie met ergometer
        o.result.erg?.let { ergSection(ctx, it, ErgReport.build(it, texts), ergFrames) }

        // ---- bijlagen
        pg = ctx.next()
        pg.c.drawText(texts.s(Res.string.rp_ap_title), M, pg.y + 16f, paint(16f, true))
        pg.y += 24f
        pg.y = para(pg.c, texts.s(Res.string.rp_ap_intro), M, pg.y, bodyW, paint(9f, false, GRAY)) + 8f
        fun notes(title: String, list: List<SourceNote>) {
            ctx.ensure(40f)
            ctx.pg.c.drawText(title, M, ctx.pg.y + 11f, paint(11.5f, true, 0xFF2F80ED.toInt()))
            ctx.pg.y += 18f
            for (n in list) {
                val w0 = bodyW - 2 * PAD
                val head = n.ref + (if (n.title.isNotEmpty()) "  ·  " + n.title else "")
                val h = 12f + textH(n.text, w0, paint(8.5f)) + PAD
                ctx.ensure(h + 6f)
                val p = ctx.pg
                roundRect(p.c, M, p.y, bodyW, h, CARD_FILL, CARD_LINE)
                p.c.drawText(head, M + PAD, p.y + 12f, paint(9f, true))
                para(p.c, n.text, M + PAD, p.y + 17f, w0, paint(8.5f))
                p.y += h + 6f
            }
        }
        notes(texts.s(Res.string.rp_ap_a), model.figureSources)
        notes(texts.s(Res.string.rp_ap_b), model.conclusionSources)
        // C: halen
        run {
            ctx.ensure(60f)
            ctx.pg.c.drawText(texts.s(Res.string.rp_ap_c), M, ctx.pg.y + 11f, paint(11.5f, true, 0xFF2F80ED.toInt()))
            ctx.pg.y += 18f
            val w0 = bodyW - 2 * PAD
            val cx = floatArrayOf(0f, 26f, 62f, 104f, 196f, 288f)
            val rowH = 10.5f
            val noteH = model.strokeRows.sumOf { if (it.note.isEmpty()) 0.0 else 9.0 }.toFloat()
            val h = 12f + (model.strokeRows.size + 1) * rowH + noteH + textH(texts.s(Res.string.rp_c_note), w0, paint(7.5f)) + PAD
            ctx.ensure(h + 6f)
            val p = ctx.pg
            roundRect(p.c, M, p.y, bodyW, h, CARD_FILL, CARD_LINE)
            var y = p.y + 8f
            val x = M + PAD
            val hp = paint(7.5f, true, 0xFF4B5563.toInt())
            listOf("Haal", "In gem.", "Boot", "Detectie c/f", "Gecalibreerd c/f", "Keerpunten c/f/volgende").forEachIndexed { i, t -> p.c.drawText(t, x + cx[i], y + 8f, hp) }
            y += rowH + 2f
            for (r in model.strokeRows) {
                val rp = paint(7.5f)
                listOf("${r.number}", r.inMean, r.boat, r.detected, r.calibrated, r.turning).forEachIndexed { i, t -> p.c.drawText(t, x + cx[i], y + 8f, rp) }
                y += rowH
                if (r.note.isNotEmpty()) { p.c.drawText(r.note, x + 26f, y + 6f, paint(7f, false, GRAY)); y += 9f }
            }
            para(p.c, texts.s(Res.string.rp_c_note), x, y + 2f, w0, paint(7.5f, false, GRAY))
            p.y += h + 6f
        }
        notes(texts.s(Res.string.rp_ap_d), model.margins.mapIndexed { i, t -> SourceNote("D.${i + 1}", "", t) })
        notes(texts.s(Res.string.rp_ap_e), model.unitNotes.mapIndexed { i, t -> SourceNote("E.${i + 1}", "", t) })
        if (crew != null) notes("Ploeganalyse: methode en grenzen", listOf(
            SourceNote("F.1", "Methode", nl.roeicoach.gallery.CrewTexts.APPENDIX_METHOD),
            SourceNote("F.2", "Waarom geen stellige uitspraak over kleine vaste verschillen", nl.roeicoach.gallery.CrewTexts.APPENDIX_WHY),
            SourceNote("F.3", "Label", "Alle timing in dit rapport is " + nl.roeicoach.gallery.CrewTexts.LABEL + ". Per haal worden alleen \"binnen de meetmarge\" (< 50 ms) of \"mogelijk\" (>= 50 ms) gemeld. Een plaats die in een haal minder dan 90% gevolgd is krijgt voor die haal geen uitspraak."),
            SourceNote("F.4", "Lichaam-timing per segment", "Per haal en plaats worden start en piek van benen, rug en armen vergeleken met die van de slag, op de gemeenschappelijke tijdas (beide roeiers staan in dezelfde beelden, dus de detectievertraging valt weg). De benen van elke plaats zijn de heup t.o.v. de eigen bootreferentie. Per haal nooit een stellige uitspraak (stippen: grijs = binnen 50 ms); per sessie de mediaan over de betrouwbare halen met de marges (binnen 60 ms = binnen de meetmarge, daarboven \"mogelijk\"), minstens 5 halen, nooit stellig: er is voor een segmentpiek geen tweede schatter. Label: " + nl.roeicoach.gallery.CrewTexts.SEGMENT_LABEL + "."),
            SourceNote("F.5", "Referentie", "De referentie is de slag (\"de slag is de waarheid\") of het ploeggemiddelde: de mediaan van alle plaatsen per haal, de slag meegeteld. Daarmee is zichtbaar dat de slag afwijkt van de rest. De mediaan van twee plaatsen is geen \"rest\": het ploeggemiddelde bestaat vanaf drie plaatsen. Bij boordroeien geldt dat per groep: de slag van de groep is de achterste plaats van die groep en het ploeggemiddelde de mediaan binnen de groep."),
        ) + (if (crew.sweep) listOf(SourceNote("F.6", "Boordroeien", nl.roeicoach.gallery.CrewTexts.SWEEP_APPENDIX)) else emptyList()))
        ctx.pg.finish()

        file.outputStream().use { doc.writeTo(it) }
        doc.close()
    }

    private fun hlColor(k: Int, hl: Int?) = nl.roeicoach.gallery.CrewTexts.argbHl(k, hl)

    // ---------------------------------------------------------------- ergometer (stap F)

    private fun sevColor(s: nl.roeicoach.core.erg.ErgSeverity): Int = when (s) {
        nl.roeicoach.core.erg.ErgSeverity.WARN -> nl.roeicoach.ui.theme.Semantic.Warn.toArgb()
        nl.roeicoach.core.erg.ErgSeverity.NOTICE -> nl.roeicoach.ui.theme.Semantic.Caution.toArgb()
        nl.roeicoach.core.erg.ErgSeverity.INFO -> nl.roeicoach.ui.theme.Brand.Muted.toArgb()
    }

    /** Alle curves (dun) en het gemiddelde (dik) op één as, van 0 tot 100% van de drive; links de kracht in N. */
    private fun curveOverlay(c: Canvas, x: Float, y: Float, w: Float, h: Float, curves: List<List<Double>>) {
        if (curves.isEmpty()) return
        val left = 30f; val bottom = 12f
        val pw = w - left; val ph = h - bottom
        val mean = List(101) { i -> curves.sumOf { it[i] } / curves.size }
        val top = (curves.maxOf { it.max() } * 1.05).coerceAtLeast(1.0)
        fun px(i: Int) = x + left + pw * i / 100f
        fun py(v: Double) = y + ph - (v / top).toFloat() * ph
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CARD_LINE; strokeWidth = 0.6f }
        val txt = paint(7f, false, GRAY)
        for (k in 0..4) { val v = top * k / 4; c.drawLine(x + left, py(v), x + w, py(v), grid); c.drawText(String.format(Locale.US, "%.0f", v), x + left - 3f, py(v) + 2.5f, paint(7f, false, GRAY, Paint.Align.RIGHT)) }
        for (k in 0..4) c.drawText("${k * 25}%", px(k * 25), y + h - 2f, paint(7f, false, GRAY, if (k == 0) Paint.Align.LEFT else if (k == 4) Paint.Align.RIGHT else Paint.Align.CENTER))
        fun path(v: List<Double>) = android.graphics.Path().also { p -> v.forEachIndexed { i, f -> if (i == 0) p.moveTo(px(i), py(f)) else p.lineTo(px(i), py(f)) } }
        val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x552F80ED; style = Paint.Style.STROKE; strokeWidth = 0.7f }
        for (cv in curves) c.drawPath(path(cv), thin)
        c.drawPath(path(mean), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF12202E.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.8f })
        txt.textSize = 7f
    }

    /** Een uitgesneden beeld met wat nodig is om het skelet erin te tekenen: `cx`/`cy`/`cw` = de uitsnede in pixels van het volledige beeld (`fw` x `fh`). */
    private class Shot(val bmp: android.graphics.Bitmap?, val cx: Int, val cy: Int, val cw: Int, val fw: Int, val fh: Int)

    private const val SHOT_W = 360

    /** Haalt het beeld op, snijdt het uit rond de gevolgde roeier (zie [ErgReport.cropRect]) en schaalt het naar [SHOT_W] breed. */
    private fun makeShot(ctx: Ctx, frames: ErgFrameProvider?, m: ErgReportMoment): Shot {
        val src = frames?.frame(m.videoSec, 1280) ?: return Shot(null, 0, 0, 1, 1, 1)
        val r = ErgReport.cropRect(ctx.o.result, m.videoSec, src.width, src.height)
        val crop = android.graphics.Bitmap.createBitmap(src, r[0], r[1], r[2], r[3])
        val small = if (crop.width > SHOT_W) android.graphics.Bitmap.createScaledBitmap(crop, SHOT_W, (SHOT_W.toFloat() * crop.height / crop.width).toInt().coerceAtLeast(1), true) else crop
        if (small !== crop && crop !== src) crop.recycle()
        val rgb = small.copy(android.graphics.Bitmap.Config.RGB_565, false) ?: small
        if (rgb !== small) small.recycle()
        if (small !== src && rgb !== src) src.recycle()
        return Shot(rgb, r[0], r[1], r[2], src.width, src.height)
    }

    /** Hoogte van een beeld dat in een vak van `bw` x `bh` past (niet vervormd); zonder beeld een vlak van twee derde van het vak. */
    private fun frameH(bmp: android.graphics.Bitmap?, bw: Float, bh: Float) = if (bmp == null) bh * 0.6f else bmp.height * minOf(bw / bmp.width, bh / bmp.height)

    /** Tekent één uitgesneden beeld met het skelet erover en geeft de onderkant ervan terug. Zonder beeld een grijs vlak met een korte tekst. */
    private fun frameBox(ctx: Ctx, shot: Shot, m: ErgReportMoment, x: Float, y: Float, bw: Float, bh: Float): Float {
        val c = ctx.pg.c
        val bmp = shot.bmp
        if (bmp == null) {
            val fh = frameH(null, bw, bh)
            roundRect(c, x, y, bw, fh, 0xFFEEF0F3.toInt(), CARD_LINE, 4f)
            c.drawText(ctx.texts.s(Res.string.rp_erg_frame_failed), x + bw / 2, y + fh / 2 + 3f, paint(7f, false, GRAY, Paint.Align.CENTER))
            return y + fh
        }
        val sc = minOf(bw / bmp.width, bh / bmp.height)
        val fw = bmp.width * sc; val fh = bmp.height * sc
        c.drawBitmap(bmp, null, RectF(x, y, x + fw, y + fh), Paint(Paint.FILTER_BITMAP_FLAG))
        // skelet: tekenen op de schaal van het hele beeld en verschuiven, zodat alleen de uitsnede zichtbaar is
        val ds = fw / shot.cw
        val res = ctx.o.result
        c.save()
        c.clipRect(x, y, x + fw, y + fh)
        c.translate(x - shot.cx * ds, y - shot.cy * ds)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(c), Size(shot.fw * ds, shot.fh * ds)) { drawSkeleton(res, m.videoSec, nl.roeicoach.gallery.LegMode.Hybrid, null, false, false) }
        c.restore()
        bmp.recycle()
        return y + fh
    }

    private fun ergSection(ctx: Ctx, erg: nl.roeicoach.erg.ErgSessionData, m: ErgReportModel, frames: ErgFrameProvider?) {
        val texts = ctx.texts
        val bodyW = W - 2 * M
        var pg = ctx.next()
        pg.c.drawText(m.title, M, pg.y + 16f, paint(16f, true))
        pg.y += 26f
        // kop: apparaat, synchronisatie, kwaliteit, handmatige schuif
        run {
            val p = paint(8.5f)
            val all = m.headerLines + m.basis
            val h = all.sumOf { (textH(it, bodyW - 2 * PAD, p) + 1f).toDouble() }.toFloat()
            val (x, y0, w) = card(ctx, texts.s(Res.string.erg_panel_title), h)
            var y = y0
            for (l in all) y = para(ctx.pg.c, l, x, y, w, if (l === m.basis) paint(8f, false, GRAY) else p) + 1f
        }
        // krachtcurve: gemiddelde met band en alle curves over elkaar (PM5); anders vermogen en tempo per haal (FTMS)
        val mean = erg.combined?.meanCurve
        if (erg.sync.mode == nl.roeicoach.core.erg.ErgSyncMode.EXACT && mean != null) {
            val hint = texts.s(Res.string.erg_card_curve_hint, mean.count)
            val ov = texts.s(Res.string.rp_erg_overlay_hint, m.curves.size)
            val hw = bodyW - 2 * PAD
            val (x, y, w) = card(ctx, texts.s(Res.string.rp_erg_curves_title), 150f + 6f + textH(hint, hw, paint(8f)) + 8f + 120f + 4f + textH(ov, hw, paint(8f)))
            val curveTitle = texts.s(Res.string.erg_card_curve_title)
            ctx.pg.c.drawText(curveTitle, x, y + 8f, paint(8.5f, true))
            chart(ctx.pg.c, x, y + 14f, w - 12f, 136f, clip = false) { drawAngle(mean.band, null, null, st, "", "", "") }
            var yy = para(ctx.pg.c, hint, x, y + 154f, w, paint(8f, false, GRAY)) + 8f
            curveOverlay(ctx.pg.c, x, yy, w, 120f, m.curves)
            para(ctx.pg.c, ov, x, yy + 124f, w, paint(8f, false, GRAY))
        } else if (erg.rows.isNotEmpty()) {
            val powers = erg.rows.map { it.stroke.powerW?.toDouble() ?: 0.0 }
            val stats = erg.combined?.power?.let { texts.s(Res.string.erg_card_power_stats, String.format(Locale.US, "%.0f", it.mean), String.format(Locale.US, "%.0f", it.sd), it.n) } ?: ""
            val (x, y, w) = card(ctx, texts.s(Res.string.erg_card_power_title), 100f + 6f + textH(stats, bodyW - 2 * PAD, paint(8f)))
            val c = ctx.pg.c
            val mx = maxOf(powers.max(), 1.0).toFloat()
            val bw = w / powers.size
            val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x882F80ED.toInt() }
            c.drawLine(x, y + 100f, x + w, y + 100f, Paint().apply { color = CARD_LINE; strokeWidth = 0.6f })
            powers.forEachIndexed { i, v -> val bh = v.toFloat() / mx * 94f; c.drawRect(x + i * bw + bw * 0.1f, y + 100f - bh, x + (i + 1) * bw - bw * 0.1f, y + 100f, bar) }
            c.drawText(String.format(Locale.US, "%.0f W", mx), x, y + 7f, paint(7f, false, GRAY))
            para(c, stats, x, y + 104f, w, paint(8f, false, GRAY))
        }
        // tabel per haal, over meerdere pagina's als het moet; alleen de kolommen die het apparaat levert
        if (m.rows.isNotEmpty()) {
            val rowH = 11.5f
            val firstW = 64f
            val colW = minOf(54f, (bodyW - 2 * PAD - firstW) / (m.columns.size - 1).coerceAtLeast(1))
            var next = 0
            val noteH = m.tableNote?.let { textH(it, bodyW - 2 * PAD, paint(7.5f)) + 4f } ?: 0f
            while (next < m.rows.size) {
                val tail = 2 * rowH + noteH + 8f
                var room = ((BOTTOM - ctx.pg.y - PAD * 2 - 18f - rowH - 10f) / rowH).toInt()
                if (room < 8) { ctx.next(); room = ((BOTTOM - ctx.pg.y - PAD * 2 - 18f - rowH - 10f) / rowH).toInt() }
                val remaining = m.rows.size - next
                val takeAll = remaining * rowH + tail <= room * rowH
                val take = if (takeAll) remaining else room.coerceAtLeast(1)
                val last = next + take >= m.rows.size
                val (x, y0, _) = card(ctx, m.tableTitle, (take + 1) * rowH + 4f + if (last) 2 * rowH + 4f + noteH else 0f)
                val c = ctx.pg.c
                fun rowAt(r: Int, cells: List<String>, bold: Boolean, color: Int = INK) { cells.forEachIndexed { k, t -> if (k == 0) c.drawText(t, x, y0 + r * rowH + 8f, paint(7.5f, bold, color)) else c.drawText(t, x + firstW + k * colW - 2f, y0 + r * rowH + 8f, paint(7.5f, bold, color, Paint.Align.RIGHT)) } }
                rowAt(0, m.columns, true, GRAY)
                c.drawLine(x, y0 + rowH, x + bodyW - 2 * PAD, y0 + rowH, Paint().apply { color = CARD_LINE; strokeWidth = 0.6f })
                for (i in 0 until take) rowAt(i + 1, m.rows[next + i], false)
                if (last) {
                    val yb = y0 + (take + 1) * rowH + 3f
                    c.drawLine(x, yb, x + bodyW - 2 * PAD, yb, Paint().apply { color = CARD_LINE; strokeWidth = 0.6f })
                    fun statRow(k: Int, label: String, cells: List<String>?) {
                        c.drawText(label, x, yb + (k + 1) * rowH - 2f, paint(7.5f, true))
                        cells?.forEachIndexed { j, t -> if (j > 0) c.drawText(t, x + firstW + j * colW - 2f, yb + (k + 1) * rowH - 2f, paint(7.5f, true, INK, Paint.Align.RIGHT)) }
                    }
                    statRow(0, texts.s(Res.string.rp_erg_row_mean), m.meanRow)
                    statRow(1, texts.s(Res.string.rp_erg_row_sd), m.sdRow)
                    m.tableNote?.let { para(c, it, x, yb + 2 * rowH + 4f, bodyW - 2 * PAD, paint(7.5f, false, GRAY)) }
                }
                next += take
            }
        }
        // bevindingen met stilstaande beelden
        ctx.ensure(40f)
        ctx.pg.c.drawText(texts.s(Res.string.rp_erg_findings_title), M, ctx.pg.y + 11f, paint(11.5f, true, 0xFF2F80ED.toInt()))
        ctx.pg.y += 18f
        if (m.findings.isEmpty()) {
            ctx.pg.y = para(ctx.pg.c, texts.s(Res.string.erg_card_none), M, ctx.pg.y, bodyW, paint(8.5f, false, GRAY)) + 6f
            return
        }
        val framesOk = frames?.available == true
        val anyMoments = m.findings.any { it.moments.isNotEmpty() }
        if (anyMoments) {
            val hint = texts.s(if (framesOk) Res.string.rp_erg_frames_hint else Res.string.rp_erg_frames_missing)
            ctx.pg.y = para(ctx.pg.c, hint, M, ctx.pg.y, bodyW, paint(8f, false, GRAY)) + 4f
        }
        val tp = paint(9f)
        val textW = bodyW - 2 * PAD - 16f
        val gap = 8f
        val boxW = (bodyW - 2 * PAD - 2 * gap) / 3f
        val boxH = 125f
        val capP = paint(7f, false, GRAY)
        for (f in m.findings) {
            val showFrames = framesOk && f.moments.isNotEmpty()
            // de beelden eerst ophalen: dan is de hoogte van het blok bekend (een 16:9-beeld hoeft geen vak van 110 hoog)
            val bmps = if (showFrames) f.moments.map { mo -> makeShot(ctx, frames, mo) } else emptyList()
            val rowH = if (showFrames) bmps.maxOf { frameH(it.bmp, boxW, boxH) } else 0f
            val capH = if (showFrames) f.moments.maxOf { textH(it.caption, boxW, capP) } else 0f
            val h = PAD * 2 + textH(f.text, textW, tp) + if (showFrames) 6f + rowH + 3f + capH else 0f
            ctx.ensure(h)
            val pg2 = ctx.pg
            val c = pg2.c
            roundRect(c, M, pg2.y, bodyW, h, CARD_FILL, CARD_LINE)
            c.drawCircle(M + PAD + 4f, pg2.y + PAD + 5f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sevColor(f.severity) })
            var y = para(c, f.text, M + PAD + 16f, pg2.y + PAD, textW, tp)
            if (showFrames) {
                y += 6f
                f.moments.forEachIndexed { i, mo ->
                    val bx = M + PAD + i * (boxW + gap)
                    frameBox(ctx, bmps[i], mo, bx, y, boxW, boxH)
                    para(c, mo.caption, bx, y + rowH + 1f, boxW, capP)
                }
            }
            pg2.y += h + 6f
        }
    }

    /**
     * Ploegsectie (5c, 6.1): per groep roeiers (bij boordroeien: bakboord en stuurboord, elk met de eigen referentieplaats) kaart per plaats met tijdlijn (referentie slag van de groep of
     * ploeggemiddelde van de groep, uitgelichte plaats), lichaam-timing per segment, O-diagram en web per roeier. Een groep aan de afgekeerde kant: alleen heup en romp; de rest
     * "niet te beoordelen vanaf deze kant". `refs` = de gekozen referentie per groep.
     */
    private fun crewSection(ctx: Ctx, crew: nl.roeicoach.analysis.CrewResult, hl: Int?, refs: List<nl.roeicoach.analysis.CrewReference>) {
        val n = crew.seats.size
        val CT = nl.roeicoach.gallery.CrewTexts
        val sweep = crew.sweep
        val Stroke = nl.roeicoach.analysis.CrewReference.Stroke
        val CrewRef = nl.roeicoach.analysis.CrewReference.Crew
        val orange = nl.roeicoach.ui.theme.Semantic.Caution.toArgb()
        fun groupHeading(g: nl.roeicoach.analysis.CrewGroupResult) {
            if (!sweep) return
            ctx.ensure(34f)
            ctx.pg.c.drawText(CT.groupTitle(g, crew) + (if (g.far) " (" + CT.FAR_ONLY_BODY + ")" else ""), M, ctx.pg.y + 12f, paint(11f, true, if (g.far) orange else INK))
            ctx.pg.y += 18f
        }
        var pg = ctx.next()
        pg.c.drawText("Ploeganalyse", M, pg.y + 16f, paint(16f, true))
        pg.y += 22f
        pg.c.drawText(CT.LABEL, M, pg.y + 9f, paint(8.5f, false, GRAY))
        pg.y += 14f
        val w0 = W - 2 * M - 2 * PAD
        if (sweep) pg.y = para(pg.c, CT.GROUP_NOTE, M, pg.y, W - 2 * M, paint(8.5f)) + 4f
        if (hl != null) pg.y = para(pg.c, "Uitgelicht: plaats ${CT.title(crew, hl)} (volle kleur, dikke lijn; de andere plaatsen grijs en dun).", M, pg.y, W - 2 * M, paint(8.5f)) + 4f
        for ((gi, g) in crew.groups.withIndex()) {
            val ref = refs.getOrElse(gi) { Stroke }
            val ghl = hl?.takeIf { it in g.seats }
            groupHeading(g)
            if (g.far) { ctx.pg.y = para(ctx.pg.c, CT.FAR_NOTE, M, ctx.pg.y, W - 2 * M, paint(8f, false, GRAY)) + 4f }
            if (!g.comparable) { ctx.pg.y = para(ctx.pg.c, CT.title(crew, g.refSeat) + ": " + CT.NO_COMPARISON, M, ctx.pg.y, W - 2 * M, paint(9f)) + 6f; continue }
            if (sweep && !g.hasMedian) ctx.pg.y = para(ctx.pg.c, CT.MEDIAN_UNAVAILABLE, M, ctx.pg.y, W - 2 * M, paint(8f, false, GRAY)) + 2f
            ctx.pg.y = para(ctx.pg.c, CT.refExplain(ref, if (sweep) CT.seatNo(g.refSeat, n) else null), M, ctx.pg.y, W - 2 * M, paint(8.5f)) + 6f
            val seatsShown = if (ref == CrewRef) g.seats else g.seats.filter { it != g.refSeat }
            val refSeat = crew.seats[g.refSeat]
            for (k in seatsShown) {
                val tl = crew.timeline(ref, k) ?: continue
                val seat = crew.seats[k]
                val lines = listOf(
                    CT.eventLine("catch", tl.catchSummary, seat.armsBiased), CT.eventLine("finish", tl.finishSummary, seat.armsBiased), CT.consistencyLine(tl.catchSummary, tl.finishSummary), CT.coverageShort(seat.detectedFraction),
                ) + listOfNotNull(
                    if (seat.armsBiased) "Handvat-timing, plaatsing en uitdraai: " + CT.NOT_ASSESSABLE
                    else if (k != g.refSeat) CT.handleTimingLine(seat.placementMs, seat.extractionMs, refSeat.placementMs, refSeat.extractionMs) else null,
                ) + listOfNotNull(if (seat.armsBiased) CT.ARMS_BIAS_NOTE else null, if (seat.oar != nl.roeicoach.core.OarSide.None) "Riem: " + CT.oarLabel(seat.oar) else null)
                val textH = lines.sumOf { textH(it, w0, paint(9f)).toDouble() }.toFloat()
                val chartH = 70f
                val (x, y, w) = card(ctx, CT.title(crew, k) + (if (ref == CrewRef) " t.o.v. het ploeggemiddelde" else "") + ": " + CT.verdictLine(tl.verdict, seat.armsBiased), textH + chartH + 28f)
                var yy = y
                for (l in lines) { yy = para(ctx.pg.c, l, x, yy, w, paint(9f, false, if (ghl != null && ghl != k) GRAY else INK)); }
                drawCrewTimeline(ctx.pg.c, g.cycles, tl, k, ghl, ref, x, yy + 6f, w, chartH)
            }
            if (ref == Stroke && crew.isOutlier(g)) { ctx.ensure(20f); ctx.pg.c.drawText(CT.OUTLIER, M, ctx.pg.y + 12f, paint(10f, true, nl.roeicoach.ui.theme.Semantic.Warn.toArgb())); ctx.pg.y += 18f }
            if (ref == CrewRef && crew.deviatesFromMedian(g)) { ctx.ensure(20f); ctx.pg.c.drawText(CT.OUTLIER_MEDIAN, M, ctx.pg.y + 12f, paint(10f, true, nl.roeicoach.ui.theme.Semantic.Warn.toArgb())); ctx.pg.y += 18f }
        }

        // ---- lichaam-timing per segment
        pg = ctx.next()
        pg.c.drawText("Lichaam-timing per segment", M, pg.y + 14f, paint(14f, true))
        pg.y += 20f
        pg.y = para(pg.c, CT.SEGMENT_HINT + " " + CT.SEGMENT_LEGEND, M, pg.y, W - 2 * M, paint(8f, false, GRAY)) + 4f
        for (g in crew.groups) {
            val ghl = hl?.takeIf { it in g.seats }
            val others = g.seats.filter { it != g.refSeat }
            if (others.isEmpty()) continue
            groupHeading(g)
            if (g.far) { ctx.pg.y = para(ctx.pg.c, CT.NOT_ASSESSABLE, M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
            for (k in others) {
                val seat = crew.seats[k]
                val dimmed = ghl != null && ghl != k
                val colW = (w0 - 54f) / 4f
                val rowH = 12f
                val nOk = seat.segments.count { it != null }
                val noteLines = listOf("n = $nOk halen met een betrouwbare haal bij de referentie van de groep en de plaats")
                val noteH = noteLines.sumOf { textH(it, w0, paint(7.5f)).toDouble() }.toFloat()
                val dotsH = 84f
                val (x, y, w) = card(ctx, CT.title(crew, k) + (if (seat.oar != nl.roeicoach.core.OarSide.None) " (" + CT.oarLabel(seat.oar) + ")" else "") + ": " + CT.metricLabel(nl.roeicoach.analysis.SegMetric.DrivePeak) + " per haal", rowH * 4 + 6f + noteH + 8f + dotsH + 10f)
                val c = ctx.pg.c
                val hdr = paint(7.5f, true, GRAY)
                for ((i, m) in nl.roeicoach.analysis.SegMetric.entries.withIndex()) c.drawText(CT.metricLabel(m), x + 54f + colW * i, y + 8f, hdr)
                for ((r, sg) in nl.roeicoach.core.CREW_SEGMENTS.withIndex()) {
                    val yy = y + rowH * (r + 1)
                    c.drawText(CT.segName(sg), x, yy + 9f, paint(8.5f, false, if (dimmed) GRAY else INK))
                    for ((i, m) in nl.roeicoach.analysis.SegMetric.entries.withIndex()) {
                        val sum = seat.segmentSummaries[nl.roeicoach.analysis.CrewResult.segKey(m, sg)]
                        c.drawText(CT.segCell(sum, false), x + 54f + colW * i, yy + 9f, paint(9f, true, CT.segCellColor(sum).toArgb()))
                    }
                }
                var yy = y + rowH * 4 + 6f
                for (l in noteLines) yy = para(c, l, x, yy, w, paint(7.5f, false, GRAY))
                chart(c, x, yy + 8f, w, dotsH) { drawSegmentDotsPdf(g.cycles.size, seat, ghl) }
            }
        }

        // ---- O-diagram per roeier t.o.v. de slag van de groep
        pg = ctx.next()
        pg.c.drawText("O-diagram per roeier t.o.v. de slag" + if (sweep) " van de groep" else "", M, pg.y + 14f, paint(14f, true))
        pg.y += 20f
        pg.y = para(pg.c, "Het gemiddelde van de gekozen halen van elke plaats (elke plaats kiest zijn eigen beste halen volgens dezelfde regels) in de plaatskleur, over dat van de slag" + (if (sweep) " van de groep" else "") + " (grijs). Handvat, benen, rug en armen apart." + (if (hl != null) " Uitgelicht: plaats ${CT.title(crew, hl)}." else ""), M, pg.y, W - 2 * M, paint(8f, false, GRAY)) + 4f
        val labels = OdLabels(ctx.texts.s(Res.string.ov_o_catch), ctx.texts.s(Res.string.ov_o_drive), ctx.texts.s(Res.string.ov_o_finish), ctx.texts.s(Res.string.ov_o_recover), ctx.texts.speedUnit())
        val names = listOf("Handvat", "Benen", "Rug", "Armen")
        for (g in crew.groups) {
            val others = g.seats.filter { it != g.refSeat }
            groupHeading(g)
            if (g.far) { ctx.pg.y = para(ctx.pg.c, CT.NOT_ASSESSABLE, M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
            if (others.isEmpty()) {
                // een roeier aan de zichtbare kant: eigen O-diagram zonder vergelijking
                val od = crew.seats[g.refSeat].derived?.odiagram
                val cw = (w0 - 8f) / 2f
                val ch = 130f
                val (x, y, w) = card(ctx, CT.title(crew, g.refSeat) + " (" + CT.NO_COMPARISON + ")", if (od == null) 14f else 2 * (ch + 14f))
                if (od == null) { ctx.pg.c.drawText("Geen O-diagram: te weinig betrouwbare halen met een gemeten bootreferentie.", x, y + 10f, paint(9f)); continue }
                for (kind in 0..3) {
                    val cx = x + (kind % 2) * (cw + 8f)
                    val cy = y + (kind / 2) * (ch + 14f)
                    ctx.pg.c.drawText(names[kind], cx + 34f, cy + 8f, paint(8.5f, true))
                    val series = listOf(OdSeries(od, 1f, 1.5f, tint = nl.roeicoach.gallery.CrewTexts.color(g.refSeat), only = kind))
                    chart(ctx.pg.c, cx, cy + 10f, cw, ch) { drawODiagram(series, if (ctx.texts.meters) crew.seats[g.refSeat].derived?.torsoMeters ?: 1.0 else 1.0, labels, st) }
                }
                continue
            }
            val ref = crew.seats[g.refSeat]
            val odStroke = ref.derived?.odiagram
            for (k in others) {
                val od = crew.seats[k].derived?.odiagram
                val cw = (w0 - 8f) / 2f
                val ch = 130f
                val (x, y, w) = card(ctx, CT.title(crew, k) + " t.o.v. de slag" + (if (sweep) " van de groep" else "") + " (" + (crew.seats[k].derived?.averageIndices?.size ?: 0) + " halen, referentie " + (ref.derived?.averageIndices?.size ?: 0) + ")", if (od == null || odStroke == null) 14f else 2 * (ch + 14f))
                if (od == null || odStroke == null) { ctx.pg.c.drawText("Geen O-diagram: te weinig betrouwbare halen met een gemeten bootreferentie.", x, y + 10f, paint(9f)); continue }
                for (kind in 0..3) {
                    val cx = x + (kind % 2) * (cw + 8f)
                    val cy = y + (kind / 2) * (ch + 14f)
                    ctx.pg.c.drawText(names[kind], cx + 34f, cy + 8f, paint(8.5f, true))
                    val series = listOf(
                        OdSeries(odStroke, 0.9f, 0.8f, gray = true, tint = Color(0xFF8E96A0), only = kind),
                        OdSeries(od, 1f, if (hl == k) 2.0f else 1.3f, tint = if (hl == null || hl == k) nl.roeicoach.gallery.CrewTexts.color(k) else Color(0xFF9AA1AB), only = kind),
                    )
                    chart(ctx.pg.c, cx, cy + 10f, cw, ch) { drawODiagram(series, if (ctx.texts.meters) ref.derived?.torsoMeters ?: 1.0 else 1.0, labels, st) }
                }
            }
        }

        // ---- web per roeier
        pg = ctx.next()
        run {
            val texts = ctx.texts
            val axes = WEB_AXES.map { WebAxisLabel(texts.webLabel(it.id), it.better) }
            pg.c.drawText("Web per roeier t.o.v. de slag" + if (sweep) " van de groep" else "", M, pg.y + 14f, paint(14f, true))
            pg.y += 20f
            for (g in crew.groups) {
                val others = g.seats.filter { it != g.refSeat }
                groupHeading(g)
                if (g.far) { ctx.pg.y = para(ctx.pg.c, CT.NOT_ASSESSABLE, M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
                val refK = crew.seats[g.refSeat].derived?.kpiMean
                val solo = others.isEmpty()
                if (solo) { ctx.pg.y = para(ctx.pg.c, "Geen web: eén roeier aan deze kant, dus geen referentie om mee te vergelijken (" + CT.NO_COMPARISON + ").", M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
                val series = (if (solo) listOf(g.refSeat) else others).mapNotNull { k -> val m = crew.seats[k].derived?.kpiMean; if (refK == null || m == null) null else k to webValues(m, refK) }
                val (x, y0, w) = card(ctx, "Web" + if (sweep) ": " + CT.groupTitle(g, crew) else "", 20f + 420f + series.size * 14f + 20f)
                var y = para(ctx.pg.c, if (solo) "Eén roeier aan deze kant: de eigen waarden zijn 100% (de middelste ring); " + CT.NO_COMPARISON + "." else "Elke as is een kental als % van dezelfde waarde bij de slag" + (if (sweep) " van de groep" else "") + " (100% = de middelste ring); gemiddelde van de gekozen halen per plaats." + (if (hl != null) " Uitgelicht: plaats ${CT.title(crew, hl)}." else ""), x, y0, w, paint(8.5f, false, GRAY)) + 8f
                val ghl = hl?.takeIf { it in g.seats }
                if (series.isEmpty()) ctx.pg.c.drawText(texts.s(Res.string.ov_web_nodata), x, y + 10f, paint(10f))
                else {
                    val ws = series.sortedBy { if (it.first == ghl) 1 else 0 }.map { (k, v) -> WebSeries(v, nl.roeicoach.gallery.CrewTexts.seatColor(k, ghl), ghl == null || ghl == k, ghl == k) }
                    chart(ctx.pg.c, x, y, w, 410f) { drawWeb(ws, axes, st) }
                    y += 418f
                    for ((k, _) in series) {
                        ctx.pg.c.drawCircle(x + 5f, y + 5f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hlColor(k, ghl) })
                        ctx.pg.c.drawText(CT.title(crew, k), x + 14f, y + 8f, paint(9.5f)); y += 14f
                    }
                }
            }
        }
    }

    /** Stippen per haal voor benen, rug en armen (de piek in de drive), op het PDF-canvas. */
    private fun DrawScope.drawSegmentDotsPdf(cnt: Int, seat: nl.roeicoach.analysis.CrewSeatResult, hl: Int?) {
        if (cnt == 0) return
        val k = seat.index
        val labelW = 34f
        val w = size.width - labelW
        val rowH = size.height / 3f
        val range = 160.0
        val cw = w / cnt
        val col = nl.roeicoach.gallery.CrewTexts.seatColor(k, hl)
        for ((r, sg) in nl.roeicoach.core.CREW_SEGMENTS.withIndex()) {
            val y0 = rowH * r
            fun y(ms: Double) = (y0 + rowH / 2 - (ms.coerceIn(-range, range) / range) * (rowH / 2 - 2f)).toFloat()
            drawRect(Color(0x30808080), androidx.compose.ui.geometry.Offset(labelW, y(50.0)), Size(w, y(-50.0) - y(50.0)))
            drawLine(Color(0xFF9AA1AB), androidx.compose.ui.geometry.Offset(labelW, y(0.0)), androidx.compose.ui.geometry.Offset(size.width, y(0.0)), 0.8f)
            label(nl.roeicoach.gallery.CrewTexts.segName(sg), 0f, y0 + rowH / 2 + 3f, Color(0xFF6B7380), 8f)
            seat.segments.forEachIndexed { i, d ->
                val v = d?.drivePeak?.get(sg) ?: return@forEachIndexed
                val c = if (kotlin.math.abs(v) < nl.roeicoach.core.CREW_STROKE_MARGIN_MS) Color(0xFF7F8791) else col
                val p = androidx.compose.ui.geometry.Offset(labelW + cw * (i + 0.5f), y(v))
                drawCircle(c, 2.6f, p)
            }
        }
        label("±160 ms; boven = later dan de referentie", labelW + 2f, 7f, Color(0xFF6B7380), 6.5f)
    }

    /**
     * Tijdlijn op het PDF-canvas: vlak met de 0-lijn, band +-50 ms (grijs) en +-100 ms (lichter), per haal een volle punt (catch) en een ring (finish); de uitgelichte plaats groter.
     * Waarden buiten +-160 ms staan als driehoek aan de rand van het vlak. De bereiklabels en haalnummers staan in eigen stroken boven en onder het vlak (nooit onder de punten).
     */
    private fun drawCrewTimeline(c: Canvas, cycles: List<nl.roeicoach.core.Cycle>, tl: nl.roeicoach.analysis.SeatTimeline, k: Int, hl: Int?, ref: nl.roeicoach.analysis.CrewReference, x: Float, y: Float, w: Float, h: Float) {
        val range = 160.0
        val top = y + 10f
        val bottom = y + h
        val big = hl == k
        val r = if (big) 4.2f else 2.8f
        val mid = (top + bottom) / 2
        val half = (bottom - top) / 2
        fun yy(ms: Double) = (mid - (ms.coerceIn(-range, range) / range) * (half - r)).toFloat()
        val fill = Paint().apply { style = Paint.Style.FILL }
        c.drawRect(x, top, x + w, bottom, fill.apply { color = 0x0A808080 })
        c.drawRect(x, yy(100.0), x + w, yy(-100.0), fill.apply { color = 0x14808080 })
        c.drawRect(x, yy(50.0), x + w, yy(-50.0), fill.apply { color = 0x30808080 })
        c.drawLine(x, yy(0.0), x + w, yy(0.0), Paint().apply { color = 0xFF9AA1AB.toInt(); strokeWidth = 0.8f })
        val cnt = cycles.size
        val who = nl.roeicoach.gallery.CrewTexts.refLabel(ref)
        c.drawText("+160 ms: later dan $who", x + 2f, y + 7f, paint(6.5f, false, GRAY))
        c.drawText("-160 ms: eerder dan $who; driehoek aan de rand = buiten ±160 ms", x + 2f, bottom + 8f, paint(6.5f, false, GRAY))
        if (cnt == 0) return
        val col = hlColor(k, hl)
        val cw = w / cnt
        fun mark(cx: Float, ms: Double, filled: Boolean) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; if (filled) style = Paint.Style.FILL else { style = Paint.Style.STROKE; strokeWidth = if (big) 2f else 1.2f } }
            if (kotlin.math.abs(ms) <= range) { c.drawCircle(cx, yy(ms), r, p); return }
            val up = ms > 0
            val tip = if (up) top else bottom
            val base = if (up) top + 2 * r else bottom - 2 * r
            c.drawPath(android.graphics.Path().apply { moveTo(cx, tip); lineTo(cx - r, base); lineTo(cx + r, base); close() }, p)
        }
        for (i in 0 until cnt) {
            val cx = x + cw * (i + 0.5f)
            c.drawText("${i + 1}", cx - 3f, bottom + 17f, paint(6.5f, false, GRAY))
            tl.catchRows.getOrNull(i)?.let { st -> st.offsetMs?.takeIf { st.kind != nl.roeicoach.core.CrewKind.None }?.let { mark(cx - 3.5f, it, true) } }
            tl.finishRows.getOrNull(i)?.let { st -> st.offsetMs?.takeIf { st.kind != nl.roeicoach.core.CrewKind.None }?.let { mark(cx + 3.5f, it, false) } }
        }
    }

    private fun unitSuffixPdf(t: Texts, id: String): String {
        val u = t.unit(id)
        return if (u.isEmpty() || u == "%" || id in setOf("spm", "driveSec", "recoverSec")) "" else " ($u)"
    }
}
