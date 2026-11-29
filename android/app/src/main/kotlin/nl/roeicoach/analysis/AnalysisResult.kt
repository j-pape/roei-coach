package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.paramsForMode
import nl.roeicoach.core.AssessedStrokes
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Cycle
import nl.roeicoach.core.Frame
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

/** Alles wat het afspelen en de export nodig hebben, na de rekenkern uit :core. Alleen in het geheugen (Room komt later). */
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
    /** Beoordeling per haal (kwaliteit, bootreferentie-bron); null zonder halen. */
    val assessed: AssessedStrokes?,
    /** Beenmodel (heup-knie-voet) zoals getoond; null zonder persoon. */
    val legs: LegModel?,
    val times: DoubleArray,
    /** Rekentijd van de rekenkern (smoothing + haaldetectie + beoordeling) in ms. */
    val coreMs: Long,
    val mode: AnalysisMode = AnalysisMode.Live,
) {
    val strokeList: List<Stroke> get() = strokes.strokes
    val boatSource: BoatKind? get() = assessed?.boat?.source
    /** Vaste schaal voor de segmentgrafiek (romplengtes per seconde), zoals `segScale` in het lab: P95 van de positieve en P5 van de negatieve stapel. */
    val segScale: Pair<Double, Double> by lazy {
        val pos = ArrayList<Double>()
        val neg = ArrayList<Double>()
        for (p in assessed?.profiles ?: emptyList()) {
            if (!p.valid) continue
            for (i in p.legs.indices) {
                pos.add(maxOf(0.0, p.legs[i] ?: 0.0) + maxOf(0.0, p.trunk[i] ?: 0.0) + maxOf(0.0, p.arms[i] ?: 0.0))
                neg.add(minOf(0.0, p.legs[i] ?: 0.0) + minOf(0.0, p.trunk[i] ?: 0.0) + minOf(0.0, p.arms[i] ?: 0.0))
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
            val t0 = System.nanoTime()
            val size = VideoSize(raw.video.width.toDouble(), raw.video.height.toDouble())
            val a = analyse(raw.frames, size, params)
            val track = a.derived.tracks.firstOrNull()
            val strokes = a.derived.strokes
            val cycles = strokes.strokes.map { Cycle(it.catchTimeSec, it.finishTimeSec, it.nextCatchTimeSec) }
            val mv = params.signals.minVisibility
            var assessed: AssessedStrokes? = null
            var legs: LegModel? = null
            if (track != null && cycles.isNotEmpty()) {
                assessed = assessedProfiles(a.frames, track.personIndex, track.side, track.direction, size.width, size.height, mv, cycles, params.boat, mp.segments, mp.legs)
                legs = assessed.legs
            } else if (track != null) {
                legs = legModel(a.frames, track.personIndex, track.side, size.width, size.height, mv, mp.legs)
            }
            val coreMs = (System.nanoTime() - t0) / 1_000_000
            return AnalysisResult(
                fileName, raw.video, raw.fps, params, raw, a.frames, track, strokes, cycles, assessed, legs,
                DoubleArray(a.frames.size) { a.frames[it].timeSec }, coreMs, mode,
            )
        }
    }
}
