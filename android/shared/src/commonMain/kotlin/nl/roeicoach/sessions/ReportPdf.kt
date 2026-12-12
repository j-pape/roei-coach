package nl.roeicoach.sessions

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import nl.roeicoach.core.Verdict
import nl.roeicoach.core.formatFixed
import nl.roeicoach.pdf.PdfAlign
import nl.roeicoach.pdf.PdfDocumentWriter
import nl.roeicoach.pdf.PdfImage
import nl.roeicoach.pdf.PdfPage
import nl.roeicoach.pdf.PdfPaint
import nl.roeicoach.pdf.PdfPath
import nl.roeicoach.pdf.PdfStyle
import nl.roeicoach.pdf.drawBrandMark
import nl.roeicoach.shared.resources.*
import nl.roeicoach.ui.str
import nl.roeicoach.core.SequenceStatement
import nl.roeicoach.core.WEB_AXES
import nl.roeicoach.core.webValues
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.gallery.drawSkeleton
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
 * PDF report of a session (A4 portrait, multiple pages): key figures and conclusions in framed blocks with rounded corners, then rate and stroke list,
 * O diagram, web, metrics and stroke overview, and at the back the appendices with the source and justification of each key figure and each conclusion (A.n, B.n, C, D, E).
 * Uses the same drawing functions as the screen (`drawTempo`, `drawODiagram`, `drawWeb`) on the PDF canvas, always in light colours.
 */
class ReportPdf private constructor(private val writer: PdfDocumentWriter, private val appVersion: String) {
    companion object {
        private const val W = PdfDocumentWriter.PAGE_W
        private const val H = PdfDocumentWriter.PAGE_H
        private const val M = 36f
        private const val PAD = 12f
        private const val BOTTOM = H - 40f
        private val st = ChartStyle.light(1.15f)
        private const val INK = 0xFF12202E.toInt()
        private const val GRAY = 0xFF6B7280.toInt()
        private const val CARD_FILL = 0xFFF7F8FA.toInt()
        private const val CARD_LINE = 0xFFD8DCE2.toInt()
        private const val TILE_FILL = 0xFFFFFFFF.toInt()
        private const val SHOT_W = 360

        /**
         * Lays the report out on [writer] (the pages are started and finished here; the platform writes the document afterwards). `appVersion` is for the footer, `dateText` the long date and time of the session
         * in Dutch (the platform formats it: Android with `DateFormat`, iOS with `NSDateFormatter`).
         */
        fun write(
            writer: PdfDocumentWriter, o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts, appVersion: String, dateText: String,
            crew: nl.roeicoach.analysis.CrewResult? = null,
            /** Crew (5c): the highlighted seat (full colour, thick line; the rest grey and thin) and the reference of timeline and summary. */
            crewHighlight: Int? = null, crewReferences: List<nl.roeicoach.analysis.CrewReference> = emptyList(),
            /** Still frames for the ergometer section (only for a session with an ergometer); null = the video is not available. */
            ergFrames: ErgFrameProvider? = null,
        ) = ReportPdf(writer, appVersion).write(o, selected, ref, extras, texts, dateText, crew, crewHighlight, crewReferences, ergFrames)
    }

    private class Page(val c: PdfPage, val number: Int) {
        var y = M
    }

    private inner class Ctx(val texts: Texts, val o: OpenedSession) {
        var pg = Page(writer.startPage(1), 1)
        fun next(): Page { writer.finishPage(pg.c); pg = Page(writer.startPage(pg.number + 1), pg.number + 1); pageHeader(this); return pg }
        /** Makes sure `h` of space is left on the page; otherwise starts a new page. */
        fun ensure(h: Float) { if (pg.y + h > BOTTOM) next() }
        fun finish() = writer.finishPage(pg.c)
    }

    private fun paint(size: Float, bold: Boolean = false, color: Int = INK, align: PdfAlign = PdfAlign.Left) = PdfPaint(color, textSize = size, bold = bold, align = align)
    /** Fill with anti-aliasing (`Paint(ANTI_ALIAS_FLAG)`). */
    private fun fillAa(color: Int) = PdfPaint(color, PdfStyle.Fill)
    /** Fill without anti-aliasing (a plain `Paint()`). */
    private fun fillPlain(color: Int) = PdfPaint(color, PdfStyle.Fill, antiAlias = false)
    private fun strokeAa(color: Int, width: Float) = PdfPaint(color, PdfStyle.Stroke, width)
    private fun hairline(color: Int, width: Float) = PdfPaint(color, PdfStyle.Fill, width, antiAlias = false)

    private fun lines(text: String, width: Float, p: PdfPaint): List<String> {
        val out = ArrayList<String>()
        for (line in text.split("\n")) {
            var rest = line
            if (rest.isEmpty()) { out.add(""); continue }
            while (rest.isNotEmpty()) {
                val n = writer.breakText(rest, p, width).coerceAtLeast(1)
                var cut = n
                if (n < rest.length) { val sp = rest.lastIndexOf(' ', n); if (sp > 0) cut = sp }
                out.add(rest.substring(0, cut).trim())
                rest = rest.substring(cut).trim()
            }
        }
        return out
    }

    private fun textH(text: String, width: Float, p: PdfPaint) = lines(text, width, p).size * p.textSize * 1.3f

    /** Draws a paragraph with line wrapping; returns the new y. */
    private fun para(c: PdfPage, text: String, x: Float, y0: Float, width: Float, p: PdfPaint): Float {
        var y = y0
        for (l in lines(text, width, p)) { if (l.isNotEmpty()) c.text(l, x, y + p.textSize, p); y += p.textSize * 1.3f }
        return y
    }

    private fun chart(c: PdfPage, x: Float, y: Float, w: Float, h: Float, clip: Boolean = true, block: DrawScope.() -> Unit) = c.chart(x, y, w, h, clip, block)

    private fun roundRect(c: PdfPage, x: Float, y: Float, w: Float, h: Float, fill: Int, line: Int?, r: Float = 8f) {
        c.roundRect(x, y, x + w, y + h, r, r, fillAa(fill))
        if (line != null) c.roundRect(x, y, x + w, y + h, r, r, strokeAa(line, 0.8f))
    }

