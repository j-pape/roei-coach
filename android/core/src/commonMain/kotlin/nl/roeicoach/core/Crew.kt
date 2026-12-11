// Corresponds to lab/src/analysis/crew.ts (crew timing relative to stroke seat, phase 5a). Same formulas, same order of operations.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sqrt

typealias Sig = List<Double?>

/** Signals of one seat in the shared boat frame. Position in trunk lengths T of the rower's own trunk, angle in degrees. */
class SeatSignals(
    val times: List<Double>,
    /** Hip position along the boat axis in boat coordinates: larger = further toward the feet (maximum at the catch, minimum at the finish). */
    val slide: Sig,
    /** Wrist (handle) position along the boat axis in boat coordinates, same sign. */
    val handle: Sig,
    /** Trunk inclination (degrees relative to vertical, positive = leaning forward). */
    val trunk: Sig,
    val torsoPx: Double,
)

/**
 * Signals in boat coordinates: `x_boat = x_image - boat.offset.x`. `boat` is the boat frame of the STROKE seat (one rigid boat, hull tracking
 * runs once per boat); with a hip-average frame the seat's own frame applies.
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

// ---- lag via cross-correlation ----

data class LagParams(
    /** Window symmetric around the turning point of the stroke: ± halfWindowSec. */
    val halfWindowSec: Double = 0.4,
    /** Search range of the turning point around the marker: catch [marker - pre, marker + post], finish likewise. */
    val catchSearchPre: Double = 0.45,
    val catchSearchPost: Double = 0.3,
    val finishSearchPre: Double = 0.2,
    val finishSearchPost: Double = 0.5,
    /** Weight of hip, handle and trunk in the combined correlation (0 = not counted). */
    val weights: List<Double> = listOf(1.0, 2.0, 1.0),
    val maxLagSec: Double = 0.3,
    val stepSec: Double = 1.0 / 30.0,
    val minCoverage: Double = 0.8,
    val minCorr: Double = 0.6,
    val maxGapSec: Double = 0.15,
)

val DEFAULT_LAG_PARAMS = LagParams()

/** Linearly interpolated value at time t (null if a neighbour is missing or the gap is too large). */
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

/** Pearson correlation of two series (null for < 3 points or zero variance). */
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

/** Peak of a parabola through three points with step h: shift relative to the middle point (s); null if it is not a peak. */
fun parabolicPeak(ym: Double, y0: Double, yp: Double, h: Double): Double? {
    val den = ym - 2 * y0 + yp
    if (!(den < 0)) return null
    val d = (0.5 * (ym - yp)) / den
    return if (abs(d) <= 1) d * h else null
}

class LagResult(val lagSec: Double?, val peak: Double?, val perSignal: List<Double?>)

private const val SIGNAL_COUNT = 3

/**
 * Lag of `oth` relative to `ref` in the window [t0, t1]: maximum over lags of the weighted mean Pearson correlation of `ref(t)` and
 * `oth(t + tau)` over hip, handle and trunk, refined with a parabola through the three points around the maximum. Positive = `oth` is later.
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

// ---- turning point ----

/** `useHandle` = false: the wrist is not counted in the turning-point difference (sweep rowing, 5c). */
data class TurnParams5(val fitSec: Double = 0.15, val searchSec: Double = 0.3, val useHandle: Boolean = true)

val DEFAULT_TURN5 = TurnParams5()

/**
 * Time of the extremum (maximum for `max`, otherwise minimum) of `sig` in [t0, t1]: the highest sample, refined with a least-squares
 * parabola through the samples within ± fitSec. An extremum at the edge of the window does not count.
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

/** Difference in turning point (seat - stroke) from hip and handle (mean of what is available); null if neither has a turning point. */
fun turningLag(ref: SeatSignals, oth: SeatSignals, t0: Double, t1: Double, max: Boolean, p: TurnParams5 = DEFAULT_TURN5): Double? {
    val diffs = ArrayList<Double>()
    for ((rs, os) in (if (p.useHandle) listOf(Pair(ref.slide, oth.slide), Pair(ref.handle, oth.handle)) else listOf(Pair(ref.slide, oth.slide)))) {
        val a = turningTime(ref.times, rs, t0, t1, max, p.fitSec) ?: continue
        val b = turningTime(oth.times, os, a - p.searchSec, a + p.searchSec, max, p.fitSec)
        if (b != null) diffs.add(b - a)
    }
    return if (diffs.isNotEmpty()) diffs.fold(0.0) { x, y -> x + y } / diffs.size else null
}

// ---- per stroke ----

const val AGREE_MS = 40.0

