package nl.roeicoach.sessions

import androidx.compose.ui.graphics.Color
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.SequenceStatement
import nl.roeicoach.core.SequenceVerdict
import nl.roeicoach.core.Verdict
import nl.roeicoach.core.MIN_GOOD_STROKES
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionAnalytics
import java.util.Locale
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.event_def_blade
import nl.roeicoach.shared.resources.event_def_hand
import nl.roeicoach.shared.resources.ov_height_none
import nl.roeicoach.shared.resources.ov_height_set
import nl.roeicoach.shared.resources.ov_o_title
import nl.roeicoach.shared.resources.ov_reason_unknown
import nl.roeicoach.shared.resources.ov_seq_title
import nl.roeicoach.shared.resources.rp_a_drive
import nl.roeicoach.shared.resources.rp_a_events
import nl.roeicoach.shared.resources.rp_a_extraction
import nl.roeicoach.shared.resources.rp_a_legsext
import nl.roeicoach.shared.resources.rp_a_length
import nl.roeicoach.shared.resources.rp_a_peak
import nl.roeicoach.shared.resources.rp_a_placement
import nl.roeicoach.shared.resources.rp_a_recover
import nl.roeicoach.shared.resources.rp_a_reliable
import nl.roeicoach.shared.resources.rp_a_rhythm
import nl.roeicoach.shared.resources.rp_a_share
import nl.roeicoach.shared.resources.rp_a_spm
import nl.roeicoach.shared.resources.rp_a_used
import nl.roeicoach.shared.resources.rp_b_closed
import nl.roeicoach.shared.resources.rp_b_legs
import nl.roeicoach.shared.resources.rp_b_rec
import nl.roeicoach.shared.resources.rp_b_rhythm
import nl.roeicoach.shared.resources.rp_b_seq
import nl.roeicoach.shared.resources.rp_b_used_auto
import nl.roeicoach.shared.resources.rp_b_used_few
import nl.roeicoach.shared.resources.rp_b_used_manual
import nl.roeicoach.shared.resources.rp_c_closed
import nl.roeicoach.shared.resources.rp_c_drive_maybe
import nl.roeicoach.shared.resources.rp_c_drive_ok
import nl.roeicoach.shared.resources.rp_c_drive_some
import nl.roeicoach.shared.resources.rp_c_in_na
import nl.roeicoach.shared.resources.rp_c_in_no
import nl.roeicoach.shared.resources.rp_c_in_yes
import nl.roeicoach.shared.resources.rp_c_legs
import nl.roeicoach.shared.resources.rp_c_legs_open
import nl.roeicoach.shared.resources.rp_c_open
import nl.roeicoach.shared.resources.rp_c_rec_maybe
import nl.roeicoach.shared.resources.rp_c_rec_ok
import nl.roeicoach.shared.resources.rp_c_rec_some
import nl.roeicoach.shared.resources.rp_c_rhythm
import nl.roeicoach.shared.resources.rp_c_seq_none
import nl.roeicoach.shared.resources.rp_c_used
import nl.roeicoach.shared.resources.rp_c_used_manual
import nl.roeicoach.shared.resources.rp_d_arms
import nl.roeicoach.shared.resources.rp_d_indicative
import nl.roeicoach.shared.resources.rp_d_margins
import nl.roeicoach.shared.resources.rp_e_quality
import nl.roeicoach.shared.resources.rp_e_t
import nl.roeicoach.shared.resources.rp_e_versions
import nl.roeicoach.shared.resources.rp_key_extraction
import nl.roeicoach.shared.resources.rp_key_legsext
import nl.roeicoach.shared.resources.rp_key_legsext_unit
import nl.roeicoach.shared.resources.rp_key_length
import nl.roeicoach.shared.resources.rp_key_peak
import nl.roeicoach.shared.resources.rp_key_placement
import nl.roeicoach.shared.resources.rp_key_reliable
import nl.roeicoach.shared.resources.rp_key_share
import nl.roeicoach.shared.resources.rp_key_stroke_hint
import nl.roeicoach.shared.resources.rp_key_unit_strokes
import nl.roeicoach.shared.resources.rp_key_used
import nl.roeicoach.shared.resources.rp_stroke_hipmean
import nl.roeicoach.shared.resources.rp_stroke_invalid
import nl.roeicoach.shared.resources.rp_stroke_unsure
import nl.roeicoach.shared.resources.rp_strokes_title
import nl.roeicoach.shared.resources.rp_warn_few
import nl.roeicoach.shared.resources.rp_warn_none

