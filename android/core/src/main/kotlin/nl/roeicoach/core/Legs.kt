// Correspondeert met lab/src/analysis/legs.ts
// Beperkt beenmodel: één vast voetpunt in de boot en constante segmentlengtes, knie via 2-link inverse kinematica.
// Alleen heup-knie-voet telt; hiel en voorvoet worden niet gebruikt.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class LegModelParams(
    /** Venster (s) voor het gemiddelde van de heup als bootreferentie: ongeveer een haal. */
    val boatWindowSec: Double = 2.4,
    /** Venster (±s) waarover het voetanker wordt gemedianeerd, bij het heupgemiddelde-kader. */
    val anchorWindowSec: Double = 8.0,
    /** Idem bij het hull-bootkader (de keten kan langzaam afdrijven, dus korter). */
    val anchorWindowHullSec: Double = 4.0,
    /** Maximaal gewicht van de gemeten knie in de mix met de IK-knie (0 = alleen IK). */
    val maxKneeBlend: Double = 0.5,
    /** Afstand (in romplengtes) tussen gemeten en IK-knie waarbij het gewicht van de gemeten knie op e^-1 staat. */
    val blendScaleTorsos: Double = 0.4,
    /** Minimaal aantal betrouwbare samples voor een anker of lengte. */
    val minSamples: Int = 10,
    /** Meer dan dit (romplengtes) verschil tussen het anker uit de enkelmediaan en uit de catch-geometrie: de catch-geometrie wint. */
    val anchorDisagreeTorsos: Double = 0.3,
    /** Kwantiel van de gemeten segmentlengtes dat als constante lengte geldt: 0,5 = mediaan. */
    val lengthQuantile: Double = 0.5,
    /** Ondergrens heup-voet-afstand als fractie van de beenlengte (dij + onderbeen). */
    val minReachFrac: Double = 0.25,
    /** Bovengrens heup-voet-afstand als factor van de beenlengte. */
    val maxReachFactor: Double = 1.3,
    /** Maximale snelheid (romplengtes per seconde) waarmee het anker in het bootkader mag verschuiven. */
    val anchorRateTPerSec: Double = 0.3,
    /** Een slag is voor een bootreferentie onplausibel als meer dan dit aandeel van de frames buiten het bereik ligt. */
    val strokeMaxViolation: Double = 0.15,
    /** Bovengrens (factor van de beenlengte) voor de slagtoets. */
    val strokeMaxReachFactor: Double = 1.5,
    /** Overgangsduur (s) waarover twee bootreferenties in elkaar overvloeien bij een wissel tussen slagen. */
    val switchBlendSec: Double = 0.5,
    /** Heupgemiddelde met naar binnen geschoven randvensters (opgenomen video), zie `slidingMean`. */
    val edgeShift: Boolean = false,
)

val DEFAULT_LEG_PARAMS = LegModelParams()

/** Ondergrens voor de heup: zolang de persoon gevonden is, houdt het been (met het vaste voetpunt) zijn plek. */
const val HIP_MIN_VISIBILITY = 0.1

/** Mediaan met het gemiddelde van de twee middelste waarden bij een even aantal. */
internal fun median(a: List<Double>): Double {
    val s = a.sorted()
    val m = s.size shr 1
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}

/** Robuuste mediaan per coördinaat: eerst mediaan, daarna samples verder dan 3 MAD (per as) weggooien en opnieuw. */
fun robustAnchor(samples: List<Pt>): Pt? {
    if (samples.isEmpty()) return null
    var cur = samples
    for (it in 0 until 2) {
        val mx = median(cur.map { p -> p.x })
        val my = median(cur.map { p -> p.y })
        val madx = (median(cur.map { p -> abs(p.x - mx) }) * 1.4826).let { if (it == 0.0 || it.isNaN()) 1e-9 else it }
        val mady = (median(cur.map { p -> abs(p.y - my) }) * 1.4826).let { if (it == 0.0 || it.isNaN()) 1e-9 else it }
        val keep = cur.filter { p -> abs(p.x - mx) <= 3 * madx && abs(p.y - my) <= 3 * mady }
        if (keep.isEmpty() || keep.size == cur.size) break
        cur = keep
    }
    return Pt(median(cur.map { it.x }), median(cur.map { it.y }))
}

