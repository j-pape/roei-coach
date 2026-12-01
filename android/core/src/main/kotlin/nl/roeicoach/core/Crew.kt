// Correspondeert met lab/src/analysis/crew.ts (ploegtiming t.o.v. de slag, fase 5a). Zelfde formules, zelfde volgorde van bewerkingen.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sqrt

typealias Sig = List<Double?>

/** Signalen van één plaats in het gedeelde bootkader. Plaats in romplengtes T van de eigen roeier, hoek in graden. */
class SeatSignals(
    val times: List<Double>,
    /** Heuppositie langs de bootas in bootcoördinaten: groter = verder naar de voeten (maximum bij de catch, minimum bij de finish). */
    val slide: Sig,
    /** Polspositie (handvat) langs de bootas in bootcoördinaten, zelfde teken. */
    val handle: Sig,
    /** Rompinclinatie (graden t.o.v. verticaal, positief = voorover). */
    val trunk: Sig,
    val torsoPx: Double,
)

/**
 * Signalen in bootcoördinaten: `x_boot = x_beeld - boat.offset.x`. `boat` is het bootkader van de SLAG (één stijve boot, het romp-volgen
 * draait één keer per boot); bij een heupgemiddelde-kader hoort het eigen kader van de plaats.
 */
fun seatSignals(
    frames: List<Frame>, personIndex: Int, side: Side, direction: Direction, width: Double, height: Double, minVisibility: Double, boat: BoatFrame?,
): SeatSignals {
    val idx = sideIndices(side)
    val n = frames.size
    val times = frames.map { it.timeSec }
    val wr = wristTrack(frames, personIndex, side, width, height, minVisibility, DEFAULT_WRIST_GATE.copy(forearmCheck = true))
    val slide = arrayOfNulls<Double>(n)
    val handle = arrayOfNulls<Double>(n)
    val trunk = arrayOfNulls<Double>(n)
    val torsos = ArrayList<Double>()
    val hipPx = arrayOfNulls<Double>(n)
    frames.forEachIndexed { i, f ->
        val pose = f.persons.getOrNull(personIndex)?.smoothed ?: return@forEachIndexed
        val hp = pose[idx.hip]
        val sh = pose[idx.shoulder]
        if (hp.v >= minVisibility) hipPx[i] = hp.x * width
        if (hp.v >= minVisibility && sh.v >= minVisibility) torsos.add(kotlin.math.hypot((sh.x - hp.x) * width, (sh.y - hp.y) * height))
        trunk[i] = frameSignals(pose, side, direction, width, height, minVisibility).trunkInclinationDeg
    }
    val torsoPx = if (torsos.isNotEmpty()) upperMedian(torsos) else 1.0
    for (i in 0 until n) {
        val off = boat?.offset?.get(i)?.x ?: 0.0
        hipPx[i]?.let { slide[i] = (direction * (it - off)) / torsoPx }
        wr.pos[i]?.let { handle[i] = (direction * (it.x - off)) / torsoPx }
    }
    return SeatSignals(times, slide.toList(), handle.toList(), trunk.toList(), torsoPx)
}

// ---- lag via kruiscorrelatie ----

data class LagParams(
    /** Venster symmetrisch rond het keerpunt van de slag: ± halfWindowSec. */
    val halfWindowSec: Double = 0.4,
    /** Zoekbereik van het keerpunt rond de markering: catch [markering - pre, markering + post], finish idem. */
    val catchSearchPre: Double = 0.45,
    val catchSearchPost: Double = 0.3,
    val finishSearchPre: Double = 0.2,
    val finishSearchPost: Double = 0.5,
    /** Gewicht van heup, handvat en romp in de gecombineerde correlatie (0 = telt niet mee). */
    val weights: List<Double> = listOf(1.0, 2.0, 1.0),
    val maxLagSec: Double = 0.3,
    val stepSec: Double = 1.0 / 30.0,
    val minCoverage: Double = 0.8,
    val minCorr: Double = 0.6,
    val maxGapSec: Double = 0.15,
)

val DEFAULT_LAG_PARAMS = LagParams()