/** Eén kerngetal: groot getal met label en eenheid, optioneel het verschil met de referentie, en het nummer van de bron in bijlage A. */
class KeyFigure(
    val ref: String,
    val label: String,
    val value: String,
    val unit: String,
    val delta: String? = null,
    val deltaVerdict: Verdict? = null,
    /** Alleen voor "aandeel": waarde per segment met kleur. */
    val parts: List<Pair<String, Color>>? = null,
)

enum class Tone { Good, Warn, Neutral }

/** Een conclusie in gewone taal met het nummer van de onderbouwing in bijlage B. */
class Conclusion(val ref: String, val text: String, val tone: Tone)

class SourceNote(val ref: String, val title: String, val text: String)

class StrokeSourceRow(
    val number: Int, val inMean: String, val boat: String, val detected: String, val calibrated: String, val turning: String, val note: String,
)

/** Alles wat scherm en PDF van een sessie tonen aan kerngetallen, conclusies en bronnen; zo zeggen scherm en rapport hetzelfde. */
class ReportModel(
    val figures: List<KeyFigure>,
    val conclusions: List<Conclusion>,
    /** Waarschuwing boven de kerngetallen bij weinig of geen goede halen; null als er niets te waarschuwen valt. */
    val warning: String?,
    val usedLabel: String,
    val figureSources: List<SourceNote>,
    val conclusionSources: List<SourceNote>,
    val strokeRows: List<StrokeSourceRow>,
    val margins: List<String>,
    val unitNotes: List<String>,
)

