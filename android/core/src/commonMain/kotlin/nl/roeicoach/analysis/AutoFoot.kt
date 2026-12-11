package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.Frame
import nl.roeicoach.core.LegModel
import nl.roeicoach.core.LegExtra
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.analyse
import nl.roeicoach.core.buildBoatFrame
import nl.roeicoach.core.legModel
import nl.roeicoach.core.paramsForMode

/**
 * Automatic boat point ("auto foot stretcher"): on a bicycle a precise tap on the foot stretcher is not feasible, so the app seeds the point itself.
 * After the first [MIN_STROKES] strokes the leg model (:core, `legModel`) estimates where the foot is in the image (foot anchor = robust median of the
 * ankles, combined with the catch geometry); at that spot `HullStep.seedTap` starts the point tracker. If the tracker loses its reliability
 * ([HullStep.tapLost]), it is re-seeded from the then-current anchor. In :core it is an ordinary tapped boat frame (`BoatKind.Tap`)
 * that is chosen per stroke only when the hull reference fails the physical checks (§3b fallback); the source is called "auto-voetenbord"
 * and counts with a lower a-priori confidence ([AUTO_CONFIDENCE_SCALE]) than a real tap.
 */
class AutoFoot(private val vw: Int, private val vh: Int, private val step: HullStep) {
    private var lastTryAt = -RETRY_FRAMES
    var tries = 0; private set
    var tryNs = 0L; private set

    /** Call after each frame with all raw frames so far (only the last window is used). */
    fun onFrame(frames: List<RawFrame>, size: VideoSize, params: AnalysisParams) {
        val n = frames.size
        if (step.tapActive && !step.tapLost) return
        if (n < MIN_FRAMES || n - lastTryAt < RETRY_FRAMES) return
        lastTryAt = n
        val t0 = nl.roeicoach.core.MonoClock.nanoTime()
        val p = estimate(frames, size, params)
        if (p != null) step.seedTap(p)
        tries++
        tryNs += nl.roeicoach.core.MonoClock.nanoTime() - t0
    }

    /** Location of the foot in the last frame (pixels of the displayed image), or null if there is no reliable estimate yet. */
    fun estimate(frames: List<RawFrame>, size: VideoSize, params: AnalysisParams): Pt? {
        val window = if (frames.size > WINDOW_FRAMES) frames.subList(frames.size - WINDOW_FRAMES, frames.size) else frames
        val mp = paramsForMode(AnalysisMode.Live, params)
        val a = analyse(window, size, mp.analysis)
        val track = a.derived.tracks.firstOrNull() ?: return null
        val catches = a.derived.strokes.strokes.map { it.catchTimeSec }
        val mv = mp.analysis.signals.minVisibility
        val hullBoat = if (a.frames.any { it.boat != null }) buildBoatFrame(a.frames, track.personIndex, track.side, size.width, size.height, mp.analysis.boat) else null
        val legs = legModel(a.frames, track.personIndex, track.side, size.width, size.height, mv, mp.legs, catches, hullBoat, true, LegExtra())
        return seedFrom(legs, a.frames, a.derived.strokes.strokes.size)?.px
    }

    /** Where and when the foot point was estimated (pixels of the displayed image, time of that frame). */
    class Seed(val px: Pt, val timeSec: Double)

    companion object {
        /**
         * Foot point from a leg model: the last frame with a model foot (not older than half a second, with person), only after [MIN_STROKES] strokes
         * and if the model has an anchor (ankles and/or catch geometry).
         */
        fun seedFrom(legs: LegModel?, frames: List<Frame>, strokeCount: Int): Seed? {
            if (legs == null || strokeCount < MIN_STROKES || frames.isEmpty()) return null
            if (legs.thighT == null || legs.anchorInfo.used == "none") return null
            val last = legs.foot.indices.reversed().firstOrNull { legs.foot[it] != null } ?: return null
            if (last >= frames.size || last < frames.size - 15 || frames[last].persons.isEmpty()) return null
            return Seed(legs.foot[last]!!, frames[last].timeSec)
        }

        /** Like [seedFrom], with the reason if there is no foot point (for the Analysis info). */
        fun seedDiagnose(legs: LegModel?, frames: List<Frame>, strokeCount: Int): Pair<Seed?, String?> {
            if (strokeCount < MIN_STROKES) return null to "te weinig halen in het venster ($strokeCount < $MIN_STROKES)"
            if (legs == null) return null to "geen beenmodel (geen roeier of zijde bepaald)"
            if (legs.thighT == null || legs.shankT == null) return null to "beenlengtes onbekend (te weinig zichtbare heup-knie-enkel-punten)"
            if (legs.anchorInfo.used == "none") return null to "voetanker onbekend (geen enkels of catch-geometrie)"
            val last = legs.foot.indices.reversed().firstOrNull { legs.foot[it] != null } ?: return null to "geen voetpunt in het model"
            if (last >= frames.size) return null to "model en beelden lopen niet gelijk"
            if (last < frames.size - 15) return null to "laatste voetpunt te oud (${frames.size - 1 - last} beelden)"
            if (frames[last].persons.isEmpty()) return null to "geen roeier in het laatste beeld"
            return Seed(legs.foot[last]!!, frames[last].timeSec) to null
        }

        /** Hip-foot distance (in trunk lengths) of the fallback estimate: on average ~0.7 x (thigh + shank) of a seated rower. */
        const val FALLBACK_REACH_T = 1.2

        /**
         * Fallback estimate without leg model: the foot lies on the foot side of the hip (direction from `Track.direction`), at ~[FALLBACK_REACH_T] trunk lengths and slightly
         * below hip height. The boat point need not hit the foot exactly: the point tracker serves as boat reference (a rigid piece of boat near the rower); a
         * wrong point drops out in the stroke assessment (§3b fallback to the hull or the hip mean).
         */
        fun fallbackFromHip(frames: List<Frame>, track: nl.roeicoach.core.Track?, width: Double, height: Double): Seed? {
            if (track == null) return null
            val idx = nl.roeicoach.core.sideIndices(track.side)
            val recent = frames.takeLast(10).filter { it.persons.isNotEmpty() }
            val hips = ArrayList<Pt>(); val torsos = ArrayList<Double>()
            for (f in recent) {
                val p = f.persons[0].smoothed
                if (p[idx.hip].v < 0.3 || p[idx.shoulder].v < 0.3) continue
                val h = Pt(p[idx.hip].x * width, p[idx.hip].y * height)
                hips.add(h); torsos.add(kotlin.math.hypot(h.x - p[idx.shoulder].x * width, h.y - p[idx.shoulder].y * height))
            }
            if (hips.size < 3) return null
            val hx = hips.map { it.x }.sorted()[hips.size / 2]; val hy = hips.map { it.y }.sorted()[hips.size / 2]
            val t = torsos.sorted()[torsos.size / 2]
            return Seed(Pt(hx + track.direction * FALLBACK_REACH_T * t, hy + 0.15 * t), recent.last().timeSec)
        }

        const val MIN_STROKES = 2
        /** First attempt after 3 s (at 30 fps), then every second. */
        const val MIN_FRAMES = 90
        const val RETRY_FRAMES = 30
        /** Last 10 s. */
        const val WINDOW_FRAMES = 300
        /** Multiplier on the confidence of the automatic boat point relative to a real tap. */
        const val AUTO_CONFIDENCE_SCALE = 0.7
    }
}