/** Lineair geïnterpoleerde waarde op tijdstip t (null als een buur ontbreekt of het gat te groot is). */
fun sampleAt(times: List<Double>, sig: Sig, t: Double, maxGap: Double): Double? {
    val n = times.size
    if (n == 0 || t < times[0] - 1e-9 || t > times[n - 1] + 1e-9) return null
    var lo = 0
    var hi = n - 1
    while (hi - lo > 1) { val m = (lo + hi) shr 1; if (times[m] <= t) lo = m else hi = m }
    val a = sig[lo]
    val b = sig[hi]
    if (abs(times[lo] - t) < 1e-9) return a
    if (abs(times[hi] - t) < 1e-9) return b
    if (a == null || b == null) return null
    if (times[hi] - times[lo] > maxGap) return null
    return a + ((b - a) * (t - times[lo])) / (times[hi] - times[lo])
}

/** Pearson-correlatie van twee reeksen (null bij < 3 punten of nulvariantie). */
fun pearson(a: List<Double>, b: List<Double>): Double? {
    val n = a.size
    if (n < 3) return null
    var ma = 0.0
    var mb = 0.0
    for (i in 0 until n) { ma += a[i]; mb += b[i] }
    ma /= n; mb /= n
    var sab = 0.0
    var saa = 0.0
    var sbb = 0.0
    for (i in 0 until n) { val x = a[i] - ma; val y = b[i] - mb; sab += x * y; saa += x * x; sbb += y * y }
    if (saa < 1e-12 || sbb < 1e-12) return null
    return sab / sqrt(saa * sbb)
}

/** Top van een parabool door drie punten met stap h: verschuiving t.o.v. het middelste punt (s); null als het geen top is. */
fun parabolicPeak(ym: Double, y0: Double, yp: Double, h: Double): Double? {
    val den = ym - 2 * y0 + yp
    if (!(den < 0)) return null
    val d = (0.5 * (ym - yp)) / den
    return if (abs(d) <= 1) d * h else null
}

class LagResult(val lagSec: Double?, val peak: Double?, val perSignal: List<Double?>)

private const val SIGNAL_COUNT = 3

/**
 * Lag van `oth` t.o.v. `ref` in het venster [t0, t1]: maximum over lags van de gewogen gemiddelde Pearson-correlatie van `ref(t)` en
 * `oth(t + tau)` over heup, handvat en romp, verfijnd met een parabool door de drie punten rond het maximum. Positief = `oth` is later.
 */
fun windowLag(ref: SeatSignals, oth: SeatSignals, t0: Double, t1: Double, p: LagParams = DEFAULT_LAG_PARAMS): LagResult {
    val rs = listOf(ref.slide, ref.handle, ref.trunk)
    val os = listOf(oth.slide, oth.handle, oth.trunk)
    val times = ref.times
    val none = LagResult(null, null, List(SIGNAL_COUNT) { null })
    if (times.size < 5 || t0 < times[0] || t1 > times[times.size - 1]) return none
    val idx = times.indices.filter { times[it] >= t0 && times[it] <= t1 }
    if (idx.size < 5) return none
    val l = round(p.maxLagSec / p.stepSec).toInt()
    val lags = (-l..l).map { it * p.stepSec }
    val r = (0 until SIGNAL_COUNT).map { s ->
        lags.map { tau ->
            if (!(p.weights[s] > 0)) return@map null
            val a = ArrayList<Double>()
            val b = ArrayList<Double>()
            for (i in idx) {
                val x = rs[s][i] ?: continue
                val y = sampleAt(oth.times, os[s], times[i] + tau, p.maxGapSec) ?: continue
                a.add(x); b.add(y)
            }
            if (a.size >= p.minCoverage * idx.size) pearson(a, b) else null
        }
    }
    fun peakOf(c: List<Double?>): Pair<Double, Double>? {
        var best = -1
        for (k in c.indices) if (c[k] != null && (best < 0 || c[k]!! > c[best]!!)) best = k
        if (best <= 0 || best >= c.size - 1) return null
        val ym = c[best - 1]
        val y0 = c[best]!!
        val yp = c[best + 1]
        if (ym == null || yp == null) return null
        val d = parabolicPeak(ym, y0, yp, p.stepSec) ?: return null
        return Pair(lags[best] + d, y0)
    }
    val comb = lags.indices.map { k ->
        var sw = 0.0
        var sr = 0.0
        r.forEachIndexed { s, c -> val v = c[k]; if (v != null) { sw += p.weights[s]; sr += p.weights[s] * v } }
        if (sw > 0) sr / sw else null
    }
    val pk = peakOf(comb)
    val perSignal = r.map { peakOf(it)?.first }
    if (pk == null || pk.second < p.minCorr) return LagResult(null, pk?.second, perSignal)
    return LagResult(pk.first, pk.second, perSignal)
}

