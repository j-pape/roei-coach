// Correspondeert met lab/src/analysis/strokeAssess.ts
// Plausibiliteit van het bootkader per slag: een onafhankelijke vertrouwensbron naast de eigen ok-vlag van het romp-volgen
// (dat kan met overtuiging fout zitten). Per slag worden het hull-kader en het heupgemiddelde-kader beide getoetst; het hull-kader
// wint als het slaagt, het heupgemiddelde als alleen dat slaagt, en anders is de slag onzeker.
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.PI
import kotlin.math.hypot

/** Codes van de controles; de teksten staan in de UI (strings.xml). */
enum class CheckCode(val id: String) {
    SlideShort("slideShort"), SlideLong("slideLong"), LegsNotExtended("legsNotExtended"), CatchTooOpen("catchTooOpen"),
    HipNotMonotonic("hipNotMonotonic"), AnchorMoves("anchorMoves"), FewMeasurements("fewMeasurements"), LegsUncertain("legsUncertain"),
}

class PlausibilityResult(val codes: MutableList<CheckCode>, val metrics: QualityMetrics)

/** Mediaan met de bovenste middelste waarde (zoals in strokeAssess.ts); null bij een lege lijst. */
private fun medianUpper(a: List<Double>): Double? = if (a.isEmpty()) null else a.sorted()[a.size shr 1]

private fun kneeAngle(hip: Pt, knee: Pt, foot: Pt): Double {
    val ax = hip.x - knee.x
    val ay = hip.y - knee.y
    val bx = foot.x - knee.x
    val by = foot.y - knee.y
    val denom = hypot(ax, ay) * hypot(bx, by)
    val c = (ax * bx + ay * by) / (if (denom == 0.0 || denom.isNaN()) 1.0 else denom)
    return (acos(maxOf(-1.0, minOf(1.0, c))) * 180) / PI
}

/**
 * Toetst één slag in één bootkader. Heupverplaatsing en -monotonie in bootcoördinaten (heup - kader), kniehoeken uit het been-IK-model
 * met dat kader, en de spreiding van de zekere enkels in bootcoördinaten (het voetpunt moet stilstaan).
 */
fun strokePlausibility(
    frames: List<Frame>, personIndex: Int, side: Side, direction: Direction, width: Double, height: Double,
    boat: BoatFrame, lm: LegModel, cy: Cycle, p: BoatParams = DEFAULT_BOAT_PARAMS,
): PlausibilityResult {
    val idx = sideIndices(side)
    val times = frames.map { it.timeSec }
    val T = lm.torsoPx
    fun inRange(t0: Double, t1: Double): List<Int> = times.indices.filter { times[it] >= t0 && times[it] < t1 }
    fun hipAt(i: Int): Pt? {
        val q = frames[i].persons.getOrNull(personIndex)?.smoothed
        return if (q != null && q[idx.hip].v >= 0.1) Pt(q[idx.hip].x * width, q[idx.hip].y * height) else null
    }
    val drive = inRange(cy.catchSec, cy.finishSec + 1e-9)
    val whole = inRange(cy.catchSec, cy.nextCatchSec)
    var slideT: Double? = null
    var finishKneeDeg: Double? = null
    var catchKneeDeg: Double? = null
    var monotonic: Double? = null
    var ankleSpreadT: Double? = null
    val codes = ArrayList<CheckCode>()
    // voortgang in de driverichting (boot-x van de heup, positief = van de voeten af)
    val prog = ArrayList<Sample>()
    for (i in drive) { val h = hipAt(i); if (h != null) prog.add(Sample(times[i], (-direction * (h.x - boat.offset[i].x)) / T)) }
    if (prog.size >= 5) {
        val sm = gaussSmooth(prog, 0.1)
        slideT = sm[sm.size - 1].v - sm[0].v
        var up = 0
        for (k in 1 until sm.size) if (sm[k].v - sm[k - 1].v >= -0.002) up++
        monotonic = up.toDouble() / (sm.size - 1)
        if (slideT < p.slideMinT) codes.add(CheckCode.SlideShort)
        else if (slideT > p.slideMaxT) codes.add(CheckCode.SlideLong)
        if (monotonic < p.monotonicMin) codes.add(CheckCode.HipNotMonotonic)
    }
    fun nearest(t: Double): Int {
        var b = 0
        for (i in times.indices) if (abs(times[i] - t) < abs(times[b] - t)) b = i
        return b
    }
    fun angAt(t: Double): Double? {
        val i = nearest(t)
        val h = hipAt(i)
        val k = lm.knee[i]
        val f = lm.foot[i]
        return if (h != null && k != null && f != null) kneeAngle(h, k, f) else null
    }
    finishKneeDeg = angAt(cy.finishSec)
    catchKneeDeg = angAt(cy.catchSec)
    if (finishKneeDeg != null && finishKneeDeg < p.finishKneeMinDeg) codes.add(CheckCode.LegsNotExtended)
    if (catchKneeDeg != null && catchKneeDeg > p.catchKneeMaxDeg) codes.add(CheckCode.CatchTooOpen)
    // voetenbord: spreiding van het gevolgde bootpunt (tap-meting) t.o.v. de romp in de boot; zonder gemeten punt (of zonder romp-kader) de enkel
    var pointDone = false
    if (p.footPointSpread && boat.source == BoatKind.Hull) {
        val dx = ArrayList<Double>()
        for (i in whole) { val f = frames[i]; val t = f.tap; val b = f.boat; if (t != null && b != null && t.ok && b.ok) dx.add(t.tx - b.tx) }
        if (dx.size >= p.minAnkleFrames) {
            val med = medianUpper(dx)!!
            val mad = medianUpper(dx.map { abs(it - med) })!!
            ankleSpreadT = (1.4826 * mad) / T
            if (ankleSpreadT > p.ankleSpreadMaxT) codes.add(CheckCode.AnchorMoves)
            pointDone = true
        }
    }
    // voetanker: zekere enkels in bootcoördinaten (alleen als de enkel betrouwbaar is)
    val ax = ArrayList<Double>()
    for (i in whole) {
        val q = frames[i].persons.getOrNull(personIndex)?.smoothed
        if (q != null && q[idx.ankle].v >= 0.5) ax.add(q[idx.ankle].x * width - boat.offset[i].x)
    }
    if (!pointDone && ax.size >= p.minAnkleFrames) {
        val med = medianUpper(ax)!!
        val mad = medianUpper(ax.map { abs(it - med) })!!
        ankleSpreadT = (1.4826 * mad) / T
        if (ankleSpreadT > p.ankleSpreadMaxT) codes.add(CheckCode.AnchorMoves)
    }
    return PlausibilityResult(codes, QualityMetrics(slideT, finishKneeDeg, catchKneeDeg, monotonic, ankleSpreadT))
}

