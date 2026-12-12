package nl.roeicoach.gallery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.SegMetric
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewSessionSummary
import nl.roeicoach.core.CrewVerdict
import nl.roeicoach.core.crewStable
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.*
import nl.roeicoach.ui.str
import kotlin.math.abs
import kotlin.math.roundToInt

/** Texts and colours of the crew analysis (phase 5a), in one place so screen and PDF use the same words. */
object CrewTexts {
    /** Fixed colour per seat (stroke first). */
    val SEAT_COLORS = listOf(Color(0xFFE8590C), Color(0xFF1C7ED6), Color(0xFF2F9E44), Color(0xFF9C36B5), Color(0xFFD6336C), Color(0xFF0CA678), Color(0xFFF59F00), Color(0xFF495057))
    fun color(k: Int) = SEAT_COLORS[k % SEAT_COLORS.size]
    fun argb(k: Int) = color(k).toArgb()

    /** Colour when highlighting (5c): without highlighting the seat colour; with highlighting only the highlighted seat in colour, the others grey (and dimmed). */
    val DIM_GRAY = Color(0xFF8E96A0).copy(alpha = 0.55f)
    fun seatColor(k: Int, highlight: Int?): Color = if (highlight == null || highlight == k) color(k) else DIM_GRAY
    /** Line-width factor when highlighting: highlighted 2.6x, the rest 0.7x, without highlighting 1x. */
    fun seatWidth(k: Int, highlight: Int?): Float = if (highlight == null) 1f else if (highlight == k) 2.6f else 0.7f
    fun argbHl(k: Int, highlight: Int?): Int = if (highlight == null || highlight == k) argb(k) else 0xFF9AA1AB.toInt()

    val LABEL: String get() = str(Res.string.crewt_label)

    /**
     * Seat number as the coach counts (display only): the bow is 1 and the stroke seat is n (8+: stroke 8; 4-: stroke 4; 2x: stroke 2), for sculling and sweep rowing. The index `k` (0 = stroke, then
     * towards the bow) stays unchanged internally, also in Room and the goldens.
     */
    fun seatNo(k: Int, n: Int) = n - k
    fun title(k: Int, n: Int) = when { k == 0 -> str(Res.string.crewt_title_stroke, seatNo(k, n)); k == n - 1 -> str(Res.string.crewt_title_bow, seatNo(k, n)); else -> "${seatNo(k, n)}" }
    fun short(k: Int, n: Int) = if (k == 0) str(Res.string.crewt_short_stroke, seatNo(k, n)) else if (k == n - 1) str(Res.string.crewt_short_bow, seatNo(k, n)) else "${seatNo(k, n)}"
    fun title(crew: nl.roeicoach.analysis.CrewResult, k: Int) = title(k, crew.seats.size)
    fun short(crew: nl.roeicoach.analysis.CrewResult, k: Int) = short(k, crew.seats.size)

    // ---- groups per side of the oar (6.1)
    /** The single label for everything that cannot be seen from the side facing away from the camera (segments, O diagram, web, handle and arm figures, placement/extraction). */
    val NOT_ASSESSABLE: String get() = str(Res.string.crewt_not_assessable)
    /** On the far side "binnen de meetmarge" is also less certain: there are only two of the three signals. */
    val FAR_LESS_SURE: String get() = str(Res.string.crewt_far_less_sure)
    val FAR_ONLY_BODY: String get() = str(Res.string.crewt_far_only_body)
    val NO_COMPARISON: String get() = str(Res.string.crewt_no_comparison)
    val MEDIAN_UNAVAILABLE: String get() = str(Res.string.crewt_median_unavailable)
    /** Header of a group: "Bakboord: slag = plaats 8". `refSeat` = index of the group's reference seat. */
    fun groupTitle(g: nl.roeicoach.analysis.CrewGroupResult, crew: nl.roeicoach.analysis.CrewResult) = str(Res.string.crewt_group_title, oarLabel(g.oar).replaceFirstChar { it.uppercase() }, seatNo(g.refSeat, crew.seats.size))
    val GROUP_NOTE: String get() = str(Res.string.crewt_group_note)
    val FAR_NOTE: String get() = str(Res.string.crewt_far_note)