// ---- keerpunt ----

/** `useHandle` = false: de pols telt niet mee in het keerpuntverschil (boordroeien, 5c). */
data class TurnParams5(val fitSec: Double = 0.15, val searchSec: Double = 0.3, val useHandle: Boolean = true)

val DEFAULT_TURN5 = TurnParams5()

/**
 * Tijd van het extreem (maximum bij `max`, anders minimum) van `sig` in [t0, t1]: het hoogste sample, verfijnd met een kleinste-kwadraten-
 * parabool door de samples binnen ± fitSec. Een extreem op de rand van het venster telt niet.
 */
fun turningTime(times: List<Double>, sig: Sig, t0: Double, t1: Double, max: Boolean, fitSec: Double = DEFAULT_TURN5.fitSec): Double? {
    var best = -1
    for (i in times.indices) {
        val v = sig[i]
        if (times[i] < t0 || times[i] > t1 || v == null) continue
        if (best < 0 || (if (max) v > sig[best]!! else v < sig[best]!!)) best = i
    }
    if (best < 0) return null
    val tb = times[best]
    if (tb - t0 < 1e-9 || t1 - tb < 1e-9) return null
    var n = 0.0; var s1 = 0.0; var s2 = 0.0; var s3 = 0.0; var s4 = 0.0; var y0 = 0.0; var y1 = 0.0; var y2 = 0.0
    for (i in times.indices) {
        val v = sig[i]
        if (v == null || abs(times[i] - tb) > fitSec) continue
        val x = times[i] - tb
        n++; s1 += x; s2 += x * x; s3 += x * x * x; s4 += x * x * x * x; y0 += v; y1 += x * v; y2 += x * x * v
    }
    if (n < 5) return tb
    fun det3(m: Array<DoubleArray>) =
        m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
    val m = arrayOf(doubleArrayOf(n, s1, s2), doubleArrayOf(s1, s2, s3), doubleArrayOf(s2, s3, s4))
    val d = det3(m)
    if (abs(d) < 1e-12) return tb
    val yy = doubleArrayOf(y0, y1, y2)
    fun col(k: Int) = Array(3) { i -> DoubleArray(3) { j -> if (j == k) yy[i] else m[i][j] } }
    val b = det3(col(1)) / d
    val a = det3(col(2)) / d
    if (if (max) !(a < 0) else !(a > 0)) return tb
    val x = -b / (2 * a)
    return if (abs(x) <= fitSec) tb + x else tb
}

/** Verschil in keerpunt (seat - slag) uit heup en handvat (gemiddelde van wat beschikbaar is); null als geen van beide een keerpunt heeft. */
fun turningLag(ref: SeatSignals, oth: SeatSignals, t0: Double, t1: Double, max: Boolean, p: TurnParams5 = DEFAULT_TURN5): Double? {
    val diffs = ArrayList<Double>()
    for ((rs, os) in (if (p.useHandle) listOf(Pair(ref.slide, oth.slide), Pair(ref.handle, oth.handle)) else listOf(Pair(ref.slide, oth.slide)))) {
        val a = turningTime(ref.times, rs, t0, t1, max, p.fitSec) ?: continue
        val b = turningTime(oth.times, os, a - p.searchSec, a + p.searchSec, max, p.fitSec)
        if (b != null) diffs.add(b - a)
    }
    return if (diffs.isNotEmpty()) diffs.fold(0.0) { x, y -> x + y } / diffs.size else null
}

// ---- per haal ----

const val AGREE_MS = 40.0

