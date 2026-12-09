package nl.roeicoach.sessions

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import nl.roeicoach.core.erg.ErgSeverity
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.core.erg.SyncQuality
import nl.roeicoach.erg.ErgFindingTexts
import nl.roeicoach.erg.ErgSessionData
import kotlin.math.roundToInt
import kotlin.math.sqrt
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_card_title
import nl.roeicoach.shared.resources.erg_demo_label
import nl.roeicoach.shared.resources.erg_q_fair
import nl.roeicoach.shared.resources.erg_q_good
import nl.roeicoach.shared.resources.erg_q_poor
import nl.roeicoach.shared.resources.erg_sync_detail
import nl.roeicoach.shared.resources.erg_sync_detail_stroke
import nl.roeicoach.shared.resources.erg_sync_spread
import nl.roeicoach.shared.resources.rp_erg_basis
import nl.roeicoach.shared.resources.rp_erg_cap_curve
import nl.roeicoach.shared.resources.rp_erg_cap_curve_tag
import nl.roeicoach.shared.resources.rp_erg_cap_power
import nl.roeicoach.shared.resources.rp_erg_cap_typical
import nl.roeicoach.shared.resources.rp_erg_cap_worst
import nl.roeicoach.shared.resources.rp_erg_col_avg
import nl.roeicoach.shared.resources.rp_erg_col_drag
import nl.roeicoach.shared.resources.rp_erg_col_drive
import nl.roeicoach.shared.resources.rp_erg_col_hr
import nl.roeicoach.shared.resources.rp_erg_col_len
import nl.roeicoach.shared.resources.rp_erg_col_n
import nl.roeicoach.shared.resources.rp_erg_col_peak
import nl.roeicoach.shared.resources.rp_erg_col_rec
import nl.roeicoach.shared.resources.rp_erg_col_split
import nl.roeicoach.shared.resources.rp_erg_col_spm
import nl.roeicoach.shared.resources.rp_erg_col_w
import nl.roeicoach.shared.resources.rp_erg_col_work
import nl.roeicoach.shared.resources.rp_erg_firmware
import nl.roeicoach.shared.resources.rp_erg_manual
import nl.roeicoach.shared.resources.rp_erg_quality
import nl.roeicoach.shared.resources.rp_erg_sync_exact
import nl.roeicoach.shared.resources.rp_erg_sync_stroke
import nl.roeicoach.shared.resources.rp_erg_table_cap
import nl.roeicoach.shared.resources.rp_erg_table_title

/**
 * Levert stilstaande beelden uit de video voor het rapport. `ReportPdf` kent geen Context; de tests gebruiken een nep-aanbieder.
 * `available` = false: de video is niet te openen (het rapport zegt dan "beelden niet beschikbaar: video niet gevonden"). `frame` geeft null als één beeld niet te halen is.
 */
interface ErgFrameProvider {
    val available: Boolean
    /** Het beeld op videotijd `videoSec` (dichtstbijzijnd), zo geschaald dat de langste zijde hooguit `maxPx` is; al rechtop gedraaid. */
    fun frame(videoSec: Double, maxPx: Int): Bitmap?
    fun close() {}
}

/** [ErgFrameProvider] met `MediaMetadataRetriever` (OPTION_CLOSEST). Geen internet, alleen de video van de sessie. */
class MediaFrameProvider(context: android.content.Context, uri: String) : ErgFrameProvider {
    private val mmr: MediaMetadataRetriever? = try {
        MediaMetadataRetriever().also { r -> try { r.setDataSource(context, Uri.parse(uri)); if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION) == null) throw IllegalStateException("geen video") } catch (e: Throwable) { r.release(); throw e } }
    } catch (_: Throwable) { null }
    override val available: Boolean get() = mmr != null
    override fun frame(videoSec: Double, maxPx: Int): Bitmap? = try {
        val r = mmr ?: return null
        val b = r.getFrameAtTime((videoSec.coerceAtLeast(0.0) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
        val s = maxPx.toFloat() / maxOf(b.width, b.height)
        if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true).also { if (it !== b) b.recycle() }
    } catch (_: Throwable) { null }
    override fun close() { try { mmr?.release() } catch (_: Throwable) {} }
}

/** Een stilstaand beeld bij een bevinding: `videoSec` (met de handmatige schuif verrekend, dus de tijd in de video), het onderschrift en de haal (index in de erg-halen, of null). */
class ErgReportMoment(val videoSec: Double, val caption: String, val ergIndex: Int?)

class ErgReportFinding(val text: String, val severity: ErgSeverity, val moments: List<ErgReportMoment>)

/**
 * Alles wat de erg-sectie van het rapport toont, als platte tekst (zodat een test kan nagaan dat scherm en rapport hetzelfde zeggen). De bevindingen komen uit
 * [ErgFindingTexts] (dezelfde teksten als op het scherm), de kolommen alleen als het apparaat ze levert.
 */