class AssessedStrokes(
    val profiles: List<CycleProfile>,
    /** Hull-kader (of de terugval daarvan) voor de hele clip, het kader uit het getikte punt (null zonder tik) en het heupgemiddelde-kader. */
    val boat: BoatFrame,
    val tapBoat: BoatFrame?,
    val hipBoat: BoatFrame,
    /** Het beenmodel zoals getoond: per slag hull-anker, getikt punt of terugval op het heupgemiddelde (zie Legs.kt). */
    val legs: LegModel,
    /** De segmentreeks waaruit het profiel van elke slag komt (gekozen bron per slag); voor de kentallen (StrokeMetrics.kt). */
    val series: List<SegmentSeries> = emptyList(),
)

private class MeasuredBoat(val kind: BoatKind, val boat: BoatFrame, val ser: SegmentSeries, val lm: LegModel) {
    var profiles: List<CycleProfile> = emptyList()
}

/**
 * Profielen per slag met kwaliteit en gekozen bron. Per slag worden de gemeten kaders in prioriteit getoetst (romp, dan het getikte
 * punt: ok-aandeel + plausibiliteit); het eerste dat slaagt wint (bron 'hull' of 'tap'). Faalt elk gemeten kader maar slaagt het
 * heupgemiddelde-kader op alle controles, dan wordt het profiel uit het heupgemiddelde genomen (bron 'hipMean'); anders blijft het profiel
 * van het eerste gemeten kader staan en is de slag onzeker (`reliable = false`) met de gefaalde controles in `checks`.
 * `tapPoint` = het getikte voetpunt (volledig-frame-pixels op het eerste frame), alleen voor het voetanker van het beenmodel.
 */
