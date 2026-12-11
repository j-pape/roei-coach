// Combined analysis of ergometer and video (step E): force curve (PM5) or power per stroke (FTMS) next to the body movement of the same stroke. Kotlin only, pure,
// deterministic. The thresholds are documented with their rationale in docs/analyse-algoritmes.md chapter 20.16; everything is conservative ("indicative" where the measurement or the relationship is thin) and never gives
// a cause, only an association. Text is not part of the core: a finding has a key (`key`) and numbers/labels; the app turns them into text.
package nl.roeicoach.core.erg

import nl.roeicoach.core.Curve
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.SequenceFindingKind
import nl.roeicoach.core.SequenceTiming
import nl.roeicoach.core.PhaseBand
import nl.roeicoach.core.phaseBand
import kotlin.math.abs
import kotlin.math.atanh
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class ErgFindingType { LATE_PEAK, DOUBLE_PEAK, TRUNK_EARLY, INCONSISTENT_CURVE, PEAK_FORCE_VARIABILITY, PEAK_POSITION_VARIABILITY, POWER_POSTURE_LINK, POWER_VARIABILITY, TEMPO_VARIABILITY, RATIO_VARIABILITY }

/** INFO = an association or a small deviation ("indicative"), NOTICE = point of attention, WARN = clear and on many strokes. */
enum class ErgSeverity { INFO, NOTICE, WARN }

/**
 * A finding. `key` selects the text (e.g. "late_peak", "late_peak.back_late"), `args` are the numbers in it (e.g. medianPeakPct, share, n), `labels` short codes (e.g. feature, from, to).
 * `ergStrokes` are indices into the erg strokes, `videoMoments` points in time (video seconds, without manual offset) for still frames and "show moment". `indicative` = the text must say "indicative".
 */
class ErgFinding(
    val type: ErgFindingType,
    val severity: ErgSeverity,
    val key: String,
    val args: Map<String, Double>,
    val labels: Map<String, String>,
    val ergStrokes: List<Int>,
    val videoMoments: List<Double>,
    val indicative: Boolean,
)

/** A force curve on 101 points from 0 to 100% of the drive (with a distance axis: 0-100% of the measured stretch of handle travel, `fromDistance`); smoothed for the shape analysis. */
class NormalizedCurve(val values: List<Double>, val fromDistance: Boolean)

class ErgStrokeShape(
    val ergIndex: Int,
    val normalized: NormalizedCurve,
    val peakPct: Double,
    val peakN: Double,
    /** Second peak (double peak): position, valley in between (% of the drive) and depth of the valley (fraction of the peak); null = none. */
    val secondPeakPct: Double?,
    val dentPct: Double?,
    val dentDepth: Double?,
)

class ErgMeanCurve(val band: PhaseBand, val count: Int, val meanPeakN: Double, val fromDistance: Boolean)

class ErgCorrelation(val feature: String, val rho: Double, val n: Int, val z: Double, val significant: Boolean)

/** Variability over the stretch: mean, spread and coefficient of variation (SD/mean). */
class ErgVariability(val mean: Double, val sd: Double, val n: Int) { val cv: Double get() = if (mean == 0.0) 0.0 else sd / mean }

class ErgCombinedResult(
    val mode: ErgSyncMode,
    val findings: List<ErgFinding>,
    val meanCurve: ErgMeanCurve?,
    val shapes: List<ErgStrokeShape>,
    val correlations: List<ErgCorrelation>,
    val power: ErgVariability?,
    val spm: ErgVariability?,
    val ratio: ErgVariability?,
    /** Number of linked strokes (erg <-> video) on which the body features are based. */
    val pairedStrokes: Int,
)

/** A stroke of the ergometer as the analysis needs it. `videoIndex` = linked video stroke (or null), `videoStartSec` = start of the stroke in video time (without manual offset). */
class ErgStrokeInfo(
    val ergIndex: Int,
    val videoIndex: Int?,
    val videoStartSec: Double?,
    val driveSec: Double?,
    val curve: ForceCurve?,
    val powerW: Double?,
    val splitSec500: Double?,
    val spm: Double?,
    val driveLengthM: Double?,
)

