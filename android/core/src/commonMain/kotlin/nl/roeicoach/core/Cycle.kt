// Correspondeert met lab/src/analysis/cycle.ts
// Haaldetectie op basis van heup- en kniehoek (cyclussignaal) met periodeschatting.
// Camerapan en zoom hebben geen invloed: alleen hoeken tussen punten van hetzelfde lichaam.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

class CycleInputs(
    val times: List<Double>,
    val knee: List<Double?>,
    val hip: List<Double?>,
    /** Ellebooghoek, alleen met geldige (niet-verworpen) pols. */
    val elbow: List<Double?>,
    /** direction * (pols.x - schouder.x) / torso; minimaal bij de finish. */
    val wristShoulder: List<Double?>,
    val ankleVis: List<Double>,
)

/** Haalt de benodigde reeksen uit de gladgestreken landmarks. */
fun cycleInputs(
    frames: List<Frame>,
    personIndex: Int,
    side: Side,
    direction: Direction,
    width: Double,
    height: Double,
    minVisibility: Double,
    gate: WristGateParams = DEFAULT_WRIST_GATE,
    legs: LegModel? = null,
): CycleInputs {
    val idx = sideIndices(side)
    val wristOk = wristPlausible(frames, personIndex, side, width, height, minVisibility, gate)
    val times = ArrayList<Double>(); val knee = ArrayList<Double?>(); val hip = ArrayList<Double?>()
    val elbow = ArrayList<Double?>(); val wristShoulder = ArrayList<Double?>(); val ankleVis = ArrayList<Double>()
    for ((fi, f) in frames.withIndex()) {
        times.add(f.timeSec)
        val p = f.persons.getOrNull(personIndex)?.smoothed
        if (p == null) {
            knee.add(null); hip.add(null); elbow.add(null); wristShoulder.add(null); ankleVis.add(0.0)
            continue
        }
        fun get(i: Int): Pt? = if (p[i].v >= minVisibility) Pt(p[i].x * width, p[i].y * height) else null
        val sh = get(idx.shoulder)
        val hp = get(idx.hip)
        val kn = if (legs != null) legs.knee.getOrNull(fi) else get(idx.knee)
        val an = if (legs != null) legs.foot.getOrNull(fi) else get(idx.ankle)
        var wr = if (wristOk[fi]) get(idx.wrist) else null
        val el = get(idx.elbow)
        val torso = if (sh != null && hp != null) dist(sh, hp) else 0.0
        if (wr != null && torso <= 1e-6) wr = null
        hip.add(if (sh != null && hp != null && kn != null) angleAt(sh, hp, kn) else null)
        knee.add(if (hp != null && kn != null && an != null) angleAt(hp, kn, an) else null)
        elbow.add(if (sh != null && el != null && wr != null) angleAt(sh, el, wr) else null)
        wristShoulder.add(if (sh != null && wr != null && torso > 1e-6) (direction * (wr.x - sh.x)) / torso else null)
        ankleVis.add(if (legs != null) (if (an != null) 1.0 else 0.0) else if (an != null) p[idx.ankle].v else 0.0)
    }
    return CycleInputs(times, knee, hip, elbow, wristShoulder, ankleVis)
}

/** Normalisatie: mediaan eraf, gedeeld door het bereik P5..P95. null bij te weinig spreiding. */
private fun normaliser(values: List<Double?>): ((Double) -> Double)? {
    val v = values.filterNotNull().sorted()
    if (v.size < 8) return null
    val range = percentile(v, 0.95) - percentile(v, 0.05)
    if (range < 1e-6) return null
    val med = percentile(v, 0.5)
    return { x -> (x - med) / range }
}

/** Gefuseerd cyclussignaal: heup- en kniehoek (knie gewogen naar enkelzichtbaarheid). Minimaal bij de catch. */
fun fuseCycle(inp: CycleInputs, p: CycleParams, minVisibility: Double): List<Double?> {
    val nh = normaliser(inp.hip)
    val nk = normaliser(inp.knee)
    return inp.times.indices.map { i ->
        var num = 0.0
        var den = 0.0
        val h = inp.hip[i]
        if (nh != null && h != null) {
            num += p.hipWeight * nh(h)
            den += p.hipWeight
        }
        val k = inp.knee[i]
        if (nk != null && k != null) {
            val w = p.kneeWeight * maxOf(0.0, minOf(1.0, (inp.ankleVis[i] - minVisibility) / maxOf(1e-6, 1 - minVisibility)))
            val wEff = maxOf(w, 0.05 * p.kneeWeight)
            num += wEff * nk(k)
            den += wEff
        }
        if (den > 0) num / den else null
    }
}