class ErgReportModel(
    val title: String,
    val headerLines: List<String>,
    val basis: String,
    val tableTitle: String,
    val columns: List<String>,
    val rows: List<List<String>>,
    val meanRow: List<String>?,
    val sdRow: List<String>?,
    val tableNote: String?,
    val findings: List<ErgReportFinding>,
    /** De krachtcurves (genormeerd, 101 punten) voor de overlay; leeg zonder curves. */
    val curves: List<List<Double>>,
    val hasCurves: Boolean,
)

object ErgReport {
    /** Meer rijen dan dit in de tabel zijn te veel voor het rapport: de rest staat in de ruwe data. */
    const val MAX_ROWS = 150
    const val MAX_MOMENTS = 3
    const val MAX_OVERLAY = 60

    private fun fmt(x: Double?, d: Int): String = if (x == null) "" else String.format(java.util.Locale.US, "%.${d}f", x).replace('.', ',')
    private fun pace(sec: Double): String { val t = (sec * 10).roundToInt(); return "%d:%02d".format(t / 600, t / 10 % 60) }

    private class Col(val label: String, val dec: Int, val isPace: Boolean, val get: (nl.roeicoach.core.erg.ErgStroke) -> Double?) {
        fun text(x: Double) = if (isPace) pace(x) else fmt(x, dec)
        fun sdText(x: Double) = if (isPace) fmt(x, 1) + " s" else fmt(x, dec)
    }

    /** Uitsnede (pixels op een beeld van `w` x `h`) rond het gevolgde skelet op videotijd `t`: `scale` x de skeletbox, beeldverhouding `aspect` (breed/hoog), binnen het beeld. Zonder skelet: het hele beeld. */
    fun cropRect(res: nl.roeicoach.analysis.AnalysisResult, t: Double, w: Int, h: Int, scale: Double = 1.6, aspect: Double = 4.0 / 3.0): IntArray {
        val full = intArrayOf(0, 0, w, h)
        val i = nl.roeicoach.video.FrameRaster.frameIndexAt(res.times, t)
        if (i < 0 || t < res.times[0] - 0.1 || t > res.times.last() + 0.2) return full
        val pts = res.frames.getOrNull(i)?.persons?.firstOrNull()?.smoothed?.filter { it.v >= 0.5 } ?: return full
        if (pts.size < 3) return full
        val x0 = pts.minOf { it.x } * w; val x1 = pts.maxOf { it.x } * w
        val y0 = pts.minOf { it.y } * h; val y1 = pts.maxOf { it.y } * h
        var cw = maxOf(scale * (x1 - x0), scale * (y1 - y0) * aspect, 0.12 * w)
        var ch = cw / aspect
        if (cw > w) { cw = w.toDouble(); ch = cw / aspect }
        if (ch > h) { ch = h.toDouble(); cw = ch * aspect }
        val cx = ((x0 + x1) / 2 - cw / 2).coerceIn(0.0, w - cw)
        val cy = ((y0 + y1) / 2 - ch / 2).coerceIn(0.0, h - ch)
        return intArrayOf(cx.roundToInt(), cy.roundToInt(), cw.roundToInt().coerceAtLeast(1), ch.roundToInt().coerceAtLeast(1))
    }

    /** Kracht (N) op `pct` % van de drive door lineaire interpolatie op de curve van die haal. */
    fun forceAt(forces: List<Double>, pct: Double): Double {
        if (forces.isEmpty()) return 0.0
        val pos = (pct.coerceIn(0.0, 100.0) / 100.0) * (forces.size - 1)
        val i = pos.toInt().coerceIn(0, forces.size - 1)
        val j = (i + 1).coerceAtMost(forces.size - 1)
        return forces[i] + (forces[j] - forces[i]) * (pos - i)
    }