class EventTiming(
    /** Turning point of the stroke around which the window lies (s); null = not found. */
    val centreSec: Double?,
    /** Cross-correlation lag (s), positive = seat later than the stroke. */
    val lagSec: Double?,
    val peak: Double?,
    /** Turning-point difference (s) as a check. */
    val turnSec: Double?,
    /** Both estimators exist and lie within `AGREE_MS`. */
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
 * Timing of one stroke of the stroke seat (catch, finish and next catch) relative to the stroke seat. `useHandle` = false (sweep rowing, seat with a distorted wrist, 5c):
 * the wrist is not counted in the cross-correlation and the turning-point difference; hip and trunk remain.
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

// ---- metrics per stroke and seat relative to the stroke seat ----

class CrewStrokeMetrics(
    /** Difference in drive time (s) = finish offset - catch offset. */
    val driveDiffSec: Double?,
    /** Difference in recovery time (s) = next-catch offset - finish offset. */
    val recoveryDiffSec: Double?,
    val trunkCatchDeg: Double?,
    val trunkFinishDeg: Double?,
    val trunkCatchDiffDeg: Double?,
    val trunkFinishDiffDeg: Double?,
    /** Stroke length of the seat as % of that of the stroke seat (indicative). */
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

// ---- matching of strokes ----

/** Per stroke of the stroke seat: index of the stroke of the seat, or null. Catch and finish within ± tolSec, nearest, at most once. */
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

// ---- statements ----

/** Constants of the statement policy (provisional, J06); see lab crew.ts and docs chapter 17. */
const val CREW_STROKE_MARGIN_MS = 50.0
const val CREW_SESSION_WITHIN_MS = 60.0
const val CREW_SESSION_FIRM_MS = 100.0
const val CREW_MIN_STROKES = 5
const val CREW_STABLE_SD_CATCH_MS = 40.0
const val CREW_STABLE_SD_FINISH_MS = 50.0

enum class CrewKind { None, Within, Possible }

class CrewStatementInput(
    /** Offset (ms, positive = seat later than stroke); null = not measured. */
    val offsetMs: Double?,
    val strokeReliable: Boolean,
)

class CrewStatement(val kind: CrewKind, val offsetMs: Double?)

/** Statement per stroke and event, never definitive. */
fun crewStatement(i: CrewStatementInput, marginMs: Double = CREW_STROKE_MARGIN_MS): CrewStatement {
    val off = i.offsetMs
    if (off == null || !i.strokeReliable) return CrewStatement(CrewKind.None, off)
    return CrewStatement(if (abs(off) < marginMs) CrewKind.Within else CrewKind.Possible, off)
}

// ---- statistics ----

fun crewMedian(a: List<Double>): Double? {
    if (a.isEmpty()) return null
    val s = a.sorted()
    val m = s.size shr 1
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}

/** Percentile (linearly interpolated). */
fun crewQuantile(a: List<Double>, q: Double): Double? {
    if (a.isEmpty()) return null
    val s = a.sorted()
    val pos = q * (s.size - 1)
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return s[lo] + (s[hi] - s[lo]) * (pos - lo)
}

/** Sample standard deviation (n - 1). */
fun crewStdev(a: List<Double>): Double? {
    if (a.size < 2) return null
    val m = a.sum() / a.size
    return sqrt(a.fold(0.0) { x, y -> x + (y - m) * (y - m) } / (a.size - 1))
}

/** Deterministic generator (mulberry32), the same sequence as in the lab. Returns values in [0, 1). */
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

/** Bootstrap interval (percentiles) of the median; fixed seed. */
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

/** Session level for one seat and one event; see lab `crewSessionSummary`. `capPossible`: never definitive, at most "possible" (group on the far side, 6.1). */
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

/** Consistency: true = stable (sd below the limit of the event), false = fluctuates, null = too few strokes. */
fun crewStable(sdMs: Double?, isCatch: Boolean): Boolean? = sdMs?.let { it <= (if (isCatch) CREW_STABLE_SD_CATCH_MS else CREW_STABLE_SD_FINISH_MS) }

enum class CrewVerdict { Uncertain, Within, Possible, Statement }

/**
 * Overall judgement of a seat from the session outcomes of catch and finish. "Uncertain" if either has too few reliable strokes or if the timing
 * per stroke fluctuates too much (spread above the limit): then even a median says nothing (J09: far away, partly behind reeds).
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


// ---- differences per segment relative to the stroke seat (5c); see lab crew.ts ----

val CREW_SEGMENTS = listOf(SegmentName.Legs, SegmentName.Trunk, SegmentName.Arms)

/** Difference (ms) seat - stroke seat per segment; positive = the seat is later. */
class SegDiff(val legs: Double?, val trunk: Double?, val arms: Double?) {
    operator fun get(s: SegmentName): Double? = when (s) { SegmentName.Legs -> legs; SegmentName.Trunk -> trunk; SegmentName.Arms -> arms }
}

/** Start and peak of legs, back and arms in drive and recovery, difference seat - stroke seat (ms). */
class CrewSegmentDiff(val driveOnset: SegDiff, val drivePeak: SegDiff, val recoveryOnset: SegDiff, val recoveryPeak: SegDiff)

/**
 * Times of the segment events on the common time axis: drive from the (calibrated) catch of the stroke, recovery from the finish (catch + drive time).
 * Both seats are in the same frames, so the detection delay cancels out in the difference. Legs = hip relative to the own boat reference (the own cycle profile).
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

/** Session level of a segment difference: the same margins as the timing, at least 5 strokes, never definitive (no second estimator for a segment peak). */
fun crewSegmentSummary(valuesMs: List<Double>): CrewSessionSummary {
    return crewSessionSummary(valuesMs, emptyList(), true)
}

// ---- reference: crew median (5c) ----

/** Offsets (ms) per seat and stroke relative to the median of all seats in that stroke (the stroke seat counts as 0); fewer than 3 values in a stroke gives null everywhere. */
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

// ---- sweep rowing (5c) ----

/** Side of the oar; `None` = sculling (two oars). */
enum class OarSide(val id: String) { Port("port"), Starboard("starboard"), None("none");
    companion object { fun of(id: String?): OarSide = entries.firstOrNull { it.id == id } ?: None }
}

/** Side of the boat facing the camera: the mirror on the right (direction > 0, bow on the left) = always the port side (mirror image), otherwise starboard. */
fun cameraSide(direction: Int): OarSide = if (direction > 0) OarSide.Port else OarSide.Starboard

/**
 * A seat whose oar hangs on the side facing away from the camera: the visible arm reaches across the body to the handle, the wrist (and everything based on the
 * arm) may be distorted (hypothesis, not validated). Sculling: never.
 */
fun armsBiased(oar: OarSide, direction: Int): Boolean = oar != OarSide.None && oar != cameraSide(direction)

/** Default distribution: alternating, the stroke seat (seat 0) on port. */
fun defaultOarSides(seats: Int): List<OarSide> = List(seats) { if (it % 2 == 0) OarSide.Port else OarSide.Starboard }

/**
 * Boat types for the crew choice (5c). `seats` = number of rowers being analysed (a cox does not count: 4+ and 8+ have 4 and 8 rowers).
 * `sweep` = sweep rowing: each rower has one oar on one side of the boat (see `OarSide`); sculling: two oars.
 */
enum class BoatSpec(val id: String, val seats: Int, val sweep: Boolean) {
    Single("1x", 1, false), Double("2x", 2, false), Quad("4x", 4, false),
    Pair("2-", 2, true), Four("4-", 4, true), FourCox("4+", 4, true), Eight("8+", 8, true);
    companion object { fun of(id: String?): BoatSpec? = entries.firstOrNull { it.id == id } }
}

// ---- groups per oar side (6.1); see lab crew.ts ----

/**
 * Sweep rowing: equality is determined only within a group of rowers with the oar on the same side, never between groups. `seats` = seat indices (0 = stroke, then
 * toward the bow); `refSeat` = the rearmost seat of the group (lowest index): the "stroke" of that group. `far` = the group hangs on the side facing away from the camera:
 * only hip and trunk (no wrist) and statements at most "possible".
 */
class CrewGroup(val oar: OarSide, val seats: List<Int>, val refSeat: Int, val far: Boolean) {
    /** Crew mean (median) only from three rowers in the group. */
    val hasMedian: Boolean get() = seats.size >= CREW_MEDIAN_MIN_SEATS
    /** A group of one rower has nothing to compare with. */
    val comparable: Boolean get() = seats.size >= 2
}

const val CREW_MEDIAN_MIN_SEATS = 3

/** Groups per oar side; sculling (no side) is one group with the stroke seat as reference. Order: the group with the rearmost reference seat first. */
fun crewGroups(oar: List<OarSide>, seats: Int, direction: Int): List<CrewGroup> {
    val by = LinkedHashMap<OarSide, MutableList<Int>>()
    for (k in 0 until seats) by.getOrPut(oar.getOrNull(k) ?: OarSide.None) { ArrayList() }.add(k)
    return by.map { (o, ks) -> CrewGroup(o, ks, ks[0], armsBiased(o, direction)) }.sortedBy { it.refSeat }
}

/** Timing of one stroke relative to the reference of the own group: on the far side only hip and trunk (wrist 0). */
fun crewGroupTiming(ref: SeatSignals, oth: SeatSignals, cy: Cycle, far: Boolean, p: LagParams = DEFAULT_LAG_PARAMS, tp: TurnParams5 = DEFAULT_TURN5): StrokeTiming =
    strokeTiming(ref, oth, cy, p, tp, !far)

/** Session level of a seat in a group: on the far side capped at "possible". */
fun crewGroupSummary(offsetsMs: List<Double>, turnOffsetsMs: List<Double>, far: Boolean): CrewSessionSummary = crewSessionSummary(offsetsMs, turnOffsetsMs, far)

/** Offsets per seat of a group relative to the median of that group; only from three seats, otherwise null everywhere. */
fun crewGroupMedianReference(offsets: List<List<Double?>>): List<List<Double?>> =
    if (offsets.size < CREW_MEDIAN_MIN_SEATS) offsets.map { o -> o.map { null } } else crewMedianReference(offsets)