    private fun side(ms: Double, n: String) = if (ms > 0) str(Res.string.crewt_side_after, n) else str(Res.string.crewt_side_before, n)
    private fun late(ms: Double) = if (ms > 0) str(Res.string.crewt_late_behind) else str(Res.string.crewt_late_ahead)

    /** One line per event (catch/finish) for one seat, e.g. "catch gemiddeld 20 ms na de slag — binnen de meetmarge". */
    fun eventLine(name: String, s: CrewSessionSummary?, far: Boolean = false): String {
        if (s == null || s.kind == CrewSessionKind.None || s.medianMs == null) return str(Res.string.crewt_event_few, name)
        val ms = s.medianMs!!
        val n = abs(ms).roundToInt().toString()
        return when (s.kind) {
            CrewSessionKind.Within -> str(Res.string.crewt_event_within, name, side(ms, n)) + (if (far) " $FAR_LESS_SURE" else "")
            CrewSessionKind.Possible -> str(Res.string.crewt_event_possible, name, n, late(ms))
            // an assertive median for a timing that varies per stroke (spread above the limit) is the verdict "onzeker": so not assertive in the text either (J03 after the recovery, 5c)
            CrewSessionKind.Statement -> if (crewStable(s.sdMs, name == "catch") == false) str(Res.string.crewt_event_varies, name, n, late(ms)) else str(Res.string.crewt_event_statement, n, late(ms), name)
            CrewSessionKind.None -> ""
        }
    }

    fun verdictLine(v: CrewVerdict, far: Boolean = false) = when (v) {
        CrewVerdict.Uncertain -> str(Res.string.crewt_verdict_uncertain)
        CrewVerdict.Within -> str(Res.string.crewt_verdict_within) + (if (far) " $FAR_LESS_SURE" else "")
        CrewVerdict.Possible -> str(Res.string.crewt_verdict_possible)
        CrewVerdict.Statement -> str(Res.string.crewt_verdict_statement)
    }

    fun verdictColor(v: CrewVerdict) = when (v) {
        CrewVerdict.Uncertain -> Color(0xFF9AA1AB); CrewVerdict.Within -> nl.roeicoach.ui.theme.Semantic.OkText; CrewVerdict.Possible -> nl.roeicoach.ui.theme.Semantic.Caution; CrewVerdict.Statement -> nl.roeicoach.ui.theme.Semantic.Warn
    }

    /**
     * Consistency, exactly per the rule: catch stable at sd <= 40 ms, finish at sd <= 50 ms. Both spreads are shown; "stabiel" only if both meet their limit.
     */
    fun consistencyLine(c: CrewSessionSummary?, f: CrewSessionSummary?): String {
        val sdC = c?.sdMs
        val sdF = f?.sdMs
        if (sdC == null || sdF == null) return str(Res.string.crewt_consistency_few)
        val okC = crewStable(sdC, true) == true
        val okF = crewStable(sdF, false) == true
        val txt = str(Res.string.crewt_consistency_spread, sdC.roundToInt(), sdF.roundToInt())
        return if (okC && okF) str(Res.string.crewt_consistency_stable, txt) else str(Res.string.crewt_consistency_varies, txt)
    }

    fun coverageLine(label: String, fraction: Double) = str(Res.string.crewt_coverage_line, label, (fraction * 100).roundToInt())
    fun coverageShort(fraction: Double) = str(Res.string.crewt_coverage_short, (fraction * 100).roundToInt())

    /** Placement and extraction time of a seat next to that of the stroke seat, informative only (handle, no blade; no verdict). */
    fun handleTimingLine(pl: Double?, ex: Double?, strokeSeatPl: Double?, strokeSeatEx: Double?): String? {
        if (pl == null && ex == null) return null
        fun f(v: Double?) = if (v == null) "—" else "${v.roundToInt()}"
        return str(Res.string.crewt_handle_timing, f(pl), f(strokeSeatPl), f(ex), f(strokeSeatEx))
    }