class KneeSolution(val knee: Pt, val reachable: Boolean)

/**
 * Knie uit heup en vast voetpunt bij constante dijlengte `thigh` en onderbeenlengte `shank` (zelfde eenheid als de punten).
 * Onbereikbaar ver: been gestrekt (knie op de lijn heup-voet); te dichtbij: de afstand wordt begrensd op |thigh - shank|.
 * Van de twee oplossingen wordt de knie die hoger in beeld ligt (kleinere y) gekozen: knie omhoog.
 */
fun solveKnee(hip: Pt, foot: Pt, thigh: Double, shank: Double): KneeSolution {
    val dx = foot.x - hip.x
    val dy = foot.y - hip.y
    var d = hypot(dx, dy)
    if (d < 1e-9) return KneeSolution(Pt(hip.x, hip.y - thigh), false)
    val ux = dx / d
    val uy = dy / d
    var reachable = true
    if (d > thigh + shank) { d = thigh + shank; reachable = false }
    val dMin = abs(thigh - shank)
    if (d < dMin) { d = dMin; reachable = false }
    val a = (thigh * thigh - shank * shank + d * d) / (2 * d)
    val h = sqrt(max(0.0, thigh * thigh - a * a))
    val bx = hip.x + ux * a
    val by = hip.y + uy * a
    val p1 = Pt(bx - uy * h, by + ux * h)
    val p2 = Pt(bx + uy * h, by - ux * h)
    return KneeSolution(if (p1.y <= p2.y) p1 else p2, reachable)
}

/** Beoordeling van één slag (catch tot volgende catch) voor een bootreferentie. */
class LegRefCheck(
    /** Aandeel frames met heup-voet-afstand buiten [minReachFrac, strokeMaxReachFactor] x beenlengte. */
    val violation: Double,
    /** Verschil tussen grootste en kleinste heup-voet-afstand, in beenlengtes. */
    val swing: Double,
    val plausible: Boolean,
)

/** Per slag: gekozen referentie, en of die zelf plausibel was (zo niet: onzeker). */
class LegStrokeInfo(
    val startSec: Double,
    val endSec: Double,
    var source: BoatKind,
    /** Geen enkele referentie gaf een plausibel been: het voetpunt is een noodoplossing. */
    var uncertain: Boolean,
    val hull: LegRefCheck?,
    val hipMean: LegRefCheck,
)

class AnchorInfo(
    val fromAnkle: Pt?,
    val fromCatch: Pt?,
    val disagreementT: Double?,
    val used: String,
    val estimate: Estimate<Pt>?,
    val boatSource: BoatKind,
)

class LegModel(
    /** Per frame (pixels) of null als de heup of het model ontbreekt. */
    val knee: Array<Pt?>,
    val foot: Array<Pt?>,
    /** Hoe het anker tot stand kwam (romplengtes t.o.v. de bootreferentie, globale schatting van de primaire referentie). */
    var anchorInfo: AnchorInfo,
    /** Lengtes in romplengtes en de romplengte in pixels; null als niet te schatten. */
    var thighT: Double?,
    var shankT: Double?,
    var torsoPx: Double,
    /** Per frame: bootreferentie waarmee het voetpunt is bepaald (bij een overgang de grootste bijdrage). */
    val ref: Array<BoatKind?>,
    /** Per frame vertrouwen in het voetpunt (0..1). */
    val footConfidence: DoubleArray,
    /** Per slag de gekozen referentie en plausibiliteit; leeg zonder segmentlengtes. */
    var strokes: List<LegStrokeInfo>,
    /** Per frame de verschuiving van het voetpunt t.o.v. het globale anker in de gebruikte bootreferentie, in romplengtes. */
    val footRel: Array<Pt?>,
    /** Aandeel frames waarin het voetpunt is bijgesteld door de harde grenzen voor de heup-voet-afstand. */
    var clampedFraction: Double,
)

/** Kwantiel (0..1) met lineaire interpolatie. */
private fun quantile(a: List<Double>, f: Double): Double {
    val s = a.sorted()
    val pos = (s.size - 1) * min(1.0, max(0.0, f))
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return s[lo] + (s[hi] - s[lo]) * (pos - lo)
}