class PeriodEstimate(val timeSec: Double, val periodSec: Double, val autocorr: Double)

private const val GRID_HZ = 30
private const val MAX_INTERP_GAP_SEC = 0.25

/** Periode per tijdvenster met een gemaskeerde, genormaliseerde autocorrelatie. */
fun estimatePeriods(samples: List<Sample>, p: CycleParams): List<PeriodEstimate> {
    if (samples.size < 20) return emptyList()
    val t0 = samples[0].t
    val t1 = samples[samples.size - 1].t
    val n = floor((t1 - t0) * GRID_HZ).toInt() + 1
    val x = DoubleArray(n)
    val m = BooleanArray(n)
    var j = 0
    for (g in 0 until n) {
        val tg = t0 + g.toDouble() / GRID_HZ
        while (j + 1 < samples.size && samples[j + 1].t < tg) j++
        val a = samples[j]
        val b = samples[minOf(j + 1, samples.size - 1)]
        if (b.t == a.t) {
            if (abs(a.t - tg) <= 1.0 / GRID_HZ) {
                x[g] = a.v
                m[g] = true
            }
            continue
        }
        if (tg >= a.t && tg <= b.t && b.t - a.t <= MAX_INTERP_GAP_SEC) {
            x[g] = a.v + ((b.v - a.v) * (tg - a.t)) / (b.t - a.t)
            m[g] = true
        }
    }
    val win = minOf(n, jsRound(p.periodWindowSec * GRID_HZ))
    val hop = maxOf(1, jsRound(p.periodHopSec * GRID_HZ))
    val out = ArrayList<PeriodEstimate>()
    val starts = ArrayList<Int>()
    var s0 = 0
    while (s0 + win <= n) { starts.add(s0); s0 += hop }
    if (starts.isEmpty() || starts[starts.size - 1] + win < n) starts.add(maxOf(0, n - win))
    for (s in starts.distinct()) {
        val e = s + win
        var sum = 0.0
        var cnt = 0
        for (g in s until e) if (m[g]) { sum += x[g]; cnt++ }
        if (cnt < 0.4 * win) continue
        val mean = sum / cnt
        val lagMin = maxOf(2, floor((60 / p.maxSpm) * GRID_HZ).toInt())
        val lagMax = minOf(floor((60 / p.minSpm) * GRID_HZ).toInt(), floor(win * 0.6).toInt())
        val R = DoubleArray(lagMax + 2)
        for (L in (lagMin - 1)..(lagMax + 1)) {
            var num = 0.0; var d1 = 0.0; var d2 = 0.0; var c = 0
            var g = s
            while (g + L < e) {
                if (m[g] && m[g + L]) {
                    val a = x[g] - mean
                    val b = x[g + L] - mean
                    num += a * b
                    d1 += a * a
                    d2 += b * b
                    c++
                }
                g++
            }
            R[L] = if (c >= 0.3 * win && d1 > 0 && d2 > 0) num / sqrt(d1 * d2) else -1.0
        }
        var rMax = -1.0
        for (L in lagMin..lagMax) rMax = maxOf(rMax, R[L])
        if (rMax < p.minAutocorr) continue
        var best = -1
        for (L in lagMin..lagMax) {
            if (R[L] >= 0.85 * rMax && R[L] >= R[L - 1] && R[L] >= R[L + 1]) {
                best = L
                break
            }
        }
        if (best < 0) continue
        // parabolische verfijning
        val y0 = R[best - 1]; val y1 = R[best]; val y2 = R[best + 1]
        val den = y0 - 2 * y1 + y2
        val off = if (den < 0) (0.5 * (y0 - y2)) / den else 0.0
        out.add(PeriodEstimate(t0 + (s + win / 2.0) / GRID_HZ, (best + maxOf(-1.0, minOf(1.0, off))) / GRID_HZ, y1))
    }
    return out
}

/** JS `Math.round`: halve waarden naar boven. */
internal fun jsRound(x: Double): Int = floor(x + 0.5).toInt()

