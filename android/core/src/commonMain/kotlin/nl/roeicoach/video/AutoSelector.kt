package nl.roeicoach.video

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Automatische roeierkeuze voor de Ergometer-stand (telefoon op een statief, de roeier zit zelf op de ergometer en kan niet tikken). Pure logica, zonder Android: de engine voert
 * elke ca. 3 s^-1 de gevonden personen in, de selector volgt ze als sporen en kiest zodra er een duidelijke, stabiele winnaar is. Anders dan [AutoPick] (galerij: alleen bij precies één persoon) kiest
 * deze bij meerdere personen de beste, maar alleen bij een duidelijke voorsprong; bij twijfel blijft hij zoeken (de coach kan altijd tikken).
 *
 * Een persoon telt mee met een romplengte van minstens [minTorso] (fractie van de beeldhoogte) en zichtbaarheid van minstens [minVisibility]. Een spoor is stabiel na [stableSec] aaneengesloten
 * (gaten tot [gapSec]). Score = romplengte x centraliteit x (1 + beweging) x (1 + samenvallen met de halen van de ergometer). Beweging (0..1) is de bewogen afstand van het romp-midden in de laatste
 * [motionWindowSec] t.o.v. de romplengte; samenvallen (0..1) is het deel van de halen (uit de ergometer, zelfde tijdbasis) waarbij het spoor binnen [alignWindowSec] een keerpunt in zijn horizontale
 * beweging heeft. De heuristiek is eenvoudig en mag later verfijnd worden (onzeker, nog niet getest op echte opnames).
 */
class AutoSelector(
    private val stableSec: Double = 1.0,
    private val minTorso: Double = AutoPick.MIN_TORSO_FRACTION,
    private val minVisibility: Double = 0.5,
    private val gate: Double = 0.12,
    private val gapSec: Double = 0.8,
    private val winnerRatio: Double = 1.3,
    private val motionWindowSec: Double = 4.0,
    private val alignWindowSec: Double = 0.5,
) {
    /** Een gevonden persoon: midden van de romp (genormaliseerd), romplengte als fractie van de beeldhoogte en gemiddelde zichtbaarheid van de belangrijkste punten (0..1). */
    class Candidate(val x: Double, val y: Double, val torsoFrac: Double, val visibility: Double = 1.0)

    sealed interface Status {
        data object NoPerson : Status

        /** Er is een persoon (of meer) maar nog niet stabiel genoeg: `progress` 0..1 van de beste. */
        class Stabilizing(val progress: Double, val count: Int) : Status

        /** Meerdere gelijkwaardige personen: nog geen duidelijke winnaar. */
        class Ambiguous(val count: Int) : Status
        class Chosen(val x: Double, val y: Double, val count: Int) : Status
    }

    private class Track(var x: Double, var y: Double, val firstT: Double, var lastT: Double, var torso: Double) {
        val hist = ArrayList<Triple<Double, Double, Double>>()
    }

    private val tracks = ArrayList<Track>()

    fun reset() { tracks.clear() }

    /** `strokeTimes`: tijden van de halen van de ergometer in dezelfde tijdbasis als `t` (leeg als niet bekend). */
    fun update(t: Double, candidates: List<Candidate>, strokeTimes: List<Double> = emptyList()): Status {
        tracks.removeAll { t - it.lastT > gapSec }
        val valid = candidates.filter { it.torsoFrac >= minTorso && it.visibility >= minVisibility }
        val used = HashSet<Track>()
        val now = ArrayList<Track>()
        for (c in valid) {
            var best: Track? = null
            var bd = Double.MAX_VALUE
            for (tr in tracks) {
                if (tr in used) continue
                val d = hypot(tr.x - c.x, tr.y - c.y)
                if (d < bd && d <= gate) { bd = d; best = tr }
            }
            val tr = best ?: Track(c.x, c.y, t, t, c.torsoFrac).also { tracks.add(it) }
            used.add(tr)
            tr.x = c.x; tr.y = c.y; tr.lastT = t; tr.torso = c.torsoFrac
            tr.hist.add(Triple(t, c.x, c.y))
            while (tr.hist.size > 2 && t - tr.hist.first().first > max(motionWindowSec, 10.0)) tr.hist.removeAt(0)
            now.add(tr)
        }
        if (now.isEmpty()) return Status.NoPerson
        val stable = now.filter { t - it.firstT >= stableSec }
        if (stable.isEmpty()) return Status.Stabilizing(min(1.0, now.maxOf { (t - it.firstT) / stableSec }), now.size)
        val scored = now.map { it to score(it, t, strokeTimes) }.sortedByDescending { it.second }
        val (best, bs) = scored[0]
        if (best !in stable) return Status.Stabilizing(min(1.0, (t - best.firstT) / stableSec), now.size)
        if (scored.size > 1 && bs < winnerRatio * scored[1].second) return Status.Ambiguous(now.size)
        return Status.Chosen(best.x, best.y, now.size)
    }

    private fun score(tr: Track, t: Double, strokeTimes: List<Double>): Double {
        val central = 1.0 - min(abs(tr.x - 0.5), 0.5)
        val recent = tr.hist.filter { t - it.first <= motionWindowSec }
        val range = if (recent.size < 2) 0.0 else (recent.maxOf { it.second } - recent.minOf { it.second }) + (recent.maxOf { it.third } - recent.minOf { it.third })
        val motion = min(1.0, range / (0.5 * max(tr.torso, 1e-6)))
        return tr.torso * central * (1.0 + motion) * (1.0 + alignment(tr, strokeTimes))
    }

    /** Deel van de halen (binnen het bereik van het spoor) met een keerpunt van de x-beweging van het spoor binnen [alignWindowSec]. */
    private fun alignment(tr: Track, strokeTimes: List<Double>): Double {
        val h = tr.hist
        if (h.size < 5) return 0.0
        val turns = ArrayList<Double>()
        for (i in 1 until h.size - 1) {
            val a = h[i - 1].second; val b = h[i].second; val c = h[i + 1].second
            if ((b > a && b >= c || b < a && b <= c) && max(abs(b - a), abs(b - c)) > 0.004) turns.add(h[i].first)
        }
        val inRange = strokeTimes.filter { it >= h.first().first && it <= h.last().first }
        if (inRange.size < 3) return 0.0
        return inRange.count { s -> turns.any { abs(it - s) <= alignWindowSec } }.toDouble() / inRange.size
    }
}
