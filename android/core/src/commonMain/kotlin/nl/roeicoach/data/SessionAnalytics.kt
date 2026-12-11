package nl.roeicoach.data

import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.core.Cycle
import nl.roeicoach.core.DEFAULT_KPI_PARAMS
import nl.roeicoach.core.DEFAULT_TORSO_M
import nl.roeicoach.core.KpiParams
import nl.roeicoach.core.Kpis
import nl.roeicoach.core.OdiagramStroke
import nl.roeicoach.core.StrokeCandidate
import nl.roeicoach.core.StrokeSelection
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.selectStrokes
import nl.roeicoach.core.strokeOdiagram
import nl.roeicoach.core.ODiagram
import nl.roeicoach.core.SequenceTiming
import nl.roeicoach.core.SessionQuality
import nl.roeicoach.core.StrokeKpiResult
import nl.roeicoach.core.meanKpis
import nl.roeicoach.core.meanODiagram
import nl.roeicoach.core.sequenceTiming
import nl.roeicoach.core.sessionQuality
import nl.roeicoach.core.spreadKpis
import nl.roeicoach.core.torsoMetersFromHeight
import nl.roeicoach.live.GpsPlayback

/** Everything derived per stroke for the session overview and the storage. */
class StrokeDerived(
    val index: Int,
    val cycle: Cycle,
    val spm: Double,
    val reliable: Boolean,
    val reasons: List<String>,
    val boatSource: String?,
    val kpi: StrokeKpiResult?,
    /** O-diagram on the turning points of the handle (with the legs from the knee angle if that is measured well); null without segment series. */
    val od: OdiagramStroke?,
    /** Reliable stroke with measured boat reference and valid handle path: may be included in the average. */
    val eligible: Boolean,
    /** The window on which the metrics were computed (calibrated catch/finish), for the appendix. */
    val calibrated: Cycle,
    val timing: SequenceTiming?,
    val kneeCatchDeg: Double?,
    val kneeFinishDeg: Double?,
    val trunkCatchDeg: Double?,
    val trunkFinishDeg: Double?,
    val slideT: Double?,
    val gpsSpeedMps: Double?,
    val gpsSplitSec: Double?,
    /** Segment profile legs/back/arms on 101 points from catch to next catch; null = missing. */
    val profile: List<List<Double?>>?,
    /** Cycle profile on the calibrated window (see [PhaseCalibrations]), with the quality of the detected stroke; basis of the order verdict and the time chart. */
    val phaseProfile: nl.roeicoach.core.CycleProfile?,
)

class SessionDerived(
    val strokes: List<StrokeDerived>,
    val reliableCount: Int,
    val meanSpm: Double?,
    val spmStd: Double?,
    /** Average, spread and O-diagram over the reliable strokes with a valid handle path (null without such strokes). */
    val kpiMean: Kpis?,
    val kpiSpread: Kpis?,
    val odiagram: ODiagram?,
    /** Indices (in `strokes`) of the strokes that are in the average (same strokes for O-diagram, metrics, spread and web). */
    val averageIndices: List<Int>,
    /** The choice of strokes for the average: automatic (the 5 most consistent) or adjusted by the coach. */
    val selection: StrokeSelection,
    val quality: SessionQuality?,
    /** Used length T in metres and whether it comes from the rower's height (otherwise the default value). */
    val torsoMeters: Double,
    val torsoFromHeight: Boolean,
)

/** Derives the metrics, the O-diagram and the sequence timing per stroke from an analysis; pure function of the result and the height of the rower. */
object SessionAnalytics {
    /** Version of the calculation rules behind the stored summary; increment on a change in the metrics or the sequence rules. */
    const val VERSION = 4

    fun kpiParams(riderHeightCm: Int?): KpiParams {
        val t = torsoMeters(riderHeightCm)
        return DEFAULT_KPI_PARAMS.copy(turnDistanceT = 0.10 / t)
    }

    fun torsoMeters(riderHeightCm: Int?): Double = if (riderHeightCm != null && riderHeightCm > 100) torsoMetersFromHeight(riderHeightCm / 100.0) else DEFAULT_TORSO_M

