// Correspondeert met lab/src/analysis/strokeEvents.ts
package nl.roeicoach.core

import kotlin.math.abs

/**
 * Waar catch en finish op liggen (`StrokeParams.eventDefinition`).
 *
 * - [HAND_EXTREMA] (standaard): extrema van de handpositie (handen het verst naar voren / achteren). Dat is 215 tot 250 ms (catch) en 270 tot 295 ms
 *   (finish) later dan blad in/uit het water volgens de coach, en niet voor elke roeier even veel.
 * - [BLADE]: catch = grootste stijgsnelheid, finish = grootste daalsnelheid van de polshoogte boven de heup (zie [refineStrokeEvents]).
 *   Alleen gevalideerd met `StrokeMethod.Hand`; bij `StrokeMethod.Cycle` doet de optie niets.
 */
enum class EventDefinition(val id: String) { HAND_EXTREMA("hand"), BLADE("blade") }

/** Parameters van [refineStrokeEvents]. */
data class BladeEventParams(
    /** Gauss-gladstrijking (s) van de handhoogte vóór het differentiëren. */
    val smoothingSigmaSec: Double = 0.08,
    /** Zoekvenster voor de catch rond het anker (maximum van de handpositie): `catchBackSec` ervoor tot `catchFwdSec` erna. */
    val catchBackSec: Double = 0.6,
    val catchFwdSec: Double = 0.45,
    /** Idem voor de finish (minimum van de handpositie). */
    val finishBackSec: Double = 0.6,
    val finishFwdSec: Double = 0.2,
    /** Samples verder uit elkaar dan dit (s) worden niet gebruikt voor een afgeleide of parabool. */
    val maxGapSec: Double = 0.25,
)

val DEFAULT_BLADE_EVENTS = BladeEventParams()

/** Hoogte van de pols boven de heup in romplengtes (omhoog = positief), per frame; null bij onvoldoende zichtbaarheid. */
fun handHeightSeries(frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, minVisibility: Double): List<Double?> {
    val idx = sideIndices(side)
    return frames.map { f ->
        val p = f.persons.getOrNull(personIndex)?.smoothed ?: return@map null
        fun get(i: Int): Pt? = if (p[i].v >= minVisibility) Pt(p[i].x * width, p[i].y * height) else null
        val sh = get(idx.shoulder)
        val hp = get(idx.hip)
        val wr = get(idx.wrist)
        if (sh == null || hp == null || wr == null) return@map null
        val torso = dist(sh, hp)
        if (torso > 1e-6) -(wr.y - hp.y) / torso else null
    }
}

/** Centrale differentie op de gladgestreken samples; NaN waar de buren verder dan `maxGapSec` liggen. */
private fun derivative(sm: List<Sample>, maxGapSec: Double): List<Sample> =
    sm.mapIndexed { i, s ->
        val a = sm[maxOf(0, i - 1)]
        val b = sm[minOf(sm.size - 1, i + 1)]
        val dt = b.t - a.t
        Sample(s.t, if (dt > 0 && dt < maxGapSec) (b.v - a.v) / dt else Double.NaN)
    }

/** Extremum (max of min) binnen [t0, t1], met parabool door de drie buurpunten verfijnd; NaN als er niets geldigs ligt. */
private fun extremumTime(s: List<Sample>, t0: Double, t1: Double, max: Boolean, maxGapSec: Double): Double {
    var best = -1
    for (i in s.indices) {
        val x = s[i]
        if (x.t < t0 || x.t > t1 || !x.v.isFinite()) continue
        if (best < 0 || (if (max) x.v > s[best].v else x.v < s[best].v)) best = i
    }
    if (best < 0) return Double.NaN
    val c = s[best]
    val a = s.getOrNull(best - 1)
    val b = s.getOrNull(best + 1)
    if (a == null || b == null || !a.v.isFinite() || !b.v.isFinite() || c.t - a.t > maxGapSec || b.t - c.t > maxGapSec) return c.t
    val denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
    if (denom == 0.0) return c.t
    val qa = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
    val qb = (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
    if (qa == 0.0) return c.t
    val tStar = -qb / (2 * qa)
    return if (tStar > a.t && tStar < b.t) tStar else c.t
}

private class Anchor(val isCatch: Boolean, val e: StrokeEvent)

/**
 * Verplaatst elke catch naar de grootste stijgsnelheid en elke finish naar de grootste daalsnelheid van de handhoogte, binnen een venster rond het
 * oorspronkelijke event. Vindt een event niets, of zou de volgorde catch < finish < catch breken, dan blijft het oorspronkelijke tijdstip staan.
 * De halen worden daarna opnieuw samengesteld (SPM en voortschrijdende SPM uit de nieuwe catches).
 */
fun refineStrokeEvents(
    times: List<Double>,
    handHeight: List<Double?>,
    res: StrokeResult,
    strokeParams: StrokeParams,
    p: BladeEventParams = DEFAULT_BLADE_EVENTS,
): StrokeResult {
    val raw = ArrayList<Sample>()
    for (i in times.indices) {
        val v = handHeight[i]
        if (v != null && v.isFinite()) raw.add(Sample(times[i], v))
    }
    if (raw.size < 5 || (res.catches.isEmpty() && res.finishes.isEmpty())) return res
    val d = derivative(gaussSmooth(raw, p.smoothingSigmaSec), p.maxGapSec)

    val all = (res.catches.map { Anchor(true, it) } + res.finishes.map { Anchor(false, it) }).sortedBy { it.e.timeSec }
    val t = DoubleArray(all.size) { i ->
        val a = all[i]
        val r = if (a.isCatch) extremumTime(d, a.e.timeSec - p.catchBackSec, a.e.timeSec + p.catchFwdSec, true, p.maxGapSec)
        else extremumTime(d, a.e.timeSec - p.finishBackSec, a.e.timeSec + p.finishFwdSec, false, p.maxGapSec)
        if (r.isFinite()) r else a.e.timeSec
    }
    // volgorde bewaken: wie zijn voorganger niet passeert (strikt later) blijft, anders terug naar het anker (eerst zichzelf, dan de voorganger)
    for (i in 1 until t.size) {
        if (t[i] > t[i - 1]) continue
        t[i] = all[i].e.timeSec
        if (t[i] <= t[i - 1]) t[i - 1] = all[i - 1].e.timeSec
    }
    val catches = ArrayList<StrokeEvent>()
    val finishes = ArrayList<StrokeEvent>()
    all.forEachIndexed { i, a -> (if (a.isCatch) catches else finishes).add(StrokeEvent(t[i], a.e.value)) }
    return StrokeResult(catches, finishes, assembleStrokes(catches, finishes, strokeParams))
}

/** Zet de eventdefinitie van een parameterset: de ene instelling waarmee de app tussen handextrema en blad kan wisselen (werkt voor de galerij én live). */
fun AnalysisParams.withEventDefinition(def: EventDefinition): AnalysisParams = copy(strokes = strokes.copy(eventDefinition = def))