class EventTiming(
    /** Keerpunt van de slag waaromheen het venster ligt (s); null = niet gevonden. */
    val centreSec: Double?,
    /** Kruiscorrelatie-lag (s), positief = plaats later dan de slag. */
    val lagSec: Double?,
    val peak: Double?,
    /** Keerpunt-verschil (s) als controle. */
    val turnSec: Double?,
    /** Beide schatters bestaan en liggen binnen `AGREE_MS`. */
    val agree: Boolean,
)

class StrokeTiming(val catch: EventTiming, val finish: EventTiming, val nextCatch: EventTiming)

private fun eventTiming(ref: SeatSignals, oth: SeatSignals, mark: Double, isCatch: Boolean, p: LagParams, tp: TurnParams5): EventTiming {
    val a = if (isCatch) mark - p.catchSearchPre else mark - p.finishSearchPre
    val b = if (isCatch) mark + p.catchSearchPost else mark + p.finishSearchPost
    val centre = turningTime(ref.times, ref.slide, a, b, isCatch, tp.fitSec) ?: (if (tp.useHandle) turningTime(ref.times, ref.handle, a, b, isCatch, tp.fitSec) else null)
        ?: return EventTiming(null, null, null, null, false)
    val lag = windowLag(ref, oth, centre - p.halfWindowSec, centre + p.halfWindowSec, p)
    val turn = turningLag(ref, oth, a, b, isCatch, tp)
    val agree = lag.lagSec != null && turn != null && abs(lag.lagSec - turn) <= AGREE_MS / 1000
    return EventTiming(centre, lag.lagSec, lag.peak, turn, agree)
}

/**
 * Timing van één haal van de slag (catch, finish en volgende catch) t.o.v. de slag. `useHandle` = false (boordroeien, zitplaats met een vertekende pols, 5c):
 * de pols telt niet mee in de kruiscorrelatie en het keerpuntverschil; heup en romp blijven.
 */
fun strokeTiming(ref: SeatSignals, oth: SeatSignals, cy: Cycle, p0: LagParams = DEFAULT_LAG_PARAMS, tp0: TurnParams5 = DEFAULT_TURN5, useHandle: Boolean = true): StrokeTiming {
    val p = if (useHandle) p0 else p0.copy(weights = listOf(p0.weights[0], 0.0, p0.weights[2]))
    val tp = if (useHandle) tp0 else tp0.copy(useHandle = false)
    return StrokeTiming(
        eventTiming(ref, oth, cy.catchSec, true, p, tp),
        eventTiming(ref, oth, cy.finishSec, false, p, tp),
        eventTiming(ref, oth, cy.nextCatchSec, true, p, tp),
    )
}

// ---- kentallen per haal en plaats t.o.v. de slag ----

class CrewStrokeMetrics(
    /** Verschil in stuwtijd (s) = finish-offset - catch-offset. */
    val driveDiffSec: Double?,
    /** Verschil in recovertijd (s) = volgende-catch-offset - finish-offset. */
    val recoveryDiffSec: Double?,
    val trunkCatchDeg: Double?,
    val trunkFinishDeg: Double?,
    val trunkCatchDiffDeg: Double?,
    val trunkFinishDiffDeg: Double?,
    /** Slaglengte van de plaats als % van die van de slag (indicatief). */
    val slidePct: Double?,
)