    fun derive(r: AnalysisResult, riderHeightCm: Int?, manualSelection: List<Int>? = null): SessionDerived {
        val assessed = r.assessed
        val kp = kpiParams(riderHeightCm)
        val track = r.track
        val strokes = r.strokeList.mapIndexed { i, s ->
            val prof = assessed?.profiles?.getOrNull(i)
            val q = prof?.quality
            val cy = r.cycles[i]
            // metrics, O-diagram and sequence on the calibrated window: the detected catch/finish are ~0.3 s later than the coach markings (docs, chapter 16)
            val pc = nl.roeicoach.core.calibrateCycle(cy, nl.roeicoach.core.PhaseCalibrations.forMethod(r.params.strokes.method))
            val series = if (assessed != null && i < assessed.series.size) assessed.series[i] else null
            // handle and segment metrics and O-diagram on the turning points of the handle, time metrics on the calibrated catch/finish (see strokeOdiagram)
            val od = if (series != null) strokeOdiagram(series, pc, kp) else null
            val kpi = od?.result
            val pathOk = kpi?.valid == true
            val eligible = q?.reliable == true && q.source != BoatKind.HipMean && pathOk
            val phase = if (series != null && prof != null) nl.roeicoach.core.cycleProfiles(series, listOf(pc), nl.roeicoach.core.DEFAULT_SEGMENT_PARAMS, nl.roeicoach.core.CYCLE_POINTS, null).firstOrNull()?.copy(quality = prof.quality?.let { if (pathOk) it else it.copy(reliable = false) }) else null
            val timing = phase?.let { sequenceTiming(it) }
            fun sig(a: List<Double?>?, t: Double): Double? {
                if (a == null || r.times.isEmpty()) return null
                val k = nl.roeicoach.video.FrameRaster.frameIndexAt(r.times, t)
                return a.getOrNull(k)
            }
            val gpsAt = if (r.gps.isEmpty()) null else GpsPlayback.at(r.gps, (s.catchTimeSec + s.nextCatchTimeSec) / 2)
            val speed = gpsAt?.speedMps
            StrokeDerived(
                i, cy, s.spmRobust, q?.reliable == true && pathOk, q?.checks.orEmpty(), q?.source?.id, kpi, od, eligible, pc, timing,
                q?.metrics?.catchKneeDeg, q?.metrics?.finishKneeDeg,
                sig(track?.signals?.trunkInclinationDeg, s.catchTimeSec), sig(track?.signals?.trunkInclinationDeg, s.finishTimeSec),
                q?.metrics?.slideT, speed, gpsAt?.splitSec,
                if (phase != null && phase.valid) listOf(phase.legs, phase.trunk, phase.arms).map { c -> List(101) { k -> c.getOrNull(2 * k) } } else null,
                phase,
            )
        }
        val cands = strokes.map { st ->
            val o = st.od
            StrokeCandidate(st.index, st.eligible, o?.result?.odiagram?.drive?.handle ?: emptyList(), o?.turn?.let { it.finishSec - it.catchSec } ?: 0.0, o?.result?.kpis?.get("length") ?: 0.0)
        }
        val selection = selectStrokes(cands, manualSelection)
        val good = selection.indices
        val spms = strokes.map { it.spm }
        val mean = if (spms.isEmpty()) null else spms.average()
        val std = if (spms.size < 2) null else kotlin.math.sqrt(spms.sumOf { (it - mean!!) * (it - mean) } / (spms.size - 1))
        val kpiMean = if (good.isEmpty()) null else meanKpis(good.map { strokes[it].kpi!!.kpis })
        val torsoPx = r.raw.timing.torsoMedianPx.takeIf { it > 0 } ?: assessed?.series?.firstOrNull()?.torsoPx
        return SessionDerived(
            strokes, strokes.count { it.reliable }, mean, std,
            kpiMean, if (good.isEmpty()) null else spreadKpis(good.map { strokes[it].kpi!!.kpis }),
            if (good.isEmpty()) null else meanODiagram(good.map { strokes[it].od!!.result.odiagram!! }), good, selection,
            torsoPx?.let { sessionQuality(it, r.fps) }, torsoMeters(riderHeightCm), riderHeightCm != null && riderHeightCm > 100,
        )
    }
}
