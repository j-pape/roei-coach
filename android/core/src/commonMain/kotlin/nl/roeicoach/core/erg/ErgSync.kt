// Ergometer-synchronisatie (stap A): apparaatklok -> telefoonklok (lineaire onderrand-fit), telefoonklok -> video (gegeven verschuiving), en de koppeling van halen
// aan de video: EXACT (PM5: begin krachtcurve <-> inpik) en PER_STROKE (FTMS: haalnummer <-> gedetecteerde haal). Alleen Kotlin, puur en deterministisch
// (geen klok, geen toeval). Wiskunde: docs/analyse-algoritmes.md hoofdstuk 20.
package nl.roeicoach.core.erg

import nl.roeicoach.core.roundHalfUp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object ErgMath {
    fun median(xs: List<Double>): Double {
        if (xs.isEmpty()) return Double.NaN
        val s = xs.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }

    /** Percentiel (q in 0..1) met lineaire interpolatie. */
    fun percentile(xs: List<Double>, q: Double): Double {
        if (xs.isEmpty()) return Double.NaN
        val s = xs.sorted()
        val p = q.coerceIn(0.0, 1.0) * (s.size - 1)
        val lo = p.toInt()
        val hi = min(lo + 1, s.size - 1)
        return s[lo] + (s[hi] - s[lo]) * (p - lo)
    }

    /** Robuuste sigma: 1,4826 x mediane absolute afwijking t.o.v. de mediaan. */
    fun madSigma(xs: List<Double>): Double {
        if (xs.isEmpty()) return Double.NaN
        val m = median(xs)
        return 1.4826 * median(xs.map { abs(it - m) })
    }

    /** Theil-Sen-helling (mediaan van alle paarhellingen); bij meer dan `maxPoints` punten gelijkmatig uitgedund (deterministisch). Null zonder bruikbare paren. */
    fun theilSen(x: List<Double>, y: List<Double>, maxPoints: Int = 400): Double? {
        val n = x.size
        val idx = if (n <= maxPoints) (0 until n).toList() else List(maxPoints) { it * (n - 1) / (maxPoints - 1) }
        val slopes = ArrayList<Double>()
        for (a in idx.indices) for (b in a + 1 until idx.size) {
            val dx = x[idx[b]] - x[idx[a]]
            if (abs(dx) > 1e-9) slopes += (y[idx[b]] - y[idx[a]]) / dx
        }
        return if (slopes.isEmpty()) null else median(slopes)
    }
}

enum class SyncQuality { GOOD, FAIR, POOR, NONE }

/** Een (apparaattijd, telefoontijd bij ontvangst)-paar voor de klokfit, beide in seconden. */
class ClockPair(val deviceSec: Double, val phoneSec: Double)

/**
 * Apparaatklok -> telefoonklok: `phone = phone0 + intercept + slope * (device - device0)`. Bluetooth-vertraging is altijd positief, dus de fit ligt aan de ONDERrand
 * van de punten (de snelste berichten), niet in het midden. `slope` - 1 is de drift (ppm = (slope-1)*1e6). `latencyMedianMs` = hoeveel de typische ontvangst boven de onderrand ligt.
 */
class ClockFit(
    private val device0: Double, private val phone0: Double, val interceptSec: Double, val slope: Double,
    val points: Int, val latencyMedianMs: Double, val segmentsSkipped: Int,
) {
    val driftPpm: Double get() = (slope - 1.0) * 1e6
    fun phoneAt(deviceSec: Double): Double = phone0 + interceptSec + slope * (deviceSec - device0)
    fun deviceAt(phoneSec: Double): Double = device0 + (phoneSec - phone0 - interceptSec) / slope
}

/** Telefoonklok -> videotijd: `video = phone + videoMinusPhoneSec`. De app levert dit uit de absolute cameraklok in de opnamegegevens (nog onzeker op enkele honderden ms). */
class PhoneVideoMap(val videoMinusPhoneSec: Double)

class StrokePair(val ergIndex: Int, val videoIndex: Int, val residualMs: Double)