internal fun periodAt(est: List<PeriodEstimate>, t: Double): Double? {
    if (est.isEmpty()) return null
    if (t <= est[0].timeSec) return est[0].periodSec
    for (i in 0 until est.size - 1) {
        val a = est[i]
        val b = est[i + 1]
        if (t <= b.timeSec) return a.periodSec + ((b.periodSec - a.periodSec) * (t - a.timeSec)) / (b.timeSec - a.timeSec)
    }
    return est[est.size - 1].periodSec
}

/** Kandidaat-catch. Bewust een gewone klasse (identiteitsgelijkheid): kandidaten worden per object als gebruikt gemarkeerd. */
class Cand(val t: Double, val v: Double, val prom: Double)

/** Lokale minima met prominentie (hoogte tot de laagste omringende "pas" aan beide kanten). */
private fun minima(sm: List<Sample>): List<Cand> {
    val out = ArrayList<Cand>()
    for (i in 1 until sm.size - 1) {
        val v = sm[i].v
        if (!(v <= sm[i - 1].v && v < sm[i + 1].v)) continue
        var lmax = v
        var k = i - 1
        while (k >= 0) { if (sm[k].v < v) break; lmax = maxOf(lmax, sm[k].v); k-- }
        var rmax = v
        k = i + 1
        while (k < sm.size) { if (sm[k].v < v) break; rmax = maxOf(rmax, sm[k].v); k++ }
        out.add(Cand(sm[i].t, v, minOf(lmax, rmax) - v))
    }
    return out
}

/** Catch-kandidaten: reeks minima met een onderlinge afstand van ongeveer de periode, robuust voor ontbrekende slagen. */
fun pickCatches(sm: List<Sample>, est: List<PeriodEstimate>, p: CycleParams): List<Cand> {
    val cands = minima(sm).filter { it.prom >= 0.5 * p.minProminence }
    val events = ArrayList<Cand>()
    val used = HashSet<Cand>()
    val tEnd = sm[sm.size - 1].t
    val tStart = sm[0].t
    fun extend(from: Cand, dirSign: Int) {
        var cur = from.t
        var miss = 0
        while (true) {
            val T = periodAt(est, cur) ?: return
            val lo = if (dirSign == 1) cur + (1 - p.spacingTolerance) * T else cur - (1 + p.spacingTolerance) * T
            val hi = if (dirSign == 1) cur + (1 + p.spacingTolerance) * T else cur - (1 - p.spacingTolerance) * T
            if (lo > tEnd || hi < tStart) return
            var best: Cand? = null
            var bestScore = Double.POSITIVE_INFINITY
            for (c in cands) {
                if (c in used || c.t < lo || c.t > hi) continue
                val score = c.v + (0.3 * abs(abs(c.t - cur) - T)) / T
                if (score < bestScore) { best = c; bestScore = score }
            }
            if (best != null) {
                used.add(best)
                events.add(best)
                cur = best.t
                miss = 0
            } else {
                miss++
                if (miss > p.maxMissedBeats) return
                cur += dirSign * T
            }
        }
    }
    while (true) {
        var seed: Cand? = null
        for (c in cands) {
            if (c in used || c.prom < p.minProminence) continue
            val T = periodAt(est, c.t) ?: continue
            // alleen een nieuwe reeks beginnen op een plek die geen enkele bestaande reeks had kunnen bereiken
            if (events.any { abs(it.t - c.t) < (1 + p.spacingTolerance) * T }) continue
            if (seed == null || c.v < seed.v) seed = c
        }
        if (seed == null) break
        used.add(seed)
        events.add(seed)
        extend(seed, 1)
        extend(seed, -1)
    }
    return events.sortedBy { it.t }
}

