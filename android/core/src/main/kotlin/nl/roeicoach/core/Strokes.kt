// Correspondeert met lab/src/analysis/strokes.ts
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor

private const val LOCALISE_WINDOW_SEC = 0.15

class Sample(val t: Double, val v: Double)

/** Gauss-gladstrijking (zero-fase) op onregelmatige, geldige samples. Gewichten worden genormaliseerd. */
fun gaussSmooth(samples: List<Sample>, sigmaSec: Double): List<Sample> {
    if (sigmaSec <= 0) return samples.toList()
    val reach = 3 * sigmaSec
    val out = ArrayList<Sample>(samples.size)
    var lo = 0
    for (i in samples.indices) {
        val t = samples[i].t
        while (samples[lo].t < t - reach) lo++
        var num = 0.0
        var den = 0.0
        var j = lo
        while (j < samples.size && samples[j].t <= t + reach) {
            val dt = samples[j].t - t
            val w = exp(-(dt * dt) / (2 * sigmaSec * sigmaSec))
            num += w * samples[j].v
            den += w
            j++
        }
        out.add(Sample(t, num / den))
    }
    return out
}

/** Kwantiel (0..1) met lineaire interpolatie op een gesorteerde lijst. */
internal fun percentile(sorted: List<Double>, q: Double): Double {
    val pos = (sorted.size - 1) * q
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
}

private enum class ExtKind { Max, Min }

private class Extremum(val kind: ExtKind, /** index in de gladgestreken samples */ val i: Int)

/** Hysterese-zigzag: wisselende maxima en minima waartussen de zwaai groter is dan `thr`. */
private fun zigzag(v: List<Double>, thr: Double): List<Extremum> {
    val out = ArrayList<Extremum>()
    if (v.size < 3) return out
    var mode = 0 // 0 = any, 1 = max, 2 = min
    var candMax = 0
    var candMin = 0
    for (i in 1 until v.size) {
        val x = v[i]
        if (x > v[candMax]) candMax = i
        if (x < v[candMin]) candMin = i
        when (mode) {
            0 -> {
                if (v[candMax] - x > thr) {
                    if (candMax > 0) out.add(Extremum(ExtKind.Max, candMax))
                    mode = 2
                    candMin = i
                } else if (x - v[candMin] > thr) {
                    if (candMin > 0) out.add(Extremum(ExtKind.Min, candMin))
                    mode = 1
                    candMax = i
                }
            }
            1 -> if (v[candMax] - x > thr) {
                out.add(Extremum(ExtKind.Max, candMax))
                mode = 2
                candMin = i
            }
            else -> if (x - v[candMin] > thr) {
                out.add(Extremum(ExtKind.Min, candMin))
                mode = 1
                candMax = i
            }
        }
    }
    return out
}

/** Zoekt het extremum van `kind` in `s` binnen ±windowSec rond tijdstip t en verfijnt het. */
private fun localise(s: List<Sample>, t: Double, kind: ExtKind, windowSec: Double): StrokeEvent {
    var best = -1
    for (i in s.indices) {
        if (abs(s[i].t - t) > windowSec) continue
        if (best < 0 || (if (kind == ExtKind.Max) s[i].v > s[best].v else s[i].v < s[best].v)) best = i
    }
    return if (best < 0) StrokeEvent(t, Double.NaN) else refine(s, best)
}

