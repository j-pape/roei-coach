// Correspondeert met lab/src/analysis/strokeMetrics.ts
// Kentallen per haal, O-diagram, web en vergelijking (fase 4). Eenheden: lengtes in T (romplengte schouder-heup), snelheden in T/s,
// tijden in s, posities en aandelen in %. Definities: docs/analyse-algoritmes.md hoofdstuk 16, docs/fase-4-notities.md.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Afstand (T) die het handvat vanaf het keerpunt moet afleggen (plaatsings-/uitdraaitijd) en de langste tijd daarvoor. */
const val PLACE_DISTANCE_T = 0.05
const val PLACE_MAX_SEC = 0.6

val KPI_IDS: List<String> = listOf(
    "length", "peakSpeed", "peakPos", "meanSpeed",
    "spm", "driveSec", "recoverSec", "rhythm",
    "pressureBuild", "catchAll", "catchBefore", "catchAfter",
    "pressureDecay", "finishAll", "finishBefore", "finishAfter",
    "shareLegs", "shareTrunk", "shareArms",
    "legsLength", "legsPeak", "legsPeakPos", "legsMean",
    "trunkLength", "trunkPeak", "trunkPeakPos", "trunkMean",
    "armsLength", "armsPeak", "armsPeakPos", "armsMean",
    "placementMs", "extractionMs",
    "legsExtPct", "restShare",
)

/** Kentallen per id; ontbrekend of null = niet te bepalen. */
typealias Kpis = Map<String, Double?>

enum class Better { Up, Down, Equal }
enum class KpiUnit { T, TPerSec, Percent, Sec, Spm, Ms }
class KpiMeta(val unit: KpiUnit, val better: Better, val indicative: Boolean)

private fun m(u: KpiUnit, b: Better, i: Boolean) = KpiMeta(u, b, i)

/** Eenheid, richting van "beter" (richtlijn) en of het kental indicatief is (gevoelig voor de catch/finish-tijden of de piekkeuze). */
val KPI_META: Map<String, KpiMeta> = mapOf(
    "length" to m(KpiUnit.T, Better.Up, false), "peakSpeed" to m(KpiUnit.TPerSec, Better.Up, false), "peakPos" to m(KpiUnit.Percent, Better.Up, true),
    "meanSpeed" to m(KpiUnit.TPerSec, Better.Up, false),
    "spm" to m(KpiUnit.Spm, Better.Equal, false), "driveSec" to m(KpiUnit.Sec, Better.Down, false), "recoverSec" to m(KpiUnit.Sec, Better.Up, false),
    "rhythm" to m(KpiUnit.Percent, Better.Up, false),
    "pressureBuild" to m(KpiUnit.Percent, Better.Down, true), "catchAll" to m(KpiUnit.Percent, Better.Down, true),
    "catchBefore" to m(KpiUnit.Percent, Better.Down, true), "catchAfter" to m(KpiUnit.Percent, Better.Down, true),
    "pressureDecay" to m(KpiUnit.Percent, Better.Up, true), "finishAll" to m(KpiUnit.Percent, Better.Down, true),
    "finishBefore" to m(KpiUnit.Percent, Better.Down, true), "finishAfter" to m(KpiUnit.Percent, Better.Down, true),
    "shareLegs" to m(KpiUnit.Percent, Better.Equal, false), "shareTrunk" to m(KpiUnit.Percent, Better.Equal, false), "shareArms" to m(KpiUnit.Percent, Better.Equal, false),
    "legsLength" to m(KpiUnit.T, Better.Up, false), "legsPeak" to m(KpiUnit.TPerSec, Better.Up, false), "legsPeakPos" to m(KpiUnit.Percent, Better.Down, true),
    "legsMean" to m(KpiUnit.TPerSec, Better.Up, false),
    "trunkLength" to m(KpiUnit.T, Better.Up, false), "trunkPeak" to m(KpiUnit.TPerSec, Better.Up, false), "trunkPeakPos" to m(KpiUnit.Percent, Better.Equal, true),
    "trunkMean" to m(KpiUnit.TPerSec, Better.Up, false),
    "armsLength" to m(KpiUnit.T, Better.Up, false), "armsPeak" to m(KpiUnit.TPerSec, Better.Up, false), "armsPeakPos" to m(KpiUnit.Percent, Better.Up, true),
    "armsMean" to m(KpiUnit.TPerSec, Better.Up, false),
    "placementMs" to m(KpiUnit.Ms, Better.Down, true), "extractionMs" to m(KpiUnit.Ms, Better.Down, false),
    "legsExtPct" to m(KpiUnit.Percent, Better.Equal, true), "restShare" to m(KpiUnit.Percent, Better.Down, true),
)

