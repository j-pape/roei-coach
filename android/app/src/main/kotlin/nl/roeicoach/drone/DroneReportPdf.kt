package nl.roeicoach.drone

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.drone.DronePrecheck
import nl.roeicoach.core.drone.OarSide
import nl.roeicoach.core.drone.PrecheckLevel
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/** The manual measurement from docs/fase-5b-drone.md (§3b): per clip the error |app - hand| in degrees relative to the image vertical. */
object DroneValidation {
    class Row(val clip: String, val n: Int, val median: Double, val p90: Double, val max: Double, val note: String)
    val ROWS = listOf(
        Row("06", 20, 3.1, 8.1, 11.9, "grote boot; voorcontrole ok"),
        Row("02", 16, 4.2, 16.2, 19.0, "voorcontrole ok"),
        Row("03", 19, 6.6, 16.7, 19.1, "voorcontrole ok"),
        Row("11", 12, 6.1, 12.7, 15.6, "klein beeld (21 px/m); voorcontrole ok"),
        Row("09", 19, 19.5, 30.7, 31.2, "app volgt de schaduw van de riem; voorcontrole zegt onzeker"),
    )
    const val AXIS_NOTE = "Rompas (app tegen hand, 18 beelden): mediane fout 1,7 graden, maximaal 3,9 graden."
    val WHY_APPROX = listOf(
        "Op geen enkele opname is het 90e percentiel van de fout 6 graden of minder (beste: 8,1 graden). Daarom staan alle hoeken met een benaderingsteken (≈).",
        "De mediane fout is 3 tot 7 graden op de opnames die de voorcontrole accepteert; in de recovery komen uitschieters tot ca. 20 graden voor.",
        "De handmeting is gedaan door één lezer op 7 tot 10 beelden per opname (de leesnauwkeurigheid is ca. 2 graden); er is geen onafhankelijke tweede meting.",
        "Alle geteste opnames zijn rustig roeien (15 tot 19 slagen per minuut); hogere slagfrequenties zijn niet gemeten.",
    )
}

/** PDF report of the drone analysis (top view, experimental): summary and appendix with method, manual measurement and explanation of the ≈ sign. */
object DroneReportPdf {
    private const val W = 595
    private const val H = 842
    private const val M = 40f