/** Verfijnt het tijdstip van een extremum met een parabool door drie buurpunten. */
private fun refine(s: List<Sample>, i: Int): StrokeEvent {
    val c = s[i]
    if (i == 0 || i == s.size - 1) return StrokeEvent(c.t, c.v)
    val a = s[i - 1]
    val b = s[i + 1]
    val denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
    if (denom == 0.0) return StrokeEvent(c.t, c.v)
    val A = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
    val B = (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
    if (A == 0.0) return StrokeEvent(c.t, c.v)
    val tStar = -B / (2 * A)
    if (!(tStar > a.t && tStar < b.t)) return StrokeEvent(c.t, c.v)
    return StrokeEvent(tStar, c.v)
}

/** Bouwt halen uit catches en finishes (catch tot volgende catch, finish ertussen) met SPM en voortschrijdende SPM. */
fun assembleStrokes(catches: List<StrokeEvent>, finishes: List<StrokeEvent>, params: StrokeParams): List<Stroke> {
    val strokes = ArrayList<Stroke>()
    val chain = ArrayList<Double>()
    for (c in 0 until catches.size - 1) {
        val c0 = catches[c]
        val c1 = catches[c + 1]
        val dur = c1.timeSec - c0.timeSec
        val fin = finishes.firstOrNull { it.timeSec > c0.timeSec && it.timeSec < c1.timeSec }
        if (fin == null || dur > params.maxStrokeSec || dur < params.minStrokeSec) {
            chain.clear()
            continue
        }
        chain.add(dur)
        val window = chain.takeLast(params.rollingStrokes)
        val mean = window.fold(0.0) { a, b -> a + b } / window.size
        strokes.add(
            Stroke(
                index = strokes.size,
                catchTimeSec = c0.timeSec,
                finishTimeSec = fin.timeSec,
                nextCatchTimeSec = c1.timeSec,
                durationSec = dur,
                driveDurationSec = fin.timeSec - c0.timeSec,
                recoveryDurationSec = c1.timeSec - fin.timeSec,
                spm = 60 / dur,
                rollingSpm = 60 / mean,
            ),
        )
    }
    return strokes
}

/** Detecteert catches (maxima van de handpositie), finishes (minima) en halen. */
fun detectStrokes(times: List<Double>, handPosition: List<Double?>, params: StrokeParams): StrokeResult {
    val empty = StrokeResult(emptyList(), emptyList(), emptyList())
    val raw = ArrayList<Sample>()
    for (i in times.indices) {
        val v = handPosition[i]
        if (v != null && v.isFinite()) raw.add(Sample(times[i], v))
    }
    if (raw.size < 5) return empty

    val sm = gaussSmooth(raw, params.smoothingSigmaSec)
    val sorted = sm.map { it.v }.sorted()
    val range = percentile(sorted, 0.95) - percentile(sorted, 0.05)
    val thr = maxOf(params.minProminence, params.prominenceFraction * range)

    var ext = zigzag(sm.map { it.v }, thr)

    // Minimale haalduur: van twee catches te dicht op elkaar blijft de hoogste staan, samen met de finish ertussen verdwijnt de ander.
    var changed = true
    while (changed) {
        changed = false
        val maxIdx = ext.indices.filter { ext[it].kind == ExtKind.Max }
        for (m in 0 until maxIdx.size - 1) {
            val k1 = maxIdx[m]
            val k2 = maxIdx[m + 1]
            val e1 = ext[k1]
            val e2 = ext[k2]
            if (sm[e2.i].t - sm[e1.i].t < params.minStrokeSec) {
                val drop = if (sm[e1.i].v >= sm[e2.i].v) k2 else k1
                val between = ext.indices.firstOrNull { ext[it].kind == ExtKind.Min && it > k1 && it < k2 } ?: -1
                ext = ext.filterIndexed { k, _ -> k != drop && k != between }
                changed = true
                break
            }
        }
    }

    val catches = ArrayList<StrokeEvent>()
    val finishes = ArrayList<StrokeEvent>()
    // Lokalisatie op een lichter gladgestreken signaal (een symmetrische Gauss verschuift een asymmetrische top).
    val loc = gaussSmooth(raw, params.smoothingSigmaSec / 2)
    for (e in ext) {
        val ev = localise(loc, sm[e.i].t, e.kind, LOCALISE_WINDOW_SEC)
        (if (e.kind == ExtKind.Max) catches else finishes).add(ev)
    }
    return StrokeResult(catches, finishes, assembleStrokes(catches, finishes, params))
}