/**
 * What the video analysis yields for a stroke (derived from `SessionAnalytics`): the sequence timing (start and peak times per segment in ms), the velocity curves of legs, back and arms over the
 * whole cycle (`points` points from catch to next catch), the leg extension moment and a number of metrics. `features`: reachT (stroke length, T), trunkOpenT (trunk opening, T),
 * driveRecoverRatio (drive/recover from the video). Times in video seconds (calibrated catch).
 */
class ErgBodyStroke(
    val videoIndex: Int,
    val catchSec: Double,
    val finishSec: Double,
    val nextCatchSec: Double,
    val reliable: Boolean,
    val timing: SequenceTiming?,
    val legs: Curve?,
    val trunk: Curve?,
    val arms: Curve?,
    val legsExtSec: Double?,
    val features: Map<String, Double?>,
)

object ErgCombined {
    // ---- thresholds (rationale: docs/analyse-algoritmes.md 20.16) ----
    const val MIN_CURVE_POINTS = 12
    const val MIN_CURVE_STROKES = 5
    const val LATE_PEAK_PCT = 50.0
    const val LATE_PEAK_WARN_PCT = 55.0
    const val LATE_MIN_STROKES = 3
    const val LATE_MIN_SHARE = 0.30
    const val DOUBLE_PROMINENCE = 0.10
    const val DOUBLE_MIN_HEIGHT = 0.60
    const val DOUBLE_MIN_SEPARATION_PCT = 10.0
    const val DOUBLE_MIN_STROKES = 3
    const val DOUBLE_MIN_SHARE = 0.15
    const val TRUNK_EARLY_LEGS_EXT = 0.40
    const val TRUNK_MIN_STROKES = 3
    const val TRUNK_MIN_SHARE = 0.30
    const val BACK_LATE_MS = 150.0
    const val RMS_NOTICE = 0.10
    const val RMS_WARN = 0.18
    const val PEAK_CV_NOTICE = 0.08
    const val PEAK_CV_WARN = 0.12
    const val PEAK_POS_SD_NOTICE = 8.0
    const val PEAK_POS_SD_WARN = 14.0
    const val MIN_PAIRED_FOR_LINK = 15
    const val LINK_MIN_RHO = 0.50
    const val LINK_MIN_Z = 3.0
    const val POWER_CV_NOTICE = 0.10
    const val POWER_CV_WARN = 0.18
    const val SPM_SD_NOTICE = 1.5
    const val SPM_SD_WARN = 3.0
    const val RATIO_CV_NOTICE = 0.15
    const val MIN_VARIABILITY_STROKES = 8

    // ---- helpers ----