fun crewStrokeMetrics(ref: SeatSignals, oth: SeatSignals, t: StrokeTiming, maxGapSec: Double = DEFAULT_LAG_PARAMS.maxGapSec): CrewStrokeMetrics {
    val c = t.catch.lagSec
    val f = t.finish.lagSec
    val n = t.nextCatch.lagSec
    fun at(s: SeatSignals, sig: Sig, time: Double?): Double? = if (time == null) null else sampleAt(s.times, sig, time, maxGapSec)
    val c0 = t.catch.centreSec
    val f0 = t.finish.centreSec
    val rc = at(ref, ref.trunk, c0)
    val rf = at(ref, ref.trunk, f0)
    val oc = if (c != null && c0 != null) at(oth, oth.trunk, c0 + c) else null
    val of = if (f != null && f0 != null) at(oth, oth.trunk, f0 + f) else null
    val sc = if (c != null && c0 != null) at(oth, oth.slide, c0 + c) else null
    val sf = if (f != null && f0 != null) at(oth, oth.slide, f0 + f) else null
    val rsc = at(ref, ref.slide, c0)
    val rsf = at(ref, ref.slide, f0)
    val refLen = if (rsc != null && rsf != null) rsc - rsf else null
    val seatLen = if (sc != null && sf != null) sc - sf else null
    return CrewStrokeMetrics(
        driveDiffSec = if (c != null && f != null) f - c else null,
        recoveryDiffSec = if (f != null && n != null) n - f else null,
        trunkCatchDeg = oc, trunkFinishDeg = of,
        trunkCatchDiffDeg = if (oc != null && rc != null) oc - rc else null,
        trunkFinishDiffDeg = if (of != null && rf != null) of - rf else null,
        slidePct = if (refLen != null && seatLen != null && refLen > 1e-6) (100 * seatLen) / refLen else null,
    )
}

// ---- koppeling van halen ----

/** Per haal van de slag: index van de haal van de plaats, of null. Catch en finish binnen ± tolSec, dichtstbijzijnde, hoogstens eenmaal. */
fun pairStrokes(ref: List<Cycle>, seat: List<Cycle>, tolSec: Double = 0.4): List<Int?> {
    val used = HashSet<Int>()
    return ref.map { r ->
        var best: Int? = null
        var bd = Double.POSITIVE_INFINITY
        seat.forEachIndexed { j, s ->
            if (j in used) return@forEachIndexed
            val dc = abs(s.catchSec - r.catchSec)
            val df = abs(s.finishSec - r.finishSec)
            if (dc <= tolSec && df <= tolSec && dc + df < bd) { bd = dc + df; best = j }
        }
        best?.let { used.add(it) }
        best
    }
}

// ---- uitspraken ----

/** Constanten van het uitsprakenbeleid (voorlopig, J06); zie lab crew.ts en docs hoofdstuk 17. */
const val CREW_STROKE_MARGIN_MS = 50.0
const val CREW_SESSION_WITHIN_MS = 60.0
const val CREW_SESSION_FIRM_MS = 100.0
const val CREW_MIN_STROKES = 5
const val CREW_STABLE_SD_CATCH_MS = 40.0
const val CREW_STABLE_SD_FINISH_MS = 50.0

enum class CrewKind { None, Within, Possible }

class CrewStatementInput(
    /** Offset (ms, positief = plaats later dan slag); null = niet gemeten. */
    val offsetMs: Double?,
    val strokeReliable: Boolean,
)

class CrewStatement(val kind: CrewKind, val offsetMs: Double?)

/** Uitspraak per haal en gebeurtenis, nooit stellig. */
fun crewStatement(i: CrewStatementInput, marginMs: Double = CREW_STROKE_MARGIN_MS): CrewStatement {
    val off = i.offsetMs
    if (off == null || !i.strokeReliable) return CrewStatement(CrewKind.None, off)
    return CrewStatement(if (abs(off) < marginMs) CrewKind.Within else CrewKind.Possible, off)
}

// ---- statistiek ----

fun crewMedian(a: List<Double>): Double? {
    if (a.isEmpty()) return null
    val s = a.sorted()
    val m = s.size shr 1
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}

/** Percentiel (lineair geïnterpoleerd). */
fun crewQuantile(a: List<Double>, q: Double): Double? {
    if (a.isEmpty()) return null
    val s = a.sorted()
    val pos = q * (s.size - 1)
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return s[lo] + (s[hi] - s[lo]) * (pos - lo)
}

/** Steekproef-standaardafwijking (n - 1). */
fun crewStdev(a: List<Double>): Double? {
    if (a.size < 2) return null
    val m = a.sum() / a.size
    return sqrt(a.fold(0.0) { x, y -> x + (y - m) * (y - m) } / (a.size - 1))
}

/** Deterministische generator (mulberry32), dezelfde reeks als in het lab. Geeft waarden in [0, 1). */
class Mulberry32(seed: Int) {
    private var a = seed

    fun next(): Double {
        a += 0x6d2b79f5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }
}

