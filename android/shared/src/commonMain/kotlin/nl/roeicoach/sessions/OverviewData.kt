package nl.roeicoach.sessions

import androidx.compose.ui.graphics.Color
import nl.roeicoach.core.CompareRow
import nl.roeicoach.core.Curve
import nl.roeicoach.core.Kpis
import nl.roeicoach.core.ODiagram
import nl.roeicoach.core.PhaseBand
import nl.roeicoach.core.compareKpis
import nl.roeicoach.core.phaseBand
import nl.roeicoach.core.phaseCurve
import nl.roeicoach.core.webValues
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionEntity
import nl.roeicoach.data.SessionJson

/** Reference for the web, the O-diagram comparison and the table: the average of another session (from the database). */
class Reference(val id: Long, val label: String, val kpis: Kpis?, val od: ODiagram?)

fun SessionEntity.displayName(): String = name ?: videoName.substringBeforeLast('.')

fun SessionEntity.asReference() = Reference(id, displayName(), SessionJson.kpisFrom(kpiMeanJson), SessionJson.odiagramFrom(odiagramJson))

/** Figures for "you": the chosen stroke, otherwise the average of the reliable strokes. */
fun youKpis(o: OpenedSession, selected: Int?): Kpis? =
    if (selected != null) o.derived.strokes.getOrNull(selected)?.kpi?.takeIf { it.valid }?.kpis else o.derived.kpiMean

/** The reference for the table and the web: another session, otherwise the average of this session. */
fun refKpis(o: OpenedSession, ref: Reference?): Kpis? = ref?.kpis ?: o.derived.kpiMean

class WebData(val series: List<WebSeriesInfo>, val refLabel: String)
class WebSeriesInfo(val label: String, val values: List<Double?>, val color: Color, val thick: Boolean)

/** The web: "you" (orange, thick) and any extra sessions (own colour), all as % of the reference. */
fun buildWeb(o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts, selfLabel: String, youStroke: String, youMean: String): WebData? {
    val base = refKpis(o, ref) ?: return null
    val series = ArrayList<WebSeriesInfo>()
    val you = youKpis(o, selected)
    if (you != null) series.add(WebSeriesInfo(if (selected != null) youStroke else youMean, webValues(you, base), SELECT_COLOR, true))
    extras.forEachIndexed { i, e ->
        val k = e.kpis ?: return@forEachIndexed
        series.add(WebSeriesInfo(e.label, webValues(k, base), SERIES_COLORS[i % SERIES_COLORS.size], false))
    }
    if (series.isEmpty()) return null
    return WebData(series, ref?.label ?: selfLabel)
}

/** Table of you vs. the reference; null without figures. */
fun buildCompare(o: OpenedSession, selected: Int?, ref: Reference?): List<CompareRow>? {
    val you = youKpis(o, selected) ?: return null
    val base = refKpis(o, ref) ?: return null
    return compareKpis(you, base)
}

class AnglesData(val knee: PhaseBand, val hip: PhaseBand, val selKnee: Curve?, val selHip: Curve?, val finishFrac: Double?)

/** Slide foot stretcher-hip (T) and angle (hip/trunk) over time, normalised to the stroke: band over the reliable strokes and the chosen stroke. Null without certain strokes or without a person. */
fun buildAngles(o: OpenedSession, selected: Int?): AnglesData? {
    val track = o.result.track ?: return null
    val d = o.derived
    if (d.averageIndices.isEmpty()) return null
    val times = o.result.times.toList()
    fun curves(sig: List<Double?>, idx: List<Int>) = idx.map { phaseCurve(times, sig, d.strokes[it].cycle) }
    val s = track.signals
    // legs (0.5.0): slide = distance hip-foot stretcher along the boat axis in T (no knee angle); null if there is no measured boat reference for the frame
    val lm = o.result.legs
    val w = o.result.video.width.toDouble(); val hgt = o.result.video.height.toDouble()
    val idxS = nl.roeicoach.core.sideIndices(track.side)
    val slide: List<Double?> = o.result.frames.indices.map { i ->
        val foot = lm?.foot?.getOrNull(i)
        val pose = o.result.frames[i].persons.firstOrNull()?.smoothed
        if (lm == null || foot == null || pose == null || pose[idxS.hip].v < 0.5 || lm.ref.getOrNull(i) == nl.roeicoach.core.BoatKind.HipMean || lm.torsoPx <= 0) null
        else track.direction * (foot.x - pose[idxS.hip].x * w) / lm.torsoPx
    }
    val idx = d.averageIndices
    val sel = selected?.takeIf { it in d.strokes.indices }
    fun one(sig: List<Double?>) = sel?.let { phaseCurve(times, sig, d.strokes[it].cycle) }
    val ff = idx.map { d.strokes[it].cycle.let { c -> (c.finishSec - c.catchSec) / (c.nextCatchSec - c.catchSec) } }.average()
    return AnglesData(
        phaseBand(curves(slide, idx)), phaseBand(curves(s.hipAngleDeg, idx)),
        one(slide), one(s.hipAngleDeg), ff,
    )
}

/** Fewer than 3 strokes in the average: no reliable average (warning in the screen and the report). */
fun fewReliable(o: OpenedSession) = o.derived.averageIndices.size < nl.roeicoach.core.MIN_GOOD_STROKES