data class KpiParams(
    /** Afstand (in T) voor de keersnelheid: de "laatste 10 cm voor en eerste 10 cm na het keerpunt". Standaard 0,2 T (10 cm bij T = 0,5 m). */
    val turnDistanceT: Double = 0.2,
    val buildFraction: Double = 0.7,
    val decayFraction: Double = 0.9,
    val maxGapSec: Double = 0.3,
    val minCoverage: Double = 0.9,
    val minLengthT: Double = 0.3,
    val driftMax: Double = 0.25,
    val gridPoints: Int = 101,
)
val DEFAULT_KPI_PARAMS = KpiParams()

enum class KpiInvalidReason(val id: String) { Coverage("coverage"), Length("length"), Drift("drift"), Duration("duration"), Turning("turning") }

typealias Curve = List<Double?>
/** `rest` = "niet toegewezen": de beensnelheid na het strekmoment (legs + rest + trunk + arms = handle). */
class ByPosition(val handle: Curve, val legs: Curve, val trunk: Curve, val arms: Curve, val rest: Curve = emptyList()) {
    operator fun get(s: SegmentName): Curve = when (s) { SegmentName.Legs -> legs; SegmentName.Trunk -> trunk; SegmentName.Arms -> arms }
}
/** Snelheden (T/s) als functie van de handvatpositie (0..100% van de haallengte); drive positief, recover negatief. */
class ODiagram(val drive: ByPosition, val recovery: ByPosition)

class StrokeKpiResult(val valid: Boolean, val reason: KpiInvalidReason?, val kpis: Kpis, val odiagram: ODiagram?, val drift: Double?)

private fun emptyKpis(): MutableMap<String, Double?> = KPI_IDS.associateWith { null as Double? }.toMutableMap()

private fun lerpAt(times: List<Double>, v: Curve, t: Double): Double? {
    var lo = 0
    var hi = times.size - 1
    if (hi < 0 || t < times[0] || t > times[hi]) return null
    while (lo < hi) { val mid = (lo + hi) shr 1; if (times[mid] < t) lo = mid + 1 else hi = mid }
    val b = lo
    val a = max(0, lo - 1)
    val va = v[a]
    val vb = v[b]
    if (va == null || vb == null) return null
    if (times[b] == times[a]) return vb
    return va + (vb - va) * (t - times[a]) / (times[b] - times[a])
}

private fun fillGaps(t: List<Double>, v: Curve, maxGap: Double): DoubleArray? {
    val n = v.size
    val out = DoubleArray(n)
    var k = 0
    while (k < n) {
        val vk = v[k]
        if (vk != null) { out[k] = vk; k++; continue }
        var j = k
        while (j < n && v[j] == null) j++
        val left = if (k > 0) k - 1 else -1
        val right = if (j < n) j else -1
        if (left < 0 && right < 0) return null
        val gap = (if (right < 0) t[n - 1] else t[right]) - (if (left < 0) t[0] else t[left])
        if (gap > maxGap + 1e-9) return null
        for (q in k until j) {
            out[q] = if (left < 0) v[right]!! else if (right < 0) v[left]!! else v[left]!! + (v[right]!! - v[left]!!) * (t[q] - t[left]) / (t[right] - t[left])
        }
        k = j
    }
    return out
}

private fun crossTime(t0: Double, t1: Double, v0: Double, v1: Double, level: Double) = if (v1 == v0) t1 else t0 + (level - v0) * (t1 - t0) / (v1 - v0)

