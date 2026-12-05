// Correspondeert met lab/src/analysis/boat.ts
// Bootkader: de eigen verplaatsing van de boot per frame, met terugvallen (meerdere schatters + fusie, zie Estimate.kt).
// Prioriteit: (1) romp-volgen (hull KLT, uitkomst komt uit de invoer: `Frame.boat`), (2) getikt bootpunt (voetenbord of boeg, ook KLT,
// `Frame.tap`), (laatste redmiddel) heupgemiddelde.
package nl.roeicoach.core

import kotlin.math.abs

/** Bron van een bootreferentie / een bootkader: 'hull' (romp-volgen), 'tap' (getikt bootpunt) of 'hipMean' (terugval op het heupgemiddelde). */
enum class BoatKind(val id: String) { Hull("hull"), Tap("tap"), HipMean("hipMean") }

/** Bootkader per frame: offset (px, t.o.v. het eerste frame) = beeld - boot, dus boot = beeld - offset. */
class BoatFrame(
    /** Hoofdbron voor de hele clip: 'hull' (romp-volgen), 'tap' (getikt bootpunt) of 'hipMean' (terugval). */
    val source: BoatKind,
    /** Gladgestreken verplaatsing per frame (pixels). */
    val offset: List<Pt>,
    /** Per frame: gemeten door het romp-volgen (niet geïnterpoleerd of overbrugd). */
    val measured: List<Boolean>,
    /** Per frame de gebruikte schatter ('hull', 'hull-interp', 'hipMean-bridge', 'hipMean') en het vertrouwen. */
    val estimate: List<Estimate<Pt>>,
    /** Aandeel gemeten frames (alleen betekenisvol bij source 'hull'). */
    val coverage: Double,
)

/** Heupgemiddelde (boxcar over `windowSec`, gecentreerd) in pixels, null waar de heup ontbreekt. Terugvalreferentie. */
fun hipMeanReference(
    frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, windowSec: Double, minVisibility: Double = 0.1, edgeShift: Boolean = false,
): List<Pt?> {
    val idx = sideIndices(side)
    val n = frames.size
    val hip: List<Pt?> = frames.map { f ->
        val p = f.persons.getOrNull(personIndex)?.smoothed
        if (p != null && p[idx.hip].v >= minVisibility) Pt(p[idx.hip].x * width, p[idx.hip].y * height) else null
    }
    val out = arrayOfNulls<Pt>(n)
    val hs = (0 until n).filter { hip[it] != null }
    val times = hs.map { frames[it].timeSec }
    val mx = slidingMean(times, hs.map { hip[it]!!.x }, windowSec, edgeShift)
    val my = slidingMean(times, hs.map { hip[it]!!.y }, windowSec, edgeShift)
    hs.forEachIndexed { k, i -> out[i] = Pt(mx[k], my[k]) }
    return out.toList()
}

private fun hullConfidence(inliers: Int): Double = minOf(1.0, 0.5 + inliers / 40.0)

private fun smoothPoints(times: List<Double>, pts: List<Pt>, sigma: Double): List<Pt> {
    if (sigma <= 0 || pts.size < 3) return pts
    val sx = gaussSmooth(times.mapIndexed { i, t -> Sample(t, pts[i].x) }, sigma)
    val sy = gaussSmooth(times.mapIndexed { i, t -> Sample(t, pts[i].y) }, sigma)
    return pts.indices.map { Pt(sx[it].v, sy[it].v) }
}

/**
 * Bouwt het bootkader. Met voldoende gemeten romp-frames (>= minCoverage) is het hull-kader de primaire schatter: gemeten frames
 * zijn 'hull'; gaten tot maxBridgeSec worden lineair overbrugd ('hull-interp', lager vertrouwen); langere gaten volgen de beweging
 * van het heupgemiddelde, vastgehouden aan de laatste meting ('hipMean-bridge', laag vertrouwen). Is er te weinig dekking, dan is het
 * hele kader het heupgemiddelde ('hipMean'). De verplaatsing wordt daarna gladgestreken (Gauss, smoothingSigmaSec).
 */