class Interval(val lo: Double, val hi: Double)

/** Bootstrap-interval (percentielen) van de mediaan; vast zaad. */
fun bootstrapMedian(values: List<Double>, resamples: Int = 1000, lo: Double = 0.05, hi: Double = 0.95, seed: Int = 12345): Interval? {
    if (values.size < 2) return null
    val rnd = Mulberry32(seed)
    val meds = ArrayList<Double>()
    for (b in 0 until resamples) {
        val s = ArrayList<Double>()
        for (i in values.indices) s.add(values[min(values.size - 1, floor(rnd.next() * values.size).toInt())])
        meds.add(crewMedian(s)!!)
    }
    return Interval(crewQuantile(meds, lo)!!, crewQuantile(meds, hi)!!)
}

enum class CrewSessionKind { None, Within, Possible, Statement }

class CrewSessionSummary(val n: Int, val medianMs: Double?, val ci: Interval?, val kind: CrewSessionKind, val sdMs: Double?, val p90Ms: Double?)

/** Sessie-niveau voor één plaats en één gebeurtenis; zie lab `crewSessionSummary`. `capPossible`: nooit stellig, hoogstens "mogelijk" (groep aan de afgekeerde kant, 6.1). */
fun crewSessionSummary(offsetsMs: List<Double>, turnOffsetsMs: List<Double> = emptyList(), capPossible: Boolean = false): CrewSessionSummary {
    val n = offsetsMs.size
    val med = crewMedian(offsetsMs)
    val sd = crewStdev(offsetsMs)
    val p90 = if (med == null) null else crewQuantile(offsetsMs.map { abs(it - med) }, 0.9)
    if (n < CREW_MIN_STROKES || med == null) return CrewSessionSummary(n, med, null, CrewSessionKind.None, sd, p90)
    val ci = bootstrapMedian(offsetsMs)
    val a = abs(med)
    if (a < CREW_SESSION_WITHIN_MS) return CrewSessionSummary(n, med, ci, CrewSessionKind.Within, sd, p90)
    val excludesZero = ci != null && (ci.lo > 0 || ci.hi < 0)
    val tm = crewMedian(turnOffsetsMs)
    val turnAgrees = tm != null && sign(tm) == sign(med) && abs(tm - med) <= AGREE_MS
    val firm = a >= CREW_SESSION_FIRM_MS && excludesZero && turnAgrees && !capPossible
    return CrewSessionSummary(n, med, ci, if (firm) CrewSessionKind.Statement else CrewSessionKind.Possible, sd, p90)
}

/** Consistentie: true = stabiel (sd onder de grens van de gebeurtenis), false = wisselt, null = te weinig halen. */
fun crewStable(sdMs: Double?, isCatch: Boolean): Boolean? = sdMs?.let { it <= (if (isCatch) CREW_STABLE_SD_CATCH_MS else CREW_STABLE_SD_FINISH_MS) }

enum class CrewVerdict { Uncertain, Within, Possible, Statement }

/**
 * Totaaloordeel van een plaats uit de sessie-uitkomsten van catch en finish. "Onzeker" als een van beide te weinig betrouwbare halen heeft of als de timing
 * per haal te sterk wisselt (spreiding boven de grens): dan zegt ook een mediaan niets (J09: ver weg, deels achter riet).
 */
fun crewVerdict(c: CrewSessionSummary?, f: CrewSessionSummary?): CrewVerdict {
    if (c == null || f == null || c.kind == CrewSessionKind.None || f.kind == CrewSessionKind.None) return CrewVerdict.Uncertain
    if (crewStable(c.sdMs, true) == false || crewStable(f.sdMs, false) == false) return CrewVerdict.Uncertain
    return when {
        c.kind == CrewSessionKind.Statement || f.kind == CrewSessionKind.Statement -> CrewVerdict.Statement
        c.kind == CrewSessionKind.Possible || f.kind == CrewSessionKind.Possible -> CrewVerdict.Possible
        else -> CrewVerdict.Within
    }
}


// ---- verschillen per segment t.o.v. de slag (5c); zie lab crew.ts ----