/** Houdt een reeks punten binnen een maximale snelheid per seconde; begint bij `start`. null-waarden blijven null. */
fun slewLimit(times: List<Double>, values: List<Pt?>, start: Pt, maxRate: Double): List<Pt?> {
    val out = arrayOfNulls<Pt>(values.size)
    var cur = start
    var tPrev: Double? = null
    for (i in values.indices) {
        val v = values[i] ?: continue
        if (tPrev != null) {
            val maxStep = maxRate * max(0.0, times[i] - tPrev)
            val dx = v.x - cur.x
            val dy = v.y - cur.y
            val d = hypot(dx, dy)
            cur = if (d <= maxStep) v else Pt(cur.x + (dx / d) * maxStep, cur.y + (dy / d) * maxStep)
        } else {
            // eerste meting: het lokale anker is al een mediaan over een venster, dus geen limiet
            cur = v
        }
        tPrev = times[i]
        out[i] = cur
    }
    return out.toList()
}

class ClampResult(val foot: Pt, val clamped: Boolean, val dir: Pt)

/** Begrenst de heup-voet-afstand tot [min, max] (pixels), langs de lijn heup-voet. Bij (bijna) nul afstand geldt `fallbackDir`. */
fun clampReach(hip: Pt, foot: Pt, min: Double, max: Double, fallbackDir: Pt): ClampResult {
    val dx = foot.x - hip.x
    val dy = foot.y - hip.y
    val d = hypot(dx, dy)
    val dir = if (d > 1e-6) Pt(dx / d, dy / d) else fallbackDir
    if (d > max) return ClampResult(Pt(hip.x + dir.x * max, hip.y + dir.y * max), true, dir)
    if (d < min) return ClampResult(Pt(hip.x + dir.x * min, hip.y + dir.y * min), true, dir)
    return ClampResult(foot, false, dir)
}

private class TimedRel(val t: Double, val rel: Pt)

private class LegCand(val ref: BoatKind, val foot: Array<Pt?>, val R: Map<Int, Pt>, val info: AnchorInfo)