    /** Card with title; `contentH` is the height of the content. Returns (x, y, width) of the content and sets the page y below the card. */
    private fun card(ctx: Ctx, title: String, contentH: Float): Triple<Float, Float, Float> {
        val total = PAD + 16f + contentH + PAD
        ctx.ensure(total)
        val pg = ctx.pg
        val w = W - 2 * M
        roundRect(pg.c, M, pg.y, w, total, CARD_FILL, CARD_LINE)
        pg.c.text(title, M + PAD, pg.y + PAD + 11f, paint(11.5f, true))
        val top = pg.y + PAD + 18f
        pg.y += total + 10f
        return Triple(M + PAD, top, w - 2 * PAD)
    }

    private fun pageHeader(ctx: Ctx) {
        val pg = ctx.pg
        if (pg.number > 1) {
            pg.c.text(ctx.o.entity.displayName(), M, pg.y + 8f, paint(8f, false, GRAY))
            pg.c.text(ctx.texts.s(Res.string.rp_page, pg.number), W - M, pg.y + 8f, paint(8f, false, GRAY, PdfAlign.Right))
            pg.y += 22f
        }
        pg.c.text(ctx.texts.s(Res.string.rep_generated, appVersion), M, H - 20f, paint(7.5f, false, 0xFF9AA1AB.toInt()))
    }

    private fun verdictInt(v: Verdict?) = when (v) { Verdict.Good -> nl.roeicoach.ui.theme.Semantic.OkText.toArgb(); Verdict.Bad -> nl.roeicoach.ui.theme.Semantic.Warn.toArgb(); else -> 0xFF9AA1AB.toInt() }