private fun resampleByPosition(xs: List<Double>, series: List<List<Double>>, grid: Int, dir: Int): List<Curve> {
    val m = xs.size
    val mono = DoubleArray(m)
    for (i in 0 until m) mono[i] = if (i == 0) xs[0] else if (dir == 1) max(mono[i - 1], xs[i]) else min(mono[i - 1], xs[i])
    val out = series.map { arrayOfNulls<Double>(grid) }
    for (g in 0 until grid) {
        val target = g.toDouble() / (grid - 1)
        var k = -1
        for (i in 0 until m) if (if (dir == 1) mono[i] >= target - 1e-12 else mono[i] <= target + 1e-12) { k = i; break }
        if (k < 0) continue
        series.forEachIndexed { si, s ->
            out[si][g] = if (k == 0 || mono[k] == mono[k - 1]) s[k] else {
                val w = (target - mono[k - 1]) / (mono[k] - mono[k - 1])
                s[k - 1] + w * (s[k] - s[k - 1])
            }
        }
    }
    return out.map { it.toList() }
}

private val SEG_IDS = listOf("legs" to SegmentName.Legs, "trunk" to SegmentName.Trunk, "arms" to SegmentName.Arms)

/** Kentallen en O-diagram van één haal (catch -> finish -> volgende catch). Zero-phase: de snelheden komen uit een symmetrische Gauss + centrale differentie. */
fun strokeKpis(series: SegmentSeries, cy: Cycle, p: KpiParams = DEFAULT_KPI_PARAMS): StrokeKpiResult {
    val kpis = emptyKpis()
    fun fail(reason: KpiInvalidReason, drift: Double? = null) = StrokeKpiResult(false, reason, kpis, null, drift)
    val c = cy.catchSec
    val f = cy.finishSec
    val n = cy.nextCatchSec
    val driveSec = f - c
    val recoverSec = n - f
    if (!(driveSec > 0.2 && recoverSec > 0.2)) return fail(KpiInvalidReason.Duration)
    kpis["spm"] = 60 / (n - c)
    kpis["driveSec"] = driveSec
    kpis["recoverSec"] = recoverSec
    kpis["rhythm"] = recoverSec / driveSec * 100
    val tn = ArrayList<Double>()
    tn.add(c)
    for (t in series.times) if (t > c + 1e-9 && t < n - 1e-9) tn.add(t)
    tn.add(n)
    val nodesL = ArrayList(tn)
    if (nodesL.none { abs(it - f) < 1e-9 }) nodesL.add(f)
    nodesL.sort()
    val nodes: List<Double> = nodesL
    val nn = nodes.size
    val iF = nodes.indexOfFirst { abs(it - f) < 1e-9 }
    val vals = HashMap<SegmentName, DoubleArray>()
    for ((_, s) in SEG_IDS) {
        val src = when (s) { SegmentName.Legs -> series.legs; SegmentName.Trunk -> series.trunk; SegmentName.Arms -> series.arms }
        val raw = nodes.map { lerpAt(series.times, src, it) }
        if (raw.count { it != null }.toDouble() / nn < p.minCoverage) return fail(KpiInvalidReason.Coverage)
        vals[s] = fillGaps(nodes, raw, p.maxGapSec) ?: return fail(KpiInvalidReason.Coverage)
    }
    // strekmoment van de benen (rechte afstand heup-enkel stopt met groeien): daarna de benen n.v.t., het weggevallen deel is "niet toegewezen" (rest)
    val vLRaw = vals[SegmentName.Legs]!!
    val ext = legsExtension(series, c, f)
    val cutL = cutLegs(nodes, vLRaw.toList(), ext.sec, f, n)
    val vL = DoubleArray(nn) { cutL.legs[it]!! }
    val vRest = DoubleArray(nn) { cutL.rest[it]!! }
    val vT = vals[SegmentName.Trunk]!!
    val vA = vals[SegmentName.Arms]!!
    val vH = DoubleArray(nn) { vLRaw[it] + vT[it] + vA[it] }
    val pos = DoubleArray(nn)
    for (i in 1 until nn) pos[i] = pos[i - 1] + (vH[i] + vH[i - 1]) / 2 * (nodes[i] - nodes[i - 1])
    val len = pos[iF]
    if (!(len >= p.minLengthT)) return fail(KpiInvalidReason.Length)
    val endRaw = pos[nn - 1]
    val drift = abs(endRaw) / len
    val posC = DoubleArray(nn) { i -> if (i <= iF) pos[i] else pos[i] - endRaw * (nodes[i] - f) / (n - f) }
    if (drift > p.driftMax) return fail(KpiInvalidReason.Drift, drift)
    val x = DoubleArray(nn) { posC[it] / len }
    fun clampPct(v: Double) = min(100.0, max(0.0, v))
    kpis["length"] = len
    // plaatsingstijd (catch) en uitdraaitijd (finish), gemeten op het HANDVAT (geen blad): zie lab strokeMetrics.ts
    fun timeAt(i0: Int, i1: Int, dir: Int): Double? {
        val ref = posC[i0]
        for (i in i0 + 1..i1) {
            val a = dir * (posC[i - 1] - ref)
            val b = dir * (posC[i] - ref)
            if (a < PLACE_DISTANCE_T && b >= PLACE_DISTANCE_T) {
                val t = crossTime(nodes[i - 1], nodes[i], a, b, PLACE_DISTANCE_T)
                return if (t - nodes[i0] <= PLACE_MAX_SEC) (t - nodes[i0]) * 1000 else null
            }
        }
        return null
    }
    kpis["placementMs"] = timeAt(0, iF, 1)
    kpis["extractionMs"] = timeAt(iF, nn - 1, -1)
    var ip = 0
    for (i in 1..iF) if (vH[i] > vH[ip]) ip = i
    val vmax = vH[ip]
    kpis["peakSpeed"] = vmax
    kpis["peakPos"] = clampPct(x[ip] * 100)
    kpis["meanSpeed"] = len / driveSec
    if (vmax > 0) {
        val lvB = p.buildFraction * vmax
        for (i in 0..iF) {
            if (vH[i] >= lvB) {
                val xi = if (i == 0) x[0] else x[i - 1] + (lvB - vH[i - 1]) / (vH[i] - vH[i - 1]) * (x[i] - x[i - 1])
                kpis["pressureBuild"] = clampPct(xi * 100)
                break
            }
        }
        val lvD = p.decayFraction * vmax
        for (i in iF downTo 0) {
            if (vH[i] >= lvD) {
                val xi = if (i == iF) x[iF] else x[i] + (lvD - vH[i]) / (vH[i + 1] - vH[i]) * (x[i + 1] - x[i])
                kpis["pressureDecay"] = clampPct(xi * 100)
                break
            }
        }
    }
    val lens = HashMap<SegmentName, Double>()
    for ((id, s) in SEG_IDS) {
        val v = if (s == SegmentName.Legs) vL else vals[s]!!
        var l = 0.0
        for (i in 1..iF) l += (v[i] + v[i - 1]) / 2 * (nodes[i] - nodes[i - 1])
        lens[s] = l
        var im = 0
        for (i in 1..iF) if (v[i] > v[im]) im = i
        kpis[id + "Length"] = l
        kpis[id + "Peak"] = v[im]
        kpis[id + "PeakPos"] = clampPct(x[im] * 100)
        kpis[id + "Mean"] = l / driveSec
    }
    var restLen = 0.0
    for (i in 1..iF) restLen += (vRest[i] + vRest[i - 1]) / 2 * (nodes[i] - nodes[i - 1])
    kpis["legsExtPct"] = ext.sec?.let { clampPct((it - c) / driveSec * 100) }
    kpis["restShare"] = restLen / len * 100
    val sum = lens[SegmentName.Legs]!! + lens[SegmentName.Trunk]!! + lens[SegmentName.Arms]!!
    if (sum > 0) {
        kpis["shareLegs"] = lens[SegmentName.Legs]!! / sum * 100
        kpis["shareTrunk"] = lens[SegmentName.Trunk]!! / sum * 100
        kpis["shareArms"] = lens[SegmentName.Arms]!! / sum * 100
    }
    val d = p.turnDistanceT
    if (len >= 2 * d) {
        var tAfter: Double? = null
        for (i in 1..iF) if (posC[i] >= d) { tAfter = crossTime(nodes[i - 1], nodes[i], posC[i - 1], posC[i], d); break }
        var tBefore: Double? = null
        for (i in nn - 1 downTo iF + 1) if (posC[i - 1] > d && posC[i] <= d) { tBefore = crossTime(nodes[i - 1], nodes[i], posC[i - 1], posC[i], d); break }
        if (tAfter != null && tBefore != null) {
            val before = n - tBefore
            val after = tAfter - c
            kpis["catchBefore"] = before / recoverSec * 100
            kpis["catchAfter"] = after / driveSec * 100
            kpis["catchAll"] = (before + after) / (driveSec + recoverSec) * 100
        }
        var fBefore: Double? = null
        for (i in iF downTo 1) if (posC[i] >= len - d && posC[i - 1] < len - d) { fBefore = crossTime(nodes[i - 1], nodes[i], posC[i - 1], posC[i], len - d); break }
        var fAfter: Double? = null
        for (i in iF + 1 until nn) if (posC[i] <= len - d && posC[i - 1] > len - d) { fAfter = crossTime(nodes[i - 1], nodes[i], posC[i - 1], posC[i], len - d); break }
        if (fBefore != null && fAfter != null) {
            val before = f - fBefore
            val after = fAfter - f
            kpis["finishBefore"] = before / driveSec * 100
            kpis["finishAfter"] = after / recoverSec * 100
            kpis["finishAll"] = (before + after) / (driveSec + recoverSec) * 100
        }
    }
    val di = (0..iF).toList()
    val ri = (iF until nn).toList()
    fun pick(idx: List<Int>) = listOf(idx.map { vH[it] }, idx.map { vL[it] }, idx.map { vT[it] }, idx.map { vA[it] }, idx.map { vRest[it] })
    val dr = resampleByPosition(di.map { x[it] }, pick(di), p.gridPoints, 1)
    val rc = resampleByPosition(ri.map { x[it] }, pick(ri), p.gridPoints, -1)
    val od = ODiagram(ByPosition(dr[0], dr[1], dr[2], dr[3], dr[4]), ByPosition(rc[0], rc[1], rc[2], rc[3], rc[4]))
    return StrokeKpiResult(true, null, kpis, od, drift)
}

