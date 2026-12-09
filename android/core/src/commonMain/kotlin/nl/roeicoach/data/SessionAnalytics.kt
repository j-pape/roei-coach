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

/** Alles wat per haal wordt afgeleid voor het sessie-overzicht en de opslag. */
class StrokeDerived(
    val index: Int,
    val cycle: Cycle,
    val spm: Double,
    val reliable: Boolean,
    val reasons: List<String>,
    val boatSource: String?,
    val kpi: StrokeKpiResult?,
    /** O-diagram op de keerpunten van het handvat (met de benen uit de kniehoek als die goed gemeten is); null zonder segmentreeks. */
    val od: OdiagramStroke?,
    /** Betrouwbare haal met gemeten bootreferentie en geldige handvatbaan: mag in het gemiddelde. */
    val eligible: Boolean,
    /** Het venster waarop de kentallen zijn berekend (gecalibreerde catch/finish), voor de bijlage. */
    val calibrated: Cycle,
    val timing: SequenceTiming?,
    val kneeCatchDeg: Double?,
    val kneeFinishDeg: Double?,
    val trunkCatchDeg: Double?,
    val trunkFinishDeg: Double?,
    val slideT: Double?,
    val gpsSpeedMps: Double?,
    val gpsSplitSec: Double?,
    /** Segmentprofiel benen/rug/armen op 101 punten van catch tot volgende catch; null = ontbreekt. */
    val profile: List<List<Double?>>?,
    /** Cyclusprofiel op het gecalibreerde venster (zie [PhaseCalibrations]), met de kwaliteit van de gedetecteerde haal; basis van het volgorde-oordeel en de tijdgrafiek. */
    val phaseProfile: nl.roeicoach.core.CycleProfile?,
)

class SessionDerived(
    val strokes: List<StrokeDerived>,
    val reliableCount: Int,
    val meanSpm: Double?,
    val spmStd: Double?,
    /** Gemiddelde, spreiding en O-diagram over de betrouwbare halen met een geldige handvatbaan (null zonder zulke halen). */
    val kpiMean: Kpis?,
    val kpiSpread: Kpis?,
    val odiagram: ODiagram?,
    /** Indexen (in `strokes`) van de halen die in het gemiddelde zitten (zelfde halen voor O-diagram, kentallen, spreiding en web). */
    val averageIndices: List<Int>,
    /** De keuze van de halen voor het gemiddelde: automatisch (de 5 meest consistente) of door de coach aangepast. */
    val selection: StrokeSelection,
    val quality: SessionQuality?,
    /** Gebruikte lengte T in meters en of die uit de lengte van de roeier komt (anders de standaardwaarde). */
    val torsoMeters: Double,
    val torsoFromHeight: Boolean,
)

/** Leidt de kentallen, het O-diagram en de volgorde-timing per haal af uit een analyse; pure functie van het resultaat en de lengte van de roeier. */
object SessionAnalytics {
    /** Versie van de rekenregels achter de opgeslagen samenvatting; hoog op bij een wijziging in de kentallen of de volgorde-regels. */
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
            // kentallen, O-diagram en volgorde op het gecalibreerde venster: de gedetecteerde catch/finish liggen ~0,3 s later dan de coach-markeringen (docs, hoofdstuk 16)
            val pc = nl.roeicoach.core.calibrateCycle(cy, nl.roeicoach.core.PhaseCalibrations.forMethod(r.params.strokes.method))
            val series = if (assessed != null && i < assessed.series.size) assessed.series[i] else null
            // handvat- en segmentkentallen en O-diagram op de keerpunten van het handvat, tijdkentallen op de gecalibreerde catch/finish (zie strokeOdiagram)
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