fun buildReport(o: OpenedSession, sel: Int?, ref: Reference?, texts: Texts): ReportModel {
    val d = o.derived
    val e = o.entity
    val idx = d.averageIndices
    val usedList = idx.joinToString(", ") { "${it + 1}" }
    val n = idx.size
    val you = youKpis(o, sel)
    val rows = if (ref != null) buildCompare(o, sel, ref)?.associateBy { it.id } else null
    fun fig(refId: String, id: String): KeyFigure {
        val r = rows?.get(id)
        val delta = r?.diffPct?.let { (if (it > 0) "+" else "") + String.format(Locale.US, "%.0f", it) + "%" }
        return KeyFigure(refId, texts.shortLabel(id), texts.value(id, you?.get(id)), if (id == "spm") "spm" else texts.unit(id), delta, r?.verdict)
    }
    val figures = ArrayList<KeyFigure>()
    figures.add(fig("A.1", "spm")); figures.add(fig("A.2", "driveSec")); figures.add(fig("A.3", "recoverSec")); figures.add(fig("A.4", "rhythm"))
    figures.add(fig("A.5", "length")); figures.add(fig("A.6", "peakSpeed"))
    figures.add(fig("A.10", "placementMs")); figures.add(fig("A.11", "extractionMs"))
    // benen gestrekt op X% van de haal (coachgetal); het niet-toegewezen deel staat alleen in de bron (A.12), niet in de kaarten
    if (you?.get("legsExtPct") != null) figures.add(fig("A.12", "legsExtPct").let { KeyFigure(it.ref, it.label, it.value, texts.s(Res.string.rp_key_legsext_unit), it.delta, it.deltaVerdict) })
    val sh = listOf("shareLegs" to SEG_LEGS, "shareTrunk" to SEG_TRUNK, "shareArms" to SEG_ARMS)
    figures.add(KeyFigure("A.7", texts.s(Res.string.rp_key_share), "", "%", parts = sh.map { (id, c) -> texts.num(you?.get(id), 0) to c }))
    if (sel == null) figures.add(KeyFigure("A.8", texts.s(Res.string.rp_key_used), "$n", texts.s(Res.string.rp_key_unit_strokes)))
    else figures.add(KeyFigure("A.8", texts.s(Res.string.rp_key_used), texts.s(Res.string.rp_key_stroke_hint, sel + 1), ""))
    figures.add(KeyFigure("A.9", texts.s(Res.string.rp_key_reliable), "${d.reliableCount}/${d.strokes.size}", ""))

    // ---- conclusies
    val conc = ArrayList<Conclusion>()
    var warning: String? = null
    if (n == 0) { warning = texts.s(Res.string.rp_warn_none) }
    else if (n < MIN_GOOD_STROKES) { warning = texts.s(Res.string.rp_warn_few, n) }
    if (n > 0) conc.add(Conclusion("B.1", texts.s(if (d.selection.auto) Res.string.rp_c_used else Res.string.rp_c_used_manual, n, usedList), if (n < MIN_GOOD_STROKES) Tone.Warn else Tone.Neutral))
    val firmStrokes = d.strokes.filter { it.timing?.statement == SequenceStatement.Firm }
    val firm = firmStrokes.size
    if (firm == 0) conc.add(Conclusion("B.2", texts.s(Res.string.rp_c_seq_none), Tone.Neutral))
    else {
        val dOk = firmStrokes.count { it.timing!!.drive == SequenceVerdict.Ok }
        val dEarlyFirm = firmStrokes.count { s -> s.timing!!.drive == SequenceVerdict.Early && s.timing!!.driveFindings.any { it.firm } }
        val dEarlyMaybe = firmStrokes.count { s -> s.timing!!.drive == SequenceVerdict.Early } - dEarlyFirm
        val dJudged = firmStrokes.count { it.timing!!.drive != SequenceVerdict.Unknown }
        conc.add(
            when {
                dEarlyFirm > 0 -> Conclusion("B.2", texts.s(Res.string.rp_c_drive_some, dOk, dJudged, dEarlyFirm), Tone.Warn)
                dEarlyMaybe > 0 -> Conclusion("B.2", texts.s(Res.string.rp_c_drive_maybe, dOk, dJudged, dEarlyMaybe), Tone.Neutral)
                else -> Conclusion("B.2", texts.s(Res.string.rp_c_drive_ok, dOk, dJudged), Tone.Good)
            },
        )
        val rOk = firmStrokes.count { it.timing!!.recovery == SequenceVerdict.Ok }
        val rEarlyFirm = firmStrokes.count { s -> s.timing!!.recovery == SequenceVerdict.Early && s.timing!!.recoveryFindings.any { it.firm } }
        val rEarlyMaybe = firmStrokes.count { s -> s.timing!!.recovery == SequenceVerdict.Early } - rEarlyFirm
        val rJudged = firmStrokes.count { it.timing!!.recovery != SequenceVerdict.Unknown }
        conc.add(
            when {
                rEarlyFirm > 0 -> Conclusion("B.3", texts.s(Res.string.rp_c_rec_some, rOk, rJudged, rEarlyFirm), Tone.Warn)
                rEarlyMaybe > 0 -> Conclusion("B.3", texts.s(Res.string.rp_c_rec_maybe, rOk, rJudged, rEarlyMaybe), Tone.Neutral)
                else -> Conclusion("B.3", texts.s(Res.string.rp_c_rec_ok, rOk, rJudged), Tone.Good)
            },
        )
    }
    val od = d.odiagram
    val legShare = d.kpiMean?.get("shareLegs")
    var legsDonePct: Int? = null
    if (od != null) {
        val l = od.drive.legs
        var pi = -1
        l.forEachIndexed { i, v -> if (v != null && (pi < 0 || v > l[pi]!!)) pi = i }
        if (pi >= 0 && l[pi]!! > 0.2) {
            for (i in pi until l.size) { val v = l[i]; if (v != null && v < 0.15 * l[pi]!!) { legsDonePct = i; break } }
        }
    }
    // het strekmoment (A.12, % van de drive) is de beste maat voor "uitgewerkt": daarna zijn de benen n.v.t.
    d.kpiMean?.get("legsExtPct")?.let { legsDonePct = Math.round(it).toInt() }
    if (legShare != null) conc.add(
        if (legsDonePct != null) Conclusion("B.4", texts.s(Res.string.rp_c_legs, texts.num(legShare, 0), "$legsDonePct"), Tone.Neutral)
        else Conclusion("B.4", texts.s(Res.string.rp_c_legs_open, texts.num(legShare, 0)), Tone.Warn),
    )
    if (od != null) {
        val h0 = od.drive.handle[0] ?: 0.0
        val h1 = od.drive.handle[od.drive.handle.size - 1] ?: 0.0
        val sc = if (texts.meters) d.torsoMeters else 1.0
        val closed = Math.abs(h0) <= 0.5 && Math.abs(h1) <= 0.5
        conc.add(Conclusion("B.5", texts.s(if (closed) Res.string.rp_c_closed else Res.string.rp_c_open, texts.num(h0 * sc, 1), texts.num(h1 * sc, 1), texts.speedUnit()), if (closed) Tone.Good else Tone.Warn))
    }
    val km = d.kpiMean
    if (km?.get("rhythm") != null) conc.add(Conclusion("B.6", texts.s(Res.string.rp_c_rhythm, texts.num(km["rhythm"]!!, 0), texts.num(km["recoverSec"], 2), texts.num(km["driveSec"], 2)), Tone.Neutral))

    // ---- bronnen
    val figSources = listOf(
        SourceNote("A.1", texts.shortLabel("spm"), texts.s(Res.string.rp_a_spm) + " " + texts.s(Res.string.rp_a_events, texts.s(if (o.result.params.strokes.eventDefinition == nl.roeicoach.core.EventDefinition.BLADE) Res.string.event_def_blade else Res.string.event_def_hand))),
        SourceNote("A.2", texts.shortLabel("driveSec"), texts.s(Res.string.rp_a_drive)),
        SourceNote("A.3", texts.shortLabel("recoverSec"), texts.s(Res.string.rp_a_recover)),
        SourceNote("A.4", texts.shortLabel("rhythm"), texts.s(Res.string.rp_a_rhythm)),
        SourceNote("A.5", texts.s(Res.string.rp_key_length), texts.s(Res.string.rp_a_length)),
        SourceNote("A.6", texts.s(Res.string.rp_key_peak), texts.s(Res.string.rp_a_peak)),
        SourceNote("A.7", texts.s(Res.string.rp_key_share), texts.s(Res.string.rp_a_share)),
        SourceNote("A.8", texts.s(Res.string.rp_key_used), texts.s(Res.string.rp_a_used)),
        SourceNote("A.9", texts.s(Res.string.rp_key_reliable), texts.s(Res.string.rp_a_reliable)),
        SourceNote("A.10", texts.s(Res.string.rp_key_placement), texts.s(Res.string.rp_a_placement)),
        SourceNote("A.11", texts.s(Res.string.rp_key_extraction), texts.s(Res.string.rp_a_extraction)),
        SourceNote("A.12", texts.s(Res.string.rp_key_legsext), texts.s(Res.string.rp_a_legsext, texts.num(you?.get("restShare"), 0))),
    ).filter { it.ref != "A.12" || you?.get("legsExtPct") != null }
    val sel2 = d.selection
    val eligTxt = sel2.eligibleIndices.joinToString(", ") { "${it + 1}" }.ifEmpty { "—" }
    val judged = firmStrokes.joinToString(", ") { "${it.index + 1}" }.ifEmpty { "—" }
    val h0t = od?.drive?.handle?.get(0)?.let { texts.num(it * (if (texts.meters) d.torsoMeters else 1.0), 2) } ?: "—"
    val h1t = od?.drive?.handle?.lastOrNull()?.let { texts.num(it * (if (texts.meters) d.torsoMeters else 1.0), 2) } ?: "—"
    val concSources = ArrayList<SourceNote>()
    concSources.add(
        SourceNote(
            "B.1", texts.s(Res.string.rp_strokes_title),
            if (sel2.auto) texts.s(Res.string.rp_b_used_auto, eligTxt) else texts.s(Res.string.rp_b_used_manual, eligTxt, usedList.ifEmpty { "—" }, sel2.autoIndices.joinToString(", ") { "${it + 1}" }.ifEmpty { "—" }) +
                (if (n < MIN_GOOD_STROKES) " " + texts.s(Res.string.rp_b_used_few) else ""),
        ),
    )
    concSources.add(SourceNote("B.2", texts.s(Res.string.ov_seq_title) + " (drive)", texts.s(Res.string.rp_b_seq, judged)))
    concSources.add(SourceNote("B.3", texts.s(Res.string.ov_seq_title) + " (recover)", texts.s(Res.string.rp_b_rec)))
    concSources.add(SourceNote("B.4", texts.groupLabel("legs"), texts.s(Res.string.rp_b_legs)))
    concSources.add(SourceNote("B.5", texts.s(Res.string.ov_o_title), texts.s(Res.string.rp_b_closed, h0t, h1t)))
    concSources.add(SourceNote("B.6", texts.shortLabel("rhythm"), texts.s(Res.string.rp_b_rhythm)))

    // ---- halen: markeringen en bootreferentie
    fun t2(x: Double?) = if (x == null) "—" else String.format(Locale.US, "%.2f", x)
    val strokeRows = d.strokes.map { s ->
        val inMean = if (s.index in idx) texts.s(Res.string.rp_c_in_yes) else if (s.eligible) texts.s(Res.string.rp_c_in_no) else texts.s(Res.string.rp_c_in_na)
        val turn = s.od?.turn
        val note = when {
            s.eligible -> ""
            !s.reliable && s.reasons.isNotEmpty() -> texts.s(Res.string.rp_stroke_unsure, s.reasons.mapNotNull { s.reasonRes(it) }.joinToString(", ") { texts.s(it) }.ifEmpty { texts.s(Res.string.ov_reason_unknown) })
            s.boatSource == BoatKind.HipMean.id && s.reliable -> texts.s(Res.string.rp_stroke_hipmean)
            else -> texts.s(Res.string.rp_stroke_invalid)
        }
        StrokeSourceRow(
            s.index + 1, inMean, s.boatSource ?: "—", "${t2(s.cycle.catchSec)} / ${t2(s.cycle.finishSec)}", "${t2(s.calibrated.catchSec)} / ${t2(s.calibrated.finishSec)}",
            if (turn == null) "—" else "${t2(turn.catchSec)} / ${t2(turn.finishSec)} / ${t2(turn.nextCatchSec)}", note,
        )
    }
    val margins = listOf(texts.s(Res.string.rp_d_margins), texts.s(Res.string.rp_d_indicative), texts.s(Res.string.rp_d_arms))
    val unitNotes = ArrayList<String>()
    unitNotes.add(texts.s(Res.string.rp_e_t, if (e.riderHeightCm != null) texts.s(Res.string.ov_height_set, e.riderHeightCm, texts.num(d.torsoMeters, 2)) else texts.s(Res.string.ov_height_none)))
    d.quality?.let { q -> unitNotes.add(texts.s(Res.string.rp_e_quality, Math.round(q.torsoPx).toInt(), texts.num(q.fps, 0), if (texts.meters) texts.num(q.positionErrorT * d.torsoMeters * 100, 1) + " cm" else texts.num(q.positionErrorT, 3) + " T")) }
    unitNotes.add(texts.s(Res.string.rp_e_versions, BuildConfig.VERSION_NAME, SessionAnalytics.VERSION, o.result.params.strokes.method.id))
    return ReportModel(figures, conc, warning, if (n > 0) texts.s(Res.string.rp_c_used, n, usedList) else "", figSources, concSources, strokeRows, margins, unitNotes)
}