val CREW_SEGMENTS = listOf(SegmentName.Legs, SegmentName.Trunk, SegmentName.Arms)

/** Verschil (ms) plaats - slag per segment; positief = de plaats is later. */
class SegDiff(val legs: Double?, val trunk: Double?, val arms: Double?) {
    operator fun get(s: SegmentName): Double? = when (s) { SegmentName.Legs -> legs; SegmentName.Trunk -> trunk; SegmentName.Arms -> arms }
}

/** Start en piek van benen, rug en armen in drive en recover, verschil plaats - slag (ms). */
class CrewSegmentDiff(val driveOnset: SegDiff, val drivePeak: SegDiff, val recoveryOnset: SegDiff, val recoveryPeak: SegDiff)

/**
 * Tijden van de segmentgebeurtenissen op de gemeenschappelijke tijdas: drive vanaf de (gecalibreerde) catch van de haal, recover vanaf de finish (catch + stuwtijd).
 * Beide plaatsen staan in dezelfde beelden, dus de detectievertraging valt in het verschil weg. Benen = heup t.o.v. de eigen bootreferentie (het eigen cyclusprofiel).
 */
fun crewSegmentDiff(ref: SequenceTiming, refCatchSec: Double, oth: SequenceTiming, othCatchSec: Double): CrewSegmentDiff {
    fun abs(t: SequenceTiming, catchSec: Double, rec: Boolean, onset: Boolean, s: SegmentName): Double? {
        val v = (if (rec) (if (onset) t.recoveryOnsetMs else t.recoveryPeakMs) else (if (onset) t.driveOnsetMs else t.drivePeakMs))[s] ?: return null
        return catchSec * 1000 + (if (rec) t.driveMs else 0.0) + v
    }
    fun mk(rec: Boolean, onset: Boolean): SegDiff {
        fun d(s: SegmentName): Double? {
            val a = abs(ref, refCatchSec, rec, onset, s) ?: return null
            val b = abs(oth, othCatchSec, rec, onset, s) ?: return null
            return b - a
        }
        return SegDiff(d(SegmentName.Legs), d(SegmentName.Trunk), d(SegmentName.Arms))
    }
    return CrewSegmentDiff(mk(false, true), mk(false, false), mk(true, true), mk(true, false))
}

/** Sessie-niveau van een segmentverschil: dezelfde marges als de timing, minstens 5 halen, nooit stellig (geen tweede schatter voor een segmentpiek). */
fun crewSegmentSummary(valuesMs: List<Double>): CrewSessionSummary {
    return crewSessionSummary(valuesMs, emptyList(), true)
}

// ---- referentie: ploegmediaan (5c) ----

/** Offsets (ms) per plaats en haal t.o.v. de mediaan van alle plaatsen in die haal (de slag telt mee met 0); minder dan 3 waarden in een haal geeft overal null. */
fun crewMedianReference(offsets: List<List<Double?>>): List<List<Double?>> {
    val seats = offsets.size
    val strokes = offsets.firstOrNull()?.size ?: 0
    val out = List(seats) { arrayOfNulls<Double>(strokes) }
    for (i in 0 until strokes) {
        val v = offsets.mapNotNull { it.getOrNull(i) }
        if (v.size < 3) continue
        val m = crewMedian(v)!!
        for (k in 0 until seats) out[k][i] = offsets[k].getOrNull(i)?.let { it - m }
    }
    return out.map { it.toList() }
}

// ---- boordroeien (5c) ----

/** Kant van de riem; `None` = skullen (twee riemen). */
enum class OarSide(val id: String) { Port("port"), Starboard("starboard"), None("none");
    companion object { fun of(id: String?): OarSide = entries.firstOrNull { it.id == id } ?: None }
}

/** Kant van de boot die naar de camera kijkt: de spiegel rechts (direction > 0, boeg links) = altijd de bakboordzijde (spiegelbeeld), anders stuurboord. */
fun cameraSide(direction: Int): OarSide = if (direction > 0) OarSide.Port else OarSide.Starboard

/**
 * Een zitplaats waarvan de riem aan de van de camera afgekeerde kant hangt: de zichtbare arm reikt over het lichaam naar het handvat, de pols (en alles op de arm
 * gebaseerd) kan vertekend zijn (hypothese, niet gevalideerd). Skullen: nooit.
 */