private fun parabola(s: List<Sample>, i: Int): Double {
    if (i <= 0 || i >= s.size - 1) return s[i].t
    val a = s[i - 1]; val c = s[i]; val b = s[i + 1]
    val denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
    if (denom == 0.0) return c.t
    val A = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
    val B = (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
    if (A == 0.0) return c.t
    val ts = -B / (2 * A)
    return if (ts > a.t && ts < b.t) ts else c.t
}

/** Tijd van het extremum van `series` in [t0, t1]; null bij te weinig of te randgebonden data. */
private fun extremumTime(
    times: List<Double>, series: List<Double?>, t0: Double, t1: Double, kind: String, sigma: Double, needCoverage: Double, edgeFraction: Double,
): Double? {
    val raw = ArrayList<Sample>()
    for (i in times.indices) {
        val v = series[i]
        if (v != null && times[i] >= t0 - 3 * sigma && times[i] <= t1 + 3 * sigma) raw.add(Sample(times[i], v))
    }
    val inside = raw.filter { it.t >= t0 && it.t <= t1 }
    if (inside.size < 4) return null
    if (inside[inside.size - 1].t - inside[0].t < needCoverage * (t1 - t0)) return null
    val sm = gaussSmooth(raw, sigma)
    var best = -1
    for (i in sm.indices) {
        if (sm[i].t < t0 || sm[i].t > t1) continue
        if (best < 0 || (if (kind == "min") sm[i].v < sm[best].v else sm[i].v > sm[best].v)) best = i
    }
    if (best < 0) return null
    val tt = parabola(sm, best)
    if (edgeFraction > 0 && (tt < t0 + edgeFraction * (t1 - t0) || tt > t1 - edgeFraction * (t1 - t0))) return null
    return tt
}

/**
 * Haaldetectie met heup- en kniehoek. Catch = minimum van de kniehoek (verfijnd met het heupminimum),
 * finish = minimum van de ellebooghoek / pols-schouderafstand, anders het heupmaximum (achteroverlig).
 */
fun detectStrokesCycle(inp: CycleInputs, params: StrokeParams, minVisibility: Double): StrokeResult {
    val p = params.cycle
    val empty = StrokeResult(emptyList(), emptyList(), emptyList())
    val fused = fuseCycle(inp, p, minVisibility)
    val raw = ArrayList<Sample>()
    for (i in inp.times.indices) { val f = fused[i]; if (f != null) raw.add(Sample(inp.times[i], f)) }
    if (raw.size < 20) return empty
    val est = estimatePeriods(raw, p)
    if (est.isEmpty()) return empty
    val sm = gaussSmooth(raw, p.smoothingSigmaSec)
    val picked = pickCatches(sm, est, p)
    if (picked.isEmpty()) return empty

    val sigmaLoc = maxOf(0.02, p.smoothingSigmaSec * 0.6)
    val catches = picked.map { c ->
        val T = periodAt(est, c.t) ?: 2.4
        val w = 0.15 * T
        val tk = extremumTime(inp.times, inp.knee, c.t - w, c.t + w, "min", sigmaLoc, 0.6, 0.0)
        val th = extremumTime(inp.times, inp.hip, c.t - w, c.t + w, "min", sigmaLoc, 0.6, 0.0)
        var t = c.t
        if (tk != null && th != null) t = if (abs(tk - th) <= 0.1 * T) (p.kneeWeight * tk + p.hipWeight * th) / (p.kneeWeight + p.hipWeight) else tk
        else if (tk != null) t = tk
        else if (th != null) t = th
        StrokeEvent(t + p.catchOffsetSec, c.v)
    }

    val finishes = ArrayList<StrokeEvent>()
    for (k in catches.indices) {
        val c0 = catches[k].timeSec
        val next = catches.getOrNull(k + 1)?.timeSec
        val T = if (next != null && next - c0 <= params.maxStrokeSec) next - c0 else (periodAt(est, c0) ?: 2.4)
        if (next == null && c0 + p.finishWindowEnd * T > inp.times[inp.times.size - 1]) continue
        val t0 = c0 + p.finishWindowStart * T
        val t1 = c0 + p.finishWindowEnd * T
        val te = extremumTime(inp.times, inp.elbow, t0, t1, "min", sigmaLoc, 0.6, 0.08)
        val tw = extremumTime(inp.times, inp.wristShoulder, t0, t1, "min", sigmaLoc, 0.6, 0.08)
        var t: Double? = if (te != null && tw != null) (if (abs(te - tw) <= 0.1 * T) (te + tw) / 2 else te) else (te ?: tw)
        if (t == null) t = extremumTime(inp.times, inp.hip, t0, t1, "max", sigmaLoc, 0.6, 0.0)
        if (t == null) continue
        finishes.add(StrokeEvent(t, 0.0))
    }
    return StrokeResult(catches, finishes, assembleStrokes(catches, finishes, params))
}
