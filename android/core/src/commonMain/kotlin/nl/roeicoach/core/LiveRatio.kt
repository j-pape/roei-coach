// Verhouding haal : recover voor de live-weergave (alleen in Kotlin, geen lab-tweeling).
// Definitie: haal = finish min catch, recover = volgende catch min finish (zie `Stroke`); de getoonde waarde is recover/haal over de som van de laatste
// `WINDOW` aaneengesloten halen ("1 : 2,1"). Dezelfde definitie van catch en finish als de galerij: Live en de latere analyse zijn dus vergelijkbaar.
package nl.roeicoach.core

import kotlin.math.abs

object LiveRatio {
    /** Aantal opeenvolgende halen waarover gesommeerd wordt. */
    const val WINDOW = 4

    /** Maximaal verschil (s) tussen de volgende catch van een haal en de catch van de volgende om ze aaneengesloten te noemen. */
    private const val ADJACENT_SEC = 0.05

    /** Recover per haal (som recover / som haal) over de laatste [WINDOW] aaneengesloten halen; null bij te weinig halen of ongeldige tijden. */
    fun recoveryPerDrive(strokes: List<Stroke>): Double? {
        val last = chainTail(strokes) ?: return null
        return recoveryPerDrive(last.map { it.driveDurationSec }, last.map { it.recoveryDurationSec })
    }

    /** Idem uit losse tijden (bijv. de PM5: drive- en recoverytijd per haal); gebruikt de laatste [WINDOW] waarden, null als er minder zijn of de tijden niet kloppen. */
    fun recoveryPerDrive(driveSec: List<Double>, recoverySec: List<Double>): Double? {
        if (driveSec.size < WINDOW || recoverySec.size < WINDOW) return null
        val d = driveSec.takeLast(WINDOW)
        val r = recoverySec.takeLast(WINDOW)
        if (d.any { !(it > 0.0) || !it.isFinite() } || r.any { !(it > 0.0) || !it.isFinite() }) return null
        return r.sum() / d.sum()
    }

    /** De laatste [WINDOW] halen als ze aaneensluiten (de volgende catch van de ene is de catch van de volgende), anders null. */
    private fun chainTail(strokes: List<Stroke>): List<Stroke>? {
        if (strokes.size < WINDOW) return null
        val t = strokes.takeLast(WINDOW)
        for (i in 1 until t.size) if (abs(t[i - 1].nextCatchTimeSec - t[i].catchTimeSec) > ADJACENT_SEC) return null
        return t
    }

    /** "1 : 2,1" (komma als decimaalteken, een decimaal); zonder waarde (of een onzinnige) "—". */
    fun format(recoveryPerDrive: Double?): String {
        val r = recoveryPerDrive
        if (r == null || !r.isFinite() || r <= 0.0 || r > 99.0) return "—"
        return "1 : " + formatFixed(r, 1).replace('.', ',')
    }
}