// ---- O-diagram op de keerpunten van het handvat ----

data class TurnParams(
    /** Het keerpunt van het handvat wordt gezocht binnen zoveel s vóór en na de (gecalibreerde) catch, finish en volgende catch. */
    val searchSec: Double = 0.45,
    /** Gaten in de handvatsnelheid tot zoveel s worden lineair overbrugd bij het integreren. */
    val maxGapSec: Double = 0.3,
)
val DEFAULT_TURN_PARAMS = TurnParams()

/** Keerpunt (min = meest voorwaarts, max = meest achterwaarts) van de handvatpositie binnen [centre - w, centre + w], verfijnd met een parabool; null als het geen keerpunt is. */
private fun turningPoint(series: SegmentSeries, centre: Double, w: Double, kindMin: Boolean, maxGap: Double): Double? {
    val idx = ArrayList<Int>()
    for (i in series.times.indices) if (series.times[i] >= centre - w && series.times[i] <= centre + w) idx.add(i)
    if (idx.size < 5) return null
    val t = idx.map { series.times[it] }
    if (t[0] > centre - w + 0.1 || t[t.size - 1] < centre + w - 0.1) return null
    val v = fillGaps(t, idx.map { series.handle[it] }, maxGap) ?: return null
    val p = DoubleArray(t.size)
    for (k in 1 until t.size) p[k] = p[k - 1] + (v[k] + v[k - 1]) / 2 * (t[k] - t[k - 1])
    var best = 0
    for (k in 1 until t.size) if (if (kindMin) p[k] < p[best] else p[k] > p[best]) best = k
    if (best == 0 || best == t.size - 1) return null
    val a = p[best - 1]
    val b = p[best]
    val c = p[best + 1]
    val den = a - 2 * b + c
    val off = if (abs(den) < 1e-12) 0.0 else max(-1.0, min(1.0, 0.5 * (a - c) / den))
    return t[best] + off * (if (off < 0) t[best] - t[best - 1] else t[best + 1] - t[best])
}