fun armsBiased(oar: OarSide, direction: Int): Boolean = oar != OarSide.None && oar != cameraSide(direction)

/** Standaardverdeling: afwisselend, de slag (plaats 0) op bakboord. */
fun defaultOarSides(seats: Int): List<OarSide> = List(seats) { if (it % 2 == 0) OarSide.Port else OarSide.Starboard }

/**
 * Bootsoorten voor de ploegkeuze (5c). `seats` = aantal roeiers dat geanalyseerd wordt (een stuur telt niet mee: 4+ en 8+ hebben 4 en 8 roeiers).
 * `sweep` = boordroeien: elke roeier heeft één riem aan een kant van de boot (zie `OarSide`); skullen: twee riemen.
 */
enum class BoatSpec(val id: String, val seats: Int, val sweep: Boolean) {
    Single("1x", 1, false), Double("2x", 2, false), Quad("4x", 4, false),
    Pair("2-", 2, true), Four("4-", 4, true), FourCox("4+", 4, true), Eight("8+", 8, true);
    companion object { fun of(id: String?): BoatSpec? = entries.firstOrNull { it.id == id } }
}

// ---- groepen per kant van de riem (6.1); zie lab crew.ts ----

/**
 * Boordroeien: de gelijkheid wordt alleen binnen een groep roeiers met de riem aan dezelfde kant bepaald, nooit tussen de groepen. `seats` = plaatsindices (0 = slag, daarna
 * richting de boeg); `refSeat` = de achterste plaats van de groep (laagste index): de "slag" van die groep. `far` = de groep hangt aan de van de camera afgekeerde kant:
 * alleen heup en romp (geen pols) en uitspraken hoogstens "mogelijk".
 */
class CrewGroup(val oar: OarSide, val seats: List<Int>, val refSeat: Int, val far: Boolean) {
    /** Ploeggemiddelde (mediaan) alleen vanaf drie roeiers in de groep. */
    val hasMedian: Boolean get() = seats.size >= CREW_MEDIAN_MIN_SEATS
    /** Een groep van één roeier heeft niets om mee te vergelijken. */
    val comparable: Boolean get() = seats.size >= 2
}

const val CREW_MEDIAN_MIN_SEATS = 3

/** Groepen per kant van de riem; skullen (geen kant) is één groep met de slag als referentie. Volgorde: de groep met de achterste referentieplaats eerst. */
fun crewGroups(oar: List<OarSide>, seats: Int, direction: Int): List<CrewGroup> {
    val by = LinkedHashMap<OarSide, MutableList<Int>>()
    for (k in 0 until seats) by.getOrPut(oar.getOrNull(k) ?: OarSide.None) { ArrayList() }.add(k)
    return by.map { (o, ks) -> CrewGroup(o, ks, ks[0], armsBiased(o, direction)) }.sortedBy { it.refSeat }
}

/** Timing van één haal t.o.v. de referentie van de eigen groep: aan de afgekeerde kant alleen heup en romp (pols 0). */
fun crewGroupTiming(ref: SeatSignals, oth: SeatSignals, cy: Cycle, far: Boolean, p: LagParams = DEFAULT_LAG_PARAMS, tp: TurnParams5 = DEFAULT_TURN5): StrokeTiming =
    strokeTiming(ref, oth, cy, p, tp, !far)

/** Sessie-niveau van een plaats in een groep: aan de afgekeerde kant begrensd op "mogelijk". */
fun crewGroupSummary(offsetsMs: List<Double>, turnOffsetsMs: List<Double>, far: Boolean): CrewSessionSummary = crewSessionSummary(offsetsMs, turnOffsetsMs, far)

/** Offsets per plaats van een groep t.o.v. de mediaan van die groep; alleen vanaf drie plaatsen, anders overal null. */
fun crewGroupMedianReference(offsets: List<List<Double?>>): List<List<Double?>> =
    if (offsets.size < CREW_MEDIAN_MIN_SEATS) offsets.map { o -> o.map { null } } else crewMedianReference(offsets)