fun legModel(
    frames: List<Frame>,
    personIndex: Int,
    side: Side,
    width: Double,
    height: Double,
    minVisibility: Double,
    p: LegModelParams = DEFAULT_LEG_PARAMS,
    /** Catch-tijden (coach of gedetecteerd): bij de catch staat de knie vrijwel boven de voeten en is het onderbeen ongeveer verticaal. */
    catches: List<Double> = emptyList(),
    /** Bootkader (romp-volgen met terugvallen); zonder: heupgemiddelde. */
    boat: BoatFrame? = null,
    /** Terugval op het heupgemiddelde per slag toestaan als het hull-kader een onmogelijk been geeft (standaard aan). */
    allowFallback: Boolean = true,
): LegModel {
    val idx = sideIndices(side)
    val n = frames.size
    val times = frames.map { it.timeSec }
    val hip = arrayOfNulls<Pt>(n)
    val knee = arrayOfNulls<Pt>(n)
    val ankle = arrayOfNulls<Pt>(n)
    val kneeVis = DoubleArray(n)
    val torsos = ArrayList<Double>()
    frames.forEachIndexed { i, f ->
        val pose = f.persons.getOrNull(personIndex)?.smoothed ?: return@forEachIndexed
        fun pt(k: Int): Pt? = if (pose[k].v >= minVisibility) Pt(pose[k].x * width, pose[k].y * height) else null
        // heup ook bij lage zekerheid gebruiken zolang de persoon er is: gemiste detecties halen het been niet weg
        hip[i] = if (pose[idx.hip].v >= HIP_MIN_VISIBILITY) Pt(pose[idx.hip].x * width, pose[idx.hip].y * height) else null
        knee[i] = pt(idx.knee)
        ankle[i] = pt(idx.ankle)
        kneeVis[i] = pose[idx.knee].v
        val sh = pt(idx.shoulder)
        val h = hip[i]
        if (sh != null && h != null) torsos.add(dist(sh, h))
    }
    val useHull = boat?.source == BoatKind.Hull
    val out = LegModel(
        knee = arrayOfNulls(n), foot = arrayOfNulls(n),
        anchorInfo = AnchorInfo(null, null, null, "none", null, if (useHull) BoatKind.Hull else BoatKind.HipMean),
        thighT = null, shankT = null, torsoPx = 1.0,
        ref = arrayOfNulls(n), footConfidence = DoubleArray(n), strokes = emptyList(), footRel = arrayOfNulls(n), clampedFraction = 0.0,
    )
    if (torsos.size < p.minSamples) return out
    val T = median(torsos)
    out.torsoPx = T

    val hs = (0 until n).filter { hip[it] != null }

    // segmentlengtes (romplengtes) uit frames met betrouwbare punten. Constant in het model; een hoger kwantiel dan de mediaan
    // corrigeert dat detectie en perspectief een segment alleen korter doen lijken dan het is.
    val thighs = ArrayList<Double>()
    val shanks = ArrayList<Double>()
    for (i in 0 until n) {
        val h = hip[i]; val k = knee[i]; val a = ankle[i]
        if (h != null && k != null) thighs.add(dist(h, k) / T)
        if (k != null && a != null) shanks.add(dist(k, a) / T)
    }
    if (thighs.size < p.minSamples || shanks.size < p.minSamples) return out
    val thighT = quantile(thighs, p.lengthQuantile)
    val shankT = quantile(shanks, p.lengthQuantile)
    out.thighT = thighT
    out.shankT = shankT
    val legPx = (thighT + shankT) * T
    val minReach = max(p.minReachFrac * legPx, abs(thighT - shankT) * T)
    val maxReach = p.maxReachFactor * legPx

    // ---- kandidaat per bootreferentie: anker (bootcoördinaten) en voetpunt per frame ----
    fun buildCand(kind: BoatKind): LegCand? {
        // bootreferentie R(i): het hull-bootkader (verplaatsing van de boot) of het heupgemiddelde over een haal
        val R = HashMap<Int, Pt>()
        if (kind == BoatKind.Hull) {
            for (i in hs) R[i] = boat!!.offset[i]
        } else {
            val hm = hipMeanReference(frames, personIndex, side, width, height, p.boatWindowSec, HIP_MIN_VISIBILITY, p.edgeShift)
            for (i in hs) hm[i]?.let { R[i] = it }
        }
        val anchorWindow = if (kind == BoatKind.Hull) p.anchorWindowHullSec else p.anchorWindowSec
        // voetanker t.o.v. de bootreferentie in romplengtes. Twee schattingen:
        // (1) robuuste mediaan van de enkel; (2) catch-geometrie: bij de catch staat de knie boven de voeten, dus voet = knie + onderbeenlengte omlaag.
        val samples = ArrayList<TimedRel>()
        for (i in 0 until n) {
            val a = ankle[i]; val r = R[i]
            if (a != null && r != null) samples.add(TimedRel(times[i], Pt((a.x - r.x) / T, (a.y - r.y) / T)))
        }
        val catchSamples = ArrayList<TimedRel>()
        for (c in catches) {
            var bi = -1
            for (i in hs) if (knee[i] != null && R[i] != null && (bi < 0 || abs(times[i] - c) < abs(times[bi] - c))) bi = i
            if (bi >= 0 && abs(times[bi] - c) < 0.2) {
                val r = R[bi]!!
                catchSamples.add(TimedRel(c, Pt((knee[bi]!!.x - r.x) / T, (knee[bi]!!.y + shankT * T - r.y) / T)))
            }
        }
        fun mkEst(a: Pt?, nA: Int, c: Pt?, nC: Int): Estimate<Pt>? = fuse(
            listOf(
                Candidate(a, min(0.9, nA / 50.0), "enkels"),
                Candidate(c, min(0.9, 0.3 + 0.15 * nC), "catchregel"),
            ),
            pointFuse(
                p.anchorDisagreeTorsos,
                disagreementPenalty = 0.4,
                // coach: bij onenigheid wint de catch-geometrie (de voeten staan bij de catch onder de knie)
                onDisagree = { primary, others -> others.firstOrNull { it.source == "catchregel" } ?: primary },
            ),
        )
        val gAnkle = if (samples.size >= p.minSamples) robustAnchor(samples.map { it.rel }) else null
        val gCatch = if (catchSamples.size >= 2) robustAnchor(catchSamples.map { it.rel }) else null
        val gEst = mkEst(gAnkle, samples.size, gCatch, catchSamples.size) ?: return null
        val info = AnchorInfo(
            fromAnkle = gAnkle,
            fromCatch = gCatch,
            disagreementT = if (gAnkle != null && gCatch != null) hypot(gAnkle.x - gCatch.x, gAnkle.y - gCatch.y) else null,
            used = gEst.source,
            estimate = gEst,
            boatSource = kind,
        )
        val local = arrayOfNulls<Pt>(n)
        for (i in hs) {
            val t = times[i]
            val nearA = samples.filter { abs(it.t - t) <= anchorWindow }.map { it.rel }
            val nearC = catchSamples.filter { abs(it.t - t) <= anchorWindow }.map { it.rel }
            val a = if (nearA.size >= p.minSamples) robustAnchor(nearA) else gAnkle
            val c = if (nearC.size >= 2) robustAnchor(nearC) else gCatch
            val est = mkEst(a, if (nearA.size >= p.minSamples) nearA.size else samples.size, c, if (nearC.size >= 2) nearC.size else catchSamples.size)
            local[i] = est?.value ?: gEst.value
        }
        // ankerbewegingslimiet: het anker ligt in het bootkader (vrijwel) stil; grote sprongen worden vastgehouden
        val anchor = slewLimit(times, local.toList(), gEst.value, p.anchorRateTPerSec)
        val foot = arrayOfNulls<Pt>(n)
        for (i in hs) { val r = R[i]!!; val a = anchor[i]!!; foot[i] = Pt(r.x + a.x * T, r.y + a.y * T) }
        return LegCand(kind, foot, R, info)
    }
    val candHull = if (useHull) buildCand(BoatKind.Hull) else null
    val candMean = buildCand(BoatKind.HipMean)
    val primary = candHull ?: candMean
    if (primary == null) return out
    out.anchorInfo = primary.info

    // ---- plausibiliteit per slag en keuze van de referentie ----
    val bounds = catches.distinct().sorted()
    fun segOf(t: Double): Int { var k = 0; while (k < bounds.size && t >= bounds[k]) k++; return k }
    val nSeg = bounds.size + 1
    val segIdx = List(nSeg) { ArrayList<Int>() }
    for (i in hs) segIdx[segOf(times[i])].add(i)
    fun check(c: LegCand?, ids: List<Int>): LegRefCheck? {
        if (c == null || ids.isEmpty()) return null
        var bad = 0
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (i in ids) {
            val d = hypot(c.foot[i]!!.x - hip[i]!!.x, c.foot[i]!!.y - hip[i]!!.y)
            if (d < minReach || d > p.strokeMaxReachFactor * legPx) bad++
            lo = min(lo, d); hi = max(hi, d)
        }
        val violation = bad.toDouble() / ids.size
        val swing = (hi - lo) / legPx
        return LegRefCheck(violation, swing, violation <= p.strokeMaxViolation)
    }
    val strokes = ArrayList<LegStrokeInfo>()
    val wHull = DoubleArray(n) // gewicht van het hull-voetpunt per frame (0 = heupgemiddelde)
    val segSource = ArrayList<BoatKind>()
    for (k in 0 until nSeg) {
        val ids = segIdx[k]
        val h = check(candHull, ids)
        val m = check(candMean, ids) ?: LegRefCheck(0.0, 0.0, true)
        var source = BoatKind.HipMean
        var uncertain = false
        if (candHull != null && (!allowFallback || h == null || h.plausible)) source = BoatKind.Hull
        else if (candHull != null && h != null && !m.plausible && h.violation < m.violation) { source = BoatKind.Hull; uncertain = true }
        else if (!m.plausible) uncertain = true
        if (candHull == null) source = BoatKind.HipMean
        segSource.add(source)
        // te korte slag (randen van de clip): geen eigen oordeel, de buurslag bepaalt (hieronder)
        strokes.add(
            LegStrokeInfo(
                startSec = if (k == 0) (times.firstOrNull() ?: 0.0) else bounds[k - 1],
                endSec = if (k == nSeg - 1) (times.lastOrNull() ?: 0.0) else bounds[k],
                source = source, uncertain = uncertain, hull = h, hipMean = m,
            ),
        )
    }
    for (k in 0 until nSeg) {
        if (segIdx[k].size >= 8 || candHull == null) continue
        val nb = if (k > 0) k - 1 else k + 1
        if (nb >= 0 && nb < nSeg) {
            segSource[k] = segSource[nb]
            strokes[k].source = segSource[k]
            strokes[k].uncertain = strokes[nb].uncertain
        }
    }
    out.strokes = strokes
    // gewicht per frame, daarna overgangen (boxcar over switchBlendSec) zodat het voetpunt niet springt bij een wissel
    val raw = DoubleArray(n)
    for (k in 0 until nSeg) for (i in segIdx[k]) raw[i] = if (segSource[k] == BoatKind.Hull) 1.0 else 0.0
    val half = p.switchBlendSec / 2
    var a = 0
    var b = 0
    var run = 0.0
    for (q in hs.indices) {
        val i = hs[q]
        val t = times[i]
        while (a < hs.size && times[hs[a]] < t - half) { run -= raw[hs[a]]; a++ }
        while (b < hs.size && times[hs[b]] <= t + half) { run += raw[hs[b]]; b++ }
        wHull[i] = if (b > a) run / (b - a) else raw[i]
    }

    // ---- voetpunt, harde grenzen en knie ----
    var lastDir = Pt(0.0, 1.0)
    var clamped = 0
    for (i in hs) {
        val w = if (candHull != null) wHull[i] else 0.0
        val fh = candHull?.foot?.get(i)
        val fm = candMean?.foot?.get(i)
        var foot: Pt? = if (fh != null && fm != null) Pt(w * fh.x + (1 - w) * fm.x, w * fh.y + (1 - w) * fm.y) else (fh ?: fm)
        if (foot == null) continue
        val cl = clampReach(hip[i]!!, foot, minReach, maxReach, lastDir)
        lastDir = cl.dir
        if (cl.clamped) clamped++
        foot = cl.foot
        val ik = solveKnee(hip[i]!!, foot, thighT * T, shankT * T).knee
        var kn = ik
        val det = knee[i]
        if (det != null) {
            val conf = min(1.0, max(0.0, (kneeVis[i] - minVisibility) / max(1e-6, 1 - minVisibility)))
            val q = dist(det, ik) / (p.blendScaleTorsos * T)
            val wk = p.maxKneeBlend * conf * exp(-(q * q))
            kn = Pt(ik.x + wk * (det.x - ik.x), ik.y + wk * (det.y - ik.y))
        }
        out.knee[i] = kn
        out.foot[i] = foot
        val rh = candHull?.R?.get(i)
        val rm = candMean?.R?.get(i)
        val Rb = if (rh != null && rm != null) Pt(w * rh.x + (1 - w) * rm.x, w * rh.y + (1 - w) * rm.y) else (rh ?: rm)
        // t.o.v. het globale anker van de eigen referentie, zodat hull- en heupgemiddelde-kader vergelijkbaar zijn (bij een overgang gewogen)
        val gh = candHull?.info?.estimate?.value
        val gm = candMean?.info?.estimate?.value
        if (rh != null && rm != null && gh != null && gm != null) {
            val ax = w * (foot.x - rh.x) / T + (1 - w) * (foot.x - rm.x) / T - (w * gh.x + (1 - w) * gm.x)
            val ay = w * (foot.y - rh.y) / T + (1 - w) * (foot.y - rm.y) / T - (w * gh.y + (1 - w) * gm.y)
            out.footRel[i] = Pt(ax, ay)
        } else if (Rb != null) {
            val g = (if (rh != null) gh else gm) ?: Pt(0.0, 0.0)
            out.footRel[i] = Pt((foot.x - Rb.x) / T - g.x, (foot.y - Rb.y) / T - g.y)
        }
        val seg = strokes[segOf(times[i])]
        out.ref[i] = if (w >= 0.5) BoatKind.Hull else BoatKind.HipMean
        out.footConfidence[i] = if (seg.uncertain) 0.2 else if (seg.source == BoatKind.Hull && w >= 0.5) 0.9 else 0.5
    }
    out.clampedFraction = if (hs.isNotEmpty()) clamped.toDouble() / hs.size else 0.0
    return out
}