class ExactSyncConfig(
    /** Zoekbereik voor de beginverschuiving (s): kleiner dan een halve haalperiode (3,3 s bij 18 spm). */
    val searchWindowSec: Double = 0.8,
    val scanStepSec: Double = 0.005,
    /** Breedte van de score-kernel bij het zoeken (s). */
    val kernelSec: Double = 0.15,
    /** Maximaal verschil om een haal aan een inpik te koppelen (s), eerste ronde. */
    val matchTolSec: Double = 0.25,
    val minMatches: Int = 3,
    /** Drift wordt pas geschat bij minstens zoveel koppelingen over minstens zoveel seconden (anders 0). */
    val driftMinMatches: Int = 8,
    val driftMinSpanSec: Double = 60.0,
)

class ExactSyncResult(
    /** Extra verschuiving (s) bovenop klokfit en telefoon->video, op `refVideoSec`. */
    val offsetSec: Double,
    val driftPpm: Double,
    val refVideoSec: Double,
    val manualOffsetMs: Double,
    val pairs: List<StrokePair>,
    val ergStrokesUsed: Int,
    val videoStrokes: Int,
    val residualSpreadMs: Double,
    val residualRmsMs: Double,
    val quality: SyncQuality,
    val clock: ClockFit,
    val phoneToVideo: PhoneVideoMap,
) {
    val matched: Int get() = pairs.size
    val autoOffsetMs: Double get() = offsetSec * 1000.0
    val totalOffsetMs: Double get() = autoOffsetMs + manualOffsetMs

    /** Videotijd (s) van een PM5-tijd (s) op het apparaat: klokfit + telefoon->video + gevonden verschuiving en drift + handmatige schuif. */
    fun videoTimeOfPm(pmSec: Double): Double {
        val pred = clock.phoneAt(pmSec) + phoneToVideo.videoMinusPhoneSec
        return pred + offsetSec + driftPpm * 1e-6 * (pred - refVideoSec) + manualOffsetMs / 1000.0
    }
}

class PerStrokeSyncConfig(
    /** Typische meldinterval van het apparaat (s): de stated precisie. */
    val updateIntervalSec: Double = 1.0,
    /** Maximaal aantal haalperioden waarover de verschuiving mag liggen. */
    val maxShift: Int = 8,
    val minMatches: Int = 3,
    /** Straf (in koppelingen) per haalperiode dat de verschuiving afwijkt van de verwachte. */
    val priorWeight: Double = 0.5,
    /**
     * Verwachte correctie (s) op de telefoon->video-schuif: de ergometer meldt een haal later dan de inpik, dus negatief. Standaard -(half meldinterval + 0,5 s)
     * (gemiddelde meldvertraging + geschatte vertraging inpik -> teller omhoog; ONZEKER, te meten met een echte WaterRower).
     */
    val priorOffsetSec: Double? = null,
) {
    companion object {
        /** Instelling voor een apparaat dat `rateHz` berichten per seconde stuurt (bv. `ErgCapabilities.updateRateHz`). */
        fun forRateHz(rateHz: Double) = PerStrokeSyncConfig(updateIntervalSec = 1.0 / rateHz)
    }
}

class PerStrokeSyncResult(
    /** Extra verschuiving (s): videotijd van haal i = telefoontijd + telefoon->video + offsetSec (+ handmatig). Bevat de gemiddelde meldvertraging (negatief). */
    val offsetSec: Double,
    val manualOffsetMs: Double,
    /** Mediaan van (videohaal - ergometerhaal) in indexen; 2 = de video begon twee halen eerder. */
    val shift: Int,
    val pairs: List<StrokePair>,
    val ergStrokes: Int,
    val videoStrokes: Int,
    val residualSpreadMs: Double,
    /** Gestelde precisie (s): max(meldinterval, 2 x spreiding). Toon als "synchronisatie per haal (± ca. x s)". */
    val precisionSec: Double,
    /** Verschil in tempo tussen ergometer- en videohalen (Theil-Sen-helling over de koppelingen, afwijking van 1 in %); null bij te weinig koppelingen of te korte tijdspanne. */
    val rateMismatchPct: Double?,
    /** Een tweede verschuiving past even goed op de tijden: de keuze rust dan alleen op de verwachte klokverschuiving. */
    val shiftIdentifiedByPriorOnly: Boolean,
    val quality: SyncQuality,
    val phoneToVideo: PhoneVideoMap,
) {
    val matched: Int get() = pairs.size
    val totalOffsetMs: Double get() = offsetSec * 1000.0 + manualOffsetMs
    fun videoTimeOfPhone(phoneSec: Double): Double = phoneSec + phoneToVideo.videoMinusPhoneSec + offsetSec + manualOffsetMs / 1000.0
}