/** De haal van keerpunt tot keerpunt (catch = meest voorwaarts, finish = meest achterwaarts), gezocht rond de gecalibreerde markeringen; null als een keerpunt ontbreekt. */
fun turningCycle(series: SegmentSeries, cy: Cycle, p: TurnParams = DEFAULT_TURN_PARAMS): Cycle? {
    val c = turningPoint(series, cy.catchSec, p.searchSec, true, p.maxGapSec) ?: return null
    val f = turningPoint(series, cy.finishSec, p.searchSec, false, p.maxGapSec) ?: return null
    val n = turningPoint(series, cy.nextCatchSec, p.searchSec, true, p.maxGapSec) ?: return null
    if (!(c < f && f < n)) return null
    return Cycle(c, f, n)
}

class OdiagramStroke(val result: StrokeKpiResult, val turn: Cycle?)

/** Kentallen en O-diagram op de keerpunten van het handvat; de tijdkentallen (tempo, stuwtijd, recovertijd, ritme) blijven op de gecalibreerde catch/finish. Zie lab/src/analysis/strokeMetrics.ts. */
fun strokeOdiagram(series: SegmentSeries, cy: Cycle, p: KpiParams = DEFAULT_KPI_PARAMS, tp: TurnParams = DEFAULT_TURN_PARAMS): OdiagramStroke {
    val turn = turningCycle(series, cy, tp) ?: return OdiagramStroke(StrokeKpiResult(false, KpiInvalidReason.Turning, emptyKpis(), null, null), null)
    val r = strokeKpis(series, turn, p)
    if (!r.valid || !(cy.finishSec > cy.catchSec && cy.nextCatchSec > cy.finishSec)) return OdiagramStroke(r, turn)
    val c = cy.catchSec
    val f = cy.finishSec
    val n = cy.nextCatchSec
    val kpis = r.kpis + mapOf("spm" to 60 / (n - c), "driveSec" to f - c, "recoverSec" to n - f, "rhythm" to (n - f) / (f - c) * 100)
    return OdiagramStroke(StrokeKpiResult(true, null, kpis, r.odiagram, r.drift), turn)
}