    fun build(erg: ErgSessionData, texts: Texts): ErgReportModel {
        val exact = erg.sync.mode == ErgSyncMode.EXACT
        val title = texts.s(Res.string.erg_card_title) + " · " + erg.deviceName + if (erg.isDemo) " (" + texts.s(Res.string.erg_demo_label) + ")" else ""
        val head = ArrayList<String>()
        erg.firmware?.takeIf { it.isNotBlank() }?.let { head += texts.s(Res.string.rp_erg_firmware, it) }
        head += if (exact) texts.s(Res.string.rp_erg_sync_exact) else texts.s(Res.string.rp_erg_sync_stroke, fmt(erg.sync.precisionSec ?: 0.0, 1))
        val q = erg.sync.quality
        head += texts.s(Res.string.rp_erg_quality, texts.s(when (q) { SyncQuality.GOOD -> Res.string.erg_q_good; SyncQuality.FAIR -> Res.string.erg_q_fair; else -> Res.string.erg_q_poor }))
        head += if (exact) texts.s(Res.string.erg_sync_detail, erg.sync.matched, Math.round(erg.sync.offsetSec * 1000).toInt()) + (erg.sync.spreadMs?.let { ", " + texts.s(Res.string.erg_sync_spread, Math.round(it).toInt()) } ?: "")
        else texts.s(Res.string.erg_sync_detail_stroke, erg.sync.matched)
        val manual = erg.manualOffsetMs.roundToInt()
        head += texts.s(Res.string.rp_erg_manual, (if (manual > 0) "+" else "") + manual)

        // kolommen: alleen wat het apparaat levert
        val all = listOf(
            Col(texts.s(Res.string.rp_erg_col_split), 0, true, { it.splitSec500?.takeIf { v -> v > 0 } }),
            Col(texts.s(Res.string.rp_erg_col_w), 0, false, { it.powerW?.toDouble() }),
            Col(texts.s(Res.string.rp_erg_col_spm), 0, false, { it.spm?.takeIf { v -> v > 0 } }),
            Col(texts.s(Res.string.rp_erg_col_peak), 0, false, { it.peakForceN }),
            Col(texts.s(Res.string.rp_erg_col_avg), 0, false, { it.avgForceN }),
            Col(texts.s(Res.string.rp_erg_col_drive), 2, false, { it.driveTimeSec }),
            Col(texts.s(Res.string.rp_erg_col_rec), 2, false, { it.recoveryTimeSec }),
            Col(texts.s(Res.string.rp_erg_col_len), 2, false, { it.driveLengthM }),
            Col(texts.s(Res.string.rp_erg_col_work), 0, false, { it.workJ }),
            Col(texts.s(Res.string.rp_erg_col_drag), 0, false, { it.dragFactor?.toDouble() }),
            Col(texts.s(Res.string.rp_erg_col_hr), 0, false, { it.heartRate?.toDouble()?.takeIf { v -> v > 0 } }),
        )
        val strokes = erg.rows.map { it.stroke }
        val cols = all.filter { c -> strokes.any { c.get(it) != null } }
        val shown = erg.rows.take(MAX_ROWS)
        val rows = shown.mapIndexed { i, r -> listOf("${i + 1}") + cols.map { c -> c.get(r.stroke)?.let { c.text(it) } ?: "" } }
        val mean = listOf("") + cols.map { c -> val v = strokes.mapNotNull { c.get(it) }; if (v.size < 2) "" else c.text(v.average()) }
        val sd = listOf("") + cols.map { c ->
            val v = strokes.mapNotNull { c.get(it) }
            if (v.size < 2) "" else { val m = v.average(); c.sdText(sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1))) }
        }
        val hasRows = rows.isNotEmpty() && cols.isNotEmpty()

        val comb = erg.combined
        val starts = erg.rows.mapIndexedNotNull { i, r -> r.videoStartSec?.let { i to it } }
        val findings = (comb?.findings.orEmpty()).map { f ->
            val moments = f.videoMoments.take(MAX_MOMENTS).mapIndexed { mi, t ->
                val idx = starts.lastOrNull { it.second <= t + 0.05 }?.first
                val st = idx?.let { erg.rows[it] }
                val frameSec = t + if (exact) erg.manualOffsetMs / 1000.0 else 0.0
                val tag = if (f.labels["moments"] == "worst,typical") texts.s(if (mi == 0) Res.string.rp_erg_cap_worst else Res.string.rp_erg_cap_typical) else null
                val cap = if (st == null) "" else if (exact && st.stroke.forceCurve != null && st.stroke.driveTimeSec != null && st.stroke.driveTimeSec!! > 0) {
                    val pct = ((t - st.videoStartSec!!) / st.stroke.driveTimeSec!! * 100).coerceIn(0.0, 100.0)
                    if (tag != null) texts.s(Res.string.rp_erg_cap_curve_tag, idx + 1, fmt(pct, 0) + "%", fmt(forceAt(st.stroke.forceCurve!!.forcesN, pct), 0), tag)
                    else texts.s(Res.string.rp_erg_cap_curve, idx + 1, fmt(pct, 0) + "%", fmt(forceAt(st.stroke.forceCurve!!.forcesN, pct), 0))
                } else texts.s(Res.string.rp_erg_cap_power, idx + 1, st.stroke.powerW?.toString() ?: "-")
                ErgReportMoment(frameSec, cap, idx)
            }
            ErgReportFinding(ErgFindingTexts.text(texts.ctx, f), f.severity, moments)
        }
        val curves = comb?.shapes.orEmpty().map { it.normalized.values }.let { l -> if (l.size <= MAX_OVERLAY) l else List(MAX_OVERLAY) { l[it * l.size / MAX_OVERLAY] } }
        return ErgReportModel(
            title, head, texts.s(Res.string.rp_erg_basis, erg.rows.size, erg.rows.count { it.videoIndex != null }),
            texts.s(Res.string.rp_erg_table_title), if (hasRows) listOf(texts.s(Res.string.rp_erg_col_n)) + cols.map { it.label } else emptyList(), if (hasRows) rows else emptyList(),
            if (hasRows) mean else null, if (hasRows) sd else null,
            if (erg.rows.size > MAX_ROWS) texts.s(Res.string.rp_erg_table_cap, MAX_ROWS, erg.rows.size) else null,
            findings, curves, comb?.meanCurve != null,
        )
    }
}