object ErgSync {
    // ---- a) klokfit ----

    fun clockPairs(samples: List<ErgSample>): List<ClockPair> =
        samples.mapNotNull { s -> s.deviceElapsedSec?.let { ClockPair(it, s.phoneNanos / 1e9) } }

    /**
     * Onderrand-fit van telefoontijd tegen apparaattijd. Stappen: (1) stukken waar de apparaattijd terugspringt (> 0,5 s; nieuwe training) worden gesplitst en het langste
     * stuk gebruikt; (2) helling = Theil-Sen over de 30% punten met de laagste vertraging (eerst een Theil-Sen over alles voor de eerste inschatting); zonder 10 punten
     * over 10 s is de helling 1 (geen drift geschat); (3) offset = 5e percentiel van de resten (robuust voor uitschieters onder de rand). Minimaal 2 punten.
     */
    fun fitClock(pairs: List<ClockPair>): ClockFit? {
        if (pairs.size < 2) return null
        val segs = ArrayList<MutableList<ClockPair>>()
        var cur = mutableListOf(pairs[0])
        for (i in 1 until pairs.size) {
            if (pairs[i].deviceSec < pairs[i - 1].deviceSec - 0.5) { segs += cur; cur = mutableListOf() }
            cur += pairs[i]
        }
        segs += cur
        val seg = segs.maxByOrNull { it.size }!!
        if (seg.size < 2) return null
        val d0 = seg[0].deviceSec
        val p0 = seg[0].phoneSec
        val xs = seg.map { it.deviceSec - d0 }
        val ys = seg.map { it.phoneSec - p0 }
        var slope = 1.0
        if (seg.size >= 10 && xs.max() - xs.min() >= 10.0) {
            val b0 = ErgMath.theilSen(xs, ys) ?: 1.0
            val r0 = xs.indices.map { ys[it] - b0 * xs[it] }
            val thr = ErgMath.percentile(r0, 0.3)
            val low = r0.indices.filter { r0[it] <= thr }
            val b = if (low.size >= 6) ErgMath.theilSen(low.map { xs[it] }, low.map { ys[it] }) ?: b0 else b0
            slope = if (abs(b - 1.0) <= 0.01) b else 1.0
        }
        val r = xs.indices.map { ys[it] - slope * xs[it] }
        val a = ErgMath.percentile(r, 0.05)
        return ClockFit(d0, p0, a, slope, seg.size, (ErgMath.median(r) - a) * 1000.0, segs.size - 1)
    }

    // ---- gedeeld: koppelen ----

    /** Koppelt elke voorspelling aan de dichtstbijzijnde (gesorteerde) inpik binnen `tol`; een inpik hoort bij maximaal één haal (de dichtstbijzijnde wint). Geeft indexen of -1. */
    internal fun match(pred: DoubleArray, sortedCatches: DoubleArray, tol: Double): IntArray {
        val res = IntArray(pred.size) { -1 }
        val dist = DoubleArray(pred.size)
        for (i in pred.indices) {
            val j = nearest(sortedCatches, pred[i])
            if (j < 0) continue
            val d = abs(sortedCatches[j] - pred[i])
            if (d <= tol) { res[i] = j; dist[i] = d }
        }
        val best = HashMap<Int, Int>()
        for (i in pred.indices) {
            val j = res[i]
            if (j < 0) continue
            val k = best[j]
            if (k == null || dist[i] < dist[k]) best[j] = i
        }
        for (i in pred.indices) if (res[i] >= 0 && best[res[i]] != i) res[i] = -1
        return res
    }