// ---- keuze van de beste halen voor het gemiddelde ----

/** Standaardaantal halen in het gemiddelde (wens van de coach: het gemiddelde van 5 goede halen). */
const val BEST_STROKE_COUNT = 5
/** Minder dan dit aantal halen in het gemiddelde is geen betrouwbaar gemiddelde: waarschuwing in het scherm en het rapport. */
const val MIN_GOOD_STROKES = 3

class StrokeCandidate(
    val index: Int,
    /** Betrouwbare haal met een gemeten bootreferentie en een geldige handvatbaan (kentallen én O-diagram). */
    val eligible: Boolean,
    /** Handvatsnelheid in de drive van het O-diagram (101 punten), stuwtijd (s) en haallengte (T) op het keerpuntvenster. */
    val handle: Curve,
    val driveSec: Double,
    val length: Double,
)

class StrokeSelection(
    /** De halen in het gemiddelde (oplopend). */
    val indices: List<Int>,
    /** true = automatische keuze, false = door de coach aangepast. */
    val auto: Boolean,
    val autoIndices: List<Int>,
    val eligibleIndices: List<Int>,
)

private fun medianOf(a: List<Double>): Double {
    val s = a.sorted()
    val m = s.size shr 1
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}

/** Kiest de `n` meest representatieve goede halen (afstand tot de mediaan van handvatprofiel, stuwtijd en haallengte); zie lab/src/analysis/strokeMetrics.ts (`selectStrokes`). */
fun selectStrokes(cands: List<StrokeCandidate>, manual: List<Int>? = null, n: Int = BEST_STROKE_COUNT): StrokeSelection {
    val el = cands.filter { it.eligible }
    val eligibleIndices = el.map { it.index }.sorted()
    var autoIndices = eligibleIndices
    if (el.size > n) {
        val len = el[0].handle.size
        val medProfile = List(len) { i ->
            val v = el.mapNotNull { it.handle.getOrNull(i) }
            if (v.isNotEmpty()) medianOf(v) else 0.0
        }
        val rmsMed = max(sqrt(medProfile.sumOf { it * it } / len), 1e-9)
        val medDur = medianOf(el.map { it.driveSec })
        val medLen = medianOf(el.map { it.length })
        val scored = el.map { c ->
            var ss = 0.0
            var k = 0
            for (i in 0 until len) { val h = c.handle.getOrNull(i); if (h != null) { ss += (h - medProfile[i]) * (h - medProfile[i]); k++ } }
            val dProfile = if (k > 0) sqrt(ss / k) / rmsMed else 1.0
            c.index to (dProfile + abs(c.driveSec - medDur) / medDur + abs(c.length - medLen) / medLen)
        }
        autoIndices = scored.sortedWith(compareBy({ it.second }, { it.first })).take(n).map { it.first }.sorted()
    }
    if (manual == null) return StrokeSelection(autoIndices, true, autoIndices, eligibleIndices)
    val ok = eligibleIndices.toSet()
    return StrokeSelection(manual.distinct().filter { it in ok }.sorted(), false, autoIndices, eligibleIndices)
}