    val OUTLIER: String get() = str(Res.string.crewt_outlier)
    /** The crew average is the median of all seats per stroke (robust against one outlier). */
    val OUTLIER_MEDIAN: String get() = str(Res.string.crewt_outlier_median)

    fun refLabel(r: CrewReference) = when (r) { CrewReference.Stroke -> str(Res.string.crewt_ref_stroke); CrewReference.Crew -> str(Res.string.crewt_ref_crew) }
    /** `groupRefNo` (sweep rowing, 6.1): the seat number of the group's reference seat; the reference then applies only within the group. */
    fun refExplain(r: CrewReference, groupRefNo: Int? = null) = when {
        groupRefNo != null && r == CrewReference.Stroke -> str(Res.string.crewt_ref_explain_group_stroke, groupRefNo)
        groupRefNo != null -> str(Res.string.crewt_ref_explain_group_crew, groupRefNo)
        r == CrewReference.Stroke -> str(Res.string.crewt_ref_explain_stroke)
        else -> str(Res.string.crewt_ref_explain_crew)
    }

    // ---- body timing per segment (5c)
    val SEGMENT_LABEL: String get() = str(Res.string.crewt_segment_label)
    val SEGMENT_TITLE: String get() = str(Res.string.crewt_segment_title)
    val SEGMENT_HINT: String get() = str(Res.string.crewt_segment_hint)
    fun segName(s: SegmentName) = when (s) { SegmentName.Legs -> str(Res.string.crewt_seg_legs); SegmentName.Trunk -> str(Res.string.crewt_seg_trunk); SegmentName.Arms -> str(Res.string.crewt_seg_arms) }
    fun metricLabel(m: SegMetric) = when (m) {
        SegMetric.DriveOnset -> str(Res.string.crewt_metric_drive_onset); SegMetric.DrivePeak -> str(Res.string.crewt_metric_drive_peak)
        SegMetric.RecoveryOnset -> str(Res.string.crewt_metric_recovery_onset); SegMetric.RecoveryPeak -> str(Res.string.crewt_metric_recovery_peak)
    }

    /**
     * Cell in the segment table: the median in ms with its sign (+ = later than the stroke seat). Within the measurement margin: the value; "mogelijk": with a question mark; too few strokes: a dash.
     * `approx` = an arm-based figure of a seat with a possibly distorted arm (sweep rowing): "≈".
     */
    fun segCell(s: CrewSessionSummary?, approx: Boolean): String {
        if (s == null || s.kind == CrewSessionKind.None || s.medianMs == null) return "—"
        val v = s.medianMs!!.roundToInt()
        val t = (if (v > 0) "+$v" else "$v") + (if (s.kind == CrewSessionKind.Possible) "?" else "")
        return if (approx) "≈$t" else t
    }
    fun segCellColor(s: CrewSessionSummary?) = when (s?.kind) {
        CrewSessionKind.Within -> nl.roeicoach.ui.theme.Semantic.OkText; CrewSessionKind.Possible, CrewSessionKind.Statement -> nl.roeicoach.ui.theme.Semantic.Caution; else -> Color(0xFF9AA1AB)
    }
    val SEGMENT_LEGEND: String get() = str(Res.string.crewt_segment_legend)

    // ---- sweep rowing (5c)
    fun oarLabel(o: OarSide) = when (o) { OarSide.Port -> str(Res.string.crewt_oar_port); OarSide.Starboard -> str(Res.string.crewt_oar_starboard); OarSide.None -> str(Res.string.crewt_oar_sculling) }
    val SWEEP_HINT: String get() = str(Res.string.crewt_sweep_hint)
    val ARMS_BIAS_NOTE: String get() = str(Res.string.crewt_arms_bias_note, NOT_ASSESSABLE)
    val SWEEP_APPENDIX: String get() = str(Res.string.crewt_sweep_appendix)


    /** Text for the appendix (plain language): why a fixed difference below about 0.1 s gets no verdict. */
    val APPENDIX_WHY: String get() = str(Res.string.crewt_appendix_why)
    val APPENDIX_METHOD: String get() = str(Res.string.crewt_appendix_method)
}