    private fun nearest(a: DoubleArray, t: Double): Int {
        if (a.isEmpty()) return -1
        var lo = 0
        var hi = a.size - 1
        while (lo < hi) { val m = (lo + hi) shr 1; if (a[m] < t) lo = m + 1 else hi = m }
        return if (lo > 0 && abs(a[lo - 1] - t) <= abs(a[lo] - t)) lo - 1 else lo
    }

    private fun nearestDist(a: DoubleArray, t: Double): Double = if (a.isEmpty()) Double.POSITIVE_INFINITY else abs(a[nearest(a, t)] - t)

    // ---- c) EXACT ----

    /**
     * Koppelt de PM5-halen aan de video-inpikken. Per haal: begin curve (PM5-tijd) = einde drive - drivetijd -> telefoontijd via de klokfit -> videotijd via `phoneToVideo`.
     * Daarna: (1) grof zoeken van een constante verschuiving in +-`searchWindowSec` (score = som van kernel(afstand tot de dichtstbijzijnde inpik)); (2) ronden van
     * koppelen (een-op-een, nauwe poort), mediaan van de verschillen = verschuiving, Theil-Sen over de tijd = drift (alleen bij genoeg koppelingen en tijdspanne),
     * uitschieters (> max(3 sigma, 30 ms)) eruit. Geeft spreiding (robuuste sigma, ms) en kwaliteit. `manualOffsetMs` komt er altijd bovenop en beïnvloedt de fit niet.
     * `catchesVideoSec`: inpiktijden in videoseconden, oplopend.
     */
    fun syncExact(
        strokes: List<ErgStroke>, clock: ClockFit, phoneToVideo: PhoneVideoMap, catchesVideoSec: List<Double>, manualOffsetMs: Double = 0.0,
        cfg: ExactSyncConfig = ExactSyncConfig(),
    ): ExactSyncResult {
        val used = strokes.indices.filter { strokes[it].curveStartPmSec != null }
        val pred = DoubleArray(used.size) { clock.phoneAt(strokes[used[it]].curveStartPmSec!!) + phoneToVideo.videoMinusPhoneSec }
        val order = catchesVideoSec.indices.sortedBy { catchesVideoSec[it] }
        val cs = DoubleArray(order.size) { catchesVideoSec[order[it]] }
        fun none() = ExactSyncResult(0.0, 0.0, if (pred.isEmpty()) 0.0 else pred.average(), manualOffsetMs, emptyList(), used.size, cs.size, Double.NaN, Double.NaN, SyncQuality.NONE, clock, phoneToVideo)
        if (pred.size < cfg.minMatches || cs.size < cfg.minMatches) return none()

        // (1) grof zoeken, kleinste |verschuiving| bij gelijke score
        val steps = (cfg.searchWindowSec / cfg.scanStepSec).toInt()
        var off = 0.0
        var bestScore = -1.0
        for (k in 0..2 * steps) {
            val o = ((k + 1) / 2) * cfg.scanStepSec * (if (k % 2 == 1) 1 else -1)
            var s = 0.0
            for (p in pred) s += max(0.0, 1.0 - nearestDist(cs, p + o) / cfg.kernelSec)
            if (s > bestScore + 1e-9) { bestScore = s; off = o }
        }

        // (2) verfijnen
        var slope = 0.0
        var tRef = pred.average()
        var tol = cfg.matchTolSec
        repeat(5) {
            val corrected = DoubleArray(pred.size) { pred[it] + off + slope * (pred[it] - tRef) }
            val m = match(corrected, cs, tol)
            val idx = pred.indices.filter { m[it] >= 0 }
            if (idx.size < cfg.minMatches) return@repeat
            var t = idx.map { pred[it] }
            var r = idx.map { cs[m[it]] - pred[it] }
            for (pass in 0..1) {
                val tr = t.average()
                val span = t.max() - t.min()
                val sl = if (t.size >= cfg.driftMinMatches && span >= cfg.driftMinSpanSec) (ErgMath.theilSen(t, r) ?: 0.0).coerceIn(-2e-3, 2e-3) else 0.0
                val ic = ErgMath.median(r.indices.map { r[it] - sl * (t[it] - tr) })
                val res = r.indices.map { r[it] - (ic + sl * (t[it] - tr)) }
                tRef = tr; slope = sl; off = ic
                val sigma = ErgMath.madSigma(res)
                tol = (4 * sigma).coerceIn(0.06, cfg.matchTolSec)
                if (pass == 0) {
                    val keep = res.indices.filter { abs(res[it]) <= max(3 * sigma, 0.03) }
                    if (keep.size == t.size || keep.size < cfg.minMatches) return@repeat
                    t = keep.map { t[it] }
                    r = keep.map { r[it] }
                }
            }
        }

        // eindresultaat met de gevonden parameters
        val corrected = DoubleArray(pred.size) { pred[it] + off + slope * (pred[it] - tRef) }
        val m = match(corrected, cs, tol)
        val idx = pred.indices.filter { m[it] >= 0 }
        if (idx.size < cfg.minMatches) return none()
        val resMs = idx.map { (cs[m[it]] - corrected[it]) * 1000.0 }
        val spread = ErgMath.madSigma(resMs)
        val rms = kotlin.math.sqrt(resMs.sumOf { it * it } / resMs.size)
        val pairs = idx.mapIndexed { n, i -> StrokePair(used[i], order[m[i]], resMs[n]) }
        val frac = idx.size.toDouble() / min(pred.size, cs.size)
        val q = when {
            idx.size >= 8 && frac >= 0.7 && spread <= 40.0 -> SyncQuality.GOOD
            idx.size >= 5 && frac >= 0.5 && spread <= 100.0 -> SyncQuality.FAIR
            else -> SyncQuality.POOR
        }
        return ExactSyncResult(off, slope * 1e6, tRef, manualOffsetMs, pairs, pred.size, cs.size, spread, rms, q, clock, phoneToVideo)
    }