    fun mean(x: List<Double>) = if (x.isEmpty()) Double.NaN else x.sum() / x.size
    fun sd(x: List<Double>): Double { if (x.size < 2) return 0.0; val m = mean(x); return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1)) }
    fun median(x: List<Double>): Double = if (x.isEmpty()) Double.NaN else ErgMath.median(x)

    /** Ranks (1-based, mean rank for ties). */
    fun ranks(x: List<Double>): List<Double> {
        val idx = x.indices.sortedBy { x[it] }
        val r = DoubleArray(x.size)
        var i = 0
        while (i < idx.size) {
            var j = i
            while (j + 1 < idx.size && x[idx[j + 1]] == x[idx[i]]) j++
            val avg = (i + j) / 2.0 + 1
            for (k in i..j) r[idx[k]] = avg
            i = j + 1
        }
        return r.toList()
    }

    fun pearson(a: List<Double>, b: List<Double>): Double? {
        if (a.size != b.size || a.size < 3) return null
        val ma = mean(a); val mb = mean(b)
        var sab = 0.0; var saa = 0.0; var sbb = 0.0
        for (i in a.indices) { sab += (a[i] - ma) * (b[i] - mb); saa += (a[i] - ma) * (a[i] - ma); sbb += (b[i] - mb) * (b[i] - mb) }
        return if (saa <= 0 || sbb <= 0) null else sab / sqrt(saa * sbb)
    }

    /** Spearman rank correlation; null for too few points or a constant series. */
    fun spearman(a: List<Double>, b: List<Double>): Double? = pearson(ranks(a), ranks(b))

    /** Fisher z of a correlation at `n` points: |z| > 1.96 is p < 0.05 (two-sided), > 3.0 roughly p < 0.003 (four features and several stretches: deliberately strict, no false associations). */
    fun fisherZ(rho: Double, n: Int): Double = atanh(rho.coerceIn(-0.999999, 0.999999)) * sqrt((n - 3).coerceAtLeast(1).toDouble())

    // ---- force curve: normalising, smoothing, peaks ----

    /** Puts the curve on 101 points of 0-100% of the drive (TIME: equal time steps; DISTANCE: 0-100% of the measured handle travel, `fromDistance`); null for too few points or empty values. */
    fun normalize(curve: ForceCurve, points: Int = 101): NormalizedCurve? {
        val f = curve.forcesN
        if (f.size < MIN_CURVE_POINTS || f.any { it.isNaN() || it.isInfinite() }) return null
        val out = List(points) { k ->
            val x = k.toDouble() / (points - 1) * (f.size - 1)
            val i = x.toInt().coerceAtMost(f.size - 2)
            f[i] + (f[i + 1] - f[i]) * (x - i)
        }
        return NormalizedCurve(smooth(out), curve.xKind == ForceAxis.DISTANCE)
    }

    /** Triangle filter [1 2 3 2 1]/9 (edges with the available neighbours): suppresses the quantisation of the points without shifting the peak position. */
    fun smooth(v: List<Double>): List<Double> = List(v.size) { i ->
        var s = 0.0; var w = 0.0
        for (d in -2..2) { val j = i + d; if (j in v.indices) { val ww = (3 - abs(d)).toDouble(); s += v[j] * ww; w += ww } }
        s / w
    }

    /** Local maxima with their prominence (height above the higher of the two valleys up to a higher point or the edge). */
    internal fun peaks(v: List<Double>): List<Triple<Int, Double, Double>> {
        val out = ArrayList<Triple<Int, Double, Double>>()
        for (i in 1 until v.size - 1) {
            if (v[i] > v[i - 1] && v[i] >= v[i + 1]) {
                var lmin = v[i]; var j = i - 1
                while (j >= 0 && v[j] <= v[i]) { lmin = min(lmin, v[j]); j-- }
                var rmin = v[i]; j = i + 1
                while (j < v.size && v[j] <= v[i]) { rmin = min(rmin, v[j]); j++ }
                out.add(Triple(i, v[i], v[i] - max(lmin, rmin)))
            }
        }
        return out
    }

    /** Shape of one stroke: peak position and height and whether there is a second peak with a valley (prominence and height relative to the main peak, minimum distance). */
    fun shape(ergIndex: Int, curve: ForceCurve): ErgStrokeShape? {
        val n = normalize(curve) ?: return null
        val v = n.values
        val maxV = v.max()
        if (maxV <= 0) return null
        val peakIdx = v.indices.maxByOrNull { v[it] }!!
        val cand = peaks(v).filter { it.third >= DOUBLE_PROMINENCE * maxV && it.second >= DOUBLE_MIN_HEIGHT * maxV }.sortedByDescending { it.third }
        var second: Triple<Int, Double, Double>? = null
        var dentIdx: Int? = null
        var depth: Double? = null
        if (cand.size >= 2) {
            val a = cand[0]; val b = cand[1]
            if (abs(a.first - b.first) >= DOUBLE_MIN_SEPARATION_PCT) {
                val lo = min(a.first, b.first); val hi = max(a.first, b.first)
                val dent = (lo..hi).minByOrNull { v[it] }!!
                val d = (min(a.second, b.second) - v[dent]) / maxV
                if (d >= DOUBLE_PROMINENCE) { second = if (a.first == peakIdx) b else a; dentIdx = dent; depth = d }
            }
        }
        return ErgStrokeShape(ergIndex, n, peakIdx.toDouble(), curve.peakN ?: maxV, second?.first?.toDouble(), dentIdx?.toDouble(), depth)
    }

    /** Fraction of the leg extension (0..1) completed at time `tSec` (video time): the integral of the leg velocity from the catch up to then, divided by that up to the finish; null without a curve. */
    fun legsExtensionAt(b: ErgBodyStroke, tSec: Double): Double? {
        val legs = b.legs ?: return null
        if (legs.size < 3) return null
        val step = (b.nextCatchSec - b.catchSec) / (legs.size - 1)
        if (step <= 0) return null
        var total = 0.0; var part = 0.0
        for (i in legs.indices) {
            val t = b.catchSec + i * step
            if (t > b.finishSec) break
            val v = max(legs[i] ?: continue, 0.0)
            total += v
            if (t <= tSec) part += v
        }
        return if (total <= 0) null else (part / total).coerceIn(0.0, 1.0)
    }

    /** Which segment accelerates and which decelerates around video time `tSec` (mean slope of the velocity curve in a window of 8% of the cycle); null if no clear difference. */
    fun transitionAt(b: ErgBodyStroke, tSec: Double): Pair<SegmentName, SegmentName>? {
        val n = b.legs?.size ?: return null
        val dur = b.nextCatchSec - b.catchSec
        if (dur <= 0 || n < 20) return null
        val c = ((tSec - b.catchSec) / dur * (n - 1)).toInt()
        val w = max(2, (0.04 * n).toInt())
        if (c - w < 0 || c + w >= n) return null
        fun slope(cv: Curve?): Double? { val a = cv?.get(c - w); val z = cv?.get(c + w); return if (a == null || z == null) null else z - a }
        val s = listOf(SegmentName.Legs to slope(b.legs), SegmentName.Trunk to slope(b.trunk), SegmentName.Arms to slope(b.arms)).mapNotNull { (k, v) -> v?.let { k to it } }
        if (s.size < 2) return null
        val dec = s.minByOrNull { it.second }!!
        val acc = s.maxByOrNull { it.second }!!
        // only if the difference is clear (decelerating < 0 < accelerating)
        return if (dec.second < 0 && acc.second > 0 && dec.first != acc.first) dec.first to acc.first else null
    }

    private fun videoTimeAtPct(s: ErgStrokeInfo, pct: Double): Double? = if (s.videoStartSec == null || s.driveSec == null) null else s.videoStartSec + pct / 100.0 * s.driveSec

    // ---- main function ----

    fun analyze(mode: ErgSyncMode, strokes: List<ErgStrokeInfo>, body: Map<Int, ErgBodyStroke>): ErgCombinedResult =
        if (mode == ErgSyncMode.EXACT) analyzeCurves(strokes, body) else analyzePerStroke(strokes, body)

    private fun pairedBody(s: ErgStrokeInfo, body: Map<Int, ErgBodyStroke>): ErgBodyStroke? = s.videoIndex?.let { body[it] }?.takeIf { it.reliable }

    private fun analyzeCurves(strokes: List<ErgStrokeInfo>, body: Map<Int, ErgBodyStroke>): ErgCombinedResult {
        val shapes = strokes.mapNotNull { s -> s.curve?.let { shape(s.ergIndex, it) } }
        val byIdx = strokes.associateBy { it.ergIndex }
        val findings = ArrayList<ErgFinding>()
        val paired = strokes.count { pairedBody(it, body) != null }
        if (shapes.size < MIN_CURVE_STROKES) return ErgCombinedResult(ErgSyncMode.EXACT, findings, null, shapes, emptyList(), null, null, null, paired)
        val dist = shapes.any { it.normalized.fromDistance }
        // a) late peak
        val late = shapes.filter { it.peakPct > LATE_PEAK_PCT }
        val share = late.size.toDouble() / shapes.size
        if (late.size >= LATE_MIN_STROKES && share >= LATE_MIN_SHARE) {
            val medPeak = median(late.map { it.peakPct })
            val lateBody = late.mapNotNull { pairedBody(byIdx[it.ergIndex]!!, body) }
            val trunkLate = lateBody.mapNotNull { b -> b.timing?.let { t -> val tr = t.driveOnsetMs.trunk; val lg = t.driveOnsetMs.legs; if (tr != null && lg != null) tr - lg else null } }
            val armsEarly = lateBody.count { b -> b.timing?.driveFindings?.any { it.kind == SequenceFindingKind.ArmsBeforeLegs } == true }
            val ctx = when {
                trunkLate.size >= 3 && median(trunkLate) > BACK_LATE_MS -> "back_late"
                lateBody.size >= 3 && armsEarly.toDouble() / lateBody.size >= 0.3 -> "arms_early"
                else -> "none"
            }
            val sev = if (medPeak > LATE_PEAK_WARN_PCT && share >= 0.6) ErgSeverity.WARN else ErgSeverity.NOTICE
            val args = mutableMapOf("medianPeakPct" to medPeak, "overallMedianPeakPct" to median(shapes.map { it.peakPct }), "share" to share, "n" to late.size.toDouble(), "total" to shapes.size.toDouble())
            if (trunkLate.isNotEmpty()) args["trunkMinusLegsMs"] = median(trunkLate)
            findings += ErgFinding(
                ErgFindingType.LATE_PEAK, sev, if (ctx == "none") "late_peak" else "late_peak.$ctx", args, mapOf("context" to ctx), late.map { it.ergIndex },
                late.take(5).mapNotNull { videoTimeAtPct(byIdx[it.ergIndex]!!, it.peakPct) }, dist,
            )
        }
        // b) dent or double peak
        val dbl = shapes.filter { it.secondPeakPct != null }
        val dshare = dbl.size.toDouble() / shapes.size
        if (dbl.size >= DOUBLE_MIN_STROKES && dshare >= DOUBLE_MIN_SHARE) {
            val trans = dbl.mapNotNull { sh -> val s = byIdx[sh.ergIndex]!!; val b = pairedBody(s, body); val t = videoTimeAtPct(s, sh.dentPct!!); if (b != null && t != null) transitionAt(b, t) else null }
            val top = trans.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val agree = top != null && trans.size >= 3 && top.value.toDouble() / trans.size >= 0.5
            val labels = if (agree) mapOf("from" to top!!.key.first.id, "to" to top.key.second.id) else emptyMap()
            val sev = if (dshare >= 0.5) ErgSeverity.WARN else ErgSeverity.NOTICE
            findings += ErgFinding(
                ErgFindingType.DOUBLE_PEAK, sev, if (agree) "double_peak.transition" else "double_peak",
                mapOf("medianDentPct" to median(dbl.map { it.dentPct!! }), "medianSecondPeakPct" to median(dbl.map { it.secondPeakPct!! }), "medianDepth" to median(dbl.map { it.dentDepth!! }), "share" to dshare, "n" to dbl.size.toDouble(), "total" to shapes.size.toDouble()),
                labels, dbl.map { it.ergIndex }, dbl.take(5).mapNotNull { sh -> videoTimeAtPct(byIdx[sh.ergIndex]!!, sh.dentPct!!) }, dist,
            )
        }
        // c) trunk opens too early (with the force at that moment)
        val tr = ArrayList<Triple<Int, Double?, Double>>() // (erg index, force at that moment as fraction of the peak, video time)
        var evaluated = 0
        val legsExt = ArrayList<Double>()
        for (s in strokes) {
            val b = pairedBody(s, body) ?: continue
            val t = b.timing ?: continue
            val onset = t.driveOnsetMs.trunk ?: continue
            evaluated++
            val tVideo = b.catchSec + onset / 1000.0
            val ext = legsExtensionAt(b, tVideo)
            val flagged = t.driveFindings.any { it.kind == SequenceFindingKind.TrunkBeforeLegs } || (ext != null && ext < TRUNK_EARLY_LEGS_EXT)
            if (!flagged) continue
            ext?.let { legsExt += it }
            val sh = shapes.firstOrNull { it.ergIndex == s.ergIndex }
            val pct = if (t.driveMs > 0) (onset / t.driveMs * 100).coerceIn(0.0, 100.0) else null
            val force = if (sh != null && pct != null) sh.normalized.values[pct.toInt().coerceIn(0, 100)] / sh.normalized.values.max() else null
            tr += Triple(s.ergIndex, force, tVideo)
        }
        if (tr.size >= TRUNK_MIN_STROKES && evaluated > 0 && tr.size.toDouble() / evaluated >= TRUNK_MIN_SHARE) {
            val forces = tr.mapNotNull { it.second }
            val medForce = if (forces.isEmpty()) null else median(forces)
            val sev = if (tr.size.toDouble() / evaluated >= 0.6 && medForce != null && medForce >= 0.5) ErgSeverity.WARN else ErgSeverity.NOTICE
            val args = mutableMapOf("share" to tr.size.toDouble() / evaluated, "n" to tr.size.toDouble(), "total" to evaluated.toDouble())
            medForce?.let { args["medianForceFraction"] = it }
            if (legsExt.isNotEmpty()) args["medianLegsExtFraction"] = median(legsExt)
            findings += ErgFinding(ErgFindingType.TRUNK_EARLY, sev, if (medForce != null && medForce >= 0.5) "trunk_early.high_force" else "trunk_early", args, emptyMap(), tr.map { it.first }, tr.take(5).map { it.third }, true)
        }
        // d) inconsistency of the curve shape, the peak force and the peak position
        val mean = List(101) { i -> mean(shapes.map { it.normalized.values[i] }) }
        val meanPeak = mean(shapes.map { it.peakN })
        val rms = shapes.map { sh -> sqrt(mean(List(101) { i -> (sh.normalized.values[i] - mean[i]).let { it * it } })) / mean.max() }
        val corr = shapes.mapNotNull { sh -> pearson(sh.normalized.values, mean) }
        val medRms = median(rms)
        if (medRms > RMS_NOTICE) {
            // two frames say more than three random ones: the stroke that deviates most and the most typical one, each at the peak moment
            val worst = shapes.indices.maxByOrNull { rms[it] }!!
            val typical = shapes.indices.filter { it != worst }.minByOrNull { rms[it] }
            val pick = listOfNotNull(worst, typical).map { shapes[it] }
            findings += ErgFinding(
                ErgFindingType.INCONSISTENT_CURVE, if (medRms > RMS_WARN) ErgSeverity.WARN else ErgSeverity.NOTICE, "inconsistent_curve",
                mapOf("medianRms" to medRms, "medianCorrelation" to (if (corr.isEmpty()) Double.NaN else median(corr)), "n" to shapes.size.toDouble()), mapOf("moments" to "worst,typical"), pick.map { it.ergIndex },
                pick.mapNotNull { sh -> videoTimeAtPct(byIdx[sh.ergIndex]!!, sh.peakPct) }, dist,
            )
        }
        val peaksN = shapes.map { it.peakN }
        val cv = if (mean(peaksN) > 0) sd(peaksN) / mean(peaksN) else 0.0
        if (cv > PEAK_CV_NOTICE) findings += ErgFinding(ErgFindingType.PEAK_FORCE_VARIABILITY, if (cv > PEAK_CV_WARN) ErgSeverity.WARN else ErgSeverity.NOTICE, "peak_force_variability", mapOf("cv" to cv, "meanPeakN" to meanPeak, "n" to shapes.size.toDouble()), emptyMap(), emptyList(), emptyList(), false)
        val posSd = sd(shapes.map { it.peakPct })
        if (posSd > PEAK_POS_SD_NOTICE) findings += ErgFinding(ErgFindingType.PEAK_POSITION_VARIABILITY, if (posSd > PEAK_POS_SD_WARN) ErgSeverity.WARN else ErgSeverity.NOTICE, "peak_position_variability", mapOf("sdPct" to posSd, "medianPeakPct" to median(shapes.map { it.peakPct }), "n" to shapes.size.toDouble()), emptyMap(), emptyList(), emptyList(), dist)
        val band = phaseBand(shapes.map { it.normalized.values }, 3)
        return ErgCombinedResult(ErgSyncMode.EXACT, findings, ErgMeanCurve(band, shapes.size, meanPeak, dist), shapes, emptyList(), null, null, null, paired)
    }

    /** Features (name -> value) per linked stroke: stroke length, trunk opening, legs-trunk timing (trunk start minus legs start, ms) and drive/recover from the video. */
    private fun postureFeatures(b: ErgBodyStroke): Map<String, Double?> {
        val t = b.timing
        val legsTrunk = if (t?.driveOnsetMs?.trunk != null && t.driveOnsetMs.legs != null) t.driveOnsetMs.trunk!! - t.driveOnsetMs.legs!! else null
        val ratio = (b.finishSec - b.catchSec).let { d -> val r = b.nextCatchSec - b.finishSec; if (r > 0 && d > 0) d / r else null }
        return mapOf("reachT" to b.features["reachT"], "trunkOpenT" to b.features["trunkOpenT"], "legsTrunkMs" to legsTrunk, "driveRecoverRatio" to (b.features["driveRecoverRatio"] ?: ratio))
    }

    private fun analyzePerStroke(strokes: List<ErgStrokeInfo>, body: Map<Int, ErgBodyStroke>): ErgCombinedResult {
        val findings = ArrayList<ErgFinding>()
        val withPower = strokes.filter { (it.powerW ?: 0.0) > 0 }
        val power = if (withPower.size >= 2) ErgVariability(mean(withPower.map { it.powerW!! }), sd(withPower.map { it.powerW!! }), withPower.size) else null
        val spms = strokes.mapNotNull { it.spm?.takeIf { s -> s > 0 } }
        val spm = if (spms.size >= 2) ErgVariability(mean(spms), sd(spms), spms.size) else null
        val bodies = strokes.mapNotNull { s -> pairedBody(s, body)?.let { s to it } }
        val ratios = bodies.mapNotNull { (_, b) -> postureFeatures(b)["driveRecoverRatio"] }
        val ratio = if (ratios.size >= 2) ErgVariability(mean(ratios), sd(ratios), ratios.size) else null
        // consistency
        if (power != null && power.n >= MIN_VARIABILITY_STROKES && power.cv > POWER_CV_NOTICE) {
            val ordered = withPower.sortedBy { it.powerW }
            val ex = (ordered.take(2) + ordered.takeLast(2)).mapNotNull { it.videoStartSec }
            findings += ErgFinding(ErgFindingType.POWER_VARIABILITY, if (power.cv > POWER_CV_WARN) ErgSeverity.WARN else ErgSeverity.NOTICE, "power_variability", mapOf("cv" to power.cv, "meanW" to power.mean, "n" to power.n.toDouble()), emptyMap(), emptyList(), ex, false)
        }
        if (spm != null && spm.n >= MIN_VARIABILITY_STROKES && spm.sd > SPM_SD_NOTICE) findings += ErgFinding(ErgFindingType.TEMPO_VARIABILITY, if (spm.sd > SPM_SD_WARN) ErgSeverity.WARN else ErgSeverity.NOTICE, "tempo_variability", mapOf("sd" to spm.sd, "meanSpm" to spm.mean, "n" to spm.n.toDouble()), emptyMap(), emptyList(), emptyList(), false)
        if (ratio != null && ratio.n >= MIN_VARIABILITY_STROKES && ratio.cv > RATIO_CV_NOTICE) findings += ErgFinding(ErgFindingType.RATIO_VARIABILITY, ErgSeverity.NOTICE, "ratio_variability", mapOf("cv" to ratio.cv, "meanRatio" to ratio.mean, "n" to ratio.n.toDouble()), emptyMap(), emptyList(), emptyList(), true)
        // association posture <-> power (only with enough linked strokes; association, not cause)
        val corrs = ArrayList<ErgCorrelation>()
        if (bodies.size >= MIN_PAIRED_FOR_LINK) {
            for (feat in listOf("reachT", "trunkOpenT", "legsTrunkMs", "driveRecoverRatio")) {
                val pts = bodies.mapNotNull { (s, b) -> val p = s.powerW?.takeIf { it > 0 }; val f = postureFeatures(b)[feat]; if (p != null && f != null) Triple(s, p, f) else null }
                if (pts.size < MIN_PAIRED_FOR_LINK) continue
                // a (nearly) constant feature has no association: rounding noise must not produce a ranking
                val fv = pts.map { it.third }
                if (fv.max() - fv.min() <= 1e-6 * maxOf(1.0, abs(mean(fv)))) continue
                val rho = spearman(pts.map { it.second }, pts.map { it.third }) ?: continue
                val z = fisherZ(rho, pts.size)
                val sig = abs(rho) >= LINK_MIN_RHO && abs(z) > LINK_MIN_Z
                corrs += ErgCorrelation(feat, rho, pts.size, z, sig)
                if (sig) {
                    val ordered = pts.sortedBy { it.second }
                    val ex = (ordered.takeLast(2) + ordered.take(2)).mapNotNull { it.first.videoStartSec }
                    findings += ErgFinding(
                        ErgFindingType.POWER_POSTURE_LINK, ErgSeverity.INFO, "power_posture_link", mapOf("rho" to rho, "n" to pts.size.toDouble(), "z" to z), mapOf("feature" to feat, "direction" to if (rho > 0) "more" else "less"),
                        ordered.takeLast(2).map { it.first.ergIndex } + ordered.take(2).map { it.first.ergIndex }, ex, true,
                    )
                }
            }
        }
        return ErgCombinedResult(ErgSyncMode.PER_STROKE, findings, null, emptyList(), corrs, power, spm, ratio, bodies.size)
    }

    /** Features for displaying a linked stroke (same as in the analysis). */
    fun features(b: ErgBodyStroke): Map<String, Double?> = postureFeatures(b)
}
