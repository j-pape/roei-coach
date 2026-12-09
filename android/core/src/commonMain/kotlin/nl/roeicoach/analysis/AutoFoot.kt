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
 * Automatisch bootpunt ("auto-voetenbord"): op een fiets is een precieze tik op het voetenbord niet te doen, dus zaait de app het punt zelf.
 * Na de eerste [MIN_STROKES] halen schat het beenmodel (:core, `legModel`) waar de voet in beeld staat (voetanker = robuuste mediaan van de
 * enkels, gecombineerd met de catch-geometrie); op die plek start `HullStep.seedTap` de puntvolger. Verliest de volger zijn betrouwbaarheid
 * ([HullStep.tapLost]), dan wordt opnieuw gezaaid vanaf het dan geldende anker. In :core is het een gewoon getikt bootkader (`BoatKind.Tap`)
 * dat per haal alleen wordt gekozen als de romp-referentie de fysische controles niet haalt (§3b-terugval); de bron heet "auto-voetenbord"
 * en telt met een lagere a-priori-confidence ([AUTO_CONFIDENCE_SCALE]) dan een echte tik.
 */
class AutoFoot(private val vw: Int, private val vh: Int, private val step: HullStep) {
    private var lastTryAt = -RETRY_FRAMES
    var tries = 0; private set
    var tryNs = 0L; private set

    /** Aanroepen na elk beeld met alle ruwe frames tot nu toe (alleen het laatste venster wordt gebruikt). */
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

    /** Plek van de voet in het laatste beeld (pixels van het getoonde beeld), of null als er nog geen betrouwbare schatting is. */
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

    /** Waar en wanneer het voetpunt geschat is (pixels van het getoonde beeld, tijd van dat beeld). */
    class Seed(val px: Pt, val timeSec: Double)

    companion object {
        /**
         * Voetpunt uit een beenmodel: het laatste beeld met een modelvoet (niet ouder dan een halve seconde, met persoon), pas na [MIN_STROKES] halen
         * en als het model een anker heeft (enkels en/of catch-geometrie).
         */
        fun seedFrom(legs: LegModel?, frames: List<Frame>, strokeCount: Int): Seed? {
            if (legs == null || strokeCount < MIN_STROKES || frames.isEmpty()) return null
            if (legs.thighT == null || legs.anchorInfo.used == "none") return null
            val last = legs.foot.indices.reversed().firstOrNull { legs.foot[it] != null } ?: return null
            if (last >= frames.size || last < frames.size - 15 || frames[last].persons.isEmpty()) return null
            return Seed(legs.foot[last]!!, frames[last].timeSec)
        }

        /** Zoals [seedFrom], met de reden als er geen voetpunt is (voor de Analyse-info). */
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

        /** Afstand heup-voet (in romplengtes) van de noodschatting: gemiddeld ~0,7 x (dij + scheen) van een zittende roeier. */
        const val FALLBACK_REACH_T = 1.2

        /**
         * Noodschatting zonder beenmodel: de voet ligt aan de voetenkant van de heup (richting uit `Track.direction`), op ~[FALLBACK_REACH_T] romplengtes en iets
         * onder heuphoogte. Het bootpunt hoeft de voet niet precies te raken: de puntvolger dient als bootreferentie (een rigide stuk boot bij de roeier); een
         * verkeerd punt valt in de haalbeoordeling af (§3b-terugval op de romp of het heupgemiddelde).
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
        /** Eerste poging na 3 s (bij 30 fps), daarna elke seconde. */
        const val MIN_FRAMES = 90
        const val RETRY_FRAMES = 30
        /** Laatste 10 s. */
        const val WINDOW_FRAMES = 300
        /** Vermenigvuldiger op de confidence van het automatische bootpunt t.o.v. een echte tik. */
        const val AUTO_CONFIDENCE_SCALE = 0.7
    }
}
