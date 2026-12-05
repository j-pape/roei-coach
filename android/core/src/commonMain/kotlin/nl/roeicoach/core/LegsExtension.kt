// Correspondeert met lab/src/analysis/legsExtension.ts
// Moment waarop de benen gestrekt zijn (besluit coach, optie C, uitgewerkt als B-toewijzing): daarna rapporteren we de benen niet meer.
// Regel en onderbouwing: docs/analyse-algoritmes.md 16.4b en docs/uitleg-benen-einde-haal.md.
package nl.roeicoach.core

data class LegsExtParams(
    /** Zichtbaarheid (heup en enkel) voor een meetpunt van de rechte afstand heup-enkel. */
    val minVisibility: Double = 0.5,
    /** Venster (beelden, gecentreerd) van het voortschrijdend gemiddelde op de afstand heup-enkel. */
    val smoothFrames: Int = 5,
    /** Minimaal aantal geldige (gladgestreken) punten in de drive; minder = terugval op het huidige gedrag (≈). */
    val minValid: Int = 5,
    /** Gestrekt = eerste moment waarop de gladgestreken afstand >= (maximum in de drive) - tolT (in T). */
    val tolT: Double = 0.05,
    /** De afstand moet vóór het maximum minstens zoveel T gegroeid zijn; anders geen plateau aan te wijzen (terugval, ≈). */
    val minRiseT: Double = 0.15,
    /** Een gladgestreken afstand heup-enkel boven dit maximum (T) is geen been: de enkel is onbetrouwbaar, terugval (≈). */
    val maxReachT: Double = 1.8,
)
val DEFAULT_LEGS_EXT = LegsExtParams()

class LegsExtension(
    /** Tijdstip waarop de benen gestrekt zijn; null = niet vast te stellen (terugval op het huidige gedrag). */
    val sec: Double?,
    /** true = terugval: het einde van de beenfase is onzeker (≈). */
    val uncertain: Boolean,
)

private val LEGS_EXT_FALLBACK = LegsExtension(null, true)

/** Detectie in [catchSec, finishSec]. Zonder `reach` in de reeks (handgemaakte reeksen) is er geen uitspraak mogelijk: terugval. */
fun legsExtension(series: SegmentSeries, catchSec: Double, finishSec: Double, p: LegsExtParams = DEFAULT_LEGS_EXT): LegsExtension {
    val reach = series.reach
    if (reach.size != series.times.size) return LEGS_EXT_FALLBACK
    val idx = series.times.indices.filter { series.times[it] >= catchSec - 1e-9 && series.times[it] <= finishSec + 1e-9 }
    val half = p.smoothFrames shr 1
    val sm: List<Double?> = idx.indices.map { j ->
        var s = 0.0
        var n = 0
        for (q in maxOf(0, j - half)..minOf(idx.size - 1, j + half)) { val r = reach[idx[q]]; if (r != null) { s += r; n++ } }
        if (n >= 3) s / n else null
    }
    if (sm.count { it != null } < p.minValid) return LEGS_EXT_FALLBACK
    var iMax = -1
    sm.forEachIndexed { j, v -> if (v != null && (iMax < 0 || v > sm[iMax]!!)) iMax = j }
    val max = sm[iMax]!!
    var min = Double.POSITIVE_INFINITY
    for (j in 0..iMax) { val v = sm[j]; if (v != null && v < min) min = v }
    if (max - min < p.minRiseT || max > p.maxReachT) return LEGS_EXT_FALLBACK
    val j = sm.indexOfFirst { it != null && it >= max - p.tolT }
    return LegsExtension(series.times[idx[j]], false)
}

class CutLegs(val legs: List<Double?>, val rest: List<Double?>)

/**
 * Benensnelheid na het strekmoment is n.v.t.: vanaf `extSec` tot de finish (en daarna zolang de benen nog positief bewegen) wordt de beensnelheid 0.
 * `rest` = origineel - nieuw ("niet toegewezen"): legs + rest = de gemeten beensnelheid. `untilSec` = einde van de haal (volgende catch).
 * Zonder `extSec` (null) is `legs` ongewijzigd en `rest` 0.
 */
fun cutLegs(times: List<Double>, legs: List<Double?>, extSec: Double?, finishSec: Double, untilSec: Double = Double.POSITIVE_INFINITY): CutLegs {
    if (extSec == null) return CutLegs(legs.toList(), legs.map { if (it == null) null else 0.0 })
    var done = false
    val out = ArrayList<Double?>(times.size)
    val rest = ArrayList<Double?>(times.size)
    for (i in times.indices) {
        val v = legs[i]
        val t = times[i]
        var cut = false
        if (!done && t >= extSec - 1e-9 && t < untilSec) {
            if (t <= finishSec + 1e-9) cut = true
            else if (v != null && v > 0) cut = true
            else if (v != null) done = true
        }
        out.add(if (v == null) null else if (cut) 0.0 else v)
        rest.add(if (v == null) null else if (cut) v else 0.0)
    }
    return CutLegs(out, rest)
}