fun assessedProfiles(
    frames: List<Frame>, personIndex: Int, side: Side, direction: Direction, width: Double, height: Double, minVisibility: Double,
    cycles: List<Cycle>, bp: BoatParams = DEFAULT_BOAT_PARAMS, segP: SegmentParams = DEFAULT_SEGMENT_PARAMS, legP: LegModelParams = DEFAULT_LEG_PARAMS,
    tapPoint: Pt? = null,
    /** Bron-naam en confidence-schaal van het getikte-punt-kader (automatisch gezaaid bootpunt: "tap-auto", lager vertrouwen). */
    tapSourceLabel: String? = null,
    tapConfidenceScale: Double = 1.0,
): AssessedStrokes {
    val boat = buildBoatFrame(frames, personIndex, side, width, height, bp)
    val tapBoat = if (frames.any { it.tap != null }) buildBoatFrame(frames, personIndex, side, width, height, bp, 2.4, BoatKind.Tap, tapSourceLabel, tapConfidenceScale) else null
    val hipBoat = buildHipMeanBoat(frames, personIndex, side, width, height, 2.4, bp.edgeShift)
    val times = frames.map { it.timeSec }
    val catches = cycles.map { it.catchSec }
    val extra = LegExtra(tapBoat, tapPoint)
    // gemeten kaders in prioriteitsvolgorde, elk met zijn eigen zuivere beenmodel (zonder terugval: anders maskeert de terugval de controle zelf)
    val measured = listOf(BoatKind.Hull to boat, BoatKind.Tap to tapBoat)
        .filter { (kind, b) -> b != null && b.source == kind }
        .map { (kind, b) ->
            MeasuredBoat(
                kind, b!!,
                segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, b),
                legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, b, false, LegExtra(null, tapPoint)),
            )
        }
    val serHull0 = measured.firstOrNull()?.ser ?: segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, boat)
    val serHip = segmentSeries(frames, personIndex, side, direction, width, height, minVisibility, segP, null)
    val lmShow = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, boat, true, extra)
    val lmHip = legModel(frames, personIndex, side, width, height, minVisibility, legP, catches, null)
    for (m in measured) {
        val qual: (Cycle) -> StrokeQuality = { c -> strokeQuality(m.boat, times, c.catchSec, c.finishSec, c.nextCatchSec, bp) }
        m.profiles = cycleProfiles(m.ser, cycles, segP, CYCLE_POINTS, qual)
    }
    val pDefault = measured.firstOrNull()?.profiles
        ?: cycleProfiles(serHull0, cycles, segP, CYCLE_POINTS) { c -> strokeQuality(boat, times, c.catchSec, c.finishSec, c.nextCatchSec, bp) }
    val pHip = cycleProfiles(serHip, cycles, segP, CYCLE_POINTS, null)
    // anker per slag (de voeten): gekozen referentie en onzekerheid, los van de bronkeuze voor de segmentprofielen
    fun legsOf(cy: Cycle): LegsQuality? {
        val st = lmShow.strokes.firstOrNull { abs(it.startSec - cy.catchSec) < 1e-6 }
        return if (st != null) LegsQuality(st.source, st.uncertain) else null
    }
    val chosen = ArrayList<SegmentSeries>()
    val profiles = pDefault.mapIndexed { k, ph ->
        val cy = cycles[k]
        chosen.add(measured.firstOrNull()?.ser ?: serHull0)
        val legs = legsOf(cy)
        val q = ph.quality!!.copy(legs = legs)
        // geen enkel bootkader geeft een mogelijk been (heup-voet-afstand buiten het bereik van het been): de slag is onzeker
        fun finish(r: CycleProfile): CycleProfile {
            if (legs?.uncertain != true || r.quality == null) return r
            return r.copy(quality = r.quality.copy(reliable = false, checks = (r.quality.checks ?: emptyList()) + CheckCode.LegsUncertain.id))
        }
        if (measured.isEmpty()) {
            return@mapIndexed finish(ph.copy(quality = q.copy(source = BoatKind.HipMean, reliable = false)))
        }
        var firstCodes: List<String> = emptyList()
        var firstMetrics = ph.quality.metrics
        for ((j, m) in measured.withIndex()) {
            val pj = m.profiles[k]
            val qj = pj.quality!!.copy(legs = legs)
            val r = strokePlausibility(frames, personIndex, side, direction, width, height, m.boat, m.lm, cy, bp)
            if (!qj.reliable) r.codes.add(CheckCode.FewMeasurements)
            val codes = r.codes.map { it.id }
            if (j == 0) { firstCodes = codes; firstMetrics = r.metrics }
            if (r.codes.isEmpty()) { chosen[k] = m.ser; return@mapIndexed finish(pj.copy(quality = qj.copy(checks = emptyList(), hullChecks = if (j == 0) emptyList() else firstCodes, metrics = r.metrics))) }
        }
        val rHip = strokePlausibility(frames, personIndex, side, direction, width, height, hipBoat, lmHip, cy, bp)
        if (rHip.codes.isEmpty() && k < pHip.size) {
            chosen[k] = serHip
            return@mapIndexed finish(
                pHip[k].copy(
                    quality = StrokeQuality(
                        okFraction = q.okFraction, nearEvents = q.nearEvents, reliable = true, source = BoatKind.HipMean,
                        checks = emptyList(), hullChecks = firstCodes, metrics = rHip.metrics, legs = legs,
                    ),
                ),
            )
        }
        finish(ph.copy(quality = q.copy(reliable = false, checks = firstCodes, hullChecks = firstCodes, metrics = firstMetrics)))
    }
    return AssessedStrokes(profiles, boat, tapBoat, hipBoat, lmShow, chosen)
}