    private fun write(
        o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts, dateText: String, crew: nl.roeicoach.analysis.CrewResult?,
        crewHighlight: Int?, crewReferences: List<nl.roeicoach.analysis.CrewReference>, ergFrames: ErgFrameProvider?,
    ) {
        val ctx = Ctx(texts, o)
        val d = o.derived
        val e = o.entity
        val sel = selected?.takeIf { it in d.strokes.indices }
        val model = buildReport(o, sel, ref, texts)
        val bodyW = W - 2 * M

        // ---- 1: title, key figures, conclusions
        pageHeader(ctx)
        var pg = ctx.pg
        drawBrandMark(pg.c, W - M - 26f, pg.y - 2f, 26f)
        pg.c.text(texts.s(Res.string.rep_title), M, pg.y + 20f, paint(22f, true, 0xFF0B5CAD.toInt()))
        pg.y += 30f
        pg.c.text(e.displayName(), M, pg.y + 13f, paint(13f, true))
        pg.y += 19f
        pg.c.text("$dateText  ·  " + texts.s(Res.string.rep_video, e.videoName), M, pg.y + 9f, paint(9f, false, GRAY))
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
                val label = f.label.let { l -> if (writer.measureText(l, paint(7.5f)) > tileW - 12f) l.substring(0, writer.breakText(l, paint(7.5f), tileW - 18f)) + "…" else l }
                pg.c.text(label, tx + 8f, ty + 12f, paint(7.5f, false, GRAY))
                if (f.parts != null) {
                    var px = tx + 8f
                    for ((v, col) in f.parts) {
                        val pp = paint(17f, true, col.toArgb())
                        pg.c.text(v, px, ty + 33f, pp); px += writer.measureText(v, pp) + 9f
                    }
                    pg.c.text("%", px - 4f, ty + 33f, paint(8f, false, GRAY))
                } else {
                    val vp = paint(19f, true)
                    pg.c.text(f.value, tx + 8f, ty + 34f, vp)
                    if (f.unit.isNotEmpty()) pg.c.text(f.unit, tx + 8f + writer.measureText(f.value, vp) + 3f, ty + 34f, paint(8f, false, GRAY))
                }
                if (f.delta != null && ref != null) pg.c.text(f.delta + " " + texts.s(Res.string.rp_delta_ref, ref.label), tx + 8f, ty + 47f, paint(7f, false, verdictInt(f.deltaVerdict)))
                else pg.c.text(f.ref, tx + tileW - 6f, ty + 12f, paint(6.5f, false, 0xFF9AA1AB.toInt(), PdfAlign.Right))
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
                pg.c.circle(x + 4f, y + 6.5f, 3.2f, fillAa(col))
                y = para(pg.c, texts2[i], x + 14f, y, innerW, pc) + 5f
            }
        }
        pg.c.text(texts.s(Res.string.ov_indicative_note), M, minOf(pg.y + 8f, BOTTOM + 14f), paint(7.5f, false, GRAY))

        // ---- 2: rate, strokes and sequence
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
                pc.circle(x + 5f, y + 6f, 3.6f, fillAa(if (inMean) 0xFFFF8A00.toInt() else if (s.eligible) 0xFFB8BEC8.toInt() else 0xFFE5E7EB.toInt()))
                pc.text("${s.index + 1}", x + 14f, y + 9f, paint(8.5f, true))
                pc.text(texts.s(Res.string.rpc_stroke_spm, texts.num(s.spm, 1)), x + 34f, y + 9f, paint(8.5f))
                val note = model.strokeRows[i].let { r -> if (inMean) texts.s(Res.string.rp_stroke_in) else if (s.eligible) texts.s(Res.string.rp_stroke_eligible) else r.note }
                val np = paint(8f, false, if (inMean) INK else GRAY)
                val shown = if (writer.measureText(note, np) > w - 100f) note.substring(0, writer.breakText(note, np, w - 110f)) + "…" else note
                pc.text(shown, x + 90f, y + 9f, np)
            }
            pc.text((if (d.selection.auto) texts.s(Res.string.rp_strokes_auto, nl.roeicoach.core.BEST_STROKE_COUNT) else texts.s(Res.string.rp_strokes_manual)), x, y0 + d.strokes.size * rowH + 10f, paint(7.5f, false, GRAY))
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

        // ---- 3: O diagram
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
            if (series.isEmpty()) ctx.pg.c.text(texts.s(Res.string.ov_web_nodata), x, y + 12f, paint(10f))
            else chart(ctx.pg.c, x, y, w, chartH) { drawODiagram(series, if (texts.meters) d.torsoMeters else 1.0, labels, st) }
            y += chartH + 6f
            var lx = x
            for ((label, col) in listOf(texts.s(Res.string.ov_o_handle) to st.handle, texts.groupLabel("legs") to SEG_LEGS, texts.groupLabel("trunk") to SEG_TRUNK, texts.groupLabel("arms") to SEG_ARMS, texts.s(Res.string.seg_rest) to SEG_REST)) {
                ctx.pg.c.rect(lx, y + 2f, lx + 14f, y + 6f, fillPlain(col.toArgb()))
                ctx.pg.c.text(label, lx + 18f, y + 8f, paint(9f)); lx += 90f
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
                    ctx.pg.c.circle(x + 5f, y + 5f, 4f, fillAa(s.color.toArgb()))
                    ctx.pg.c.text(s.label, x + 14f, y + 8f, paint(9.5f)); y += 14f
                }
                ctx.pg.c.text(texts.s(Res.string.ov_web_ref) + ": " + web.refLabel, x, y + 9f, paint(9.5f, true))
            } else ctx.pg.c.text(texts.s(Res.string.ov_web_nodata), x, y + 10f, paint(10f))
        }

        // ---- 5: metrics
        pg = ctx.next()
        run {
            val rows = buildCompare(o, sel, ref)
            val groupsH = KPI_GROUPS.sumOf { (_, ids) -> 14 + ids.size * 11.5 + 3 }.toFloat()
            val noteH = textH(texts.s(Res.string.ov_kpi_note), bodyW - 2 * PAD, paint(7.5f)) + textH(texts.s(Res.string.ov_indicative_note), bodyW - 2 * PAD, paint(7.5f)) + 8f
            val (x, y0, w) = card(ctx, texts.s(Res.string.ov_kpi_title), if (rows == null) 14f else 16f + groupsH + noteH)
            val c = ctx.pg.c
            if (rows == null) c.text(texts.s(Res.string.ov_web_nodata), x, y0 + 10f, paint(10f))
            else {
                var y = y0
                val byId = rows.associateBy { it.id }
                val cx = floatArrayOf(x + w - 200f, x + w - 135f, x + w - 70f, x + w - 14f)
                c.text(if (sel != null) texts.s(Res.string.ov_kpi_you_stroke, sel + 1) else texts.s(Res.string.ov_kpi_you_mean), cx[0] + 56f, y + 9f, paint(8.5f, true, 0xFF4B5563.toInt(), PdfAlign.Right))
                c.text(texts.s(Res.string.ov_kpi_ref), cx[1] + 56f, y + 9f, paint(8.5f, true, 0xFF4B5563.toInt(), PdfAlign.Right))
                c.text(texts.s(Res.string.ov_kpi_diff), cx[2] + 50f, y + 9f, paint(8.5f, true, 0xFF4B5563.toInt(), PdfAlign.Right))
                y += 16f
                for ((g, ids) in KPI_GROUPS) {
                    c.text(texts.groupLabel(g), x, y + 9f, paint(9f, true, 0xFF2F80ED.toInt())); y += 14f
                    for (id in ids) {
                        val r = byId.getValue(id)
                        c.text(texts.kpiLabel(id) + unitSuffixPdf(texts, id), x, y + 8f, paint(8.5f))
                        c.text(texts.value(id, r.value), cx[0] + 56f, y + 8f, paint(8.5f, true, INK, PdfAlign.Right))
                        c.text(texts.value(id, r.ref), cx[1] + 56f, y + 8f, paint(8.5f, false, INK, PdfAlign.Right))
                        c.text(r.diffPct?.let { (if (it > 0) "+" else "") + formatFixed(it, 0) + "%" } ?: "—", cx[2] + 50f, y + 8f, paint(8.5f, false, INK, PdfAlign.Right))
                        c.circle(cx[3] + 2f, y + 5.5f, 3.6f, fillAa(verdictInt(r.verdict)))
                        y += 11.5f
                    }
                    y += 3f
                }
                y = para(c, texts.s(Res.string.ov_kpi_note), x, y + 2f, w, paint(7.5f, false, GRAY))
                para(c, texts.s(Res.string.ov_indicative_note), x, y, w, paint(7.5f, false, GRAY))
            }
        }

        // ---- 6: stroke overview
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
            shown.forEachIndexed { i, s -> c.text(if (s.index in d.averageIndices) "${s.index + 1}*" else if (s.reliable) "${s.index + 1}" else "(${s.index + 1})", colRight(i), y + 9f, paint(8f, true, 0xFF4B5563.toInt(), PdfAlign.Right)) }
            c.text(texts.s(Res.string.ov_laps_total), colRight(shown.size), y + 9f, paint(8f, true, INK, PdfAlign.Right))
            y += 14f
            for ((g, ids) in KPI_GROUPS) {
                c.text(texts.groupLabel(g), x, y + 9f, paint(8.5f, true, 0xFF2F80ED.toInt())); y += 11f
                for (id in ids) {
                    c.text(texts.kpiLabel(id) + unitSuffixPdf(texts, id), x, y + 8f, paint(7.5f))
                    shown.forEachIndexed { i, s ->
                        c.text(texts.value(id, s.kpi?.takeIf { it.valid }?.kpis?.get(id)), colRight(i), y + 8f, paint(7.5f, false, if (s.index in d.averageIndices) INK else 0xFF9AA1AB.toInt(), PdfAlign.Right))
                    }
                    c.text(texts.value(id, d.kpiMean?.get(id)), colRight(shown.size), y + 8f, paint(7.5f, true, INK, PdfAlign.Right))
                    y += 10.5f
                }
            }
            para(c, "* " + texts.s(Res.string.rp_stroke_in) + ". " + note, x, y + 4f, w, paint(7.5f, false, GRAY))
        }

        // ---- crew (phase 5a): verdict per seat, timeline per stroke
        if (crew != null) crewSection(ctx, crew, crewHighlight?.takeIf { it in crew.seats.indices }, crew.groups.indices.map { gi -> if (crew.groups[gi].hasMedian) crewReferences.getOrElse(gi) { nl.roeicoach.analysis.CrewReference.Stroke } else nl.roeicoach.analysis.CrewReference.Stroke })

        // ---- ergometer (step F): after the technique sections, before the appendices; only for a session with an ergometer
        o.result.erg?.let { ergSection(ctx, it, ErgReport.build(it, texts), ergFrames) }

        // ---- appendices
        pg = ctx.next()
        pg.c.text(texts.s(Res.string.rp_ap_title), M, pg.y + 16f, paint(16f, true))
        pg.y += 24f
        pg.y = para(pg.c, texts.s(Res.string.rp_ap_intro), M, pg.y, bodyW, paint(9f, false, GRAY)) + 8f
        fun notes(title: String, list: List<SourceNote>) {
            ctx.ensure(40f)
            ctx.pg.c.text(title, M, ctx.pg.y + 11f, paint(11.5f, true, 0xFF2F80ED.toInt()))
            ctx.pg.y += 18f
            for (n in list) {
                val w0 = bodyW - 2 * PAD
                val head = n.ref + (if (n.title.isNotEmpty()) "  ·  " + n.title else "")
                val h = 12f + textH(n.text, w0, paint(8.5f)) + PAD
                ctx.ensure(h + 6f)
                val p = ctx.pg
                roundRect(p.c, M, p.y, bodyW, h, CARD_FILL, CARD_LINE)
                p.c.text(head, M + PAD, p.y + 12f, paint(9f, true))
                para(p.c, n.text, M + PAD, p.y + 17f, w0, paint(8.5f))
                p.y += h + 6f
            }
        }
        notes(texts.s(Res.string.rp_ap_a), model.figureSources)
        notes(texts.s(Res.string.rp_ap_b), model.conclusionSources)
        // C: strokes
        run {
            ctx.ensure(60f)
            ctx.pg.c.text(texts.s(Res.string.rp_ap_c), M, ctx.pg.y + 11f, paint(11.5f, true, 0xFF2F80ED.toInt()))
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
            listOf(texts.s(Res.string.rpc_col_stroke), texts.s(Res.string.rpc_col_in_mean), texts.s(Res.string.rpc_col_boat), texts.s(Res.string.rpc_col_detected), texts.s(Res.string.rpc_col_calibrated), texts.s(Res.string.rpc_col_turning)).forEachIndexed { i, t -> p.c.text(t, x + cx[i], y + 8f, hp) }
            y += rowH + 2f
            for (r in model.strokeRows) {
                val rp = paint(7.5f)
                listOf("${r.number}", r.inMean, r.boat, r.detected, r.calibrated, r.turning).forEachIndexed { i, t -> p.c.text(t, x + cx[i], y + 8f, rp) }
                y += rowH
                if (r.note.isNotEmpty()) { p.c.text(r.note, x + 26f, y + 6f, paint(7f, false, GRAY)); y += 9f }
            }
            para(p.c, texts.s(Res.string.rp_c_note), x, y + 2f, w0, paint(7.5f, false, GRAY))
            p.y += h + 6f
        }
        notes(texts.s(Res.string.rp_ap_d), model.margins.mapIndexed { i, t -> SourceNote("D.${i + 1}", "", t) })
        notes(texts.s(Res.string.rp_ap_e), model.unitNotes.mapIndexed { i, t -> SourceNote("E.${i + 1}", "", t) })
        if (crew != null) notes(texts.s(Res.string.rpc_ap_f), listOf(
            SourceNote("F.1", texts.s(Res.string.rpc_f1_title), nl.roeicoach.gallery.CrewTexts.APPENDIX_METHOD),
            SourceNote("F.2", texts.s(Res.string.rpc_f2_title), nl.roeicoach.gallery.CrewTexts.APPENDIX_WHY),
            SourceNote("F.3", texts.s(Res.string.rpc_f3_title), texts.s(Res.string.rpc_f3_body, nl.roeicoach.gallery.CrewTexts.LABEL)),
            SourceNote("F.4", texts.s(Res.string.rpc_f4_title), texts.s(Res.string.rpc_f4_body, nl.roeicoach.gallery.CrewTexts.SEGMENT_LABEL)),
            SourceNote("F.5", texts.s(Res.string.rpc_f5_title), texts.s(Res.string.rpc_f5_body)),
        ) + (if (crew.sweep) listOf(SourceNote("F.6", texts.s(Res.string.rpc_f6_title), nl.roeicoach.gallery.CrewTexts.SWEEP_APPENDIX)) else emptyList()))
        ctx.finish()
    }

    private fun hlColor(k: Int, hl: Int?) = nl.roeicoach.gallery.CrewTexts.argbHl(k, hl)

    // ---------------------------------------------------------------- ergometer (step F)

    private fun sevColor(s: nl.roeicoach.core.erg.ErgSeverity): Int = when (s) {
        nl.roeicoach.core.erg.ErgSeverity.WARN -> nl.roeicoach.ui.theme.Semantic.Warn.toArgb()
        nl.roeicoach.core.erg.ErgSeverity.NOTICE -> nl.roeicoach.ui.theme.Semantic.Caution.toArgb()
        nl.roeicoach.core.erg.ErgSeverity.INFO -> nl.roeicoach.ui.theme.Brand.Muted.toArgb()
    }

    /** All curves (thin) and the average (thick) on one axis, from 0 to 100% of the drive; force in N on the left. */
    private fun curveOverlay(c: PdfPage, x: Float, y: Float, w: Float, h: Float, curves: List<List<Double>>) {
        if (curves.isEmpty()) return
        val left = 30f; val bottom = 12f
        val pw = w - left; val ph = h - bottom
        val mean = List(101) { i -> curves.sumOf { it[i] } / curves.size }
        val top = (curves.maxOf { it.max() } * 1.05).coerceAtLeast(1.0)
        fun px(i: Int) = x + left + pw * i / 100f
        fun py(v: Double) = y + ph - (v / top).toFloat() * ph
        val grid = PdfPaint(CARD_LINE, PdfStyle.Fill, 0.6f)
        for (k in 0..4) { val v = top * k / 4; c.line(x + left, py(v), x + w, py(v), grid); c.text(formatFixed(v, 0), x + left - 3f, py(v) + 2.5f, paint(7f, false, GRAY, PdfAlign.Right)) }
        for (k in 0..4) c.text("${k * 25}%", px(k * 25), y + h - 2f, paint(7f, false, GRAY, if (k == 0) PdfAlign.Left else if (k == 4) PdfAlign.Right else PdfAlign.Center))
        fun path(v: List<Double>) = PdfPath().also { p -> v.forEachIndexed { i, f -> if (i == 0) p.moveTo(px(i), py(f)) else p.lineTo(px(i), py(f)) } }
        val thin = strokeAa(0x552F80ED, 0.7f)
        for (cv in curves) c.path(path(cv), thin)
        c.path(path(mean), strokeAa(0xFF12202E.toInt(), 1.8f))
    }

    /** A cropped frame with what is needed to draw the skeleton in it: `cx`/`cy`/`cw` = the crop in pixels of the full frame (`fw` x `fh`). */
    private class Shot(val img: PdfImage?, val cx: Int, val cy: Int, val cw: Int, val fw: Int, val fh: Int)

    /** Fetches the frame, crops it around the tracked rower (see [ErgReport.cropRect]) and scales it to [SHOT_W] wide. */
    private fun makeShot(ctx: Ctx, frames: ErgFrameProvider?, m: ErgReportMoment): Shot {
        val src = frames?.frame(m.videoSec, 1280) ?: return Shot(null, 0, 0, 1, 1, 1)
        val r = ErgReport.cropRect(ctx.o.result, m.videoSec, src.width, src.height)
        val fw = src.width
        val fh = src.height
        // cropping, scaling and (on Android) the 16-bit colour of the small image are done by the platform image; it releases the full frame
        return Shot(src.cropScaled(r[0], r[1], r[2], r[3], SHOT_W), r[0], r[1], r[2], fw, fh)
    }

    /** Height of a frame that fits in a box of `bw` x `bh` (not distorted); without a frame, an area of two thirds of the box. */
    private fun frameH(bmp: PdfImage?, bw: Float, bh: Float) = if (bmp == null) bh * 0.6f else bmp.height * minOf(bw / bmp.width, bh / bmp.height)

    /** Draws one cropped frame with the skeleton over it and returns its bottom edge. Without a frame, a grey area with a short text. */
    private fun frameBox(ctx: Ctx, shot: Shot, m: ErgReportMoment, x: Float, y: Float, bw: Float, bh: Float): Float {
        val c = ctx.pg.c
        val bmp = shot.img
        if (bmp == null) {
            val fh = frameH(null, bw, bh)
            roundRect(c, x, y, bw, fh, 0xFFEEF0F3.toInt(), CARD_LINE, 4f)
            c.text(ctx.texts.s(Res.string.rp_erg_frame_failed), x + bw / 2, y + fh / 2 + 3f, paint(7f, false, GRAY, PdfAlign.Center))
            return y + fh
        }
        val sc = minOf(bw / bmp.width, bh / bmp.height)
        val fw = bmp.width * sc; val fh = bmp.height * sc
        // skeleton: draw at the scale of the whole frame and shift, so only the crop is visible
        val ds = fw / shot.cw
        val res = ctx.o.result
        c.photo(bmp, x, y, fw, fh, x - shot.cx * ds, y - shot.cy * ds, shot.fw * ds, shot.fh * ds) { drawSkeleton(res, m.videoSec, nl.roeicoach.gallery.LegMode.Hybrid, null, false, false) }
        return y + fh
    }

    private fun ergSection(ctx: Ctx, erg: nl.roeicoach.erg.ErgSessionData, m: ErgReportModel, frames: ErgFrameProvider?) {
        val texts = ctx.texts
        val bodyW = W - 2 * M
        var pg = ctx.next()
        pg.c.text(m.title, M, pg.y + 16f, paint(16f, true))
        pg.y += 26f
        // header: device, synchronisation, quality, manual slider
        run {
            val p = paint(8.5f)
            val all = m.headerLines + m.basis
            val h = all.sumOf { (textH(it, bodyW - 2 * PAD, p) + 1f).toDouble() }.toFloat()
            val (x, y0, w) = card(ctx, texts.s(Res.string.erg_panel_title), h)
            var y = y0
            for (l in all) y = para(ctx.pg.c, l, x, y, w, if (l === m.basis) paint(8f, false, GRAY) else p) + 1f
        }
        // force curve: average with band and all curves overlaid (PM5); otherwise power and rate per stroke (FTMS)
        val mean = erg.combined?.meanCurve
        if (erg.sync.mode == nl.roeicoach.core.erg.ErgSyncMode.EXACT && mean != null) {
            val hint = texts.s(Res.string.erg_card_curve_hint, mean.count)
            val ov = texts.s(Res.string.rp_erg_overlay_hint, m.curves.size)
            val hw = bodyW - 2 * PAD
            val (x, y, w) = card(ctx, texts.s(Res.string.rp_erg_curves_title), 150f + 6f + textH(hint, hw, paint(8f)) + 8f + 120f + 4f + textH(ov, hw, paint(8f)))
            val curveTitle = texts.s(Res.string.erg_card_curve_title)
            ctx.pg.c.text(curveTitle, x, y + 8f, paint(8.5f, true))
            chart(ctx.pg.c, x, y + 14f, w - 12f, 136f, clip = false) { drawAngle(mean.band, null, null, st, "", "", "") }
            var yy = para(ctx.pg.c, hint, x, y + 154f, w, paint(8f, false, GRAY)) + 8f
            curveOverlay(ctx.pg.c, x, yy, w, 120f, m.curves)
            para(ctx.pg.c, ov, x, yy + 124f, w, paint(8f, false, GRAY))
        } else if (erg.rows.isNotEmpty()) {
            val powers = erg.rows.map { it.stroke.powerW?.toDouble() ?: 0.0 }
            val stats = erg.combined?.power?.let { texts.s(Res.string.erg_card_power_stats, formatFixed(it.mean, 0), formatFixed(it.sd, 0), it.n) } ?: ""
            val (x, y, w) = card(ctx, texts.s(Res.string.erg_card_power_title), 100f + 6f + textH(stats, bodyW - 2 * PAD, paint(8f)))
            val c = ctx.pg.c
            val mx = maxOf(powers.max(), 1.0).toFloat()
            val bw = w / powers.size
            val bar = fillAa(0x882F80ED.toInt())
            c.line(x, y + 100f, x + w, y + 100f, hairline(CARD_LINE, 0.6f))
            powers.forEachIndexed { i, v -> val bh = v.toFloat() / mx * 94f; c.rect(x + i * bw + bw * 0.1f, y + 100f - bh, x + (i + 1) * bw - bw * 0.1f, y + 100f, bar) }
            c.text(formatFixed(mx.toDouble(), 0) + " W", x, y + 7f, paint(7f, false, GRAY))
            para(c, stats, x, y + 104f, w, paint(8f, false, GRAY))
        }
        // table per stroke, across multiple pages if needed; only the columns the device provides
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
                fun rowAt(r: Int, cells: List<String>, bold: Boolean, color: Int = INK) { cells.forEachIndexed { k, t -> if (k == 0) c.text(t, x, y0 + r * rowH + 8f, paint(7.5f, bold, color)) else c.text(t, x + firstW + k * colW - 2f, y0 + r * rowH + 8f, paint(7.5f, bold, color, PdfAlign.Right)) } }
                rowAt(0, m.columns, true, GRAY)
                c.line(x, y0 + rowH, x + bodyW - 2 * PAD, y0 + rowH, hairline(CARD_LINE, 0.6f))
                for (i in 0 until take) rowAt(i + 1, m.rows[next + i], false)
                if (last) {
                    val yb = y0 + (take + 1) * rowH + 3f
                    c.line(x, yb, x + bodyW - 2 * PAD, yb, hairline(CARD_LINE, 0.6f))
                    fun statRow(k: Int, label: String, cells: List<String>?) {
                        c.text(label, x, yb + (k + 1) * rowH - 2f, paint(7.5f, true))
                        cells?.forEachIndexed { j, t -> if (j > 0) c.text(t, x + firstW + j * colW - 2f, yb + (k + 1) * rowH - 2f, paint(7.5f, true, INK, PdfAlign.Right)) }
                    }
                    statRow(0, texts.s(Res.string.rp_erg_row_mean), m.meanRow)
                    statRow(1, texts.s(Res.string.rp_erg_row_sd), m.sdRow)
                    m.tableNote?.let { para(c, it, x, yb + 2 * rowH + 4f, bodyW - 2 * PAD, paint(7.5f, false, GRAY)) }
                }
                next += take
            }
        }
        // findings with still frames
        ctx.ensure(40f)
        ctx.pg.c.text(texts.s(Res.string.rp_erg_findings_title), M, ctx.pg.y + 11f, paint(11.5f, true, 0xFF2F80ED.toInt()))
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
            // fetch the frames first: then the height of the block is known (a 16:9 frame does not need a box 110 high)
            val bmps = if (showFrames) f.moments.map { mo -> makeShot(ctx, frames, mo) } else emptyList()
            val rowH = if (showFrames) bmps.maxOf { frameH(it.img, boxW, boxH) } else 0f
            val capH = if (showFrames) f.moments.maxOf { textH(it.caption, boxW, capP) } else 0f
            val h = PAD * 2 + textH(f.text, textW, tp) + if (showFrames) 6f + rowH + 3f + capH else 0f
            ctx.ensure(h)
            val pg2 = ctx.pg
            val c = pg2.c
            roundRect(c, M, pg2.y, bodyW, h, CARD_FILL, CARD_LINE)
            c.circle(M + PAD + 4f, pg2.y + PAD + 5f, 4f, fillAa(sevColor(f.severity)))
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
     * Crew section (5c, 6.1): per group of rowers (for sweep rowing: port and starboard, each with its own reference seat) a card per seat with timeline (reference stroke of the group or
     * crew average of the group, highlighted seat), body timing per segment, O diagram and web per rower. A group on the far side: only hip and trunk; the rest
     * "niet te beoordelen vanaf deze kant". `refs` = the chosen reference per group.
     */
    private fun crewSection(ctx: Ctx, crew: nl.roeicoach.analysis.CrewResult, hl: Int?, refs: List<nl.roeicoach.analysis.CrewReference>) {
        val n = crew.seats.size
        val texts = ctx.texts
        val CT = nl.roeicoach.gallery.CrewTexts
        val sweep = crew.sweep
        val Stroke = nl.roeicoach.analysis.CrewReference.Stroke
        val CrewRef = nl.roeicoach.analysis.CrewReference.Crew
        val orange = nl.roeicoach.ui.theme.Semantic.Caution.toArgb()
        fun groupHeading(g: nl.roeicoach.analysis.CrewGroupResult) {
            if (!sweep) return
            ctx.ensure(34f)
            ctx.pg.c.text(CT.groupTitle(g, crew) + (if (g.far) " (" + CT.FAR_ONLY_BODY + ")" else ""), M, ctx.pg.y + 12f, paint(11f, true, if (g.far) orange else INK))
            ctx.pg.y += 18f
        }
        var pg = ctx.next()
        pg.c.text(texts.s(Res.string.rpc_crew_title), M, pg.y + 16f, paint(16f, true))
        pg.y += 22f
        pg.c.text(CT.LABEL, M, pg.y + 9f, paint(8.5f, false, GRAY))
        pg.y += 14f
        val w0 = W - 2 * M - 2 * PAD
        if (sweep) pg.y = para(pg.c, CT.GROUP_NOTE, M, pg.y, W - 2 * M, paint(8.5f)) + 4f
        if (hl != null) pg.y = para(pg.c, texts.s(Res.string.rpc_highlight_note, CT.title(crew, hl)), M, pg.y, W - 2 * M, paint(8.5f)) + 4f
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
                    if (seat.armsBiased) texts.s(Res.string.rpc_handle_not_assessable, CT.NOT_ASSESSABLE)
                    else if (k != g.refSeat) CT.handleTimingLine(seat.placementMs, seat.extractionMs, refSeat.placementMs, refSeat.extractionMs) else null,
                ) + listOfNotNull(if (seat.armsBiased) CT.ARMS_BIAS_NOTE else null, if (seat.oar != nl.roeicoach.core.OarSide.None) texts.s(Res.string.rpc_oar, CT.oarLabel(seat.oar)) else null)
                val textH = lines.sumOf { textH(it, w0, paint(9f)).toDouble() }.toFloat()
                val chartH = 70f
                val (x, y, w) = card(ctx, if (ref == CrewRef) texts.s(Res.string.rpc_seat_vs_crew, CT.title(crew, k), CT.verdictLine(tl.verdict, seat.armsBiased)) else texts.s(Res.string.rpc_seat_verdict, CT.title(crew, k), CT.verdictLine(tl.verdict, seat.armsBiased)), textH + chartH + 28f)
                var yy = y
                for (l in lines) { yy = para(ctx.pg.c, l, x, yy, w, paint(9f, false, if (ghl != null && ghl != k) GRAY else INK)); }
                drawCrewTimeline(ctx.pg.c, g.cycles, tl, k, ghl, ref, x, yy + 6f, w, chartH)
            }
            if (ref == Stroke && crew.isOutlier(g)) { ctx.ensure(20f); ctx.pg.c.text(CT.OUTLIER, M, ctx.pg.y + 12f, paint(10f, true, nl.roeicoach.ui.theme.Semantic.Warn.toArgb())); ctx.pg.y += 18f }
            if (ref == CrewRef && crew.deviatesFromMedian(g)) { ctx.ensure(20f); ctx.pg.c.text(CT.OUTLIER_MEDIAN, M, ctx.pg.y + 12f, paint(10f, true, nl.roeicoach.ui.theme.Semantic.Warn.toArgb())); ctx.pg.y += 18f }
        }

        // ---- body timing per segment
        pg = ctx.next()
        pg.c.text(texts.s(Res.string.rpc_seg_title), M, pg.y + 14f, paint(14f, true))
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
                val noteLines = listOf(texts.s(Res.string.rpc_seg_n, nOk))
                val noteH = noteLines.sumOf { textH(it, w0, paint(7.5f)).toDouble() }.toFloat()
                val dotsH = 84f
                val (x, y, w) = card(ctx, CT.title(crew, k) + (if (seat.oar != nl.roeicoach.core.OarSide.None) " (" + CT.oarLabel(seat.oar) + ")" else "") + texts.s(Res.string.rpc_peak_per_stroke, CT.metricLabel(nl.roeicoach.analysis.SegMetric.DrivePeak)), rowH * 4 + 6f + noteH + 8f + dotsH + 10f)
                val c = ctx.pg.c
                val hdr = paint(7.5f, true, GRAY)
                for ((i, m) in nl.roeicoach.analysis.SegMetric.entries.withIndex()) c.text(CT.metricLabel(m), x + 54f + colW * i, y + 8f, hdr)
                for ((r, sg) in nl.roeicoach.core.CREW_SEGMENTS.withIndex()) {
                    val yy = y + rowH * (r + 1)
                    c.text(CT.segName(sg), x, yy + 9f, paint(8.5f, false, if (dimmed) GRAY else INK))
                    for ((i, m) in nl.roeicoach.analysis.SegMetric.entries.withIndex()) {
                        val sum = seat.segmentSummaries[nl.roeicoach.analysis.CrewResult.segKey(m, sg)]
                        c.text(CT.segCell(sum, false), x + 54f + colW * i, yy + 9f, paint(9f, true, CT.segCellColor(sum).toArgb()))
                    }
                }
                var yy = y + rowH * 4 + 6f
                for (l in noteLines) yy = para(c, l, x, yy, w, paint(7.5f, false, GRAY))
                chart(c, x, yy + 8f, w, dotsH) { drawSegmentDotsPdf(g.cycles.size, seat, ghl) }
            }
        }

        // ---- O diagram per rower relative to the stroke of the group
        pg = ctx.next()
        pg.c.text(texts.s(if (sweep) Res.string.rpc_od_title_group else Res.string.rpc_od_title), M, pg.y + 14f, paint(14f, true))
        pg.y += 20f
        pg.y = para(pg.c, texts.s(if (sweep) Res.string.rpc_od_hint_group else Res.string.rpc_od_hint) + (if (hl != null) " " + texts.s(Res.string.rpc_highlighted, CT.title(crew, hl)) else ""), M, pg.y, W - 2 * M, paint(8f, false, GRAY)) + 4f
        val labels = OdLabels(ctx.texts.s(Res.string.ov_o_catch), ctx.texts.s(Res.string.ov_o_drive), ctx.texts.s(Res.string.ov_o_finish), ctx.texts.s(Res.string.ov_o_recover), ctx.texts.speedUnit())
        val names = listOf(texts.s(Res.string.rpc_name_handle), CT.segName(nl.roeicoach.core.SegmentName.Legs), CT.segName(nl.roeicoach.core.SegmentName.Trunk), CT.segName(nl.roeicoach.core.SegmentName.Arms))
        for (g in crew.groups) {
            val others = g.seats.filter { it != g.refSeat }
            groupHeading(g)
            if (g.far) { ctx.pg.y = para(ctx.pg.c, CT.NOT_ASSESSABLE, M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
            if (others.isEmpty()) {
                // a rower on the visible side: own O diagram without comparison
                val od = crew.seats[g.refSeat].derived?.odiagram
                val cw = (w0 - 8f) / 2f
                val ch = 130f
                val (x, y, w) = card(ctx, CT.title(crew, g.refSeat) + " (" + CT.NO_COMPARISON + ")", if (od == null) 14f else 2 * (ch + 14f))
                if (od == null) { ctx.pg.c.text(texts.s(Res.string.rpc_no_od), x, y + 10f, paint(9f)); continue }
                for (kind in 0..3) {
                    val cx = x + (kind % 2) * (cw + 8f)
                    val cy = y + (kind / 2) * (ch + 14f)
                    ctx.pg.c.text(names[kind], cx + 34f, cy + 8f, paint(8.5f, true))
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
                val (x, y, w) = card(ctx, texts.s(if (sweep) Res.string.rpc_od_vs_stroke_group else Res.string.rpc_od_vs_stroke, CT.title(crew, k), crew.seats[k].derived?.averageIndices?.size ?: 0, ref.derived?.averageIndices?.size ?: 0), if (od == null || odStroke == null) 14f else 2 * (ch + 14f))
                if (od == null || odStroke == null) { ctx.pg.c.text(texts.s(Res.string.rpc_no_od), x, y + 10f, paint(9f)); continue }
                for (kind in 0..3) {
                    val cx = x + (kind % 2) * (cw + 8f)
                    val cy = y + (kind / 2) * (ch + 14f)
                    ctx.pg.c.text(names[kind], cx + 34f, cy + 8f, paint(8.5f, true))
                    val series = listOf(
                        OdSeries(odStroke, 0.9f, 0.8f, gray = true, tint = Color(0xFF8E96A0), only = kind),
                        OdSeries(od, 1f, if (hl == k) 2.0f else 1.3f, tint = if (hl == null || hl == k) nl.roeicoach.gallery.CrewTexts.color(k) else Color(0xFF9AA1AB), only = kind),
                    )
                    chart(ctx.pg.c, cx, cy + 10f, cw, ch) { drawODiagram(series, if (ctx.texts.meters) ref.derived?.torsoMeters ?: 1.0 else 1.0, labels, st) }
                }
            }
        }

        // ---- web per rower
        pg = ctx.next()
        run {
            val texts = ctx.texts
            val axes = WEB_AXES.map { WebAxisLabel(texts.webLabel(it.id), it.better) }
            pg.c.text(texts.s(if (sweep) Res.string.rpc_web_title_group else Res.string.rpc_web_title), M, pg.y + 14f, paint(14f, true))
            pg.y += 20f
            for (g in crew.groups) {
                val others = g.seats.filter { it != g.refSeat }
                groupHeading(g)
                if (g.far) { ctx.pg.y = para(ctx.pg.c, CT.NOT_ASSESSABLE, M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
                val refK = crew.seats[g.refSeat].derived?.kpiMean
                val solo = others.isEmpty()
                if (solo) { ctx.pg.y = para(ctx.pg.c, texts.s(Res.string.rpc_no_web, CT.NO_COMPARISON), M, ctx.pg.y, W - 2 * M, paint(9f, false, GRAY)) + 6f; continue }
                val series = (if (solo) listOf(g.refSeat) else others).mapNotNull { k -> val m = crew.seats[k].derived?.kpiMean; if (refK == null || m == null) null else k to webValues(m, refK) }
                val (x, y0, w) = card(ctx, texts.s(Res.string.rpc_web_word) + if (sweep) ": " + CT.groupTitle(g, crew) else "", 20f + 420f + series.size * 14f + 20f)
                var y = para(ctx.pg.c, if (solo) texts.s(Res.string.rpc_web_solo, CT.NO_COMPARISON) else texts.s(if (sweep) Res.string.rpc_web_hint_group else Res.string.rpc_web_hint) + (if (hl != null) " " + texts.s(Res.string.rpc_highlighted, CT.title(crew, hl)) else ""), x, y0, w, paint(8.5f, false, GRAY)) + 8f
                val ghl = hl?.takeIf { it in g.seats }
                if (series.isEmpty()) ctx.pg.c.text(texts.s(Res.string.ov_web_nodata), x, y + 10f, paint(10f))
                else {
                    val ws = series.sortedBy { if (it.first == ghl) 1 else 0 }.map { (k, v) -> WebSeries(v, nl.roeicoach.gallery.CrewTexts.seatColor(k, ghl), ghl == null || ghl == k, ghl == k) }
                    chart(ctx.pg.c, x, y, w, 410f) { drawWeb(ws, axes, st) }
                    y += 418f
                    for ((k, _) in series) {
                        ctx.pg.c.circle(x + 5f, y + 5f, 4f, fillAa(hlColor(k, ghl)))
                        ctx.pg.c.text(CT.title(crew, k), x + 14f, y + 8f, paint(9.5f)); y += 14f
                    }
                }
            }
        }
    }

    /** Dots per stroke for legs, back and arms (the peak in the drive), on the PDF canvas. */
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
        label(str(Res.string.rpc_dots_range), labelW + 2f, 7f, Color(0xFF6B7380), 6.5f)
    }

    /**
     * Timeline on the PDF canvas: area with the 0 line, band +-50 ms (grey) and +-100 ms (lighter), per stroke a filled dot (catch) and a ring (finish); the highlighted seat larger.
     * Values outside +-160 ms are shown as a triangle at the edge of the area. The range labels and stroke numbers are in their own strips above and below the area (never under the dots).
     */
    private fun drawCrewTimeline(c: PdfPage, cycles: List<nl.roeicoach.core.Cycle>, tl: nl.roeicoach.analysis.SeatTimeline, k: Int, hl: Int?, ref: nl.roeicoach.analysis.CrewReference, x: Float, y: Float, w: Float, h: Float) {
        val range = 160.0
        val top = y + 10f
        val bottom = y + h
        val big = hl == k
        val r = if (big) 4.2f else 2.8f
        val mid = (top + bottom) / 2
        val half = (bottom - top) / 2
        fun yy(ms: Double) = (mid - (ms.coerceIn(-range, range) / range) * (half - r)).toFloat()
        c.rect(x, top, x + w, bottom, fillPlain(0x0A808080))
        c.rect(x, yy(100.0), x + w, yy(-100.0), fillPlain(0x14808080))
        c.rect(x, yy(50.0), x + w, yy(-50.0), fillPlain(0x30808080))
        c.line(x, yy(0.0), x + w, yy(0.0), hairline(0xFF9AA1AB.toInt(), 0.8f))
        val cnt = cycles.size
        val who = nl.roeicoach.gallery.CrewTexts.refLabel(ref)
        c.text(str(Res.string.rpc_tl_later, who), x + 2f, y + 7f, paint(6.5f, false, GRAY))
        c.text(str(Res.string.rpc_tl_earlier, who), x + 2f, bottom + 8f, paint(6.5f, false, GRAY))
        if (cnt == 0) return
        val col = hlColor(k, hl)
        val cw = w / cnt
        fun mark(cx: Float, ms: Double, filled: Boolean) {
            val p = if (filled) fillAa(col) else strokeAa(col, if (big) 2f else 1.2f)
            if (kotlin.math.abs(ms) <= range) { c.circle(cx, yy(ms), r, p); return }
            val up = ms > 0
            val tip = if (up) top else bottom
            val base = if (up) top + 2 * r else bottom - 2 * r
            c.path(PdfPath().apply { moveTo(cx, tip); lineTo(cx - r, base); lineTo(cx + r, base); close() }, p)
        }
        for (i in 0 until cnt) {
            val cx = x + cw * (i + 0.5f)
            c.text("${i + 1}", cx - 3f, bottom + 17f, paint(6.5f, false, GRAY))
            tl.catchRows.getOrNull(i)?.let { st -> st.offsetMs?.takeIf { st.kind != nl.roeicoach.core.CrewKind.None }?.let { mark(cx - 3.5f, it, true) } }
            tl.finishRows.getOrNull(i)?.let { st -> st.offsetMs?.takeIf { st.kind != nl.roeicoach.core.CrewKind.None }?.let { mark(cx + 3.5f, it, false) } }
        }
    }

    private fun unitSuffixPdf(t: Texts, id: String): String {
        val u = t.unit(id)
        return if (u.isEmpty() || u == "%" || id in setOf("spm", "driveSec", "recoverSec")) "" else " ($u)"
    }
}
