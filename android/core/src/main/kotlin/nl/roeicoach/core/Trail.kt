// Spoor-modi van de speler: de hand (pols) of de rompijn (schouder-heup) van elk beeld blijft achter en vervaagt lineair over precies één haal.
package nl.roeicoach.core

enum class TrailMode(val id: String) { Normal("normal"), Hand("hand"), Back("back") }

/** Een beeld in het spoor: index in de tijdreeks, leeftijd (s) t.o.v. de afspeeltijd en dekking (1 bij leeftijd 0, 0 bij leeftijd = haalduur). */
class TrailSample(val index: Int, val ageSec: Double, val alpha: Double)

object TrailMath {
    /**
     * De beelden die bij afspeeltijd `t` in het spoor horen: elk beeld met tijd <= t en leeftijd < `durationSec` (oudere vallen af), van oud naar nieuw. Wordt bij elke aanroep
     * opnieuw uit de tijdreeks opgebouwd (geen opgebouwde tekenstaat), dus pauzeren, zoeken, een haal herhalen en draaien geven altijd het juiste spoor.
     */
    fun window(times: DoubleArray, t: Double, durationSec: Double): List<TrailSample> {
        if (times.isEmpty() || durationSec <= 0) return emptyList()
        // laatste index met tijd <= t
        var lo = 0
        var hi = times.size - 1
        if (times[0] > t) return emptyList()
        while (lo < hi) { val m = (lo + hi + 1) shr 1; if (times[m] <= t) lo = m else hi = m - 1 }
        val out = ArrayList<TrailSample>()
        var i = lo
        while (i >= 0) {
            val age = t - times[i]
            if (age >= durationSec) break
            out.add(TrailSample(i, age, 1.0 - age / durationSec))
            i--
        }
        out.reverse()
        return out
    }

    /** Haalduur voor het spoor: catch tot volgende catch van de haal waarin `t` valt; anders 60 / gemiddelde SPM van de sessie; anders 2,2 s. */
    fun durationAt(cycles: List<Cycle>, t: Double, meanSpm: Double?): Double {
        val c = cycles.firstOrNull { t >= it.catchSec && t < it.nextCatchSec }
        if (c != null) return c.nextCatchSec - c.catchSec
        if (meanSpm != null && meanSpm > 1) return 60.0 / meanSpm
        if (cycles.isNotEmpty()) return cycles.map { it.nextCatchSec - it.catchSec }.average()
        return 2.2
    }
}