    private class Page(val doc: PdfDocument) {
        var page: PdfDocument.Page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, doc.pages.size + 1).create())
        var c: Canvas = page.canvas
        var y = M
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; color = Color.rgb(30, 30, 30) }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = Color.rgb(90, 90, 90) }
        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(11, 92, 173) }
        val h2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(20, 40, 70) }
        val th = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(20, 40, 70) }
        fun next() { doc.finishPage(page); page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, doc.pages.size + 1).create()); c = page.canvas; y = M }
        fun ensure(h: Float) { if (y + h > H - M) next() }
        fun text(s: String, p: Paint = body, indent: Float = 0f, gap: Float = 3f) {
            val maxW = W - 2 * M - indent
            for (para in s.split("\n")) {
                var line = ""
                for (word in para.split(" ")) {
                    val t = if (line.isEmpty()) word else "$line $word"
                    if (p.measureText(t) > maxW && line.isNotEmpty()) { ensure(p.textSize * 1.3f); c.drawText(line, M + indent, y + p.textSize, p); y += p.textSize * 1.3f; line = word } else line = t
                }
                ensure(p.textSize * 1.3f); c.drawText(line, M + indent, y + p.textSize, p); y += p.textSize * 1.3f
            }
            y += gap
        }
        fun row(cols: List<String>, widths: List<Float>, p: Paint = body) {
            ensure(p.textSize * 1.5f)
            var x = M
            cols.forEachIndexed { i, s -> c.drawText(s, x, y + p.textSize, p); x += widths[i] }
            y += p.textSize * 1.5f
        }
    }

    fun write(file: File, o: DroneOutcome) {
        val doc = PdfDocument()
        val res = o.result
        val p = Page(doc)
        nl.roeicoach.ui.theme.BrandMark.draw(p.c, W - M - 26f, p.y - 2f, 26f)
        p.text("Drone-rapport (bovenaanzicht, experimenteel)", p.h1, gap = 6f)
        p.text("${o.fileName}\nAnalyse van ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale("nl", "NL")).format(Date())} · app ${BuildConfig.VERSION_NAME} · ${res.times.size} beelden, ${String.format(Locale.US, "%.0f", res.fps)} fps · boot: skiff", p.small, gap = 8f)
        val ok = res.precheck.level == PrecheckLevel.OK
        p.text(if (ok) "Voorcontrole: in orde. De hoeken zijn een schatting (≈)." else "Voorcontrole: ONZEKER. Er worden geen hoeken getoond.", p.h2)
        if (!ok) {
            for (r in res.precheck.reasons) p.text("• $r", indent = 8f)
            p.text("Zo neem je een bruikbare dronevideo op:", p.h2)
            for (h in DronePrecheck.HELP_NL) p.text("• $h", indent = 8f)
        } else {
            p.text("Slagfrequentie: ${res.spm?.let { nl1(it) } ?: "onbekend"} slagen per minuut (tweede methode: ${res.spmAuto?.let { nl1(it) } ?: "-"}).")
            p.text("Catch, finish en boog per riem (gemiddeld over de halen)", p.h2)
            val widths = listOf(200f, 60f, 80f, 80f, 80f)
            p.row(listOf("Riem", "Halen", "Catch", "Finish", "Boog"), widths, p.th)
            for (r in oarRows(o)) p.row(listOf(r.label, r.strokes.toString(), angleText(r.catchDeg), angleText(r.finishDeg), angleText(r.arcDeg)), widths)
            p.text("Hoek: 0° = loodrecht op de boot, negatief = blad naar de boeg (catch), positief = naar achteren (finish); definitie van Kleshnev.", p.small, gap = 8f)
            p.text("Riemhoek over de tijd", p.h2)
            drawChart(p, o)
            p.text(DronePrecheck.HEADING_LABEL, p.h2)
            val h = res.heading
            p.text(if (h == null) "onbekend" else "spreiding ${nl1(h.sdDeg)}° · bereik ${nl1(h.p2pDeg)}° · maximale draaisnelheid ${nl1(h.maxRateDegS)}°/s. De drone vliegt mee met de boot: stuurbewegingen zijn niet zichtbaar.")
        }
        // appendix
        p.next()
        p.text("Bijlage: methode, validatie en waarom ≈", p.h1, gap = 8f)
        p.text("Methode", p.h2)
        p.text(
            "Er wordt geen pose-model gebruikt (dat werkt van bovenaf niet), maar klassieke beeldverwerking op grijswaarden: (1) de romp wordt gezocht als langste, heldere object bij de tik van de coach (lokaal contrast, componenten, hoofdas); " +
                "(2) de schaal (pixels per meter) en de dolposities worden per opname gekalibreerd op de lijnscore, na aftrek van vaste structuren (rigger, romp); (3) per dol wordt voor elke hoek van -80 tot +75 graden het lijncontrast langs de riem gemeten " +
                "en met Viterbi over de tijd gevolgd (maximaal 280 graden per seconde); (4) catch = meest naar voren, finish = meest naar achteren; SPM uit de catch-tot-catch-tijd, gecontroleerd met een tweede methode (autocorrelatie).",
        )
        p.text("Voorcontrole", p.h2)
        p.text(
            "Er wordt alleen een resultaat getoond als: schaal ≥ ${DronePrecheck.MIN_PX_PER_M} px/m, boot op ≥ ${(DronePrecheck.MIN_VALID_SHARE * 100).toInt()}% van de beelden gevonden, riemen op ≥ ${(DronePrecheck.MIN_COVERAGE * 100).toInt()}% gemeten, " +
                "≥ ${DronePrecheck.MIN_STROKES} halen, bak- en stuurboordhoek verschillen ≤ ${DronePrecheck.MAX_SYMMETRY_RMS_DEG.toInt()}° (RMS) en ≤ ${DronePrecheck.MAX_SYMMETRY_BIAS_DEG.toInt()}° systematisch, en de twee SPM-methoden verschillen ≤ ${DronePrecheck.MAX_SPM_DISAGREE} spm. " +
                "Ploegen worden niet geanalyseerd: ${DronePrecheck.CREW_TEXT}",
        )
        p.text("Handmeting (validatie)", p.h2)
        p.text("Per opname zijn 7 tot 10 beelden (catch, drive, finish, recovery) met de hand uitgemeten op uitsneden met een raster; fout = |app - hand| in graden t.o.v. de beeldverticaal.", p.small)
        val w = listOf(46f, 40f, 62f, 50f, 50f, 280f)
        p.row(listOf("Opname", "Riemen", "Mediaan", "P90", "Max", "Opmerking"), w, p.th)
        for (r in DroneValidation.ROWS) p.row(listOf(r.clip, r.n.toString(), "${nl1(r.median)}°", "${nl1(r.p90)}°", "${nl1(r.max)}°", r.note), w, p.body)
        p.text(DroneValidation.AXIS_NOTE, p.small, gap = 6f)
        p.text("Waarom ≈", p.h2)
        for (t in DroneValidation.WHY_APPROX) p.text("• $t", indent = 8f)
        p.text("Opnamehandleiding", p.h2)
        for (t in DronePrecheck.HELP_NL) p.text("• $t", indent = 8f)
        doc.finishPage(p.page)
        file.parentFile?.mkdirs()
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
    }

    private fun drawChart(p: Page, o: DroneOutcome) {
        val res = o.result
        val h = 150f
        p.ensure(h + 14f)
        val x0 = M + 26f
        val w = W - M - x0
        val y0 = p.y
        val grid = Paint().apply { color = Color.rgb(210, 210, 210); strokeWidth = 0.6f }
        for (a in listOf(-60, -30, 0, 30, 60)) {
            val yy = y0 + h * (0.5f - a / 180f)
            p.c.drawLine(x0, yy, W - M, yy, grid)
            p.c.drawText("$a", M, yy + 3f, p.small)
        }
        val n = res.times.size
        val step = max(1, n / 700)
        for (t in res.oars) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = if (t.side == OarSide.PORT) Color.rgb(224, 49, 49) else Color.rgb(28, 126, 214) }
            val path = Path()
            var pen = false
            var k = 0
            while (k < n) {
                val a = t.angleDeg[k]
                if (a.isNaN()) pen = false else {
                    val xx = x0 + w * k / (n - 1f)
                    val yy = y0 + h * (0.5f - (a / 180f).toFloat())
                    if (pen) path.lineTo(xx, yy) else { path.moveTo(xx, yy); pen = true }
                }
                k += step
            }
            p.c.drawPath(path, paint)
        }
        p.y = y0 + h + 4f
        p.text("rood = bakboord, blauw = stuurboord; tijd ${String.format(Locale.US, "%.0f", o.startSec)} tot ${String.format(Locale.US, "%.0f", o.startSec + (n - 1) / res.fps)} s", p.small, gap = 8f)
    }
}