// ---- samenvattingen over meerdere halen ----

/** Gemiddelde per kental over de halen waar het kental bestaat. */
fun meanKpis(list: List<Kpis>): Kpis = KPI_IDS.associateWith { id ->
    val v = list.mapNotNull { it[id] }
    if (v.isEmpty()) null else v.sum() / v.size
}

/** Standaarddeviatie (n-1) per kental; null bij minder dan 2 waarden. */
fun spreadKpis(list: List<Kpis>): Kpis = KPI_IDS.associateWith { id ->
    val v = list.mapNotNull { it[id] }
    if (v.size < 2) null else { val mu = v.sum() / v.size; sqrt(v.sumOf { (it - mu) * (it - mu) } / (v.size - 1)) }
}

private fun meanCurve(list: List<Curve>): Curve {
    val len = list.firstOrNull()?.size ?: 0
    return List(len) { i -> val v = list.mapNotNull { it[i] }; if (v.isEmpty()) null else v.sum() / v.size }
}

/** Gemiddeld O-diagram (punt voor punt over de halen die dat punt hebben); null zonder halen. */
fun meanODiagram(list: List<ODiagram>): ODiagram? {
    if (list.isEmpty()) return null
    fun part(side: (ODiagram) -> ByPosition) = ByPosition(
        meanCurve(list.map { side(it).handle }), meanCurve(list.map { side(it).legs }), meanCurve(list.map { side(it).trunk }), meanCurve(list.map { side(it).arms }), meanCurve(list.map { side(it).rest }),
    )
    return ODiagram(part { it.drive }, part { it.recovery })
}

// ---- web (radar) en vergelijking ----

class WebAxis(val id: String, val better: Better)

/** De assen van het web, met de richting waarin "beter" ligt. */
val WEB_AXES: List<WebAxis> = listOf(
    WebAxis("length", Better.Up), WebAxis("catchAll", Better.Down), WebAxis("pressureBuild", Better.Down), WebAxis("legsPeakPos", Better.Down),
    WebAxis("trunkPeakPos", Better.Equal), WebAxis("armsPeakPos", Better.Up), WebAxis("pressureDecay", Better.Up), WebAxis("finishAll", Better.Down),
    WebAxis("recoverSec", Better.Up), WebAxis("peakPos", Better.Up),
)

/** Waarde van elke as als % van de referentie (100 = gelijk); null als een van beide ontbreekt of de referentie 0 is. */
fun webValues(you: Kpis, ref: Kpis): List<Double?> = WEB_AXES.map { a ->
    val v = you[a.id]
    val r = ref[a.id]
    if (v == null || r == null || r == 0.0) null else v / r * 100
}

enum class Verdict(val id: String) { Good("good"), Bad("bad"), Neutral("neutral"), Unknown("unknown") }
class CompareRow(val id: String, val value: Double?, val ref: Double?, val diffPct: Double?, val verdict: Verdict)