    // ---- d) PER_STROKE ----

    fun syncPerStroke(
        strokes: List<ErgStroke>, phoneToVideo: PhoneVideoMap, catchesVideoSec: List<Double>, manualOffsetMs: Double = 0.0, cfg: PerStrokeSyncConfig = PerStrokeSyncConfig(),
    ): PerStrokeSyncResult = syncPerStrokeTimes(strokes.map { it.phoneSec }, phoneToVideo, catchesVideoSec, manualOffsetMs, cfg)

    private class Cand(val off: Double, val m: IntArray, val matched: Int, val spread: Double, val score: Double)

    /**
     * Koppelt de tijden waarop de haalteller omhoog ging (telefoontijd, oplopend) aan de video-halen. Zoekt de verschuiving (kandidaten = verschillen tussen de eerste
     * ergometerhalen en alle video-halen, begrensd op `maxShift` periodes rond de verwachte correctie `priorOffsetSec`), verfijnt met de mediaan, en kiest op:
     * aantal koppelingen - spreiding/poort - straf voor afstand tot de verwachte verschuiving. Is een tweede verschuiving (>= een halve periode verderop) even goed, dan rust
     * de keuze alleen op de klok (`shiftIdentifiedByPriorOnly`). Het haaltempo (interval-verhouding) is een controle.
     */
    fun syncPerStrokeTimes(
        ergPhoneSec: List<Double>, phoneToVideo: PhoneVideoMap, catchesVideoSec: List<Double>, manualOffsetMs: Double = 0.0, cfg: PerStrokeSyncConfig = PerStrokeSyncConfig(),
    ): PerStrokeSyncResult {
        val e = DoubleArray(ergPhoneSec.size) { ergPhoneSec[it] + phoneToVideo.videoMinusPhoneSec }
        val order = catchesVideoSec.indices.sortedBy { catchesVideoSec[it] }
        val v = DoubleArray(order.size) { catchesVideoSec[order[it]] }
        fun none() = PerStrokeSyncResult(0.0, manualOffsetMs, 0, emptyList(), e.size, v.size, Double.NaN, cfg.updateIntervalSec, null, false, SyncQuality.NONE, phoneToVideo)
        if (e.size < cfg.minMatches || v.size < cfg.minMatches) return none()
        val period = ErgMath.median((1 until v.size).map { v[it] - v[it - 1] }).takeIf { it > 0.2 } ?: ErgMath.median((1 until e.size).map { e[it] - e[it - 1] })
        if (!(period > 0.2)) return none()
        val tol = max(0.25, min(1.5 * cfg.updateIntervalSec, 0.4 * period))
        val center = cfg.priorOffsetSec ?: -(0.5 * cfg.updateIntervalSec + 0.5)
        val maxOff = (cfg.maxShift + 0.5) * period

        val cands = ArrayList<Cand>()
        for (i in 0 until min(e.size, 5)) for (j in v.indices) {
            val o0 = v[j] - e[i]
            if (abs(o0 - center) > maxOff) continue
            var off = o0
            var m = IntArray(0)
            repeat(3) {
                m = match(DoubleArray(e.size) { e[it] + off }, v, tol)
                val r = e.indices.filter { m[it] >= 0 }.map { v[m[it]] - e[it] }
                if (r.size >= 2) off = ErgMath.median(r)
            }
            m = match(DoubleArray(e.size) { e[it] + off }, v, tol)
            val res = e.indices.filter { m[it] >= 0 }.map { v[m[it]] - e[it] - off }
            if (res.size < cfg.minMatches) continue
            val spread = ErgMath.madSigma(res)
            cands += Cand(off, m, res.size, spread, res.size - spread / tol - cfg.priorWeight * abs(off - center) / period)
        }
        if (cands.isEmpty()) return none()
        val sorted = cands.sortedWith(compareByDescending<Cand> { it.score }.thenBy { abs(it.off - center) })
        val best = sorted[0]
        val runner = sorted.firstOrNull { abs(it.off - best.off) >= 0.5 * period }
        val priorOnly = runner != null && runner.matched >= best.matched - 1 && runner.spread <= best.spread * 1.25 + 0.05

        val idx = e.indices.filter { best.m[it] >= 0 }
        val pairs = idx.map { StrokePair(it, order[best.m[it]], (v[best.m[it]] - e[it] - best.off) * 1000.0) }
        val shift = roundHalfUp(ErgMath.median(idx.map { (best.m[it] - it).toDouble() })).toInt()
        // tempo-controle: helling van videotijd tegen ergometertijd over de gekoppelde halen (Theil-Sen middelt de meldkwantisatie weg); 1 = zelfde tempo
        val mismatch = if (pairs.size >= 6 && e[idx.last()] - e[idx.first()] >= 20.0) ErgMath.theilSen(idx.map { e[it] }, idx.map { v[best.m[it]] })?.let { abs(it - 1.0) * 100.0 } else null
        val consistent = abs(best.off - center) <= 0.45 * period
        val frac = idx.size.toDouble() / min(e.size, v.size)
        val rateOk = mismatch == null || mismatch <= 10.0
        val q = when {
            idx.size >= 8 && frac >= 0.7 && (!priorOnly || consistent) && rateOk -> SyncQuality.GOOD
            idx.size >= 5 && frac >= 0.5 && (!priorOnly || consistent) -> SyncQuality.FAIR
            else -> SyncQuality.POOR
        }
        val spreadMs = best.spread * 1000.0
        return PerStrokeSyncResult(best.off, manualOffsetMs, shift, pairs, e.size, v.size, spreadMs, max(cfg.updateIntervalSec, 2 * best.spread), mismatch, priorOnly, q, phoneToVideo)
    }
}