fun buildBoatFrame(
    frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, p: BoatParams = DEFAULT_BOAT_PARAMS, hipWindowSec: Double = 2.4,
    /** Welke metingen: Hull = `Frame.boat` (romp), Tap = `Frame.tap` (getikt bootpunt). */
    kind: BoatKind = BoatKind.Hull,
    /** Naam van de bron in de schatting (standaard `kind.id`), bijv. "tap-auto" voor een automatisch gezaaid bootpunt. */
    sourceLabel: String? = null,
    /** Vermenigvuldiger op het vertrouwen van gemeten frames (< 1: lagere a-priori-confidence, bijv. automatisch bootpunt). */
    confidenceScale: Double = 1.0,
): BoatFrame {
    val n = frames.size
    val times = frames.map { it.timeSec }
    fun sample(f: Frame): BoatSample? = if (kind == BoatKind.Tap) f.tap else f.boat
    val meas = frames.map { sample(it)?.ok == true }
    val have = frames.count { sample(it) != null }
    val coverage = if (n > 0) meas.count { it }.toDouble() / n else 0.0
    val R = hipMeanReference(frames, personIndex, side, width, height, hipWindowSec, 0.1, p.edgeShift)
    // heupgemiddelde-offset t.o.v. de eerste beschikbare waarde (continu doorgetrokken over ontbrekende heupen)
    val hipOff = ArrayList<Pt>()
    var first: Pt? = null
    var lastR = Pt(0.0, 0.0)
    for (i in 0 until n) {
        val r = R[i]
        if (r != null) {
            if (first == null) first = r
            lastR = Pt(r.x - first.x, r.y - first.y)
        }
        hipOff.add(lastR)
    }
    if (have == 0 || coverage < p.minCoverage || meas.count { it } < 2) {
        return BoatFrame(
            source = BoatKind.HipMean,
            offset = hipOff,
            measured = List(n) { false },
            estimate = hipOff.map { Estimate(it, 0.2, "hipMean") },
            coverage = coverage,
        )
    }
    val raw = arrayOfNulls<Pt>(n)
    val est = arrayOfNulls<Estimate<Pt>>(n)
    val okIdx = (0 until n).filter { meas[it] }
    fun v(i: Int): Pt = Pt(sample(frames[i])!!.tx, sample(frames[i])!!.ty)
    var k = 0
    for (i in 0 until n) {
        if (meas[i]) {
            raw[i] = v(i)
            est[i] = Estimate(raw[i]!!, hullConfidence(sample(frames[i])!!.inliers) * confidenceScale, sourceLabel ?: kind.id)
            continue
        }
        while (k + 1 < okIdx.size && okIdx[k + 1] < i) k++
        val prevI = if (okIdx[k] < i) okIdx[k] else -1
        val nextI = okIdx.firstOrNull { it > i } ?: -1
        if (prevI >= 0 && nextI >= 0 && times[nextI] - times[prevI] <= p.maxBridgeSec) {
            val f = (times[i] - times[prevI]) / (times[nextI] - times[prevI])
            val a = v(prevI)
            val b = v(nextI)
            raw[i] = Pt(a.x + f * (b.x - a.x), a.y + f * (b.y - a.y))
            est[i] = Estimate(raw[i]!!, 0.5, if (kind == BoatKind.Tap) "tap-interp" else "hull-interp")
        } else {
            val anchor = if (prevI >= 0) prevI else nextI
            val a = v(anchor)
            raw[i] = Pt(a.x + (hipOff[i].x - hipOff[anchor].x), a.y + (hipOff[i].y - hipOff[anchor].y))
            est[i] = Estimate(raw[i]!!, 0.2, "hipMean-bridge")
        }
    }
    val offset = smoothPoints(times, raw.map { it!! }, p.smoothingSigmaSec)
    return BoatFrame(kind, offset, meas, est.mapIndexed { i, e -> Estimate(offset[i], e!!.confidence, e.source) }, coverage)
}

/** Bootkader volledig uit het heupgemiddelde (de terugval), los van eventuele romp-metingen. */
fun buildHipMeanBoat(frames: List<Frame>, personIndex: Int, side: Side, width: Double, height: Double, hipWindowSec: Double = 2.4, edgeShift: Boolean = false): BoatFrame =
    buildBoatFrame(frames.map { Frame(it.index, it.timeSec, it.persons, it.rois, null, null) }, personIndex, side, width, height, DEFAULT_BOAT_PARAMS.copy(edgeShift = edgeShift), hipWindowSec)

/** Meetwaarden achter de plausibiliteitscontroles (zie StrokeAssess.kt). */
data class QualityMetrics(
    val slideT: Double?,
    val finishKneeDeg: Double?,
    val catchKneeDeg: Double?,
    val monotonic: Double?,
    val ankleSpreadT: Double?,
)

/** Voetanker (beenmodel) van een slag: gekozen bootreferentie ('hipMean' = terugval) en of geen enkele referentie een mogelijk been gaf. */
data class LegsQuality(val source: BoatKind, val uncertain: Boolean)

data class StrokeQuality(
    /** Aandeel gemeten (niet overbrugde) frames in de slag. */
    val okFraction: Double,
    /** Gemeten frames vlak bij catch en finish. */
    val nearEvents: Boolean,
    /** Betrouwbaar: gemeten kader (romp of getikt punt), genoeg gemeten frames en een meting rond catch en finish. */
    val reliable: Boolean,
    val source: BoatKind,
    /** Plausibiliteitscontroles van het gebruikte kader (leeg = alles plausibel); null = niet beoordeeld. */
    val checks: List<String>? = null,
    /** Controles die het primaire gemeten kader (romp, anders het getikte punt) niet haalde (ook als een andere bron is gekozen). */
    val hullChecks: List<String>? = null,
    val legs: LegsQuality? = null,
    val metrics: QualityMetrics? = null,
)

/** Betrouwbaarheid van het bootkader over één slag (catch, finish, volgende catch). */
fun strokeQuality(boat: BoatFrame, times: List<Double>, c0: Double, f0: Double, c1: Double, p: BoatParams = DEFAULT_BOAT_PARAMS): StrokeQuality {
    fun at(t: Double): Int {
        var b = 0
        for (i in times.indices) if (abs(times[i] - t) < abs(times[b] - t)) b = i
        return b
    }
    val i0 = at(c0)
    val i1 = at(f0)
    val i2 = at(c1)
    if (boat.source == BoatKind.HipMean || i2 <= i0) return StrokeQuality(0.0, false, false, boat.source)
    var ok = 0
    for (i in i0..i2) if (boat.measured[i]) ok++
    val okFraction = ok.toDouble() / (i2 - i0 + 1)
    fun near(i: Int): Boolean {
        for (q in maxOf(0, i - p.nearEventFrames)..minOf(times.size - 1, i + p.nearEventFrames)) if (boat.measured[q]) return true
        return false
    }
    val nearEvents = near(i0) && near(i1)
    return StrokeQuality(okFraction, nearEvents, okFraction >= p.minStrokeOkFraction && nearEvents, boat.source)
}