/** Verschil jij t.o.v. referentie per kental en een oordeel: binnen `threshold` neutraal, daarbuiten goed of slecht volgens de richting van "beter" (bij "gelijk" altijd slecht). */
fun compareKpis(you: Kpis, ref: Kpis, threshold: Double = 0.1): List<CompareRow> = KPI_IDS.map { id ->
    val v = you[id]
    val r = ref[id]
    if (v == null || r == null || r == 0.0) return@map CompareRow(id, v, r, null, Verdict.Unknown)
    val diff = v / r - 1
    val better = KPI_META.getValue(id).better
    var verdict = Verdict.Neutral
    if (abs(diff) > threshold) verdict = if (better == Better.Equal) Verdict.Bad else if ((better == Better.Up) == (diff > 0)) Verdict.Good else Verdict.Bad
    CompareRow(id, v, r, diff * 100, verdict)
}

// ---- eenheden en kwaliteit ----

/** Verhouding schouder-heup (T) tot lichaamslengte: schouder 0,818 en heup 0,530 van de lengte (Drillis & Contini), dus ca. 0,29; individuele spreiding ca. +-7%. */
const val TORSO_PER_BODY_LENGTH = 0.29
const val DEFAULT_TORSO_M = 0.5

fun torsoMetersFromHeight(heightM: Double) = TORSO_PER_BODY_LENGTH * heightM

/** Zet een kental van T (T/s) naar m (m/s); %, s en spm blijven. */
fun kpiInMeters(id: String, v: Double?, torsoM: Double): Double? {
    if (v == null) return null
    val u = KPI_META.getValue(id).unit
    return if (u == KpiUnit.T || u == KpiUnit.TPerSec) v * torsoM else v
}

/** Aangenomen ruis (1 sigma) van een MediaPipe-landmark in beeldpixels na de One-Euro-filter; schatting, niet gemeten tegen een referentie. */
const val LANDMARK_NOISE_PX = 2.0

class SessionQuality(val torsoPx: Double, val fps: Double, val positionErrorT: Double)
fun sessionQuality(torsoPx: Double, fps: Double) = SessionQuality(torsoPx, fps, LANDMARK_NOISE_PX / torsoPx)

// ---- hoeken in de tijd, genormaliseerd op haalfase ----

/** Een hoeksignaal per haal op `points` punten van catch tot volgende catch (echte tijd); null waar het signaal ontbreekt. */
fun phaseCurve(times: List<Double>, signal: Curve, cy: Cycle, points: Int = 101): Curve =
    List(points) { k -> lerpAt(times, signal, cy.catchSec + (cy.nextCatchSec - cy.catchSec) * k / (points - 1)) }

class PhaseBand(val p25: Curve, val p50: Curve, val p75: Curve)

/** Band (p25, mediaan, p75) per fasepunt over een lijst curves; een punt heeft minstens `minCount` waarden nodig. */
fun phaseBand(curves: List<Curve>, minCount: Int = 3): PhaseBand {
    val len = curves.firstOrNull()?.size ?: 0
    fun at(q: Double) = List(len) { i ->
        val v = curves.mapNotNull { it.getOrNull(i) }.sorted()
        if (v.size >= minCount) percentile(v, q) else null
    }
    return PhaseBand(at(0.25), at(0.5), at(0.75))
}

// ---- fasecalibratie van de haalmarkeringen (zie lab/src/analysis/strokeMetrics.ts voor de onderbouwing) ----

/** Gedetecteerde catch/finish liggen systematisch later dan de markeringen van de coach; het analysevenster voor O-diagram, kentallen en volgorde wordt zoveel vroeger gelegd. */
data class PhaseCalibration(val catchShiftSec: Double, val finishShiftSec: Double)

object PhaseCalibrations {
    val HAND = PhaseCalibration(0.29, 0.29)
    val CYCLE = PhaseCalibration(0.06, 0.26)
    fun forMethod(m: StrokeMethod) = if (m == StrokeMethod.Hand) HAND else CYCLE
}

fun calibrateCycle(c: Cycle, cal: PhaseCalibration) = Cycle(c.catchSec - cal.catchShiftSec, c.finishSec - cal.finishShiftSec, c.nextCatchSec - cal.catchShiftSec)
