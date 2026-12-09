package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.paramsForMode
import nl.roeicoach.core.AssessedStrokes
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Cycle
import nl.roeicoach.core.BoatFrame
import nl.roeicoach.core.Frame
import nl.roeicoach.core.LegExtra
import nl.roeicoach.core.Pt
import nl.roeicoach.core.buildBoatFrame
import nl.roeicoach.core.LegModel
import nl.roeicoach.core.Roi
import nl.roeicoach.core.Stroke
import nl.roeicoach.core.StrokeResult
import nl.roeicoach.core.Track
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.analyse
import nl.roeicoach.core.assessedProfiles
import nl.roeicoach.core.legModel
import nl.roeicoach.video.VideoInfo

/** Alles wat het afspelen, de export en het sessie-overzicht nodig hebben, na de rekenkern uit :core. Bewaard wordt de ruwe invoer (zie data/RawStore.kt); dit object wordt bij het heropenen opnieuw uit die invoer opgebouwd. */
class AnalysisResult(
    val fileName: String,
    val video: VideoInfo,
    val fps: Double,
    val params: AnalysisParams,
    val raw: RawExtraction,
    val frames: List<Frame>,
    val track: Track?,
    val strokes: StrokeResult,
    val cycles: List<Cycle>,
    /**
     * Beoordeling per haal (kwaliteit, bootreferentie-bron); null zonder halen. Beoordeeld op het gecalibreerde venster (catch/finish ~0,3 s vroeger, `PhaseCalibrations`):
     * de controles op de bootreferentie (slide, kniehoek, monotonie) horen bij de echte drive. Op het te late gedetecteerde venster viel de referentie bij J06 bij 9 van
     * de 11 halen af op de slide-controle; gecalibreerd is de uitkomst gelijk aan die met de coach-markeringen (docs 16.4). Eén beoordeling voor speler, overzicht en rapport.
     */
    val assessed: AssessedStrokes?,
    /** Beenmodel (heup-knie-voet) zoals getoond; null zonder persoon. */
    val legs: LegModel?,
    val times: DoubleArray,
    /** Rekentijd van de rekenkern (smoothing + haaldetectie + beoordeling) in ms. */
    val coreMs: Long,
    val mode: AnalysisMode = AnalysisMode.Live,
    /** Bootkader uit het romp-volgen en uit het getikte bootpunt (null zonder metingen); zie `assessed` voor de keuze per haal. */
    val hullBoat: BoatFrame? = null,
    val tapBoat: BoatFrame? = null,
    /** GPS uit het zijspoor bij een live-opname (leeg zonder zijspoor); zie `live/Sidecar.kt`. */
    val gps: List<nl.roeicoach.live.GpsPoint> = emptyList(),
    /** Ergometer bij een opname in de Ergometer-stand (null zonder); zie `erg/ErgSession.kt`. */
    val erg: nl.roeicoach.erg.ErgSessionData? = null,
) {
    /** Dezelfde analyse met GPS-punten (uit het zijspoor of de bewaarde sessie). */
    fun withGps(points: List<nl.roeicoach.live.GpsPoint>): AnalysisResult =
        AnalysisResult(fileName, video, fps, params, raw, frames, track, strokes, cycles, assessed, legs, times, coreMs, mode, hullBoat, tapBoat, points, erg)

    /** Dezelfde analyse met de ergometerdata van de sessie (zoals [withGps]). */
    fun withErg(data: nl.roeicoach.erg.ErgSessionData?): AnalysisResult =
        AnalysisResult(fileName, video, fps, params, raw, frames, track, strokes, cycles, assessed, legs, times, coreMs, mode, hullBoat, tapBoat, gps, data)

    /** Getikt bootpunt (pixels van het getoonde beeld op het eerste beeld); null = overgeslagen. */
    val footTapPx: Pt? get() = raw.footTapPx

    /** Positie van het getrackte bootpunt in beeld (pixels van het getoonde beeld) op frame i, of null zonder tik of kader. */
    fun tapPointAt(i: Int): Pt? {
        val p = footTapPx ?: return null
        val b = tapBoat ?: return null
        if (b.source != BoatKind.Tap || i !in b.offset.indices || !b.measured[i]) return null
        return Pt(p.x + b.offset[i].x, p.y + b.offset[i].y)
    }

    val strokeList: List<Stroke> get() = strokes.strokes
    val boatSource: BoatKind? get() = assessed?.boat?.source
    /** Vaste schaal voor de segmentgrafiek (romplengtes per seconde), zoals `segScale` in het lab: P95 van de positieve en P5 van de negatieve stapel. */
    val segScale: Pair<Double, Double> by lazy {
        val pos = ArrayList<Double>()
        val neg = ArrayList<Double>()
        for (p in assessed?.profiles ?: emptyList()) {
            if (!p.valid) continue
            for (i in p.legs.indices) {
                val rs = p.rest.getOrNull(i) ?: 0.0
                pos.add(maxOf(0.0, p.legs[i] ?: 0.0) + maxOf(0.0, p.trunk[i] ?: 0.0) + maxOf(0.0, p.arms[i] ?: 0.0) + maxOf(0.0, rs))
                neg.add(minOf(0.0, p.legs[i] ?: 0.0) + minOf(0.0, p.trunk[i] ?: 0.0) + minOf(0.0, p.arms[i] ?: 0.0) + minOf(0.0, rs))
            }
        }
        fun q(a: List<Double>, f: Double) = if (a.isEmpty()) 0.0 else a.sorted()[((a.size - 1) * f).toInt()]
        maxOf(0.5, q(pos, 0.95)) to minOf(-0.5, q(neg, 0.05))
    }

    fun hasPersonAt(t: Double): Boolean {
        val i = nl.roeicoach.video.FrameRaster.frameIndexAt(times, t)
        return i >= 0 && frames[i].persons.isNotEmpty()
    }
    val rois: List<Roi?> get() = raw.frames.map { it.rois?.firstOrNull()?.roi }

    companion object {
        fun compute(fileName: String, raw: RawExtraction, baseParams: AnalysisParams, mode: AnalysisMode = AnalysisMode.Live): AnalysisResult {
            // opgenomen video: offline-modus (heupgemiddelde met naar binnen geschoven randvensters); live blijft causaal
            val mp = paramsForMode(mode, baseParams)
            val params = mp.analysis
            val t0 = nl.roeicoach.core.MonoClock.nanoTime()
            val size = VideoSize(raw.video.width.toDouble(), raw.video.height.toDouble())
            val a = analyse(raw.frames, size, params)
            val track = a.derived.tracks.firstOrNull()
            val strokes = a.derived.strokes
            val cycles = strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }
            val mv = params.signals.minVisibility
            var assessed: AssessedStrokes? = null
            var legs: LegModel? = null
            var hullBoat: BoatFrame? = null
            var tapBoat: BoatFrame? = null
            if (track != null) {
                if (a.frames.any { it.boat != null }) hullBoat = buildBoatFrame(a.frames, track.personIndex, track.side, size.width, size.height, params.boat)
                if (a.frames.any { it.tap != null }) tapBoat = buildBoatFrame(a.frames, track.personIndex, track.side, size.width, size.height, params.boat, 2.4, BoatKind.Tap, raw.tapLabel, raw.tapScale)
            }
            if (track != null && cycles.isNotEmpty()) {
                val cal = nl.roeicoach.core.PhaseCalibrations.forMethod(params.strokes.method)
                assessed = assessedProfiles(a.frames, track.personIndex, track.side, track.direction, size.width, size.height, mv, cycles.map { nl.roeicoach.core.calibrateCycle(it, cal) }, params.boat, mp.segments, mp.legs, if (raw.footAuto) null else raw.footTapPx, raw.tapLabel, raw.tapScale)
                legs = assessed.legs
            } else if (track != null) {
                legs = legModel(a.frames, track.personIndex, track.side, size.width, size.height, mv, mp.legs, emptyList(), hullBoat, true, LegExtra(tapBoat, if (raw.footAuto) null else raw.footTapPx))
            }
            val coreMs = (nl.roeicoach.core.MonoClock.nanoTime() - t0) / 1_000_000
            return AnalysisResult(
                fileName, raw.video, raw.fps, params, raw, a.frames, track, strokes, cycles, assessed, legs,
                DoubleArray(a.frames.size) { a.frames[it].timeSec }, coreMs, mode, hullBoat, tapBoat,
            )
        }
    }
}
